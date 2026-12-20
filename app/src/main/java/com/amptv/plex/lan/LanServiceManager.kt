package com.amptv.plex.lan

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.amptv.plex.audio.PlaybackController
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.scrobble.ScrobbleManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.net.Inet4Address
import java.net.NetworkInterface

data class LanServerUiState(
    val running: Boolean = false,
    val ipAddress: String? = null,
    val port: Int = 32500,
    val deviceName: String = "PleksAmp TV",
    val companionEnabled: Boolean = false,
    val partyJukeboxEnabled: Boolean = false,
    val partyPin: String = "4821",
    val error: String? = null,
) {
    val remoteUrl: String?
        get() {
            val ip = ipAddress ?: return null
            if (!running || port <= 0) return null
            return if (partyJukeboxEnabled && partyPin.isNotBlank()) {
                "http://$ip:$port/remote?pin=$partyPin"
            } else {
                "http://$ip:$port/remote"
            }
        }
}

class LanServiceManager(
    private val context: Context,
    private val repository: PlexRepository,
    private val playbackController: PlaybackController,
    private val scrobbleManager: ScrobbleManager,
    imageHttpClient: OkHttpClient,
    apiHttpClient: OkHttpClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var latestSession: AmpSession? = null

    private var httpServer: LightweightHttpServer? = null
    private var gdmResponder: PlexGdmResponder? = null
    private val companionRoutes = PlexCompanionRoutes(
        repository = repository,
        playbackController = playbackController,
        httpClient = apiHttpClient,
        deviceNameProvider = { latestSession?.lanDeviceName ?: "PleksAmp TV" },
        companionEnabledProvider = { latestSession?.plexCompanionEnabled == true },
    )
    private val webRemoteRoutes = WebRemoteRoutes(
        context = context,
        repository = repository,
        playbackController = playbackController,
        scrobbleManager = scrobbleManager,
        imageHttpClient = imageHttpClient,
    )
    val syncEngine = MultiBoxSyncEngine(
        repository = repository,
        playbackController = playbackController,
        httpClient = apiHttpClient,
        deviceNameProvider = { latestSession?.lanDeviceName ?: "PleksAmp TV" },
    )

    private val _uiState = MutableStateFlow(LanServerUiState())
    val uiState: StateFlow<LanServerUiState> = _uiState.asStateFlow()

    private val _peers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val peers: StateFlow<List<DiscoveredPeer>> = _peers.asStateFlow()

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private data class LanSessionSnapshot(
        val lanServerEnabled: Boolean,
        val plexCompanionEnabled: Boolean,
        val partyJukeboxEnabled: Boolean,
        val partyPin: String,
        val lanDeviceName: String,
        val machineIdentifier: String?,
    )

    init {
        scope.launch {
            repository.sessionFlow
                .map { session ->
                    session to LanSessionSnapshot(
                        lanServerEnabled = session.lanServerEnabled,
                        plexCompanionEnabled = session.plexCompanionEnabled,
                        partyJukeboxEnabled = session.partyJukeboxEnabled,
                        partyPin = session.partyPin,
                        lanDeviceName = session.lanDeviceName,
                        machineIdentifier = session.machineIdentifier,
                    )
                }
                .distinctUntilChanged { old, new -> old.second == new.second }
                .collect { (session, _) ->
                    latestSession = session
                    if (session.lanServerEnabled) {
                        if (httpServer == null) {
                            startInternal(session)
                        } else {
                            publishState(session)
                        }
                    } else {
                        if (httpServer != null) {
                            stopInternal()
                        }
                        val ipv4 = withContext(Dispatchers.IO) { resolveLanIpv4() }
                        _uiState.value = LanServerUiState(
                            running = false,
                            ipAddress = ipv4,
                            deviceName = session.lanDeviceName,
                            companionEnabled = session.plexCompanionEnabled,
                            partyJukeboxEnabled = session.partyJukeboxEnabled,
                            partyPin = session.partyPin,
                        )
                    }
                }
        }
    }

    fun refreshPeers() {
        gdmResponder?.sendDiscoveryProbeNow()
    }

    private fun startInternal(session: AmpSession) {
        val srv = LightweightHttpServer { req -> routeHttpRequest(req) }
        val port = srv.start(32500..32505)
        if (port <= 0) {
            _uiState.value = LanServerUiState(
                running = false,
                ipAddress = resolveLanIpv4(),
                deviceName = session.lanDeviceName,
                error = "Could not bind LAN server ports 32500–32505",
            )
            return
        }
        httpServer = srv
        companionRoutes.start()

        val gdm = PlexGdmResponder(
            context = context,
            configProvider = {
                val s = latestSession
                PlexGdmResponder.GdmConfig(
                    companionEnabled = s?.plexCompanionEnabled == true,
                    deviceName = s?.lanDeviceName ?: "PleksAmp TV",
                    clientId = repository.currentClientId().ifBlank { "pleksamp-tv" },
                    httpPort = port,
                )
            },
            peerStatusProvider = {
                val s = latestSession
                val st = playbackController.state.value
                val sync = syncEngine.syncStatus.value
                PeerBeaconPayload(
                    clientId = repository.currentClientId().ifBlank { "pleksamp-tv" },
                    name = s?.lanDeviceName ?: "PleksAmp TV",
                    port = port,
                    machineId = s?.machineIdentifier.orEmpty(),
                    isPlaying = st.isPlaying,
                    trackTitle = st.currentTrack?.title.orEmpty(),
                    artistName = st.currentTrack?.grandparentTitle.orEmpty(),
                    syncRole = sync.role.name,
                    syncGroupId = sync.groupId,
                )
            },
        )
        gdmResponder = gdm
        gdm.start()
        scope.launch {
            gdm.peers.collect { list -> _peers.value = list }
        }
        registerNetworkCallback()
        publishState(session)
    }

    private suspend fun routeHttpRequest(req: HttpRequestData): HttpResponseData {
        return when {
            req.path == "/resources" || req.path.startsWith("/player/") -> companionRoutes.handle(req)
            req.path.startsWith("/api/sync/") || req.path.startsWith("/api/handoff/") -> syncEngine.handleHttp(req)
            else -> webRemoteRoutes.handle(req)
        }
    }

    private fun publishState(session: AmpSession) {
        val port = httpServer?.boundPort ?: 32500
        _uiState.value = LanServerUiState(
            running = port > 0 && httpServer != null,
            ipAddress = resolveLanIpv4(),
            port = port,
            deviceName = session.lanDeviceName,
            companionEnabled = session.plexCompanionEnabled,
            partyJukeboxEnabled = session.partyJukeboxEnabled,
            partyPin = session.partyPin,
            error = null,
        )
    }

    private fun registerNetworkCallback() {
        unregisterNetworkCallback()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                latestSession?.let { publishState(it) }
            }

            override fun onAvailable(network: Network) {
                latestSession?.let { publishState(it) }
            }
        }
        networkCallback = cb
        runCatching {
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .build()
            cm.registerNetworkCallback(req, cb)
        }
    }

    private fun unregisterNetworkCallback() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        networkCallback?.let { cb ->
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
    }

    private fun stopInternal() {
        unregisterNetworkCallback()
        gdmResponder?.stop(); gdmResponder = null
        companionRoutes.stop()
        syncEngine.leaveSyncGroup()
        httpServer?.stop(); httpServer = null
        _peers.value = emptyList()
    }

    fun release() {
        stopInternal()
        syncEngine.stop()
    }

    companion object {
        fun resolveLanIpv4(): String? {
            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
                val candidates = mutableListOf<String>()
                for (ni in interfaces) {
                    if (!ni.isUp || ni.isLoopback) continue
                    for (addr in ni.inetAddresses) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val host = addr.hostAddress ?: continue
                            if (ni.name.startsWith("wlan") || ni.name.startsWith("eth")) {
                                return host
                            }
                            candidates.add(host)
                        }
                    }
                }
                candidates.firstOrNull()
            }.getOrNull()
        }
    }
}
