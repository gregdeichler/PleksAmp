package com.amptv.plex.audio

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.amptv.plex.data.local.AudioOutputMode
import com.amptv.plex.data.local.CrossfadeOption
import com.amptv.plex.data.local.DjMode
import com.amptv.plex.data.local.EqPreset
import com.amptv.plex.data.plex.LyricLine
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.DolbyStreamFormat
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.theme.PaletteCache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

data class DynamicPalette(
    val primary: Color = Color(0xFF1A2133),
    val secondary: Color = Color(0xFF0A0D14),
    val accent: Color = Color(0xFFF2AD24),
    val glow: Color = Color(0xFF3E2D12),
    val vibrantMid: Color = Color(0xFF2B3A67),
    val complement: Color = Color(0xFF4FD1C5),
    val highlight: Color = Color(0xFFFFE7A8),
)

data class SignalPathInfo(
    val sourceFormat: String = "—",
    val transport: String = "Direct Play",
    val loudnessGain: String = "Unity (0.0 dB)",
    val outputEngine: String = "Media3 ExoPlayer",
)

data class PlaybackProgress(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
)

data class SavedSessionSummary(
    val trackTitle: String,
    val artistName: String,
    val albumTitle: String,
    val artworkUrl: String?,
    val trackCount: Int,
    val positionMs: Long,
    val durationMs: Long,
)

data class QueueEntry(
    val uid: Long,
    val track: PlexMetadata,
)

interface PlaybackEventListener {
    fun onTrackStarted(track: PlexMetadata, durationMs: Long, startedAtEpochSec: Long) {}
    fun onExternalScrobbleReached(track: PlexMetadata, durationMs: Long, startedAtEpochSec: Long) {}
    fun onStateChanged() {}
}

object RampParser {
    private const val DEFAULT_START_FADE_MS = 1_000L
    private const val DEFAULT_END_FADE_MS = 2_400L

    fun parseStartFadeMs(startRamp: String?): Long {
        if (startRamp.isNullOrBlank()) return DEFAULT_START_FADE_MS
        val points = parsePoints(startRamp)
        if (points.size < 2) return DEFAULT_START_FADE_MS
        val audibleSec = points.firstOrNull { it.first >= -12f }?.second ?: points.last().second
        val ms = (audibleSec * 1000f).toLong()
        return if (ms <= 0L) DEFAULT_START_FADE_MS else ms.coerceIn(600L, 6_000L)
    }

    fun parseEndFadeMs(endRamp: String?): Long {
        if (endRamp.isNullOrBlank()) return DEFAULT_END_FADE_MS
        val points = parsePoints(endRamp)
        if (points.size < 2) return DEFAULT_END_FADE_MS
        val startSec = points.first().second
        val endSec = points.firstOrNull { it.first <= -24f }?.second ?: points.last().second
        val spanMs = ((endSec - startSec) * 1000f).toLong()
        return if (spanMs <= 0L) DEFAULT_END_FADE_MS else spanMs.coerceIn(600L, 6_000L)
    }

    private fun parsePoints(raw: String): List<Pair<Float, Float>> {
        return raw.split(";")
            .mapNotNull { token ->
                val parts = token.trim().split(Regex("\\s+"))
                if (parts.size < 2) return@mapNotNull null
                val db = parts[0].toFloatOrNull() ?: return@mapNotNull null
                val sec = parts[1].toFloatOrNull() ?: return@mapNotNull null
                db to sec
            }
            .sortedBy { it.second }
    }
}

object BookmarkPolicy {
    const val LONG_TRACK_THRESHOLD_MS = 900_000L // 15 minutes
    const val MIN_SAVE_POSITION_MS = 15_000L
    const val COMPLETION_CLEAR_FRACTION = 0.95f

    fun shouldAutoSave(positionMs: Long, durationMs: Long, minDurationMs: Long = LONG_TRACK_THRESHOLD_MS): Boolean {
        if (durationMs < minDurationMs) return false
        val maxSavePos = (durationMs * COMPLETION_CLEAR_FRACTION).toLong()
        return positionMs in MIN_SAVE_POSITION_MS..maxSavePos
    }

    fun shouldAutoClear(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0L) return false
        return positionMs >= (durationMs * COMPLETION_CLEAR_FRACTION).toLong()
    }
}

object ExternalScrobblePolicy {
    const val MIN_TRACK_DURATION_MS = 30_000L
    const val MAX_THRESHOLD_MS = 240_000L // 4 minutes

    fun requiredPlayTimeMs(durationMs: Long): Long {
        if (durationMs < MIN_TRACK_DURATION_MS) return Long.MAX_VALUE
        return minOf(durationMs / 2L, MAX_THRESHOLD_MS)
    }

    fun isReached(accumulatedPlayMs: Long, durationMs: Long): Boolean {
        return durationMs >= MIN_TRACK_DURATION_MS && accumulatedPlayMs >= requiredPlayTimeMs(durationMs)
    }
}

private enum class TrackStage {
    DIRECT_PLAY,
    DOLBY_EAC3_HLS,
    DOLBY_AC3_HLS,
    DOLBY_AC3_MKV,
    DOLBY_AC3_RAW,
    TRANSCODE_FLAC,
}

sealed interface ReconnectDecision {
    data object PauseAndWaitForResume : ReconnectDecision
    data class RetryAfter(val backoffMs: Long, val attempt: Int, val maxAttempts: Int) : ReconnectDecision
    data object PauseAfterExhausted : ReconnectDecision
}

object StreamReconnectPolicy {
    const val MAX_IO_RETRIES = 2
    const val STABLE_PLAYBACK_RESET_MS = 5_000L

    fun decide(wasPlayWhenReady: Boolean, attemptsAlreadyMade: Int): ReconnectDecision {
        if (!wasPlayWhenReady) return ReconnectDecision.PauseAndWaitForResume
        if (attemptsAlreadyMade < MAX_IO_RETRIES) {
            val attempt = attemptsAlreadyMade + 1
            val backoff = if (attempt == 1) 1_000L else 2_500L
            return ReconnectDecision.RetryAfter(
                backoffMs = backoff,
                attempt = attempt,
                maxAttempts = MAX_IO_RETRIES,
            )
        }
        return ReconnectDecision.PauseAfterExhausted
    }
}

data class PlaybackUiState(
    val currentTrack: PlexMetadata? = null,
    val nextTrack: PlexMetadata? = null,
    val queue: List<PlexMetadata> = emptyList(),
    val queueEntries: List<QueueEntry> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val audioBadge: String = "",
    val artworkUrl: String? = null,
    val palette: DynamicPalette = DynamicPalette(),
    val lyrics: List<LyricLine> = emptyList(),
    val lyricsLoading: Boolean = false,
    val currentStarRating: Int = 0,
    val djMode: DjMode = DjMode.OFF,
    val sleepTimerRemainingSec: Int? = null,
    val signalPath: SignalPathInfo = SignalPathInfo(),
    val playbackSpeed: Float = 1.0f,
    val abLoopStartMs: Long? = null,
    val abLoopEndMs: Long? = null,
    val activeBookmarkMs: Long? = null,
    val playbackError: String? = null,
    val toastMessage: String? = null,
)

