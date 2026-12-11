package com.amptv.plex.audio

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.graphics.Color
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.palette.graphics.Palette
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.amptv.plex.data.plex.LyricLine
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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

data class DynamicPalette(
    val primary: Color = Color(0xFF1F2638),
    val secondary: Color = Color(0xFF0E121B),
    val accent: Color = Color(0xFFE5A00D),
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
    val toastMessage: String? = null,
)

class PlaybackController(
    private val context: Context,
    private val repository: PlexRepository,
    private val imageLoader: ImageLoader,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private var tickerJob: Job? = null
    private var currentTrackList: MutableList<PlexMetadata> = mutableListOf()
    private var lastTimelineReportMs: Long = 0L

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    fun connect() {
        if (controller != null) return
        scope.launch {
            val token = SessionToken(context, ComponentName(context, AmpPlaybackService::class.java))
            val mediaController = MediaController.Builder(context, token).buildAsync().await()
            controller = mediaController
            mediaController.addListener(playerListener)
            syncFromPlayer()
            startTicker()
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) AudioSpectrumBus.reset()
            syncFromPlayer()
            reportTimelineNow(if (isPlaying) "playing" else "paused")
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            syncFromPlayer()
            if (playbackState == Player.STATE_ENDED) {
                AudioSpectrumBus.reset()
                reportTimelineNow("stopped")
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            syncFromPlayer()
            val track = currentTrackList.getOrNull(controller?.currentMediaItemIndex ?: -1)
            if (track != null) {
                loadPaletteAndLyrics(track)
                reportTimelineNow("playing")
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
            .setMediaId(track.ratingKey)
            .setUri(streamUrl)
            .setMediaMetadata(metadata)
            .build()
    }

    fun playTracks(tracks: List<PlexMetadata>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        scope.launch {
            val ctrl = controller ?: run {
                connect()
                delay(250)
                controller ?: return@launch
            }
            val session = repository.sessionFlow.first()
            currentTrackList = tracks.toMutableList()

            val mediaItems = tracks.mapNotNull { buildMediaItem(it, session.loudnessLevelingEnabled) }
            if (mediaItems.isEmpty()) return@launch

            ctrl.shuffleModeEnabled = shuffle
            ctrl.setMediaItems(mediaItems, startIndex.coerceIn(0, mediaItems.lastIndex), 0L)
            ctrl.prepare()
            ctrl.play()

            val activeTrack = tracks[startIndex.coerceIn(0, tracks.lastIndex)]
            syncFromPlayer()
            loadPaletteAndLyrics(activeTrack)
        }
    }

    private var toastJob: Job? = null

    fun showToast(message: String) {
        toastJob?.cancel()
        _state.update { it.copy(toastMessage = message) }
        toastJob = scope.launch {
            delay(2600L)
            _state.update { it.copy(toastMessage = null) }
        }
    }

    fun playNext(tracks: List<PlexMetadata>, label: String? = null) {
        if (tracks.isEmpty()) return
        scope.launch {
            val ctrl = controller ?: return@launch
            if (currentTrackList.isEmpty()) {
                playTracks(tracks, 0, false)
                return@launch
            }
            val session = repository.sessionFlow.first()
            val insertIdx = (ctrl.currentMediaItemIndex + 1).coerceIn(0, currentTrackList.size)
            val mediaItems = tracks.mapNotNull { buildMediaItem(it, session.loudnessLevelingEnabled) }
            if (mediaItems.isEmpty()) return@launch
            currentTrackList.addAll(insertIdx, tracks)
            ctrl.addMediaItems(insertIdx, mediaItems)
            syncFromPlayer()
            val desc = label ?: if (tracks.size == 1) "\"${tracks.first().title}\"" else "${tracks.size} tracks"
            showToast("Playing $desc next")
        }
    }

    fun appendToQueue(tracks: List<PlexMetadata>, label: String? = null) {
        if (tracks.isEmpty()) return
        scope.launch {
            val ctrl = controller ?: return@launch
            if (currentTrackList.isEmpty()) {
                playTracks(tracks, 0, false)
                return@launch
            }
            val session = repository.sessionFlow.first()
            val mediaItems = tracks.mapNotNull { buildMediaItem(it, session.loudnessLevelingEnabled) }
            if (mediaItems.isEmpty()) return@launch
            currentTrackList.addAll(tracks)
            ctrl.addMediaItems(mediaItems)
            syncFromPlayer()
            val desc = label ?: if (tracks.size == 1) "\"${tracks.first().title}\"" else "${tracks.size} tracks"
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

    fun seekBy(deltaMs: Long) {
        val ctrl = controller ?: return
        val target = (ctrl.currentPosition + deltaMs).coerceIn(0L, ctrl.duration.coerceAtLeast(0L))
        ctrl.seekTo(target)
        syncFromPlayer()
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
            }
        }
    }

    private fun syncFromPlayer() {
        val ctrl = controller ?: return
        val idx = ctrl.currentMediaItemIndex
        val track = currentTrackList.getOrNull(idx)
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
            )
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val ctrl = controller
                if (ctrl != null && ctrl.isPlaying) {
                    val pos = ctrl.currentPosition.coerceAtLeast(0L)
                    val dur = ctrl.duration.coerceAtLeast(0L)
                    _state.update { it.copy(positionMs = pos, durationMs = dur.coerceAtLeast(it.durationMs)) }
                    val now = System.currentTimeMillis()
                    if (now - lastTimelineReportMs > 15_000L) {
                        lastTimelineReportMs = now
                        reportTimelineNow("playing")
                    }
                }
                delay(500L)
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
                    _state.update {
                        it.copy(
                            palette = DynamicPalette(
                                primary = Color(primaryInt),
                                secondary = Color(secondaryInt),
                                accent = Color(accentInt),
                            )
                        )
                    }
                }
            }
        }
    }

    fun release() {
        tickerJob?.cancel()
        controller?.release()
        controller = null
    }
}
