package com.amptv.plex.lan

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import com.amptv.plex.BuildConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class PeerBeaconPayload(
    val type: String = "PLEKSAMP_PEER",
    val clientId: String,
    val name: String,
    val port: Int,
    val machineId: String = "",
    val isPlaying: Boolean = false,
    val trackTitle: String = "",
    val artistName: String = "",
    val syncRole: String = "NONE",
    val syncGroupId: String = "",
)

data class DiscoveredPeer(
    val clientId: String,
    val name: String,
    val ipAddress: String,
    val port: Int,
    val machineId: String,
    val isPlaying: Boolean,
    val trackTitle: String,
    val artistName: String,
    val syncRole: String,
    val syncGroupId: String,
    val lastSeenMs: Long,
)

class PlexGdmResponder(
    private val context: Context,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(2),
    private val configProvider: () -> GdmConfig,
    private val peerStatusProvider: () -> PeerBeaconPayload,
) {
    data class GdmConfig(
        val companionEnabled: Boolean,
        val deviceName: String,
        val clientId: String,
        val httpPort: Int,
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var multicastLock: WifiManager.MulticastLock? = null
    private var gdmSocket: MulticastSocket? = null
    private var peerSocket: MulticastSocket? = null
    private var scope: CoroutineScope? = null
    private var gdmJob: Job? = null
    private var peerRecvJob: Job? = null
    private var peerBeaconJob: Job? = null

    private val peerMap = ConcurrentHashMap<String, DiscoveredPeer>()
    private val _peers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val peers: StateFlow<List<DiscoveredPeer>> = _peers.asStateFlow()

    fun start() {
        stop()
        runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wm?.createMulticastLock("PleksAmpGdm")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }

        val s = CoroutineScope(SupervisorJob() + dispatcher)
        scope = s

        gdmJob = s.launch { runGdmLoop() }
        peerRecvJob = s.launch { runPeerRecvLoop() }
        peerBeaconJob = s.launch { runPeerBeaconLoop() }
    }

    fun sendDiscoveryProbeNow() {
        scope?.launch {
            runCatching {
                val sock = peerSocket ?: return@runCatching
                val probe = """{"type":"PLEKSAMP_WHOIS"}""".toByteArray(Charsets.UTF_8)
                val group = InetAddress.getByName(MCAST_GROUP)
                sock.send(DatagramPacket(probe, probe.size, group, PEER_PORT))
            }
        }
    }

    fun stop() {
        val cfg = runCatching { configProvider() }.getOrNull()
        if (cfg != null && cfg.companionEnabled && cfg.httpPort > 0) {
            runCatching {
                val bye = buildGdmPacket("BYE * HTTP/1.0", cfg).toByteArray(Charsets.UTF_8)
                val group = InetAddress.getByName(MCAST_GROUP)
                gdmSocket?.send(DatagramPacket(bye, bye.size, group, GDM_PORT))
            }
        }
        gdmJob?.cancel(); gdmJob = null
        peerRecvJob?.cancel(); peerRecvJob = null
        peerBeaconJob?.cancel(); peerBeaconJob = null
        runCatching { gdmSocket?.close() }; gdmSocket = null
        runCatching { peerSocket?.close() }; peerSocket = null
        scope?.cancel(); scope = null
        peerMap.clear()
        _peers.value = emptyList()
        runCatching {
            multicastLock?.let { if (it.isHeld) it.release() }
        }
        multicastLock = null
    }

    private fun runGdmLoop() {
        runCatching {
            val group = InetAddress.getByName(MCAST_GROUP)
            val sock = MulticastSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(GDM_PORT))
                joinGroup(group)
                soTimeout = 2_000
            }
            gdmSocket = sock

            val startupCfg = configProvider()
            if (startupCfg.companionEnabled && startupCfg.httpPort > 0) {
                val hello = buildGdmPacket("HELLO * HTTP/1.0", startupCfg).toByteArray(Charsets.UTF_8)
                runCatching { sock.send(DatagramPacket(hello, hello.size, group, GDM_PORT)) }
            }

            val buf = ByteArray(2048)
            while (scope?.isActive == true && !sock.isClosed) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    sock.receive(packet)
                } catch (_: Exception) {
                    continue
                }
                val cfg = configProvider()
                if (!cfg.companionEnabled || cfg.httpPort <= 0) continue
                val msg = String(packet.data, 0, packet.length, Charsets.UTF_8)
                if (msg.startsWith("M-SEARCH", ignoreCase = true)) {
                    val reply = buildGdmPacket("HTTP/1.0 200 OK", cfg).toByteArray(Charsets.UTF_8)
                    runCatching {
                        sock.send(DatagramPacket(reply, reply.size, packet.address, packet.port))
                    }
                }
            }
        }.onFailure { err ->
            Log.w("PleksAmp", "GDM listener stopped: ${err.message}")
        }
    }

    private fun runPeerRecvLoop() {
        runCatching {
            val group = InetAddress.getByName(MCAST_GROUP)
            val sock = MulticastSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(PEER_PORT))
                joinGroup(group)
                soTimeout = 2_000
            }
            peerSocket = sock

            val buf = ByteArray(4096)
            while (scope?.isActive == true && !sock.isClosed) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    sock.receive(packet)
                } catch (_: Exception) {
                    pruneExpiredPeers()
                    continue
                }
                val raw = String(packet.data, 0, packet.length, Charsets.UTF_8)
                if (raw.contains("PLEKSAMP_WHOIS")) {
                    sendSelfBeacon(sock, group)
                    continue
                }
                val payload = runCatching { json.decodeFromString<PeerBeaconPayload>(raw) }.getOrNull() ?: continue
                if (payload.type != "PLEKSAMP_PEER") continue
                val selfId = configProvider().clientId
                if (payload.clientId == selfId) continue
                val remoteIp = packet.address?.hostAddress?.takeIf { it.isNotBlank() } ?: continue
                val now = System.currentTimeMillis()
                peerMap[payload.clientId] = DiscoveredPeer(
                    clientId = payload.clientId,
                    name = payload.name.ifBlank { "PleksAmp TV" },
                    ipAddress = remoteIp,
                    port = payload.port,
                    machineId = payload.machineId,
                    isPlaying = payload.isPlaying,
                    trackTitle = payload.trackTitle,
                    artistName = payload.artistName,
                    syncRole = payload.syncRole,
                    syncGroupId = payload.syncGroupId,
                    lastSeenMs = now,
                )
                pruneExpiredPeers(now)
            }
        }.onFailure { err ->
            Log.w("PleksAmp", "Peer discovery loop stopped: ${err.message}")
        }
    }

    private suspend fun runPeerBeaconLoop() {
        val group = runCatching { InetAddress.getByName(MCAST_GROUP) }.getOrNull() ?: return
        while (scope?.isActive == true) {
            val sock = peerSocket
            if (sock != null && !sock.isClosed) {
                sendSelfBeacon(sock, group)
            }
            pruneExpiredPeers()
            delay(5_000L)
        }
    }

    private fun sendSelfBeacon(sock: MulticastSocket, group: InetAddress) {
        val payload = peerStatusProvider()
        if (payload.port <= 0) return
        val bytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
        runCatching { sock.send(DatagramPacket(bytes, bytes.size, group, PEER_PORT)) }
    }

    private fun pruneExpiredPeers(now: Long = System.currentTimeMillis()) {
        val expired = peerMap.entries.filter { now - it.value.lastSeenMs > PEER_TTL_MS }.map { it.key }
        expired.forEach { peerMap.remove(it) }
        _peers.value = peerMap.values.sortedBy { it.name.lowercase() }
    }

    companion object {
        const val MCAST_GROUP = "239.0.0.250"
        const val GDM_PORT = 32412
        const val PEER_PORT = 32501
        private const val PEER_TTL_MS = 16_000L

        fun buildGdmPacket(statusLine: String, cfg: GdmConfig): String {
            return buildString {
                append(statusLine).append("\r\n")
                append("Content-Type: plex/media-player\r\n")
                append("Name: PleksAmp (").append(cfg.deviceName).append(")\r\n")
                append("Port: ").append(cfg.httpPort).append("\r\n")
                append("Product: PleksAmp\r\n")
                append("Protocol: plex\r\n")
                append("Protocol-Capabilities: timeline,playback,navigation,playqueues\r\n")
                append("Protocol-Version: 1\r\n")
                append("Resource-Identifier: ").append(cfg.clientId).append("\r\n")
                append("Version: ").append(BuildConfig.VERSION_NAME).append("\r\n")
                append("Device-Class: stb\r\n")
                append("\r\n")
            }
        }
    }
}