class PlaybackController(
    private val context: Context,
    private val repository: PlexRepository,
    private val paletteCache: PaletteCache,
    private val onEvictStreamPool: () -> Unit = {},
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private var controllerDeferred = CompletableDeferred<MediaController>()
    private var connecting = false

    private var tickerJob: Job? = null
    private var backgroundQueueJob: Job? = null
    private var trackExtrasJob: Job? = null
    private var toastJob: Job? = null
    private var sleepJob: Job? = null
    private var queuePersistJob: Job? = null
    private var sessionObserverJob: Job? = null
    private var telemetryObserverJob: Job? = null
    private var reconnectJob: Job? = null
    private var outputRebuildJob: Job? = null

    private val queueUidGen = AtomicLong(1L)
    private var currentEntries: MutableList<QueueEntry> = mutableListOf()
    private val trackStages = mutableMapOf<String, TrackStage>()
    private val listeners = CopyOnWriteArrayList<PlaybackEventListener>()

    private var lastTimelineReportMs: Long = 0L
    private var lastDjHandledTrackKey: String? = null
    private var consecutiveErrors: Int = 0
    private var ioRetryTrackKey: String? = null
    private var ioRetryAttempts: Int = 0
    private var stablePlayMsSinceRetry: Long = 0L
    private var pendingResumeAfterIdleError: Boolean = false
    private var pendingResumeIndex: Int = 0
    private var pendingResumePosMs: Long = 0L
    private var activePlaybackSessionId: String = UUID.randomUUID().toString()
    private var scrobbledTrackKey: String? = null

    // Seek-immune cumulative actual play tracker for external Last.fm / ListenBrainz scrobbling
    private var currentPlayInstanceKey: String? = null
    private var currentPlayStartedEpochSec: Long = 0L
    private var accumulatedPlayMs: Long = 0L
    private var lastTickerWallMs: Long = 0L
    private var externalScrobbleFiredForInstance: Boolean = false

    private var lastAutoBookmarkSavedAtMs: Long = 0L
    private var lastBookmarkTrackKey: String? = null
    private var skipNextAutoBookmarkRestore: Boolean = false

    @Volatile private var cachedCrossfadeOption: CrossfadeOption = CrossfadeOption.OFF
    @Volatile private var cachedLoudnessEnabled: Boolean = false
    @Volatile private var cachedPureDirect: Boolean = true
    @Volatile private var cachedAudioOutputMode: AudioOutputMode = AudioOutputMode.PCM_DIRECT
    @Volatile private var cachedEqPreset: EqPreset = EqPreset.FLAT
    @Volatile private var cachedEqLabel: String = "Bypassed (Pure Direct)"
    @Volatile private var cachedPreampDb: Float = 0f
    @Volatile private var cachedBalance: Float = 0f
    @Volatile private var cachedMonoDownmix: Boolean = false
    @Volatile private var cachedSectionId: String? = null
    @Volatile private var cachedIsLocal: Boolean = true
    @Volatile private var latestTelemetry: AudioTelemetry = AudioTelemetry()
    @Volatile private var userDesiredSpeed: Float = 1.0f
    @Volatile private var syncSlewActive: Boolean = false
    private var lastToastedOutputWarning: String? = null
    private var lastCursorSavedMs: Long = 0L

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val _progress = MutableStateFlow(PlaybackProgress())
    val progress: StateFlow<PlaybackProgress> = _progress.asStateFlow()

    private val _savedSession = MutableStateFlow<SavedSessionSummary?>(null)
    val savedSession: StateFlow<SavedSessionSummary?> = _savedSession.asStateFlow()

    private fun currentTracksView(): List<PlexMetadata> = currentEntries.map { it.track }

    private fun nextEntry(track: PlexMetadata): QueueEntry =
        QueueEntry(uid = queueUidGen.getAndIncrement(), track = track)

    fun addEventListener(listener: PlaybackEventListener) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun removeEventListener(listener: PlaybackEventListener) {
        listeners.remove(listener)
    }

    init {
        sessionObserverJob = scope.launch {
            repository.sessionFlow.collect { session ->
                val loudnessChanged = cachedLoudnessEnabled != session.loudnessLevelingEnabled
                val directChanged = cachedPureDirect != session.pureDirectEnabled
                val outputModeChanged = cachedAudioOutputMode != session.audioOutputMode
                val eqChanged = cachedEqPreset != session.eqPreset
                val dspChanged = abs(cachedPreampDb - session.replayGainPreampDb) > 0.01f ||
                    abs(cachedBalance - session.stereoBalance) > 0.01f ||
                    cachedMonoDownmix != session.monoDownmixEnabled ||
                    cachedCrossfadeOption != session.crossfadeOption
                cachedCrossfadeOption = session.crossfadeOption
                cachedLoudnessEnabled = session.loudnessLevelingEnabled
                cachedPureDirect = session.pureDirectEnabled
                cachedAudioOutputMode = session.audioOutputMode
                cachedEqPreset = session.eqPreset
                cachedPreampDb = session.replayGainPreampDb
                cachedBalance = session.stereoBalance
                cachedMonoDownmix = session.monoDownmixEnabled
                val nonPcm = session.audioOutputMode != AudioOutputMode.PCM_DIRECT
                val effectiveBypass = session.pureDirectEnabled || nonPcm
                cachedEqLabel = when {
                    nonPcm -> "Bypassed (${session.audioOutputMode.shortLabel})"
                    session.pureDirectEnabled -> "Bypassed (Pure Direct)"
                    else -> session.eqPreset.label
                }
                cachedSectionId = session.musicSectionId
                cachedIsLocal = session.isLocalConnection
                val desiredSpeed = session.playbackSpeed.coerceIn(0.5f, 2.0f)
                val speedChanged = abs(userDesiredSpeed - desiredSpeed) > 0.01f
                userDesiredSpeed = desiredSpeed
                if ((directChanged || outputModeChanged) && effectiveBypass) {
                    val ctrl = controller
                    if (ctrl != null) {
                        ctrl.setPlaybackParameters(PlaybackParameters(1.0f, 1.0f))
                    }
                    _state.update { it.copy(playbackSpeed = 1.0f) }
                } else if ((directChanged || outputModeChanged || speedChanged) && !effectiveBypass && !syncSlewActive) {
                    val ctrl = controller
                    if (ctrl != null && (abs(ctrl.playbackParameters.speed - desiredSpeed) > 0.01f || abs(_state.value.playbackSpeed - desiredSpeed) > 0.01f)) {
                        ctrl.setPlaybackParameters(PlaybackParameters(desiredSpeed, 1.0f))
                    }
                    _state.update { it.copy(playbackSpeed = desiredSpeed) }
                }
                if (outputModeChanged) {
                    lastToastedOutputWarning = null
                    if (currentEntries.isNotEmpty()) {
                        rebuildActiveQueueForOutputMode()
                    }
                }
                if (loudnessChanged || directChanged || eqChanged || dspChanged || outputModeChanged || speedChanged) {
                    syncFromPlayer()
                }
            }
        }
        telemetryObserverJob = scope.launch {
            AudioSpectrumBus.telemetry.collect { telem ->
                latestTelemetry = telem
                val warn = telem.outputModeWarning
                if (warn != null && warn != lastToastedOutputWarning) {
                    lastToastedOutputWarning = warn
                    showToast(warn)
                } else if (warn == null) {
                    lastToastedOutputWarning = null
                }
                if (currentEntries.isNotEmpty()) {
                    syncFromPlayer()
                }
            }
        }
    }

    fun connect() {
        val existing = controller
        if (existing != null) {
            if (existing.isConnected) return
            controller = null
            controllerDeferred = CompletableDeferred()
        }
        if (connecting) return
        connecting = true
        scope.launch {
            runCatching {
                val token = SessionToken(context, ComponentName(context, AmpPlaybackService::class.java))
                val mediaController = MediaController.Builder(context, token)
                    .setListener(object : MediaController.Listener {
                        override fun onDisconnected(controller: MediaController) {
                            scope.launch {
                                reconnectJob?.cancel()
                                if (currentEntries.isNotEmpty()) {
                                    pendingResumeIndex = controller.currentMediaItemIndex
                                        .takeIf { it in currentEntries.indices }
                                        ?: _state.value.currentIndex.coerceIn(0, currentEntries.lastIndex)
                                    pendingResumePosMs = controller.currentPosition
                                        .coerceAtLeast(_progress.value.positionMs)
                                    pendingResumeAfterIdleError = true
                                }
                                if (this@PlaybackController.controller === controller) {
                                    this@PlaybackController.controller = null
                                }
                                connecting = false
                                controllerDeferred = CompletableDeferred()
                                _state.update { it.copy(isPlaying = false, isBuffering = false) }
                                syncFromPlayer()
                            }
                        }
                    })
                    .buildAsync()
                    .await()
                controller = mediaController
                connecting = false
                mediaController.addListener(playerListener)
                if (!controllerDeferred.isCompleted) {
                    controllerDeferred.complete(mediaController)
                }
                val nonPcm = cachedAudioOutputMode != AudioOutputMode.PCM_DIRECT
                if (!cachedPureDirect && !nonPcm && !syncSlewActive && abs(userDesiredSpeed - 1.0f) > 0.01f) {
                    mediaController.setPlaybackParameters(PlaybackParameters(userDesiredSpeed, 1.0f))
                    _state.update { it.copy(playbackSpeed = userDesiredSpeed) }
                }
                syncFromPlayer()
                startTicker()
                if (mediaController.mediaItemCount == 0 && currentEntries.isEmpty()) {
                    loadSavedSessionSummary()
                }
            }.onFailure {
                connecting = false
            }
        }
    }

    fun ensureConnected() {
        val ctrl = controller
        if (ctrl == null || !ctrl.isConnected) {
            connect()
        }
    }

    private suspend fun awaitController(): MediaController? {
        controller?.takeIf { it.isConnected }?.let { return it }
        connect()
        return withTimeoutOrNull(4_000L) { controllerDeferred.await() }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                pendingResumeAfterIdleError = false
                lastTickerWallMs = System.currentTimeMillis()
                _state.update { it.copy(playbackError = null) }
            } else {
                AudioSpectrumBus.reset()
                persistPlaybackCursorNow()
                maybeSaveLongTrackBookmark(force = true)
            }
            syncFromPlayer()
            reportTimelineNow(if (isPlaying) "playing" else "paused")
            notifyStateChanged()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY && controller?.isPlaying == true) {
                _state.update { it.copy(playbackError = null) }
            }
            syncFromPlayer()
            if (playbackState == Player.STATE_ENDED) {
                val loopA = _state.value.abLoopStartMs
                val loopB = _state.value.abLoopEndMs
                val ctrl = controller
                if (loopA != null && loopB != null && loopB > loopA && ctrl != null) {
                    ctrl.seekTo(loopA)
                    ctrl.play()
                    return
                }
                AudioSpectrumBus.reset()
                val endedTrack = _state.value.currentTrack
                val endedKey = endedTrack?.resolvedRatingKey
                if (!endedKey.isNullOrBlank()) {
                    scope.launch(Dispatchers.IO) { repository.deleteTrackBookmark(endedKey) }
                    if (scrobbledTrackKey != endedKey) {
                        scrobbledTrackKey = endedKey
                        scope.launch(Dispatchers.IO) { repository.scrobbleTrack(endedKey) }
                    }
                }
                reportTimelineNow("stopped")
                notifyStateChanged()
            }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            val spd = playbackParameters.speed
            if (!syncSlewActive) {
                _state.update { it.copy(playbackSpeed = spd) }
                AudioSpectrumBus.publishTelemetry { it.copy(playbackSpeed = spd) }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            reconnectJob?.cancel()
            AudioSpectrumBus.reset()
            val ctrl = controller ?: return
            val curIdx = ctrl.currentMediaItemIndex
            val activeTrack = currentEntries.getOrNull(curIdx)?.track
            val activeKey = activeTrack?.resolvedRatingKey
            val wasPlayWhenReady = ctrl.playWhenReady
            Log.e(
                "PleksAmp",
                "onPlayerError code=${error.errorCodeName} track=${activeTrack?.title} playWhenReady=$wasPlayWhenReady",
                error,
            )

            val isNetworkError = error.errorCode in setOf(
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
            )

            if (isNetworkError) {
                if (activeKey != null && ioRetryTrackKey != activeKey) {
                    ioRetryTrackKey = activeKey
                    ioRetryAttempts = 0
                    stablePlayMsSinceRetry = 0L
                }

                if (error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS &&
                    wasPlayWhenReady &&
                    activeTrack != null &&
                    activeKey != null
                ) {
                    if (tryFallbackDolbyOrTranscode(ctrl, curIdx, activeTrack, activeKey)) {
                        return
                    }
                }

                when (val decision = StreamReconnectPolicy.decide(wasPlayWhenReady, ioRetryAttempts)) {
                    is ReconnectDecision.PauseAndWaitForResume -> {
                        pendingResumeAfterIdleError = true
                        pendingResumeIndex = curIdx.coerceAtLeast(0)
                        pendingResumePosMs = ctrl.currentPosition.coerceAtLeast(0L)
                        scope.launch(Dispatchers.IO) { runCatching { onEvictStreamPool() } }
                        ctrl.pause()
                        syncFromPlayer()
                        return
                    }
                    is ReconnectDecision.RetryAfter -> {
                        ioRetryAttempts = decision.attempt
                        stablePlayMsSinceRetry = 0L
                        val resumePos = ctrl.currentPosition.coerceAtLeast(0L)
                        showToast(
                            if (decision.attempt == 1) "Reconnecting stream…"
                            else "Reconnecting stream (${decision.attempt}/${decision.maxAttempts})…"
                        )
                        reconnectJob = scope.launch {
                            withContext(Dispatchers.IO) { runCatching { onEvictStreamPool() } }
                            delay(decision.backoffMs)
                            if (isActive &&
                                controller === ctrl &&
                                ctrl.isConnected &&
                                ctrl.currentMediaItemIndex == curIdx &&
                                ctrl.playWhenReady
                            ) {
                                ctrl.seekTo(curIdx, resumePos)
                                ctrl.prepare()
                                ctrl.play()
                            }
                        }
                        return
                    }
                    is ReconnectDecision.PauseAfterExhausted -> {
                        pendingResumeAfterIdleError = true
                        pendingResumeIndex = curIdx.coerceAtLeast(0)
                        pendingResumePosMs = ctrl.currentPosition.coerceAtLeast(0L)
                        ctrl.pause()
                        _state.update { it.copy(playbackError = "Connection lost — press Play to resume") }
                        showToast("Stream paused — press Play to reconnect")
                        syncFromPlayer()
                        return
                    }
                }
            }

            if (activeTrack != null &&
                activeKey != null &&
                tryFallbackDolbyOrTranscode(ctrl, curIdx, activeTrack, activeKey)
            ) {
                return
            }

            consecutiveErrors++
            if (consecutiveErrors >= 3) {
                ctrl.pause()
                val msg = "Playback error (${error.errorCodeName}) — paused"
                _state.update { it.copy(playbackError = msg) }
                showToast(msg)
                return
            }

            showToast("Skipped unplayable track (${error.errorCodeName})")
            if (ctrl.hasNextMediaItem()) {
                ctrl.seekToNextMediaItem()
                ctrl.prepare()
                ctrl.play()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
                mediaItem?.mediaId != ioRetryTrackKey
            ) {
                ioRetryTrackKey = null
                ioRetryAttempts = 0
                stablePlayMsSinceRetry = 0L
            }
            scrobbledTrackKey = null
            activePlaybackSessionId = UUID.randomUUID().toString()
            // Auto-clear A-B Loop when moving to a new track
            _state.update { it.copy(abLoopStartMs = null, abLoopEndMs = null, activeBookmarkMs = null) }

            val ctrl = controller
            if (ctrl != null && _state.value.sleepTimerRemainingSec == null && ctrl.volume < 0.99f) {
                val track = currentEntries.getOrNull(ctrl.currentMediaItemIndex)?.track
                if (cachedCrossfadeOption == CrossfadeOption.OFF || track == null) {
                    ctrl.volume = 1f
                }
            }
            syncFromPlayer()
            val track = currentEntries.getOrNull(ctrl?.currentMediaItemIndex ?: -1)?.track
            if (track != null) {
                beginPlayTracking(track, ctrl?.duration?.coerceAtLeast(track.duration ?: 0L) ?: (track.duration ?: 0L))
                loadPaletteAndLyrics(track)
                reportTimelineNow("playing")
                runGuestDjIfNeeded(track)
                if (!skipNextAutoBookmarkRestore) {
                    checkAndRestoreBookmarkForTrack(track)
                } else {
                    skipNextAutoBookmarkRestore = false
                }
            }
            notifyStateChanged()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            syncFromPlayer()
            notifyStateChanged()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            syncFromPlayer()
            notifyStateChanged()
        }
    }

    private fun beginPlayTracking(track: PlexMetadata, durationMs: Long) {
        val instanceKey = "${track.resolvedRatingKey}:${System.currentTimeMillis()}"
        currentPlayInstanceKey = instanceKey
        currentPlayStartedEpochSec = System.currentTimeMillis() / 1000L
        accumulatedPlayMs = 0L
        lastTickerWallMs = System.currentTimeMillis()
        externalScrobbleFiredForInstance = false
        val startedAt = currentPlayStartedEpochSec
        listeners.forEach { l ->
            runCatching { l.onTrackStarted(track, durationMs, startedAt) }
        }
    }

    private fun notifyStateChanged() {
        listeners.forEach { l ->
            runCatching { l.onStateChanged() }
        }
    }

    private fun checkAndRestoreBookmarkForTrack(track: PlexMetadata) {
        val key = track.resolvedRatingKey
        if (key.isBlank() || lastBookmarkTrackKey == key) return
        lastBookmarkTrackKey = key
        val dur = track.duration ?: 0L
        scope.launch {
            val saved = repository.getTrackBookmark(key)
            val resumeTargetMs = when {
                saved != null && BookmarkPolicy.shouldAutoSave(saved.positionMs, saved.durationMs.coerceAtLeast(dur), 60_000L) -> saved.positionMs
                dur >= BookmarkPolicy.LONG_TRACK_THRESHOLD_MS &&
                    track.viewOffset != null &&
                    BookmarkPolicy.shouldAutoSave(track.viewOffset, dur) -> track.viewOffset
                else -> null
            }
            if (saved != null) {
                _state.update { it.copy(activeBookmarkMs = saved.positionMs) }
            }
            if (resumeTargetMs != null && _state.value.currentTrack?.resolvedRatingKey == key) {
                val ctrl = controller ?: return@launch
                if (ctrl.currentPosition < 5_000L) {
                    ctrl.seekTo(resumeTargetMs)
                    syncFromPlayer()
                    showToast("Resumed at ${formatDurationShort(resumeTargetMs)} • Press ⏮ to restart")
                }
            }
        }
    }

    private fun maybeSaveLongTrackBookmark(force: Boolean) {
        val ctrl = controller ?: return
        val track = _state.value.currentTrack ?: return
        val key = track.resolvedRatingKey
        if (key.isBlank()) return
        val pos = ctrl.currentPosition.coerceAtLeast(0L)
        val dur = ctrl.duration.coerceAtLeast(track.duration ?: 0L)
        if (BookmarkPolicy.shouldAutoClear(pos, dur)) {
            if (_state.value.activeBookmarkMs != null) {
                _state.update { it.copy(activeBookmarkMs = null) }
            }
            scope.launch(Dispatchers.IO) { repository.deleteTrackBookmark(key) }
            return
        }
        if (!BookmarkPolicy.shouldAutoSave(pos, dur)) return
        val now = System.currentTimeMillis()
        if (!force && now - lastAutoBookmarkSavedAtMs < 10_000L) return
        lastAutoBookmarkSavedAtMs = now
        _state.update { it.copy(activeBookmarkMs = pos) }
        scope.launch(Dispatchers.IO) { repository.saveTrackBookmark(track, pos, dur) }
    }

    fun dropManualBookmark() {
        val ctrl = controller ?: return
        val track = _state.value.currentTrack ?: return
        val pos = ctrl.currentPosition.coerceAtLeast(0L)
        val dur = ctrl.duration.coerceAtLeast(track.duration ?: 0L)
        _state.update { it.copy(activeBookmarkMs = pos) }
        scope.launch(Dispatchers.IO) { repository.saveTrackBookmark(track, pos, dur) }
        showToast("Bookmark dropped at ${formatDurationShort(pos)}")
    }

    fun jumpToBookmark() {
        val bm = _state.value.activeBookmarkMs ?: return
        seekTo(bm)
        showToast("Jumped to bookmark ${formatDurationShort(bm)}")
    }

    fun clearCurrentBookmark() {
        val key = _state.value.currentTrack?.resolvedRatingKey ?: return
        _state.update { it.copy(activeBookmarkMs = null) }
        scope.launch(Dispatchers.IO) { repository.deleteTrackBookmark(key) }
        showToast("Bookmark cleared")
    }

    private fun isNativeBitstreamCodec(track: PlexMetadata): Boolean {
        val c = track.audioStream?.codec?.lowercase().orEmpty()
        return c == "ac3" || c == "eac3" || c == "dca" || c == "dts" || c == "truehd"
    }

    private fun nextFallbackStage(current: TrackStage?): TrackStage? = when (current) {
        TrackStage.DOLBY_EAC3_HLS -> TrackStage.DOLBY_AC3_HLS
        TrackStage.DOLBY_AC3_HLS -> TrackStage.DOLBY_AC3_MKV
        TrackStage.DOLBY_AC3_MKV -> TrackStage.DOLBY_AC3_RAW
        TrackStage.DOLBY_AC3_RAW -> TrackStage.TRANSCODE_FLAC
        TrackStage.DIRECT_PLAY -> TrackStage.TRANSCODE_FLAC
        TrackStage.TRANSCODE_FLAC, null -> null
    }

    private fun tryFallbackDolbyOrTranscode(
        ctrl: MediaController,
        curIdx: Int,
        activeTrack: PlexMetadata,
        activeKey: String,
    ): Boolean {
        val currentStage = trackStages[activeKey] ?: TrackStage.DIRECT_PLAY
        val nextStage = nextFallbackStage(currentStage) ?: return false
        val item = buildMediaItem(activeTrack, cachedLoudnessEnabled, stageOverride = nextStage) ?: return false
        val message = when (nextStage) {
            TrackStage.DOLBY_AC3_HLS -> "Retrying Dolby Digital AC-3 (HLS)…"
            TrackStage.DOLBY_AC3_MKV -> "Retrying Dolby AC-3 (MKV container)…"
            TrackStage.DOLBY_AC3_RAW -> "Retrying Dolby AC-3 (raw bitstream)…"
            TrackStage.TRANSCODE_FLAC ->
                if (cachedAudioOutputMode == AudioOutputMode.DOLBY_BITSTREAM) {
                    "Plex AC-3 transcode failed — playing FLAC (PCM)"
                } else {
                    "Switching to lossless FLAC stream…"
                }
            else -> "Retrying playback…"
        }
        showToast(message)
        ctrl.replaceMediaItem(curIdx, item)
        ctrl.seekTo(curIdx, 0L)
        ctrl.prepare()
        ctrl.play()
        syncFromPlayer()
        return true
    }

    private fun buildMediaItem(
        track: PlexMetadata,
        loudnessEnabled: Boolean,
        forceTranscode: Boolean = false,
        stageOverride: TrackStage? = null,
        offsetSeconds: Int = 0,
    ): MediaItem? {
        val targetStage = when {
            stageOverride != null -> stageOverride
            forceTranscode -> TrackStage.TRANSCODE_FLAC
            cachedAudioOutputMode == AudioOutputMode.DOLBY_BITSTREAM && !isNativeBitstreamCodec(track) ->
                if (AudioSpectrumBus.telemetry.value.hdmiEac3Supported) TrackStage.DOLBY_EAC3_HLS else TrackStage.DOLBY_AC3_HLS
            else -> TrackStage.DIRECT_PLAY
        }
        val streamUrl = when (targetStage) {
            TrackStage.TRANSCODE_FLAC -> repository.buildLosslessTranscodeUrl(track, offsetSeconds)
            TrackStage.DOLBY_EAC3_HLS -> repository.buildDolbyBitstreamUrl(track, DolbyStreamFormat.HLS_TS, offsetSeconds, codec = "eac3", bitrateKbps = 768)
                ?: repository.buildDolbyBitstreamUrl(track, DolbyStreamFormat.HLS_TS, offsetSeconds)
                ?: repository.buildStreamUrl(track)
                ?: repository.buildLosslessTranscodeUrl(track, offsetSeconds)
            TrackStage.DOLBY_AC3_HLS -> repository.buildDolbyBitstreamUrl(track, DolbyStreamFormat.HLS_TS, offsetSeconds)
                ?: repository.buildStreamUrl(track)
                ?: repository.buildLosslessTranscodeUrl(track, offsetSeconds)
            TrackStage.DOLBY_AC3_MKV -> repository.buildDolbyBitstreamUrl(track, DolbyStreamFormat.HTTP_MKV, offsetSeconds)
                ?: repository.buildStreamUrl(track)
                ?: repository.buildLosslessTranscodeUrl(track, offsetSeconds)
            TrackStage.DOLBY_AC3_RAW -> repository.buildDolbyBitstreamUrl(track, DolbyStreamFormat.HTTP_AC3, offsetSeconds)
                ?: repository.buildStreamUrl(track)
                ?: repository.buildLosslessTranscodeUrl(track, offsetSeconds)
            TrackStage.DIRECT_PLAY -> repository.buildStreamUrl(track) ?: repository.buildLosslessTranscodeUrl(track, offsetSeconds)
        } ?: return null

        val key = track.resolvedRatingKey
        if (key.isNotBlank()) trackStages[key] = targetStage

        val artUrl = repository.buildThumbUrl(track.bestThumb, 720)
        val directUrl = repository.buildStreamUrl(track)
        val extras = Bundle().apply {
            putString(AmpPlaybackService.EXTRA_RATING_KEY, track.ratingKey)
            putString(AmpPlaybackService.EXTRA_KEY, track.key)
            putString(AmpPlaybackService.EXTRA_AUDIO_BADGE, track.audioQualityLabel)
            track.year?.let { putInt(AmpPlaybackService.EXTRA_ALBUM_YEAR, it) }
            track.audioStream?.gain?.toFloatOrNull()?.let { putFloat(AmpPlaybackService.EXTRA_GAIN_DB, it) }
            track.audioStream?.peak?.toFloatOrNull()?.let { putFloat(AmpPlaybackService.EXTRA_PEAK, it) }
            putBoolean(AmpPlaybackService.EXTRA_LOUDNESS_ENABLED, loudnessEnabled)
            if (!directUrl.isNullOrBlank()) {
                putString(AmpPlaybackService.EXTRA_DIRECT_URI, directUrl)
            }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.grandparentTitle ?: track.parentTitle)
            .setAlbumTitle(track.parentTitle)
            .setArtworkUri(artUrl?.let { Uri.parse(it) })
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(track.resolvedRatingKey)
            .setUri(streamUrl)
            .setMediaMetadata(metadata)
            .build()
    }

    private suspend fun hydrateTracksInParallel(
        tracks: List<PlexMetadata>,
        loudnessEnabled: Boolean,
    ): List<Pair<PlexMetadata, MediaItem>> {
        val needsHydration = tracks.any { it.primaryPart == null }
        val hydrated = if (!needsHydration) {
            tracks
        } else {
            withContext(Dispatchers.IO) {
                tracks.chunked(6).flatMap { chunk ->
                    coroutineScope {
                        chunk.map { t ->
                            async { if (t.primaryPart == null) repository.hydrateTrackIfNeeded(t) else t }
                        }.awaitAll()
                    }
                }
            }
        }
        return hydrated.mapNotNull { t ->
            buildMediaItem(t, loudnessEnabled, forceTranscode = false)?.let { t to it }
        }
    }

    private fun rebuildActiveQueueForOutputMode() {
        val ctrl = controller ?: return
        if (!ctrl.isConnected || currentEntries.isEmpty()) return
        val curIdx = ctrl.currentMediaItemIndex.coerceIn(0, currentEntries.lastIndex)
        val curPos = ctrl.currentPosition.coerceAtLeast(0L)
        val wasPlaying = ctrl.isPlaying || ctrl.playWhenReady
        val tracks = currentTracksView()
        val modeToSync = cachedAudioOutputMode
        val offsetSec = (curPos / 1000L).toInt().coerceAtLeast(0)

        reconnectJob?.cancel()
        consecutiveErrors = 0
        ioRetryAttempts = 0
        ioRetryTrackKey = null
        stablePlayMsSinceRetry = 0L
        pendingResumeAfterIdleError = false
        trackStages.clear()
        _state.update { it.copy(playbackError = null) }

        outputRebuildJob?.cancel()
        outputRebuildJob = scope.launch {
            runCatching {
                ctrl.sendCustomCommand(
                    SessionCommand(AmpPlaybackService.CMD_SYNC_OUTPUT_MODE, Bundle.EMPTY),
                    Bundle().apply { putString(AmpPlaybackService.EXTRA_OUTPUT_MODE, modeToSync.name) },
                ).await()
            }
            withContext(Dispatchers.IO) { runCatching { onEvictStreamPool() } }
            val pairs = hydrateTracksInParallel(tracks, cachedLoudnessEnabled)
            if (pairs.isNotEmpty() && controller === ctrl && ctrl.isConnected) {
                val targetIdx = curIdx.coerceIn(0, pairs.lastIndex)
                val targetTrack = pairs[targetIdx].first
                val targetStage = trackStages[targetTrack.resolvedRatingKey]
                val useOffsetInUrl = offsetSec > 0 && (
                    targetStage == TrackStage.DOLBY_AC3_MKV ||
                        targetStage == TrackStage.DOLBY_AC3_RAW ||
                        targetStage == TrackStage.TRANSCODE_FLAC
                    )
                val finalItems = pairs.mapIndexed { i, (t, item) ->
                    if (i == targetIdx && useOffsetInUrl) {
                        buildMediaItem(t, cachedLoudnessEnabled, stageOverride = targetStage, offsetSeconds = offsetSec) ?: item
                    } else {
                        item
                    }
                }
                val startPosMs = if (useOffsetInUrl) 0L else curPos
                currentEntries = pairs.map { nextEntry(it.first) }.toMutableList()
                ctrl.setMediaItems(finalItems, targetIdx, startPosMs)
                ctrl.prepare()
                if (wasPlaying) ctrl.play() else ctrl.pause()
                syncFromPlayer()
                showToast("Audio output: ${modeToSync.shortLabel}")
            }
        }
    }

    fun showToast(message: String) {
        toastJob?.cancel()
        _state.update { it.copy(toastMessage = message) }
        toastJob = scope.launch {
            delay(2600L)
            _state.update { it.copy(toastMessage = null) }
        }
    }

    fun playTracks(tracks: List<PlexMetadata>, startIndex: Int = 0, shuffle: Boolean = false) {
        playTracksAtOffset(tracks, startIndex, positionMs = 0L, shuffle = shuffle, autoPlay = true)
    }

    fun playTracksAtOffset(
        tracks: List<PlexMetadata>,
        startIndex: Int = 0,
        positionMs: Long = 0L,
        shuffle: Boolean = false,
        autoPlay: Boolean = true,
    ) {
        if (tracks.isEmpty()) return
        reconnectJob?.cancel()
        backgroundQueueJob?.cancel()
        scope.launch {
            val ctrl = awaitController() ?: run {
                showToast("Audio service starting — try again")
                return@launch
            }
            val loudnessEnabled = cachedLoudnessEnabled
            consecutiveErrors = 0
            ioRetryTrackKey = null
            ioRetryAttempts = 0
            stablePlayMsSinceRetry = 0L
            pendingResumeAfterIdleError = false
            pendingResumeIndex = 0
            pendingResumePosMs = 0L
            scrobbledTrackKey = null
            lastBookmarkTrackKey = null
            skipNextAutoBookmarkRestore = positionMs > 0L
            activePlaybackSessionId = UUID.randomUUID().toString()
            trackStages.clear()
            _state.update { it.copy(playbackError = null, abLoopStartMs = null, abLoopEndMs = null, activeBookmarkMs = null) }

            val orderedTracks = if (shuffle) tracks.shuffled() else tracks
            val initialIdx = if (shuffle) 0 else startIndex.coerceIn(0, orderedTracks.lastIndex)

            if (orderedTracks.all { it.primaryPart != null }) {
                val pairs = orderedTracks.mapNotNull { t ->
                    buildMediaItem(t, loudnessEnabled)?.let { t to it }
                }
                if (pairs.isEmpty()) {
                    showToast("No playable audio streams found")
                    return@launch
                }
                currentEntries = pairs.map { nextEntry(it.first) }.toMutableList()
                val resolvedStart = initialIdx.coerceIn(0, pairs.lastIndex)
                _savedSession.value = null
                ctrl.volume = 1f
                ctrl.shuffleModeEnabled = false
                ctrl.setMediaItems(pairs.map { it.second }, resolvedStart, positionMs.coerceAtLeast(0L))
                ctrl.prepare()
                if (autoPlay) ctrl.play() else ctrl.pause()

                val activeTrack = currentEntries[resolvedStart].track
                beginPlayTracking(activeTrack, activeTrack.duration ?: 0L)
                syncFromPlayer()
                reportTimelineNow(if (autoPlay) "playing" else "paused")
                loadPaletteAndLyrics(activeTrack)
                runGuestDjIfNeeded(activeTrack)
                if (!skipNextAutoBookmarkRestore) checkAndRestoreBookmarkForTrack(activeTrack) else skipNextAutoBookmarkRestore = false
                scheduleQueuePersist(resolvedStart, positionMs.coerceAtLeast(0L))
                notifyStateChanged()
                return@launch
            }

            val firstTrackRaw = orderedTracks[initialIdx]
            val firstHydrated = withContext(Dispatchers.IO) { repository.hydrateTrackIfNeeded(firstTrackRaw) }
            val firstItem = buildMediaItem(firstHydrated, loudnessEnabled)
            if (firstItem == null) {
                showToast("Couldn't stream \"${firstTrackRaw.title}\"")
                return@launch
            }

            currentEntries = mutableListOf(nextEntry(firstHydrated))
            _savedSession.value = null
            ctrl.volume = 1f
            ctrl.shuffleModeEnabled = false
            ctrl.setMediaItems(listOf(firstItem), 0, positionMs.coerceAtLeast(0L))
            ctrl.prepare()
            if (autoPlay) ctrl.play() else ctrl.pause()
            beginPlayTracking(firstHydrated, firstHydrated.duration ?: 0L)
            syncFromPlayer()
            reportTimelineNow(if (autoPlay) "playing" else "paused")
            loadPaletteAndLyrics(firstHydrated)
            runGuestDjIfNeeded(firstHydrated)
            if (!skipNextAutoBookmarkRestore) checkAndRestoreBookmarkForTrack(firstHydrated) else skipNextAutoBookmarkRestore = false
            scheduleQueuePersist(0, positionMs.coerceAtLeast(0L))
            notifyStateChanged()

            val beforeTracks = orderedTracks.subList(0, initialIdx)
            val afterTracks = orderedTracks.subList((initialIdx + 1).coerceAtMost(orderedTracks.size), orderedTracks.size)
            if (beforeTracks.isNotEmpty() || afterTracks.isNotEmpty()) {
                backgroundQueueJob = scope.launch {
                    val beforePairs = if (beforeTracks.isNotEmpty()) hydrateTracksInParallel(beforeTracks, loudnessEnabled) else emptyList()
                    val afterPairs = if (afterTracks.isNotEmpty()) hydrateTracksInParallel(afterTracks, loudnessEnabled) else emptyList()
                    if (isActive && (beforePairs.isNotEmpty() || afterPairs.isNotEmpty())) {
                        if (beforePairs.isNotEmpty()) {
                            currentEntries.addAll(0, beforePairs.map { nextEntry(it.first) })
                            ctrl.addMediaItems(0, beforePairs.map { it.second })
                        }
                        if (afterPairs.isNotEmpty()) {
                            currentEntries.addAll(afterPairs.map { nextEntry(it.first) })
                            ctrl.addMediaItems(afterPairs.map { it.second })
                        }
                        syncFromPlayer()
                        scheduleQueuePersist(ctrl.currentMediaItemIndex.coerceAtLeast(0), ctrl.currentPosition.coerceAtLeast(0L))
                        notifyStateChanged()
                    }
                }
            }
        }
    }

    fun playNext(tracks: List<PlexMetadata>, label: String? = null) {
        if (tracks.isEmpty()) return
        scope.launch {
            val ctrl = awaitController() ?: return@launch
            if (currentEntries.isEmpty()) {
                playTracks(tracks, 0, false)
                return@launch
            }
            val pairs = hydrateTracksInParallel(tracks, cachedLoudnessEnabled)
            if (pairs.isEmpty()) {
                showToast("No playable audio streams found")
                return@launch
            }
            if (ctrl.shuffleModeEnabled) {
                ctrl.shuffleModeEnabled = false
            }
            val insertIdx = (ctrl.currentMediaItemIndex + 1).coerceIn(0, currentEntries.size)
            currentEntries.addAll(insertIdx, pairs.map { nextEntry(it.first) })
            ctrl.addMediaItems(insertIdx, pairs.map { it.second })
            syncFromPlayer()
            scheduleQueuePersist(ctrl.currentMediaItemIndex.coerceAtLeast(0), ctrl.currentPosition.coerceAtLeast(0L))
            val desc = label ?: if (pairs.size == 1) "\"${pairs.first().first.title}\"" else "${pairs.size} tracks"
            showToast("Playing $desc next")
            notifyStateChanged()
        }
    }

    fun appendToQueue(tracks: List<PlexMetadata>, label: String? = null) {
        if (tracks.isEmpty()) return
        scope.launch {
            val ctrl = awaitController() ?: return@launch
            if (currentEntries.isEmpty()) {
                playTracks(tracks, 0, false)
                return@launch
            }
            val pairs = hydrateTracksInParallel(tracks, cachedLoudnessEnabled)
            if (pairs.isEmpty()) {
                showToast("No playable audio streams found")
                return@launch
            }
            currentEntries.addAll(pairs.map { nextEntry(it.first) })
            ctrl.addMediaItems(pairs.map { it.second })
            syncFromPlayer()
            scheduleQueuePersist(ctrl.currentMediaItemIndex.coerceAtLeast(0), ctrl.currentPosition.coerceAtLeast(0L))
            val desc = label ?: if (pairs.size == 1) "\"${pairs.first().first.title}\"" else "${pairs.size} tracks"
            showToast("Added $desc to end of queue")
            notifyStateChanged()
        }
    }

    fun addToEndOfQueue(tracks: List<PlexMetadata>, label: String? = null) = appendToQueue(tracks, label)

    fun moveQueueItem(fromIndex: Int, toIndex: Int): Boolean {
        val ctrl = controller ?: return false
        if (fromIndex == toIndex) return false
        if (fromIndex !in currentEntries.indices || toIndex !in currentEntries.indices) return false
        if (fromIndex >= ctrl.mediaItemCount || toIndex >= ctrl.mediaItemCount) return false
        if (ctrl.shuffleModeEnabled) ctrl.shuffleModeEnabled = false

        val entry = currentEntries.removeAt(fromIndex)
        currentEntries.add(toIndex, entry)
        ctrl.moveMediaItem(fromIndex, toIndex)
        syncFromPlayer()
        scheduleQueuePersist(ctrl.currentMediaItemIndex.coerceAtLeast(0), ctrl.currentPosition.coerceAtLeast(0L))
        notifyStateChanged()
        return true
    }

    fun moveQueueItemUp(index: Int): Boolean = moveQueueItem(index, index - 1)

    fun moveQueueItemDown(index: Int): Boolean = moveQueueItem(index, index + 1)

    fun removeFromQueue(index: Int) {
        val ctrl = controller ?: return
        val curIdx = ctrl.currentMediaItemIndex
        if (index == curIdx || index !in currentEntries.indices || index >= ctrl.mediaItemCount) return
        val removed = currentEntries.removeAt(index).track
        ctrl.removeMediaItem(index)
        syncFromPlayer()
        scheduleQueuePersist(ctrl.currentMediaItemIndex.coerceAtLeast(0), ctrl.currentPosition.coerceAtLeast(0L))
        showToast("Removed \"${removed.title}\" from queue")
        notifyStateChanged()
    }

    fun clearUpcomingQueue() {
        val ctrl = controller ?: return
        val currentIdx = ctrl.currentMediaItemIndex
        if (currentIdx < 0 || currentIdx >= currentEntries.lastIndex) return
        val removeStart = currentIdx + 1
        ctrl.removeMediaItems(removeStart, ctrl.mediaItemCount)
        currentEntries = currentEntries.take(removeStart).toMutableList()
        syncFromPlayer()
        scheduleQueuePersist(currentIdx.coerceAtLeast(0), ctrl.currentPosition.coerceAtLeast(0L))
        showToast("Cleared upcoming queue")
        notifyStateChanged()
    }

    fun cycleDjMode() {
        val next = _state.value.djMode.next()
        _state.update { it.copy(djMode = next) }
        showToast("${next.label}: ${next.subtitle}")
        val active = _state.value.currentTrack
        if (next != DjMode.OFF && active != null) {
            lastDjHandledTrackKey = null
            runGuestDjIfNeeded(active)
        }
        notifyStateChanged()
    }

    private fun runGuestDjIfNeeded(track: PlexMetadata) {
        val mode = _state.value.djMode
        if (mode == DjMode.OFF || lastDjHandledTrackKey == track.ratingKey) return
        lastDjHandledTrackKey = track.ratingKey

        scope.launch {
            val ctrl = controller ?: return@launch
            val existingKeys = currentEntries.map { it.track.resolvedRatingKey }.toSet()
            val sectionId = cachedSectionId ?: return@launch
            val currentIdx = ctrl.currentMediaItemIndex
            if (mode == DjMode.FREEZE && (currentEntries.lastIndex - currentIdx) > 2) return@launch

            val picks = withContext(Dispatchers.IO) {
                repository.getDjPicksWithFallback(sectionId, mode, track, existingKeys)
            }

            if (picks.isNotEmpty()) {
                val pairs = hydrateTracksInParallel(picks, cachedLoudnessEnabled)
                if (pairs.isEmpty()) return@launch
                if (mode == DjMode.FREEZE) {
                    currentEntries.addAll(pairs.map { nextEntry(it.first) })
                    ctrl.addMediaItems(pairs.map { it.second })
                } else {
                    val insertIdx = (ctrl.currentMediaItemIndex + 1).coerceIn(0, currentEntries.size)
                    currentEntries.addAll(insertIdx, pairs.map { nextEntry(it.first) })
                    ctrl.addMediaItems(insertIdx, pairs.map { it.second })
                }
                syncFromPlayer()
                notifyStateChanged()
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        if ((cachedPureDirect || cachedAudioOutputMode != AudioOutputMode.PCM_DIRECT) && abs(clamped - 1.0f) > 0.01f) {
            showToast("Switch to PCM & disable Pure Direct to adjust speed")
            return
        }
        userDesiredSpeed = clamped
        val ctrl = controller
        if (ctrl != null && !syncSlewActive) {
            ctrl.setPlaybackParameters(PlaybackParameters(clamped, 1.0f))
        }
        _state.update { it.copy(playbackSpeed = clamped) }
        AudioSpectrumBus.publishTelemetry { it.copy(playbackSpeed = clamped) }
        scope.launch { repository.setPlaybackSpeed(clamped) }
        showToast("Speed: ${formatSpeed(clamped)}")
        notifyStateChanged()
    }

    fun setSyncSpeedOverride(speed: Float?) {
        val ctrl = controller ?: return
        if (speed == null) {
            syncSlewActive = false
            val target = if (cachedPureDirect || cachedAudioOutputMode != AudioOutputMode.PCM_DIRECT) 1.0f else userDesiredSpeed
            ctrl.setPlaybackParameters(PlaybackParameters(target, 1.0f))
        } else {
            syncSlewActive = true
            ctrl.setPlaybackParameters(PlaybackParameters(speed.coerceIn(0.95f, 1.05f), 1.0f))
        }
    }

    fun toggleAbLoopPoint() {
        val ctrl = controller ?: return
        val curA = _state.value.abLoopStartMs
        val curB = _state.value.abLoopEndMs
        val pos = ctrl.currentPosition.coerceAtLeast(0L)
        when {
            curA == null -> {
                _state.update { it.copy(abLoopStartMs = pos, abLoopEndMs = null) }
                showToast("Loop A set at ${formatDurationShort(pos)}")
            }
            curB == null -> {
                if (pos < curA + 500L) {
                    showToast("Point B must be after Point A (${formatDurationShort(curA)})")
                    return
                }
                _state.update { it.copy(abLoopEndMs = pos) }
                ctrl.seekTo(curA)
                showToast("Looping A–B (${formatDurationShort(curA)} → ${formatDurationShort(pos)})")
            }
            else -> {
                clearAbLoop()
            }
        }
    }

    fun clearAbLoop() {
        if (_state.value.abLoopStartMs != null || _state.value.abLoopEndMs != null) {
            _state.update { it.copy(abLoopStartMs = null, abLoopEndMs = null) }
            showToast("A–B loop cleared")
        }
    }

    fun suspendForVideo(): Boolean {
        val ctrl = controller ?: return false
        val wasPlaying = ctrl.isPlaying
        if (wasPlaying) {
            ctrl.pause()
        }
        AudioSpectrumBus.reset()
        persistPlaybackCursorNow()
        maybeSaveLongTrackBookmark(force = true)
        return wasPlaying
    }

    fun resumeAfterVideo(shouldResume: Boolean) {
        if (!shouldResume) return
        val ctrl = controller ?: return
        if (_state.value.sleepTimerRemainingSec == null) ctrl.volume = 1f
        ctrl.play()
    }

    fun setSleepTimerMinutes(minutes: Int?) {
        sleepJob?.cancel()
        if (minutes == null || minutes <= 0) {
            _state.update { it.copy(sleepTimerRemainingSec = null) }
            controller?.volume = 1f
            showToast("Sleep timer off")
            return
        }
        var remainingSec = minutes * 60
        _state.update { it.copy(sleepTimerRemainingSec = remainingSec) }
        showToast("Sleep timer set for $minutes min")
        sleepJob = scope.launch {
            while (remainingSec > 0 && isActive) {
                delay(1000L)
                remainingSec--
                _state.update { it.copy(sleepTimerRemainingSec = remainingSec) }
                if (remainingSec in 1..10) {
                    controller?.volume = (remainingSec / 10f).coerceIn(0.05f, 1f)
                }
            }
            controller?.pause()
            controller?.volume = 1f
            _state.update { it.copy(sleepTimerRemainingSec = null) }
            showToast("Sleep timer paused playback")
        }
    }

    fun cycleSleepTimer() {
        val currentMin = (_state.value.sleepTimerRemainingSec ?: 0) / 60
        val nextMin = when {
            _state.value.sleepTimerRemainingSec == null -> 15
            currentMin <= 15 -> 30
            currentMin <= 30 -> 60
            else -> null
        }
        setSleepTimerMinutes(nextMin)
    }

    fun rateCurrentTrack(starsOutOf5: Int) {
        val track = _state.value.currentTrack ?: return
        val clamped = starsOutOf5.coerceIn(0, 5)
        _state.update { it.copy(currentStarRating = clamped) }
        val idx = _state.value.currentIndex
        if (idx in currentEntries.indices) {
            val oldEntry = currentEntries[idx]
            currentEntries[idx] = oldEntry.copy(
                track = oldEntry.track.copy(userRating = if (clamped == 0) null else (clamped * 2).toFloat())
            )
        }
        scope.launch(Dispatchers.IO) {
            val ok = repository.rateTrack(track.ratingKey, clamped)
            withContext(Dispatchers.Main.immediate) {
                if (ok) {
                    val label = if (clamped == 0) "Rating cleared" else "Rated ${"★".repeat(clamped)}${"☆".repeat(5 - clamped)}"
                    showToast(label)
                } else {
                    showToast("Couldn't save rating to Plex")
                }
            }
        }
    }

    fun setPlayPause(play: Boolean) {
        reconnectJob?.cancel()
        if (!play) {
            controller?.pause()
            return
        }
        val ctrl = controller
        if (ctrl == null || !ctrl.isConnected) {
            scope.launch {
                val reconnected = awaitController() ?: run {
                    showToast("Audio service starting — try again")
                    return@launch
                }
                resumePlaybackOnController(reconnected)
            }
            return
        }
        resumePlaybackOnController(ctrl)
    }

    private fun resumePlaybackOnController(ctrl: MediaController) {
        if (_state.value.sleepTimerRemainingSec == null) ctrl.volume = 1f
        if (ctrl.mediaItemCount == 0) {
            if (currentEntries.isNotEmpty()) {
                val targetIdx = pendingResumeIndex.coerceIn(0, currentEntries.lastIndex)
                val targetPos = pendingResumePosMs.coerceAtLeast(0L)
                pendingResumeAfterIdleError = false
                ioRetryAttempts = 0
                ioRetryTrackKey = null
                consecutiveErrors = 0
                stablePlayMsSinceRetry = 0L
                _state.update { it.copy(playbackError = null) }
                val tracks = currentTracksView()
                scope.launch {
                    withContext(Dispatchers.IO) { runCatching { onEvictStreamPool() } }
                    val pairs = hydrateTracksInParallel(tracks, cachedLoudnessEnabled)
                    if (pairs.isNotEmpty() && controller === ctrl && ctrl.isConnected) {
                        val resolvedIdx = targetIdx.coerceIn(0, pairs.lastIndex)
                        ctrl.setMediaItems(pairs.map { it.second }, resolvedIdx, targetPos)
                        ctrl.prepare()
                        ctrl.play()
                        syncFromPlayer()
                    }
                }
            } else {
                resumeSavedSession(autoPlay = true)
            }
            return
        }

        val needsRecover = pendingResumeAfterIdleError ||
            ctrl.playbackState == Player.STATE_IDLE ||
            ctrl.playerError != null
        if (needsRecover) {
            val idx = (if (pendingResumeAfterIdleError) pendingResumeIndex else ctrl.currentMediaItemIndex)
                .coerceIn(0, (ctrl.mediaItemCount - 1).coerceAtLeast(0))
            val pos = (if (pendingResumeAfterIdleError) pendingResumePosMs else ctrl.currentPosition)
                .coerceAtLeast(0L)
            pendingResumeAfterIdleError = false
            ioRetryAttempts = 0
            ioRetryTrackKey = null
            consecutiveErrors = 0
            stablePlayMsSinceRetry = 0L
            _state.update { it.copy(playbackError = null) }
            scope.launch {
                withContext(Dispatchers.IO) { runCatching { onEvictStreamPool() } }
                if (controller === ctrl && ctrl.isConnected) {
                    ctrl.seekTo(idx, pos)
                    ctrl.prepare()
                    ctrl.play()
                }
            }
            return
        }

        if (ctrl.playbackState == Player.STATE_ENDED) {
            ctrl.seekTo(0L)
            ctrl.prepare()
        }
        ctrl.play()
    }

    fun stopPlayback() {
        reconnectJob?.cancel()
        pendingResumeAfterIdleError = false
        val ctrl = controller ?: return
        ctrl.pause()
        ctrl.seekTo(0L)
    }

    fun togglePlayPause() {
        val ctrl = controller
        if (ctrl == null || !ctrl.isConnected) {
            setPlayPause(true)
            return
        }
        setPlayPause(!ctrl.isPlaying)
    }

    fun skipNext() {
        reconnectJob?.cancel()
        pendingResumeAfterIdleError = false
        ioRetryAttempts = 0
        stablePlayMsSinceRetry = 0L
        _state.update { it.copy(playbackError = null) }
        val ctrl = controller ?: return
        if (_state.value.sleepTimerRemainingSec == null) ctrl.volume = 1f
        val needsPrepare = ctrl.playbackState == Player.STATE_IDLE || ctrl.playerError != null
        if (needsPrepare) {
            scope.launch { withContext(Dispatchers.IO) { runCatching { onEvictStreamPool() } } }
        }
        ctrl.seekToNext()
        if (needsPrepare) {
            ctrl.prepare()
            ctrl.play()
        }
    }

    fun skipPrevious() {
        reconnectJob?.cancel()
        pendingResumeAfterIdleError = false
        ioRetryAttempts = 0
        stablePlayMsSinceRetry = 0L
        _state.update { it.copy(playbackError = null) }
        val ctrl = controller ?: return
        if (_state.value.sleepTimerRemainingSec == null) ctrl.volume = 1f
        val needsPrepare = ctrl.playbackState == Player.STATE_IDLE || ctrl.playerError != null
        if (needsPrepare) {
            scope.launch { withContext(Dispatchers.IO) { runCatching { onEvictStreamPool() } } }
        }
        if (ctrl.currentPosition > 4000L) ctrl.seekTo(0L) else ctrl.seekToPrevious()
        if (needsPrepare) {
            ctrl.prepare()
            ctrl.play()
        }
    }

    fun seekTo(positionMs: Long) {
        reconnectJob?.cancel()
        pendingResumeAfterIdleError = false
        val ctrl = controller ?: return
        if (_state.value.sleepTimerRemainingSec == null) ctrl.volume = 1f
        val target = positionMs.coerceIn(0L, ctrl.duration.coerceAtLeast(_state.value.durationMs).coerceAtLeast(0L))
        val needsPrepare = ctrl.playbackState == Player.STATE_IDLE || ctrl.playerError != null
        if (needsPrepare) {
            ioRetryAttempts = 0
            stablePlayMsSinceRetry = 0L
            _state.update { it.copy(playbackError = null) }
            scope.launch { withContext(Dispatchers.IO) { runCatching { onEvictStreamPool() } } }
        }
        ctrl.seekTo(target)
        if (needsPrepare) {
            ctrl.prepare()
        }
        syncFromPlayer()
        notifyStateChanged()
    }

    fun seekBy(deltaMs: Long) {
        val ctrl = controller ?: return
        seekTo(ctrl.currentPosition + deltaMs)
    }

    fun jumpToQueueIndex(index: Int) {
        reconnectJob?.cancel()
        pendingResumeAfterIdleError = false
        ioRetryAttempts = 0
        stablePlayMsSinceRetry = 0L
        _state.update { it.copy(playbackError = null) }
        val ctrl = controller ?: return
        if (index in 0 until ctrl.mediaItemCount) {
            if (_state.value.sleepTimerRemainingSec == null) ctrl.volume = 1f
            val needsPrepare = ctrl.playbackState == Player.STATE_IDLE || ctrl.playerError != null
            if (needsPrepare) {
                scope.launch { withContext(Dispatchers.IO) { runCatching { onEvictStreamPool() } } }
            }
            ctrl.seekToDefaultPosition(index)
            if (needsPrepare) {
                ctrl.prepare()
            }
            ctrl.play()
        }
    }

    fun toggleShuffle() {
        val ctrl = controller ?: return
        ctrl.shuffleModeEnabled = !ctrl.shuffleModeEnabled
    }

    fun setShuffleEnabled(enabled: Boolean) {
        val ctrl = controller ?: return
        ctrl.shuffleModeEnabled = enabled
    }

    fun cycleRepeatMode() {
        val ctrl = controller ?: return
        ctrl.repeatMode = when (ctrl.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun setRepeatModeValue(mode: Int) {
        val ctrl = controller ?: return
        ctrl.repeatMode = mode.coerceIn(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ONE)
    }

    fun currentPositionMs(): Long = controller?.currentPosition?.coerceAtLeast(0L) ?: _progress.value.positionMs

    fun startTrackRadio() {
        val track = _state.value.currentTrack ?: return
        showToast("Building radio from \"${track.title}\"…")
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                repository.getTrackRadioWithFallback(cachedSectionId, track)
            }
            if (result.tracks.isNotEmpty()) {
                playTracks(listOf(track) + result.tracks, startIndex = 0, shuffle = false)
                showToast("Started ${result.sourceLabel} from \"${track.title}\"")
            } else {
                showToast("No playable tracks found for radio")
            }
        }
    }

    private fun resolveNextTrack(ctrl: MediaController): PlexMetadata? {
        val timeline = ctrl.currentTimeline
        if (timeline.isEmpty) return null
        val curIdx = ctrl.currentMediaItemIndex
        if (curIdx == C.INDEX_UNSET || curIdx < 0 || curIdx >= timeline.windowCount) return null
        val nextIdx = timeline.getNextWindowIndex(curIdx, ctrl.repeatMode, ctrl.shuffleModeEnabled)
        if (nextIdx == C.INDEX_UNSET) return null
        return currentEntries.getOrNull(nextIdx)?.track
    }

    private fun syncFromPlayer() {
        val ctrl = controller ?: return
        val idx = ctrl.currentMediaItemIndex
        val track = currentEntries.getOrNull(idx)?.track
        val nextTrack = resolveNextTrack(ctrl)
        val dur = ctrl.duration.coerceAtLeast(track?.duration ?: 0L)
        val pos = ctrl.currentPosition.coerceAtLeast(0L)

        val telem = latestTelemetry
        val trackStage = track?.resolvedRatingKey?.let { trackStages[it] }
        val nonPcm = cachedAudioOutputMode != AudioOutputMode.PCM_DIRECT
        val effectiveBypass = cachedPureDirect || nonPcm

        val stream = track?.audioStream
        val gainVal = stream?.gain?.toFloatOrNull()
        val peakVal = stream?.peak?.toFloatOrNull()
        val gainStr = buildString {
            when {
                nonPcm -> append("Bypassed (${cachedAudioOutputMode.shortLabel})")
                cachedPureDirect -> append("Bypassed (Pure Direct)")
                !cachedLoudnessEnabled -> append("Bypassed (Leveling Off)")
                gainVal != null && peakVal != null -> append(String.format("%+.1f dB (Peak %.2f)", gainVal, peakVal))
                gainVal != null -> append(String.format("%+.1f dB ReplayGain", gainVal))
                else -> append("Unity (0.0 dB)")
            }
            if (!effectiveBypass && abs(cachedPreampDb) > 0.05f) {
                append(String.format(" • %+.1f dB Preamp", cachedPreampDb))
            }
        }

        val liveRateStr = if (telem.sampleRateHz > 0) {
            val khz = if (telem.sampleRateHz % 1000 == 0) "${telem.sampleRateHz / 1000}kHz" else String.format("%.1fkHz", telem.sampleRateHz / 1000f)
            " • $khz • ${telem.channelCount}ch"
        } else ""
        val channelPart = if (liveRateStr.isBlank()) {
            track?.channelLabel?.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
        } else liveRateStr

        val transportStr = buildString {
            append(
                when {
                    telem.isActualBitstream -> "Dolby Digital AC-3 Bitstream"
                    cachedAudioOutputMode == AudioOutputMode.DOLBY_BITSTREAM && telem.audioTrackEncoding != 0 ->
                        "Dolby Requested → PCM Fallback"
                    cachedAudioOutputMode == AudioOutputMode.HW_OFFLOAD && telem.isActualOffload ->
                        "Hardware Offload"
                    cachedAudioOutputMode == AudioOutputMode.HW_OFFLOAD && telem.audioTrackEncoding != 0 ->
                        "Direct Play → PCM (Offload Unsupported for Codec)"
                    trackStage == TrackStage.DOLBY_EAC3_HLS -> "Dolby E-AC-3 (HLS) Requested"
                    trackStage == TrackStage.DOLBY_AC3_HLS -> "Dolby AC-3 (HLS) Requested"
                    trackStage == TrackStage.DOLBY_AC3_MKV -> "Dolby AC-3 (MKV) Requested"
                    trackStage == TrackStage.DOLBY_AC3_RAW -> "Dolby AC-3 (Raw) Requested"
                    trackStage == TrackStage.TRANSCODE_FLAC -> "Lossless FLAC Transcode"
                    else -> "Direct Play"
                }
            )
            append(" • ")
            append(if (cachedIsLocal) "Direct LAN" else "Remote")
            when {
                telem.isActualBitstream -> append(" • Passthrough")
                nonPcm -> append(" • ${cachedAudioOutputMode.shortLabel}")
                cachedPureDirect -> append(" • Bit-Exact Bypass")
                else -> append(" • ${cachedCrossfadeOption.label}")
            }
        }

        val decoderLabel = when {
            telem.isActualBitstream -> "Bitstream Passthrough"
            telem.decoderName.isNotBlank() && telem.decoderName != "—" -> telem.decoderName
            telem.ffmpegAvailable -> "FFmpeg / MediaCodec"
            else -> "MediaCodec"
        }
        val sinkLabel = telem.audioTrackOutputLabel.ifBlank { telem.pcmEncodingLabel }
        val outputStr = buildString {
            append("$decoderLabel → $sinkLabel")
            when {
                telem.isActualBitstream -> append(" • Dolby AC-3 Bitstream")
                nonPcm && telem.isActualOffload -> append(" • ${cachedAudioOutputMode.shortLabel}")
                nonPcm && telem.audioTrackEncoding != 0 -> append(" • PCM Fallback (${cachedAudioOutputMode.shortLabel})")
                nonPcm -> append(" • ${cachedAudioOutputMode.shortLabel}")
                cachedPureDirect -> append(" • PURE DIRECT")
                else -> {
                    append(" • $cachedEqLabel")
                    if (cachedMonoDownmix) append(" • Mono")
                    if (abs(cachedBalance) > 0.05f) {
                        val side = if (cachedBalance < 0f) "L${(-cachedBalance * 100).toInt()}%" else "R${(cachedBalance * 100).toInt()}%"
                        append(" • Bal $side")
                    }
                }
            }
        }

        val signalPath = SignalPathInfo(
            sourceFormat = (track?.audioQualityLabel?.ifBlank { "Lossless Stream" } ?: "—") + channelPart,
            transport = transportStr,
            loudnessGain = gainStr,
            outputEngine = outputStr,
        )

        val entriesSnapshot = currentEntries.toList()
        val tracksSnapshot = entriesSnapshot.map { it.track }

        _progress.value = PlaybackProgress(positionMs = pos, durationMs = dur)
        _state.update { prev ->
            prev.copy(
                currentTrack = track,
                nextTrack = nextTrack,
                queue = tracksSnapshot,
                queueEntries = entriesSnapshot,
                currentIndex = idx,
                isPlaying = ctrl.isPlaying,
                isBuffering = ctrl.playbackState == Player.STATE_BUFFERING,
                durationMs = dur,
                shuffleEnabled = ctrl.shuffleModeEnabled,
                repeatMode = ctrl.repeatMode,
                audioBadge = track?.audioQualityLabel ?: prev.audioBadge,
                artworkUrl = track?.let { repository.buildThumbUrl(it.bestThumb, 720) } ?: prev.artworkUrl,
                currentStarRating = track?.starRating ?: 0,
                signalPath = signalPath,
            )
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            var tickCount = 0
            lastTickerWallMs = System.currentTimeMillis()
            while (isActive) {
                val ctrl = controller
                val loopA = _state.value.abLoopStartMs
                val loopB = _state.value.abLoopEndMs
                val abActive = loopA != null && loopB != null && loopB > loopA
                val needsFastTick = abActive || (
                    !cachedPureDirect &&
                        cachedCrossfadeOption != CrossfadeOption.OFF &&
                        cachedAudioOutputMode == AudioOutputMode.PCM_DIRECT
                    )
                val cadenceMs = when {
                    abActive -> 25L
                    needsFastTick -> 60L
                    else -> 250L
                }

                if (ctrl != null && ctrl.isPlaying) {
                    val nowWall = System.currentTimeMillis()
                    val wallDelta = (nowWall - lastTickerWallMs).coerceIn(0L, 1_500L)
                    lastTickerWallMs = nowWall
                    accumulatedPlayMs += wallDelta
                    if (ioRetryAttempts > 0 || consecutiveErrors > 0) {
                        stablePlayMsSinceRetry += wallDelta
                        if (stablePlayMsSinceRetry >= StreamReconnectPolicy.STABLE_PLAYBACK_RESET_MS) {
                            ioRetryAttempts = 0
                            ioRetryTrackKey = null
                            consecutiveErrors = 0
                            stablePlayMsSinceRetry = 0L
                        }
                    }

                    val pos = ctrl.currentPosition.coerceAtLeast(0L)
                    val dur = ctrl.duration.coerceAtLeast(0L)

                    val curIdx = ctrl.currentMediaItemIndex
                    val curTrack = currentEntries.getOrNull(curIdx)?.track
                    val nextTrack = resolveNextTrack(ctrl)
                    val sameAlbumNext = curTrack != null && nextTrack != null &&
                        !curTrack.parentRatingKey.isNullOrBlank() &&
                        curTrack.parentRatingKey == nextTrack.parentRatingKey

                    // Precision A-B loop check
                    if (abActive && shouldTriggerAbLoop(pos, loopA!!, loopB!!, _state.value.playbackSpeed)) {
                        ctrl.seekTo(loopA)
                    }

                    // Single-player configurable Sweet Fades (bypassed on Pure Direct, same-album gapless, A-B loop, and Repeat One)
                    if (_state.value.sleepTimerRemainingSec == null &&
                        !cachedPureDirect &&
                        cachedAudioOutputMode == AudioOutputMode.PCM_DIRECT &&
                        !abActive &&
                        ctrl.repeatMode != Player.REPEAT_MODE_ONE &&
                        dur > 10_000L &&
                        nextTrack != null &&
                        !sameAlbumNext
                    ) {
                        val targetVol = computeSweetFadeVolume(
                            positionMs = pos,
                            durationMs = dur,
                            crossfadeOption = cachedCrossfadeOption,
                            startRamp = curTrack?.audioStream?.startRamp,
                            endRamp = curTrack?.audioStream?.endRamp,
                        )
                        if (abs(ctrl.volume - targetVol) > 0.015f) {
                            ctrl.volume = targetVol
                        }
                    } else if (_state.value.sleepTimerRemainingSec == null && ctrl.volume < 0.99f) {
                        ctrl.volume = 1f
                    }

                    val uiEvery = when {
                        abActive -> 8
                        needsFastTick -> 4
                        else -> 1
                    }
                    if (tickCount % uiEvery == 0) {
                        val effectiveDur = dur.coerceAtLeast(_state.value.durationMs)
                        _progress.value = PlaybackProgress(positionMs = pos, durationMs = effectiveDur)
                        val trackKey = curTrack?.resolvedRatingKey.orEmpty()
                        if (trackKey.isNotBlank() &&
                            scrobbledTrackKey != trackKey &&
                            pos >= computeScrobbleThresholdMs(effectiveDur)
                        ) {
                            scrobbledTrackKey = trackKey
                            scope.launch(Dispatchers.IO) {
                                repository.scrobbleTrack(trackKey)
                            }
                        }
                        if (curTrack != null &&
                            !externalScrobbleFiredForInstance &&
                            ExternalScrobblePolicy.isReached(accumulatedPlayMs, effectiveDur)
                        ) {
                            externalScrobbleFiredForInstance = true
                            val startedAt = currentPlayStartedEpochSec
                            listeners.forEach { l ->
                                runCatching { l.onExternalScrobbleReached(curTrack, effectiveDur, startedAt) }
                            }
                        }
                        if (nowWall - lastTimelineReportMs > 15_000L) {
                            lastTimelineReportMs = nowWall
                            reportTimelineNow("playing")
                        }
                        if (nowWall - lastCursorSavedMs > 30_000L && curTrack != null) {
                            lastCursorSavedMs = nowWall
                            val idxCopy = curIdx.coerceAtLeast(0)
                            val djCopy = _state.value.djMode
                            scope.launch(Dispatchers.IO) {
                                repository.savePlaybackCursor(idxCopy, pos, djCopy)
                            }
                        }
                        maybeSaveLongTrackBookmark(force = false)
                    }
                    tickCount++
                } else {
                    lastTickerWallMs = System.currentTimeMillis()
                }
                delay(cadenceMs)
            }
        }
    }

    private fun reportTimelineNow(stateStr: String) {
        val ctrl = controller ?: return
        val track = _state.value.currentTrack ?: return
        val rKey = track.resolvedRatingKey.ifBlank { return }
        val itemKey = track.key.ifBlank { "/library/metadata/$rKey" }
        val positionMs = ctrl.currentPosition.coerceAtLeast(0L)
        val durationMs = ctrl.duration.coerceAtLeast(track.duration ?: 0L)
        val sessionId = activePlaybackSessionId
        scope.launch(Dispatchers.IO) {
            repository.reportTimeline(
                ratingKey = rKey,
                key = itemKey,
                state = stateStr,
                timeMs = positionMs,
                durationMs = durationMs,
                sessionId = sessionId,
            )
        }
    }

    private fun loadPaletteAndLyrics(track: PlexMetadata) {
        trackExtrasJob?.cancel()
        val artUrl = repository.buildThumbUrl(track.bestThumb, 360)
        paletteCache.getCached(artUrl)?.let { cached ->
            _state.update { it.copy(palette = cached) }
        }
        _state.update { it.copy(lyrics = emptyList(), lyricsLoading = true) }
        trackExtrasJob = scope.launch {
            val lyricsDeferred = async(Dispatchers.IO) { repository.loadLyrics(track) }
            val paletteDeferred = async { paletteCache.getOrExtract(artUrl) }
            val lyrics = lyricsDeferred.await()
            val palette = paletteDeferred.await()
            if (isActive) {
                _state.update { it.copy(lyrics = lyrics, lyricsLoading = false, palette = palette) }
            }
        }
    }

    private fun loadSavedSessionSummary() {
        scope.launch {
            val saved = repository.loadSavedSession() ?: return@launch
            if (currentEntries.isNotEmpty()) return@launch
            val track = saved.tracks.getOrNull(saved.index) ?: return@launch
            _savedSession.value = SavedSessionSummary(
                trackTitle = track.title,
                artistName = track.grandparentTitle ?: track.parentTitle ?: "Unknown Artist",
                albumTitle = track.parentTitle ?: "",
                artworkUrl = repository.buildThumbUrl(track.bestThumb, 360),
                trackCount = saved.tracks.size,
                positionMs = saved.positionMs,
                durationMs = track.duration ?: 0L,
            )
        }
    }

    fun resumeSavedSession(autoPlay: Boolean = true) {
        scope.launch {
            val saved = repository.loadSavedSession() ?: run {
                showToast("No saved session found")
                return@launch
            }
            val ctrl = awaitController() ?: run {
                showToast("Audio service starting — try again")
                return@launch
            }
            val pairs = saved.tracks.mapNotNull { t ->
                buildMediaItem(t, cachedLoudnessEnabled)?.let { t to it }
            }
            if (pairs.isEmpty()) {
                val hydrated = hydrateTracksInParallel(saved.tracks, cachedLoudnessEnabled)
                if (hydrated.isEmpty()) {
                    showToast("Saved tracks are unavailable")
                    return@launch
                }
                restorePairsIntoController(ctrl, hydrated, saved.index, saved.positionMs, saved.djMode, autoPlay)
            } else {
                restorePairsIntoController(ctrl, pairs, saved.index, saved.positionMs, saved.djMode, autoPlay)
            }
        }
    }

    private fun restorePairsIntoController(
        ctrl: MediaController,
        pairs: List<Pair<PlexMetadata, MediaItem>>,
        savedIndex: Int,
        savedPositionMs: Long,
        savedDjMode: DjMode,
        autoPlay: Boolean,
    ) {
        reconnectJob?.cancel()
        currentEntries = pairs.map { nextEntry(it.first) }.toMutableList()
        val startIdx = savedIndex.coerceIn(0, pairs.lastIndex)
        val resumePos = savedPositionMs.coerceAtLeast(0L)
        _savedSession.value = null
        ioRetryTrackKey = null
        ioRetryAttempts = 0
        consecutiveErrors = 0
        stablePlayMsSinceRetry = 0L
        pendingResumeAfterIdleError = false
        pendingResumeIndex = 0
        pendingResumePosMs = 0L
        skipNextAutoBookmarkRestore = resumePos > 0L
        _state.update { it.copy(playbackError = null, djMode = savedDjMode) }
        ctrl.volume = 1f
        ctrl.shuffleModeEnabled = false
        ctrl.setMediaItems(pairs.map { it.second }, startIdx, resumePos)
        ctrl.prepare()
        if (autoPlay) ctrl.play()
        val activeTrack = currentEntries[startIdx].track
        beginPlayTracking(activeTrack, activeTrack.duration ?: 0L)
        syncFromPlayer()
        if (autoPlay) reportTimelineNow("playing")
        loadPaletteAndLyrics(activeTrack)
        showToast("Resumed \"${activeTrack.title}\"")
        notifyStateChanged()
    }

    private fun scheduleQueuePersist(index: Int, positionMs: Long) {
        val snapshot = currentTracksView()
        val djCopy = _state.value.djMode
        queuePersistJob?.cancel()
        queuePersistJob = scope.launch {
            delay(350L)
            repository.saveQueueSnapshot(snapshot, index, positionMs, djCopy)
        }
    }

    private fun persistPlaybackCursorNow() {
        val ctrl = controller ?: return
        if (currentEntries.isEmpty()) return
        val idx = ctrl.currentMediaItemIndex.coerceAtLeast(0)
        val pos = ctrl.currentPosition.coerceAtLeast(0L)
        val djCopy = _state.value.djMode
        lastCursorSavedMs = System.currentTimeMillis()
        scope.launch {
            repository.savePlaybackCursor(idx, pos, djCopy)
        }
    }

    fun release() {
        persistPlaybackCursorNow()
        outputRebuildJob?.cancel()
        reconnectJob?.cancel()
        tickerJob?.cancel()
        backgroundQueueJob?.cancel()
        trackExtrasJob?.cancel()
        sleepJob?.cancel()
        queuePersistJob?.cancel()
        toastJob?.cancel()
        sessionObserverJob?.cancel()
        telemetryObserverJob?.cancel()
        controller?.release()
        controller = null
    }

    companion object {
        fun computeScrobbleThresholdMs(durationMs: Long): Long {
            return if (durationMs > 0L) {
                minOf(15_000L, durationMs / 2L).coerceAtLeast(3_000L)
            } else {
                15_000L
            }
        }

        fun shouldTriggerAbLoop(posMs: Long, startMs: Long, endMs: Long, speed: Float): Boolean {
            if (endMs <= startMs) return false
            val leadMs = (25f * speed.coerceIn(0.5f, 2.0f)).toLong()
            return posMs >= (endMs - leadMs) || posMs < (startMs - 250L)
        }

        fun computeSweetFadeVolume(
            positionMs: Long,
            durationMs: Long,
            crossfadeOption: CrossfadeOption,
            startRamp: String?,
            endRamp: String?,
        ): Float {
            if (crossfadeOption == CrossfadeOption.OFF || durationMs <= 10_000L) return 1.0f
            val endFadeMs: Long
            val startFadeMs: Long
            if (crossfadeOption == CrossfadeOption.AUTO_RAMP) {
                endFadeMs = RampParser.parseEndFadeMs(endRamp).coerceAtMost(durationMs / 3L)
                startFadeMs = RampParser.parseStartFadeMs(startRamp).coerceAtMost(durationMs / 3L)
            } else {
                val fixedMs = (crossfadeOption.seconds * 1000L).coerceAtMost(durationMs / 3L)
                endFadeMs = fixedMs
                startFadeMs = (fixedMs / 2L).coerceAtLeast(500L)
            }
            val remainingMs = durationMs - positionMs
            return when {
                remainingMs in 1L..endFadeMs -> {
                    val t = (remainingMs / endFadeMs.toFloat()).coerceIn(0f, 1f)
                    (0.14f + 0.86f * 0.5f * (1f - cos(PI * t).toFloat()))
                }
                positionMs in 0L..startFadeMs -> {
                    val t = (positionMs / startFadeMs.toFloat()).coerceIn(0f, 1f)
                    (0.25f + 0.75f * 0.5f * (1f - cos(PI * t).toFloat()))
                }
                else -> 1f
            }
        }

        private fun formatDurationShort(ms: Long): String {
            val totalSec = (ms / 1000L).coerceAtLeast(0L)
            val m = totalSec / 60L
            val s = totalSec % 60L
            return "%d:%02d".format(m, s)
        }

        private fun formatSpeed(speed: Float): String {
            val s = "%.2f".format(speed).trimEnd('0').trimEnd('.')
            return "${s}×"
        }
    }
}
