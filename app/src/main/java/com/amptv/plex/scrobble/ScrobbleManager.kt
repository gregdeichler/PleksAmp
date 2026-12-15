package com.amptv.plex.scrobble

import android.util.Log
import com.amptv.plex.audio.PlaybackController
import com.amptv.plex.audio.PlaybackEventListener
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.local.PendingScrobbleEntity
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

class ScrobbleManager(
    private val repository: PlexRepository,
    playbackController: PlaybackController,
    httpClient: OkHttpClient,
) : PlaybackEventListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(2))
    val lastFmClient = LastFmClient(httpClient)
    val listenBrainzClient = ListenBrainzClient(httpClient)

    private val _pendingCount = MutableStateFlow(0)
    val pendingCount: StateFlow<Int> = _pendingCount.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    init {
        playbackController.addEventListener(this)
        scope.launch {
            refreshPendingCount()
        }
    }

    override fun onTrackStarted(track: PlexMetadata, durationMs: Long, startedAtEpochSec: Long) {
        scope.launch {
            val session = repository.sessionFlow.first()
            val payload = toPayload(track, durationMs, startedAtEpochSec) ?: return@launch

            if (session.listenBrainzEnabled && session.listenBrainzToken.isNotBlank()) {
                listenBrainzClient.submitPlayingNow(session.listenBrainzToken, payload)
                    .onFailure { Log.w("PleksAmp", "LB playing_now failed: ${it.message}") }
            }
            if (session.lastFmEnabled &&
                session.lastFmApiKey.isNotBlank() &&
                session.lastFmApiSecret.isNotBlank() &&
                session.lastFmSessionKey.isNotBlank()
            ) {
                val res = lastFmClient.updateNowPlaying(
                    apiKey = session.lastFmApiKey,
                    apiSecret = session.lastFmApiSecret,
                    sessionKey = session.lastFmSessionKey,
                    artist = payload.artist,
                    track = payload.track,
                    album = payload.album,
                    durationSec = payload.durationSec,
                )
                if (res is LastFmSubmitResult.InvalidSession) {
                    repository.clearLastFmSession()
                    _statusMessage.value = "Last.fm session expired — reconnect in Settings"
                }
            }
            flushPendingQueue(session)
        }
    }

    override fun onExternalScrobbleReached(track: PlexMetadata, durationMs: Long, startedAtEpochSec: Long) {
        scope.launch {
            // Always record into local Room Replay history regardless of third-party scrobblers
            repository.recordLocalPlayHistory(track, playedAtMs = startedAtEpochSec * 1000L)

            val session = repository.sessionFlow.first()
            val payload = toPayload(track, durationMs, startedAtEpochSec) ?: return@launch

            if (session.listenBrainzEnabled && session.listenBrainzToken.isNotBlank()) {
                listenBrainzClient.submitSingle(session.listenBrainzToken, payload)
                    .onFailure { err ->
                        Log.w("PleksAmp", "LB scrobble queued offline: ${err.message}")
                        enqueueOffline(PROVIDER_LISTENBRAINZ, payload)
                    }
            }

            if (session.lastFmEnabled &&
                session.lastFmApiKey.isNotBlank() &&
                session.lastFmApiSecret.isNotBlank() &&
                session.lastFmSessionKey.isNotBlank()
            ) {
                when (
                    val res = lastFmClient.scrobbleBatch(
                        apiKey = session.lastFmApiKey,
                        apiSecret = session.lastFmApiSecret,
                        sessionKey = session.lastFmSessionKey,
                        items = listOf(payload),
                    )
                ) {
                    is LastFmSubmitResult.Ok -> Unit
                    is LastFmSubmitResult.InvalidSession -> {
                        repository.clearLastFmSession()
                        _statusMessage.value = "Last.fm session expired — reconnect in Settings"
                    }
                    is LastFmSubmitResult.TransientError -> {
                        Log.w("PleksAmp", "Last.fm scrobble queued offline: ${res.message}")
                        enqueueOffline(PROVIDER_LASTFM, payload)
                    }
                }
            }
            flushPendingQueue(session)
        }
    }

    fun flushPendingNow() {
        scope.launch {
            val session = repository.sessionFlow.first()
            flushPendingQueue(session)
        }
    }

    private suspend fun enqueueOffline(provider: String, payload: ScrobbleTrackPayload) {
        val dao = repository.pendingScrobbleDao()
        dao.enqueue(
            PendingScrobbleEntity(
                provider = provider,
                artist = payload.artist,
                track = payload.track,
                album = payload.album,
                durationSec = payload.durationSec,
                timestampSec = payload.timestampSec,
                createdAt = System.currentTimeMillis(),
            )
        )
        dao.pruneToLimit(500)
        refreshPendingCount()
    }

    private suspend fun flushPendingQueue(session: AmpSession) {
        val dao = repository.pendingScrobbleDao()
        val nowSec = System.currentTimeMillis() / 1000L
        val pending = dao.getPending(50)
        if (pending.isEmpty()) {
            refreshPendingCount()
            return
        }

        // Drop entries older than 14 days or exceeding 5 retry attempts
        val expired = pending.filter { it.attempts >= 5 || (nowSec - it.timestampSec) > FOURTEEN_DAYS_SEC }
        expired.forEach { dao.deleteById(it.id) }

        val valid = pending.filter { it.attempts < 5 && (nowSec - it.timestampSec) <= FOURTEEN_DAYS_SEC }
        if (valid.isEmpty()) {
            refreshPendingCount()
            return
        }

        val lbItems = valid.filter { it.provider == PROVIDER_LISTENBRAINZ }
        if (lbItems.isNotEmpty() && session.listenBrainzEnabled && session.listenBrainzToken.isNotBlank()) {
            val payloads = lbItems.map { ScrobbleTrackPayload(it.artist, it.track, it.album, it.durationSec, it.timestampSec) }
            listenBrainzClient.submitBatch(session.listenBrainzToken, payloads)
                .onSuccess { lbItems.forEach { dao.deleteById(it.id) } }
                .onFailure { lbItems.forEach { dao.incrementAttempts(it.id) } }
        }

        val lfmItems = valid.filter { it.provider == PROVIDER_LASTFM }
        if (lfmItems.isNotEmpty() &&
            session.lastFmEnabled &&
            session.lastFmApiKey.isNotBlank() &&
            session.lastFmApiSecret.isNotBlank() &&
            session.lastFmSessionKey.isNotBlank()
        ) {
            val payloads = lfmItems.map { ScrobbleTrackPayload(it.artist, it.track, it.album, it.durationSec, it.timestampSec) }
            when (lastFmClient.scrobbleBatch(session.lastFmApiKey, session.lastFmApiSecret, session.lastFmSessionKey, payloads)) {
                is LastFmSubmitResult.Ok -> lfmItems.forEach { dao.deleteById(it.id) }
                is LastFmSubmitResult.InvalidSession -> repository.clearLastFmSession()
                is LastFmSubmitResult.TransientError -> lfmItems.forEach { dao.incrementAttempts(it.id) }
            }
        }
        refreshPendingCount()
    }

    private suspend fun refreshPendingCount() {
        _pendingCount.value = runCatching { repository.pendingScrobbleDao().count() }.getOrDefault(0)
    }

    suspend fun connectListenBrainzToken(token: String): Result<String> = withContext(Dispatchers.IO) {
        val result = listenBrainzClient.validateToken(token)
        result.onSuccess { username ->
            repository.saveListenBrainzConfig(enabled = true, token = token, username = username)
            _statusMessage.value = "Connected ListenBrainz as $username"
        }
        result
    }

    suspend fun startLastFmQrAuth(apiKey: String, apiSecret: String): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        val secret = apiSecret.trim()
        if (key.isBlank() || secret.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("API Key and Secret are required"))
        }
        repository.saveLastFmConfig(enabled = false, apiKey = key, apiSecret = secret)
        lastFmClient.getAuthToken(key, secret).map { tok ->
            tok to lastFmClient.buildAuthorizeUrl(key, tok)
        }
    }

    suspend fun completeLastFmQrAuth(apiKey: String, apiSecret: String, token: String): Result<String> = withContext(Dispatchers.IO) {
        lastFmClient.getSession(apiKey.trim(), apiSecret.trim(), token).map { info ->
            repository.saveLastFmConfig(
                enabled = true,
                apiKey = apiKey.trim(),
                apiSecret = apiSecret.trim(),
                sessionKey = info.key,
                username = info.name,
            )
            _statusMessage.value = "Connected Last.fm as ${info.name}"
            info.name
        }
    }

    suspend fun connectLastFmMobile(
        apiKey: String,
        apiSecret: String,
        username: String,
        password: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        val secret = apiSecret.trim()
        lastFmClient.getMobileSession(key, secret, username.trim(), password).map { info ->
            repository.saveLastFmConfig(
                enabled = true,
                apiKey = key,
                apiSecret = secret,
                sessionKey = info.key,
                username = info.name,
            )
            _statusMessage.value = "Connected Last.fm as ${info.name}"
            info.name
        }
    }

    companion object {
        const val PROVIDER_LASTFM = "LASTFM"
        const val PROVIDER_LISTENBRAINZ = "LISTENBRAINZ"
        private const val FOURTEEN_DAYS_SEC = 14L * 24L * 3600L

        fun toPayload(track: PlexMetadata, durationMs: Long, startedAtEpochSec: Long): ScrobbleTrackPayload? {
            val artist = (track.grandparentTitle ?: track.parentTitle).orEmpty().trim()
            val title = track.title.trim()
            if (artist.isBlank() || title.isBlank()) return null
            val durSec = (durationMs.coerceAtLeast(track.duration ?: 0L) / 1000L).toInt().takeIf { it > 0 }
            return ScrobbleTrackPayload(
                artist = artist,
                track = title,
                album = track.parentTitle?.trim()?.takeIf { it.isNotBlank() },
                durationSec = durSec,
                timestampSec = startedAtEpochSec,
            )
        }
    }
}
