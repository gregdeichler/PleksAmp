package com.amptv.plex.audio

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.graphics.Color
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.palette.graphics.Palette
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.amptv.plex.data.local.DjMode
import com.amptv.plex.data.plex.LyricLine
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class DynamicPalette(
    val primary: Color = Color(0xFF1F2638),
    val secondary: Color = Color(0xFF0E121B),
    val accent: Color = Color(0xFFE5A00D),
    val glow: Color = Color(0xFF3E2D12),
)

data class SignalPathInfo(
    val sourceFormat: String = "—",
    val transport: String = "Direct Play",
    val loudnessGain: String = "Unity (0.0 dB)",
    val outputEngine: String = "Media3 ExoPlayer • Stereo DSP",
)

data class PlaybackUiState(
    val currentTrack: PlexMetadata? = null,
    val queue: List<PlexMetadata> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val audioBadge: String = "",
    val artworkUrl: String? = null,
    val palette: DynamicPalette = DynamicPalette(),
    val lyrics: List<LyricLine> = emptyList(),
    val currentStarRating: Int = 0,
    val djMode: DjMode = DjMode.OFF,
    val sleepTimerRemainingSec: Int? = null,
    val signalPath: SignalPathInfo = SignalPathInfo(),
    val toastMessage: String? = null,
)

