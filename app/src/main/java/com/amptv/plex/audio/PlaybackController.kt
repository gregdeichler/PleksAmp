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
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.amptv.plex.data.local.DjMode
import com.amptv.plex.data.plex.LyricLine
import com.amptv.plex.data.plex.PlexMetadata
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

data class DynamicPalette(
    val primary: Color = Color(0xFF1A2133),
    val secondary: Color = Color(0xFF0A0D14),
    val accent: Color = Color(0xFFF2AD24),
    val glow: Color = Color(0xFF3E2D12),
)

data class SignalPathInfo(
    val sourceFormat: String = "—",
    val transport: String = "Direct Play",
    val loudnessGain: String = "Unity (0.0 dB)",
    val outputEngine: String = "Media3 ExoPlayer • 16/24-bit PCM",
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

private enum class TrackStage {
    DIRECT_PLAY,
    TRANSCODE_FLAC,
}

data class PlaybackUiState(
    val currentTrack: PlexMetadata? = null,
    val nextTrack: PlexMetadata? = null,
    val queue: List<PlexMetadata> = emptyList(),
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
    val playbackError: String? = null,
    val toastMessage: String? = null,
)

class PlaybackController(
    private val context: Context,
    private val repository: PlexRepository,
    private val paletteCache: PaletteCache,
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
    private var sessionObserverJob: Job? = null
    private var telemetryObserverJob: Job? = null

    private var currentTrackList: MutableList<PlexMetadata> = mutableListOf()
    private val trackStages = mutableMapOf<String, TrackStage>()
    private var lastTimelineReportMs: Long = 0L
    private var lastDjHandledTrackKey: String? = null
    private var consecutiveErrors: Int = 0
    private var retriedIoTrackKey: String? = null
    private var activePlaybackSessionId: String = UUID.randomUUID().toString()
    private var scrobbledTrackKey: String? = null

    @Volatile private var cachedSweetFades: Boolean = true
    @Volatile private var cachedLoudnessEnabled: Boolean = true
    @Volatile private var cachedPureDirect: Boolean = false
    @Volatile private var cachedEqLabel: String = "Reference Flat"
    @Volatile private var cachedSectionId: String? = null
    @Volatile private var cachedIsLocal: Boolean = true
    @Volatile private var latestTelemetry: AudioTelemetry = AudioTelemetry()
    private var lastCursorSavedMs: Long = 0L

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val _progress = MutableStateFlow(PlaybackProgress())
    val progress: StateFlow<PlaybackProgress> = _progress.asStateFlow()

    private val _savedSession = MutableStateFlow<SavedSessionSummary?>(null)
    val savedSession: StateFlow<SavedSessionSummary?> = _savedSession.asStateFlow()

    init {
        sessionObserverJob = scope.launch {
            repository.sessionFlow.collect { session ->
                val loudnessChanged = cachedLoudnessEnabled != session.loudnessLevelingEnabled
                val directChanged = cachedPureDirect != session.pureDirectEnabled
                val eqChanged = cachedEqLabel != session.eqPreset.label
                cachedSweetFades = session.sweetFadesEnabled
                cachedLoudnessEnabled = session.loudnessLevelingEnabled
                cachedPureDirect = session.pureDirectEnabled
                cachedEqLabel = if (session.pureDirectEnabled) "Bypassed (Pure Direct)" else session.eqPreset.label
                cachedSectionId = session.musicSectionId
                cachedIsLocal = session.isLocalConnection
                if (loudnessChanged || directChanged || eqChanged) {
                    syncFromPlayer()
                }
            }
        }
        telemetryObserverJob = scope.launch {
            AudioSpectrumBus.telemetry.collect { telem ->
                latestTelemetry = telem
                if (currentTrackList.isNotEmpty()) {
                    syncFromPlayer()
                }
            }
        }
    }

    fun connect() {
        if (controller != null || connecting) return
        connecting = true
        scope.launch {
            runCatching {
                val token = SessionToken(context, ComponentName(context, AmpPlaybackService::class.java))
                val mediaController = MediaController.Builder(context, token).buildAsync().await()
                controller = mediaController
                mediaController.addListener(playerListener)
                if (!controllerDeferred.isCompleted) {
                    controllerDeferred.complete(mediaController)
                }
                syncFromPlayer()
                startTicker()
                if (mediaController.mediaItemCount == 0 && currentTrackList.isEmpty()) {
                    loadSavedSessionSummary()
                }
            }.onFailure {
                connecting = false
            }
        }
    }

    private suspend fun awaitController(): MediaController? {
        controller?.let { return it }
        connect()
        return withTimeoutOrNull(4_000L) { controllerDeferred.await() }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                consecutiveErrors = 0
                _state.update { it.copy(playbackError = null) }
            } else {
                AudioSpectrumBus.reset()
                persistPlaybackCursorNow()
            }
            syncFromPlayer()
            reportTimelineNow(if (isPlaying) "playing" else "paused")
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                consecutiveErrors = 0
                retriedIoTrackKey = null
                _state.update { it.copy(playbackError = null) }
            }
            syncFromPlayer()
            if (playbackState == Player.STATE_ENDED) {
                AudioSpectrumBus.reset()
                val endedTrack = _state.value.currentTrack
                val endedKey = endedTrack?.resolvedRatingKey
                if (!endedKey.isNullOrBlank() && scrobbledTrackKey != endedKey) {
                    scrobbledTrackKey = endedKey
                    scope.launch(Dispatchers.IO) {
                        repository.scrobbleTrack(endedKey)
                    }
                }
                reportTimelineNow("stopped")
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            AudioSpectrumBus.reset()
            val ctrl = controller ?: return
            val curIdx = ctrl.currentMediaItemIndex
            val activeTrack = currentTrackList.getOrNull(curIdx)
            val activeKey = activeTrack?.resolvedRatingKey
            Log.e("PleksAmp", "onPlayerError code=${error.errorCodeName} track=${activeTrack?.title}", error)

            val isNetworkError = error.errorCode in setOf(
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
            )

            // 1) Retry transient IO error once at last position
            if (isNetworkError && activeKey != null && retriedIoTrackKey != activeKey) {
                retriedIoTrackKey = activeKey
                val resumePos = ctrl.currentPosition.coerceAtLeast(0L)
                showToast("Reconnecting stream…")
                scope.launch {
                    delay(800L)
                    if (controller === ctrl && ctrl.currentMediaItemIndex == curIdx) {
                        ctrl.seekTo(curIdx, resumePos)
                        ctrl.prepare()
                        ctrl.play()
                    }
                }
                return
            }

            // 2) Fallback state machine: DIRECT_PLAY -> TRANSCODE_FLAC on decoder/container/codec failure
            if (activeTrack != null && activeKey != null && trackStages[activeKey] != TrackStage.TRANSCODE_FLAC) {
                val fallbackItem = buildMediaItem(activeTrack, cachedLoudnessEnabled, forceTranscode = true)
                if (fallbackItem != null) {
                    trackStages[activeKey] = TrackStage.TRANSCODE_FLAC
                    showToast("Transcoding lossless FLAC…")
                    ctrl.replaceMediaItem(curIdx, fallbackItem)
                    ctrl.seekTo(curIdx, 0L)
                    ctrl.prepare()
                    ctrl.play()
                    syncFromPlayer()
                    return
                }
            }

            // 3) Skip after transcode fallback also fails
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
            retriedIoTrackKey = null
            scrobbledTrackKey = null
            activePlaybackSessionId = UUID.randomUUID().toString()
            val ctrl = controller
            if (ctrl != null && _state.value.sleepTimerRemainingSec == null && ctrl.volume < 0.99f) {
                val track = currentTrackList.getOrNull(ctrl.currentMediaItemIndex)
                if (!cachedSweetFades || track == null) {
                    ctrl.volume = 1f
                }
            }
            syncFromPlayer()
            val track = currentTrackList.getOrNull(ctrl?.currentMediaItemIndex ?: -1)
            if (track != null) {
                loadPaletteAndLyrics(track)
                reportTimelineNow("playing")
                runGuestDjIfNeeded(track)
            }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            syncFromPlayer()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            syncFromPlayer()
        }
    }

    private fun buildMediaItem(
        track: PlexMetadata,
        loudnessEnabled: Boolean,
        forceTranscode: Boolean = false,
    ): MediaItem? {
        val streamUrl = if (forceTranscode) {
            repository.buildLosslessTranscodeUrl(track)
        } else {
            repository.buildStreamUrl(track) ?: repository.buildLosslessTranscodeUrl(track)
        } ?: return null

        val artUrl = repository.buildThumbUrl(track.bestThumb, 720)
        val extras = Bundle().apply {
            putString(AmpPlaybackService.EXTRA_RATING_KEY, track.ratingKey)
            putString(AmpPlaybackService.EXTRA_KEY, track.key)
            putString(AmpPlaybackService.EXTRA_AUDIO_BADGE, track.audioQualityLabel)
            track.year?.let { putInt(AmpPlaybackService.EXTRA_ALBUM_YEAR, it) }
            track.audioStream?.gain?.toFloatOrNull()?.let { putFloat(AmpPlaybackService.EXTRA_GAIN_DB, it) }
            track.audioStream?.peak?.toFloatOrNull()?.let { putFloat(AmpPlaybackService.EXTRA_PEAK, it) }
            putBoolean(AmpPlaybackService.EXTRA_LOUDNESS_ENABLED, loudnessEnabled)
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
            val key = t.resolvedRatingKey
            if (key.isNotBlank()) trackStages[key] = TrackStage.DIRECT_PLAY
            buildMediaItem(t, loudnessEnabled, forceTranscode = false)?.let { t to it }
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
        if (tracks.isEmpty()) return
        backgroundQueueJob?.cancel()
        scope.launch {
            val ctrl = awaitController() ?: run {
                showToast("Audio service starting — try again")
                return@launch
            }
            val loudnessEnabled = cachedLoudnessEnabled
            consecutiveErrors = 0
            retriedIoTrackKey = null
            scrobbledTrackKey = null
            activePlaybackSessionId = UUID.randomUUID().toString()
            trackStages.clear()

            val orderedTracks = if (shuffle) tracks.shuffled() else tracks
            val initialIdx = if (shuffle) 0 else startIndex.coerceIn(0, orderedTracks.lastIndex)

            if (orderedTracks.all { it.primaryPart != null }) {
                val pairs = orderedTracks.mapNotNull { t ->
                    val key = t.resolvedRatingKey
                    if (key.isNotBlank()) trackStages[key] = TrackStage.DIRECT_PLAY
                    buildMediaItem(t, loudnessEnabled)?.let { t to it }
                }
                if (pairs.isEmpty()) {
                    showToast("No playable audio streams found")
                    return@launch
                }
                currentTrackList = pairs.map { it.first }.toMutableList()
                val resolvedStart = initialIdx.coerceIn(0, pairs.lastIndex)
                _savedSession.value = null
                ctrl.volume = 1f
                ctrl.shuffleModeEnabled = false
                ctrl.setMediaItems(pairs.map { it.second }, resolvedStart, 0L)
                ctrl.prepare()
                ctrl.play()

                val activeTrack = currentTrackList[resolvedStart]
                syncFromPlayer()
                reportTimelineNow("playing")
                loadPaletteAndLyrics(activeTrack)
                runGuestDjIfNeeded(activeTrack)
                persistQueueSnapshot(resolvedStart, 0L)
                return@launch
            }

            val firstTrackRaw = orderedTracks[initialIdx]
            val firstHydrated = withContext(Dispatchers.IO) { repository.hydrateTrackIfNeeded(firstTrackRaw) }
            val firstKey = firstHydrated.resolvedRatingKey
            if (firstKey.isNotBlank()) trackStages[firstKey] = TrackStage.DIRECT_PLAY
            val firstItem = buildMediaItem(firstHydrated, loudnessEnabled)
            if (firstItem == null) {
                showToast("Couldn't stream \"${firstTrackRaw.title}\"")
                return@launch
            }

            currentTrackList = mutableListOf(firstHydrated)
            _savedSession.value = null
            ctrl.volume = 1f
            ctrl.shuffleModeEnabled = false
            ctrl.setMediaItems(listOf(firstItem), 0, 0L)
            ctrl.prepare()
            ctrl.play()
            syncFromPlayer()
            reportTimelineNow("playing")
            loadPaletteAndLyrics(firstHydrated)
            runGuestDjIfNeeded(firstHydrated)
            persistQueueSnapshot(0, 0L)

            val remaining = orderedTracks.filterIndexed { idx, _ -> idx != initialIdx }
            if (remaining.isNotEmpty()) {
                backgroundQueueJob = scope.launch {
                    val restPairs = hydrateTracksInParallel(remaining, loudnessEnabled)
                    if (restPairs.isNotEmpty() && isActive) {
                        currentTrackList.addAll(restPairs.map { it.first })
                        ctrl.addMediaItems(restPairs.map { it.second })
                        syncFromPlayer()
                        persistQueueSnapshot(ctrl.currentMediaItemIndex.coerceAtLeast(0), ctrl.currentPosition.coerceAtLeast(0L))
                    }
                }
            }
        }
    }

    fun playNext(tracks: List<PlexMetadata>, label: String? = null) {
        if (tracks.isEmpty()) return
        scope.launch {
            val ctrl = awaitController() ?: return@launch
            if (currentTrackList.isEmpty()) {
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
            val insertIdx = (ctrl.currentMediaItemIndex + 1).coerceIn(0, currentTrackList.size)
            currentTrackList.addAll(insertIdx, pairs.map { it.first })
            ctrl.addMediaItems(insertIdx, pairs.map { it.second })
            syncFromPlayer()
            persistQueueSnapshot(ctrl.currentMediaItemIndex.coerceAtLeast(0), ctrl.currentPosition.coerceAtLeast(0L))
            val desc = label ?: if (pairs.size == 1) "\"${pairs.first().first.title}\"" else "${pairs.size} tracks"
            showToast("Playing $desc next")
        }
    }

    fun appendToQueue(tracks: List<PlexMetadata>, label: String? = null) {
        if (tracks.isEmpty()) return
        scope.launch {
            val ctrl = awaitController() ?: return@launch
            if (currentTrackList.isEmpty()) {
                playTracks(tracks, 0, false)
                return@launch
            }
            val pairs = hydrateTracksInParallel(tracks, cachedLoudnessEnabled)
            if (pairs.isEmpty()) {
                showToast("No playable audio streams found")
                return@launch
            }
            currentTrackList.addAll(pairs.map { it.first })
            ctrl.addMediaItems(pairs.map { it.second })
            syncFromPlayer()
            persistQueueSnapshot(ctrl.currentMediaItemIndex.coerceAtLeast(0), ctrl.currentPosition.coerceAtLeast(0L))
            val desc = label ?: if (pairs.size == 1) "\"${pairs.first().first.title}\"" else "${pairs.size} tracks"
            showToast("Added $desc to Up Next queue")
        }
    }

    fun removeFromQueue(index: Int) {
        val ctrl = controller ?: return
        val curIdx = ctrl.currentMediaItemIndex
        if (index == curIdx || index !in currentTrackList.indices || index >= ctrl.mediaItemCount) return
        val removed = currentTrackList.removeAt(index)
        ctrl.removeMediaItem(index)
        syncFromPlayer()
        persistQueueSnapshot(ctrl.currentMediaItemIndex.coerceAtLeast(0), ctrl.currentPosition.coerceAtLeast(0L))
        showToast("Removed \"${removed.title}\" from queue")
    }

    fun clearUpcomingQueue() {
        val ctrl = controller ?: return
        val currentIdx = ctrl.currentMediaItemIndex
        if (currentIdx < 0 || currentIdx >= currentTrackList.lastIndex) return
        val removeStart = currentIdx + 1
        ctrl.removeMediaItems(removeStart, ctrl.mediaItemCount)
        currentTrackList = currentTrackList.take(removeStart).toMutableList()
        syncFromPlayer()
        persistQueueSnapshot(currentIdx.coerceAtLeast(0), ctrl.currentPosition.coerceAtLeast(0L))
        showToast("Cleared upcoming queue")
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
    }

    private fun runGuestDjIfNeeded(track: PlexMetadata) {
        val mode = _state.value.djMode
        if (mode == DjMode.OFF || lastDjHandledTrackKey == track.ratingKey) return
        lastDjHandledTrackKey = track.ratingKey

        scope.launch {
            val ctrl = controller ?: return@launch
            val existingKeys = currentTrackList.map { it.resolvedRatingKey }.toSet()
            val sectionId = cachedSectionId ?: return@launch
            val currentIdx = ctrl.currentMediaItemIndex
            if (mode == DjMode.FREEZE && (currentTrackList.lastIndex - currentIdx) > 2) return@launch

            val picks = withContext(Dispatchers.IO) {
                repository.getDjPicksWithFallback(sectionId, mode, track, existingKeys)
            }

            if (picks.isNotEmpty()) {
                val pairs = hydrateTracksInParallel(picks, cachedLoudnessEnabled)
                if (pairs.isEmpty()) return@launch
                if (mode == DjMode.FREEZE) {
                    currentTrackList.addAll(pairs.map { it.first })
                    ctrl.addMediaItems(pairs.map { it.second })
                } else {
                    val insertIdx = (ctrl.currentMediaItemIndex + 1).coerceIn(0, currentTrackList.size)
                    currentTrackList.addAll(insertIdx, pairs.map { it.first })
                    ctrl.addMediaItems(insertIdx, pairs.map { it.second })
                }
                syncFromPlayer()
            }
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
        sleepJob?.cancel()
        if (nextMin == null) {
            _state.update { it.copy(sleepTimerRemainingSec = null) }
            controller?.volume = 1f
            showToast("Sleep timer off")
            return
        }
        var remainingSec = nextMin * 60
        _state.update { it.copy(sleepTimerRemainingSec = remainingSec) }
        showToast("Sleep timer set for $nextMin min")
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

    fun rateCurrentTrack(starsOutOf5: Int) {
        val track = _state.value.currentTrack ?: return
        val clamped = starsOutOf5.coerceIn(0, 5)
        _state.update { it.copy(currentStarRating = clamped) }
        val idx = _state.value.currentIndex
        if (idx in currentTrackList.indices) {
            currentTrackList[idx] = currentTrackList[idx].copy(
                userRating = if (clamped == 0) null else (clamped * 2).toFloat()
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

    fun togglePlayPause() {
        val ctrl = controller ?: return
        if (ctrl.isPlaying) {
            ctrl.pause()
        } else {
            if (_state.value.sleepTimerRemainingSec == null) ctrl.volume = 1f
            ctrl.play()
        }
    }

    fun skipNext() {
        val ctrl = controller ?: return
        if (_state.value.sleepTimerRemainingSec == null) ctrl.volume = 1f
        ctrl.seekToNext()
    }

    fun skipPrevious() {
        val ctrl = controller ?: return
        if (_state.value.sleepTimerRemainingSec == null) ctrl.volume = 1f
        if (ctrl.currentPosition > 4000L) ctrl.seekTo(0L) else ctrl.seekToPrevious()
    }

    fun seekTo(positionMs: Long) {
        val ctrl = controller ?: return
        if (_state.value.sleepTimerRemainingSec == null) ctrl.volume = 1f
        val target = positionMs.coerceIn(0L, ctrl.duration.coerceAtLeast(0L))
        ctrl.seekTo(target)
        syncFromPlayer()
    }

    fun seekBy(deltaMs: Long) {
        val ctrl = controller ?: return
        seekTo(ctrl.currentPosition + deltaMs)
    }

    fun jumpToQueueIndex(index: Int) {
        val ctrl = controller ?: return
        if (index in 0 until ctrl.mediaItemCount) {
            if (_state.value.sleepTimerRemainingSec == null) ctrl.volume = 1f
            ctrl.seekToDefaultPosition(index)
            ctrl.play()
        }
    }

    fun toggleShuffle() {
        val ctrl = controller ?: return
        ctrl.shuffleModeEnabled = !ctrl.shuffleModeEnabled
    }

    fun cycleRepeatMode() {
        val ctrl = controller ?: return
        ctrl.repeatMode = when (ctrl.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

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
        return currentTrackList.getOrNull(nextIdx)
    }

    private fun syncFromPlayer() {
        val ctrl = controller ?: return
        val idx = ctrl.currentMediaItemIndex
        val track = currentTrackList.getOrNull(idx)
        val nextTrack = resolveNextTrack(ctrl)
        val dur = ctrl.duration.coerceAtLeast(track?.duration ?: 0L)
        val pos = ctrl.currentPosition.coerceAtLeast(0L)

        val telem = latestTelemetry
        val isTranscoded = track?.resolvedRatingKey?.let { trackStages[it] == TrackStage.TRANSCODE_FLAC } ?: false

        val stream = track?.audioStream
        val gainVal = stream?.gain?.toFloatOrNull()
        val peakVal = stream?.peak?.toFloatOrNull()
        val gainStr = when {
            cachedPureDirect -> "Bypassed (Pure Direct)"
            !cachedLoudnessEnabled -> "Bypassed (Leveling Off)"
            gainVal != null && peakVal != null -> String.format("%+.1f dB (Peak %.2f)", gainVal, peakVal)
            gainVal != null -> String.format("%+.1f dB ReplayGain", gainVal)
            else -> "Unity (0.0 dB)"
        }

        val liveRateStr = if (telem.sampleRateHz > 0) {
            val khz = if (telem.sampleRateHz % 1000 == 0) "${telem.sampleRateHz / 1000}kHz" else String.format("%.1fkHz", telem.sampleRateHz / 1000f)
            " • $khz • ${telem.channelCount}ch"
        } else ""
        val channelPart = if (liveRateStr.isBlank()) {
            track?.channelLabel?.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
        } else liveRateStr

        val transportStr = buildString {
            append(if (isTranscoded) "Lossless FLAC Transcode" else "Direct Play")
            append(" • ")
            append(if (cachedIsLocal) "Direct LAN" else "Remote")
            if (cachedPureDirect) {
                append(" • Bit-Perfect")
            } else {
                append(" • Gapless")
            }
        }

        val decoderLabel = telem.decoderName.takeIf { it.isNotBlank() && it != "—" }
            ?: if (telem.ffmpegAvailable) "FFmpeg / MediaCodec" else "MediaCodec"
        val outputStr = buildString {
            append("$decoderLabel → ${telem.pcmEncodingLabel}")
            if (cachedPureDirect) {
                append(" • PURE DIRECT")
                if (telem.hardwareDirectSupported) append(" (HW Direct)")
            } else {
                append(" • $cachedEqLabel")
            }
        }

        val signalPath = SignalPathInfo(
            sourceFormat = (track?.audioQualityLabel?.ifBlank { "Lossless Stream" } ?: "—") + channelPart,
            transport = transportStr,
            loudnessGain = gainStr,
            outputEngine = outputStr,
        )

        _progress.value = PlaybackProgress(positionMs = pos, durationMs = dur)
        _state.update { prev ->
            prev.copy(
                currentTrack = track,
                nextTrack = nextTrack,
                queue = currentTrackList.toList(),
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
            while (isActive) {
                val ctrl = controller
                if (ctrl != null && ctrl.isPlaying) {
                    val pos = ctrl.currentPosition.coerceAtLeast(0L)
                    val dur = ctrl.duration.coerceAtLeast(0L)

                    val curIdx = ctrl.currentMediaItemIndex
                    val curTrack = currentTrackList.getOrNull(curIdx)
                    val nextTrack = resolveNextTrack(ctrl)
                    val sameAlbumNext = curTrack != null && nextTrack != null &&
                        !curTrack.parentRatingKey.isNullOrBlank() &&
                        curTrack.parentRatingKey == nextTrack.parentRatingKey

                    if (_state.value.sleepTimerRemainingSec == null && !cachedPureDirect && dur > 10_000L && nextTrack != null && !sameAlbumNext) {
                        if (cachedSweetFades) {
                            val endFadeMs = RampParser.parseEndFadeMs(curTrack?.audioStream?.endRamp)
                            val startFadeMs = RampParser.parseStartFadeMs(curTrack?.audioStream?.startRamp)
                            val remainingMs = dur - pos
                            val targetVol = when {
                                remainingMs in 1L..endFadeMs -> {
                                    val t = (remainingMs / endFadeMs.toFloat()).coerceIn(0f, 1f)
                                    (0.14f + 0.86f * 0.5f * (1f - cos(PI * t).toFloat()))
                                }
                                pos in 0L..startFadeMs -> {
                                    val t = (pos / startFadeMs.toFloat()).coerceIn(0f, 1f)
                                    (0.25f + 0.75f * 0.5f * (1f - cos(PI * t).toFloat()))
                                }
                                else -> 1f
                            }
                            if (abs(ctrl.volume - targetVol) > 0.015f) {
                                ctrl.volume = targetVol
                            }
                        } else if (ctrl.volume < 0.99f) {
                            ctrl.volume = 1f
                        }
                    } else if (_state.value.sleepTimerRemainingSec == null && ctrl.volume < 0.99f) {
                        ctrl.volume = 1f
                    }

                    if (tickCount % 4 == 0) {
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
                        val now = System.currentTimeMillis()
                        if (now - lastTimelineReportMs > 15_000L) {
                            lastTimelineReportMs = now
                            reportTimelineNow("playing")
                        }
                        if (now - lastCursorSavedMs > 10_000L && curTrack != null) {
                            lastCursorSavedMs = now
                            val idxCopy = curIdx.coerceAtLeast(0)
                            val djCopy = _state.value.djMode
                            scope.launch {
                                repository.savePlaybackCursor(idxCopy, pos, djCopy)
                            }
                        }
                    }
                    tickCount++
                }
                delay(60L)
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
            if (currentTrackList.isNotEmpty()) return@launch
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
                val key = t.resolvedRatingKey
                if (key.isNotBlank()) trackStages[key] = TrackStage.DIRECT_PLAY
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
        currentTrackList = pairs.map { it.first }.toMutableList()
        val startIdx = savedIndex.coerceIn(0, pairs.lastIndex)
        val resumePos = savedPositionMs.coerceAtLeast(0L)
        _savedSession.value = null
        _state.update { it.copy(djMode = savedDjMode) }
        ctrl.volume = 1f
        ctrl.shuffleModeEnabled = false
        ctrl.setMediaItems(pairs.map { it.second }, startIdx, resumePos)
        ctrl.prepare()
        if (autoPlay) ctrl.play()
        val activeTrack = currentTrackList[startIdx]
        syncFromPlayer()
        if (autoPlay) reportTimelineNow("playing")
        loadPaletteAndLyrics(activeTrack)
        showToast("Resumed \"${activeTrack.title}\"")
    }

    private fun persistQueueSnapshot(index: Int, positionMs: Long) {
        val snapshot = currentTrackList.toList()
        val djCopy = _state.value.djMode
        scope.launch {
            repository.saveQueueSnapshot(snapshot, index, positionMs, djCopy)
        }
    }

    private fun persistPlaybackCursorNow() {
        val ctrl = controller ?: return
        if (currentTrackList.isEmpty()) return
        val idx = ctrl.currentMediaItemIndex.coerceAtLeast(0)
        val pos = ctrl.currentPosition.coerceAtLeast(0L)
        val djCopy = _state.value.djMode
        lastCursorSavedMs = System.currentTimeMillis()
        scope.launch {
            repository.savePlaybackCursor(idx, pos, djCopy)
        }
    }

    fun release() {
        tickerJob?.cancel()
        backgroundQueueJob?.cancel()
        trackExtrasJob?.cancel()
        sleepJob?.cancel()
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
    }
}