class PlaybackController(
    private val context: Context,
    private val repository: PlexRepository,
    private val imageLoader: ImageLoader,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private var controllerDeferred = CompletableDeferred<MediaController>()
    private var connecting = false
    private var tickerJob: Job? = null
    private var backgroundQueueJob: Job? = null
    private var toastJob: Job? = null
    private var sleepJob: Job? = null
    private var currentTrackList: MutableList<PlexMetadata> = mutableListOf()
    private var lastTimelineReportMs: Long = 0L
    private var lastDjHandledTrackKey: String? = null
    private var consecutiveErrors: Int = 0

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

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
            if (isPlaying) consecutiveErrors = 0 else AudioSpectrumBus.reset()
            syncFromPlayer()
            reportTimelineNow(if (isPlaying) "playing" else "paused")
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) consecutiveErrors = 0
            syncFromPlayer()
            if (playbackState == Player.STATE_ENDED) {
                AudioSpectrumBus.reset()
                reportTimelineNow("stopped")
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            AudioSpectrumBus.reset()
            consecutiveErrors++
            val ctrl = controller ?: return
            if (consecutiveErrors >= 3) {
                ctrl.pause()
                showToast("Plex server unreachable — playback paused")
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
            syncFromPlayer()
            val track = currentTrackList.getOrNull(controller?.currentMediaItemIndex ?: -1)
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

    private fun buildMediaItem(track: PlexMetadata, loudnessEnabled: Boolean): MediaItem? {
        val streamUrl = repository.buildStreamUrl(track) ?: return null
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
            buildMediaItem(t, loudnessEnabled)?.let { t to it }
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
            val session = repository.sessionFlow.first()
            consecutiveErrors = 0

            val orderedTracks = if (shuffle) {
                tracks.shuffled()
            } else {
                tracks
            }
            val initialIdx = if (shuffle) 0 else startIndex.coerceIn(0, orderedTracks.lastIndex)

            // Fast path: if all tracks already have stream parts, load immediately
            if (orderedTracks.all { it.primaryPart != null }) {
                val pairs = orderedTracks.mapNotNull { t ->
                    buildMediaItem(t, session.loudnessLevelingEnabled)?.let { t to it }
                }
                if (pairs.isEmpty()) {
                    showToast("No playable audio streams found")
                    return@launch
                }
                currentTrackList = pairs.map { it.first }.toMutableList()
                val resolvedStart = initialIdx.coerceIn(0, pairs.lastIndex)
                ctrl.volume = 1f
                ctrl.shuffleModeEnabled = false
                ctrl.setMediaItems(pairs.map { it.second }, resolvedStart, 0L)
                ctrl.prepare()
                ctrl.play()

                val activeTrack = currentTrackList[resolvedStart]
                syncFromPlayer()
                loadPaletteAndLyrics(activeTrack)
                runGuestDjIfNeeded(activeTrack)
                return@launch
            }

            // Instant-start path for unhydrated lists (folders/search): hydrate & play first track immediately,
            // then hydrate the remaining queue in parallel in the background!
            val firstTrackRaw = orderedTracks[initialIdx]
            val firstHydrated = withContext(Dispatchers.IO) { repository.hydrateTrackIfNeeded(firstTrackRaw) }
            val firstItem = buildMediaItem(firstHydrated, session.loudnessLevelingEnabled)
            if (firstItem == null) {
                showToast("Couldn't stream \"${firstTrackRaw.title}\"")
                return@launch
            }

            currentTrackList = mutableListOf(firstHydrated)
            ctrl.volume = 1f
            ctrl.shuffleModeEnabled = false
            ctrl.setMediaItems(listOf(firstItem), 0, 0L)
            ctrl.prepare()
            ctrl.play()
            syncFromPlayer()
            loadPaletteAndLyrics(firstHydrated)
            runGuestDjIfNeeded(firstHydrated)

            val remaining = orderedTracks.filterIndexed { idx, _ -> idx != initialIdx }
            if (remaining.isNotEmpty()) {
                backgroundQueueJob = scope.launch {
                    val restPairs = hydrateTracksInParallel(remaining, session.loudnessLevelingEnabled)
                    if (restPairs.isNotEmpty() && isActive) {
                        currentTrackList.addAll(restPairs.map { it.first })
                        ctrl.addMediaItems(restPairs.map { it.second })
                        syncFromPlayer()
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
            val session = repository.sessionFlow.first()
            val pairs = hydrateTracksInParallel(tracks, session.loudnessLevelingEnabled)
            if (pairs.isEmpty()) {
                showToast("No playable audio streams found")
                return@launch
            }
            // If shuffle mode was toggled on, materialize the remaining queue order so Play Next plays literally next
            if (ctrl.shuffleModeEnabled) {
                ctrl.shuffleModeEnabled = false
            }
            val insertIdx = (ctrl.currentMediaItemIndex + 1).coerceIn(0, currentTrackList.size)
            currentTrackList.addAll(insertIdx, pairs.map { it.first })
            ctrl.addMediaItems(insertIdx, pairs.map { it.second })
            syncFromPlayer()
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
            val session = repository.sessionFlow.first()
            val pairs = hydrateTracksInParallel(tracks, session.loudnessLevelingEnabled)
            if (pairs.isEmpty()) {
                showToast("No playable audio streams found")
                return@launch
            }
            currentTrackList.addAll(pairs.map { it.first })
            ctrl.addMediaItems(pairs.map { it.second })
            syncFromPlayer()
            val desc = label ?: if (pairs.size == 1) "\"${pairs.first().first.title}\"" else "${pairs.size} tracks"
            showToast("Added $desc to Up Next queue")
        }
    }

    fun clearUpcomingQueue() {
        val ctrl = controller ?: return
        val currentIdx = ctrl.currentMediaItemIndex
        if (currentIdx < 0 || currentIdx >= currentTrackList.lastIndex) return
        val removeStart = currentIdx + 1
        ctrl.removeMediaItems(removeStart, ctrl.mediaItemCount)
        currentTrackList = currentTrackList.take(removeStart).toMutableList()
        syncFromPlayer()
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
            val existingKeys = currentTrackList.map { it.ratingKey }.toSet()
            val session = repository.sessionFlow.first()
            val sectionId = session.musicSectionId ?: return@launch
            val currentIdx = ctrl.currentMediaItemIndex

            val picks: List<PlexMetadata> = withContext(Dispatchers.IO) {
                when (mode) {
                    DjMode.STRETCH -> repository.getSonicallySimilarTracks(track.ratingKey)
                        .filter { it.ratingKey !in existingKeys }
                        .take(1)
                    DjMode.FREEZE -> {
                        val remaining = currentTrackList.lastIndex - currentIdx
                        if (remaining <= 2) {
                            repository.getSonicallySimilarTracks(track.ratingKey)
                                .filter { it.ratingKey !in existingKeys }
                                .take(4)
                        } else emptyList()
                    }
                    DjMode.TWOFER -> {
                        val artistId = track.grandparentRatingKey
                        if (!artistId.isNullOrBlank()) {
                            repository.getArtistTopTracks(sectionId, artistId)
                                .filter { it.ratingKey !in existingKeys }
                                .shuffled()
                                .take(1)
                        } else emptyList()
                    }
                    DjMode.OFF -> emptyList()
                }
            }

            if (picks.isNotEmpty()) {
                val pairs = hydrateTracksInParallel(picks, session.loudnessLevelingEnabled)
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
            repository.rateTrack(track.ratingKey, clamped)
        }
    }

    fun togglePlayPause() {
        val ctrl = controller ?: return
        if (ctrl.isPlaying) ctrl.pause() else ctrl.play()
    }

    fun skipNext() {
        controller?.seekToNext()
    }

    fun skipPrevious() {
        val ctrl = controller ?: return
        if (ctrl.currentPosition > 4000L) ctrl.seekTo(0L) else ctrl.seekToPrevious()
    }

    fun seekTo(positionMs: Long) {
        val ctrl = controller ?: return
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
        scope.launch {
            val similar = repository.getSonicallySimilarTracks(track.ratingKey)
            if (similar.isNotEmpty()) {
                playTracks(listOf(track) + similar, startIndex = 0, shuffle = false)
                showToast("Started Track Radio from \"${track.title}\"")
            } else {
                showToast("No Sonic Analysis matches found for this track")
            }
        }
    }

    private fun syncFromPlayer() {
        val ctrl = controller ?: return
        val idx = ctrl.currentMediaItemIndex
        val track = currentTrackList.getOrNull(idx)
        val gainStr = track?.audioStream?.gain?.toFloatOrNull()?.let { String.format("%+.1f dB ReplayGain", it) } ?: "Unity (0.0 dB)"
        val signalPath = SignalPathInfo(
            sourceFormat = track?.audioQualityLabel?.ifBlank { "Lossless Stream" } ?: "—",
            transport = "Direct Play • Gapless",
            loudnessGain = gainStr,
            outputEngine = "Media3 ExoPlayer • 256-pt FFT DSP",
        )
        _state.update { prev ->
            prev.copy(
                currentTrack = track,
                queue = currentTrackList.toList(),
                currentIndex = idx,
                isPlaying = ctrl.isPlaying,
                isBuffering = ctrl.playbackState == Player.STATE_BUFFERING,
                positionMs = ctrl.currentPosition.coerceAtLeast(0L),
                durationMs = ctrl.duration.coerceAtLeast(track?.duration ?: 0L),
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

                    // Smooth 60ms Sweet Fades ONLY between different albums (preserves true gapless album playback!)
                    val curIdx = ctrl.currentMediaItemIndex
                    val curTrack = currentTrackList.getOrNull(curIdx)
                    val nextTrack = currentTrackList.getOrNull(curIdx + 1)
                    val sameAlbumNext = curTrack != null && nextTrack != null &&
                        !curTrack.parentRatingKey.isNullOrBlank() &&
                        curTrack.parentRatingKey == nextTrack.parentRatingKey

                    if (_state.value.sleepTimerRemainingSec == null && dur > 10_000L && ctrl.hasNextMediaItem() && !sameAlbumNext) {
                        val sweetFades = runCatching { repository.sessionFlow.first().sweetFadesEnabled }.getOrDefault(false)
                        if (sweetFades) {
                            val remainingMs = dur - pos
                            val targetVol = when {
                                remainingMs in 1L..2_400L -> (remainingMs / 2_400f).coerceIn(0.12f, 1f)
                                pos in 0L..1_000L -> (pos / 1_000f).coerceIn(0.25f, 1f)
                                else -> 1f
                            }
                            if (kotlin.math.abs(ctrl.volume - targetVol) > 0.015f) {
                                ctrl.volume = targetVol
                            }
                        } else if (ctrl.volume < 0.99f) {
                            ctrl.volume = 1f
                        }
                    } else if (_state.value.sleepTimerRemainingSec == null && ctrl.volume < 0.99f) {
                        ctrl.volume = 1f
                    }

                    // Update UI progress every ~300ms (5 * 60ms) to keep Compose recompositions light
                    if (tickCount % 5 == 0) {
                        _state.update { it.copy(positionMs = pos, durationMs = dur.coerceAtLeast(it.durationMs)) }
                        val now = System.currentTimeMillis()
                        if (now - lastTimelineReportMs > 15_000L) {
                            lastTimelineReportMs = now
                            reportTimelineNow("playing")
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
        val positionMs = ctrl.currentPosition.coerceAtLeast(0L)
        val durationMs = ctrl.duration.coerceAtLeast(track.duration ?: 0L)
        scope.launch(Dispatchers.IO) {
            repository.reportTimeline(
                ratingKey = track.ratingKey,
                key = track.key,
                state = stateStr,
                timeMs = positionMs,
                durationMs = durationMs,
            )
        }
    }

    private fun loadPaletteAndLyrics(track: PlexMetadata) {
        val artUrl = repository.buildThumbUrl(track.bestThumb, 360)
        scope.launch {
            val lyrics = withContext(Dispatchers.IO) { repository.loadLyrics(track) }
            _state.update { it.copy(lyrics = lyrics) }
        }
        if (artUrl != null) {
            scope.launch(Dispatchers.IO) {
                val request = ImageRequest.Builder(context)
                    .data(artUrl)
                    .allowHardware(false)
                    .size(200)
                    .build()
                val bitmap = runCatching { imageLoader.execute(request).image?.toBitmap() }.getOrNull()
                if (bitmap != null) {
                    val p = Palette.from(bitmap).generate()
                    val primaryInt = p.getDarkVibrantColor(p.getDarkMutedColor(0xFF1F2638.toInt()))
                    val secondaryInt = p.getDarkMutedColor(0xFF0E121B.toInt())
                    val accentInt = p.getVibrantColor(p.getLightVibrantColor(0xFFE5A00D.toInt()))
                    val glowInt = p.getMutedColor(p.getVibrantColor(0xFF3E2D12.toInt()))
                    _state.update {
                        it.copy(
                            palette = DynamicPalette(
                                primary = Color(primaryInt),
                                secondary = Color(secondaryInt),
                                accent = Color(accentInt),
                                glow = Color(glowInt),
                            )
                        )
                    }
                }
            }
        }
    }

    fun release() {
        tickerJob?.cancel()
        backgroundQueueJob?.cancel()
        sleepJob?.cancel()
        toastJob?.cancel()
        controller?.release()
        controller = null
    }
}
