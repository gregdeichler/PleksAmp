package com.amptv.plex.ui.screens

import android.net.Uri
import android.view.SurfaceView
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.amptv.plex.AmpTvApplication
import com.amptv.plex.audio.PlaybackController
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.components.formatDurationMs
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@OptIn(UnstableApi::class)
@Composable
fun VideoExtraPlayerOverlay(
    videos: List<PlexMetadata>,
    startIndex: Int,
    artistName: String,
    repository: PlexRepository,
    playbackController: PlaybackController,
    accentColor: Color = AmpColors.Amber,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as AmpTvApplication
    var currentIndex by remember { mutableIntStateOf(startIndex.coerceIn(0, (videos.size - 1).coerceAtLeast(0))) }
    val currentVideo = videos.getOrNull(currentIndex) ?: run {
        onBack()
        return
    }

    var wasAudioPlaying by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var aspectRatio by remember { mutableFloatStateOf(16f / 9f) }
    var usedHlsFallback by remember(currentIndex) { mutableStateOf(false) }
    var errorMsg by remember(currentIndex) { mutableStateOf<String?>(null) }
    var showHud by remember { mutableStateOf(true) }
    var hudInteractMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val playPauseFocus = remember { FocusRequester() }

    BackHandler(onBack = onBack)

    val videoPlayer = remember {
        val dsFactory = OkHttpDataSource.Factory(app.streamOkHttpClient)
        val msFactory = DefaultMediaSourceFactory(context).setDataSourceFactory(dsFactory)
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(msFactory)
            .setAudioAttributes(attrs, true)
            .build()
    }

    DisposableEffect(Unit) {
        wasAudioPlaying = playbackController.suspendForVideo()
        onDispose {
            runCatching {
                videoPlayer.stop()
                videoPlayer.clearVideoSurface()
                videoPlayer.release()
            }
            playbackController.resumeAfterVideo(wasAudioPlaying)
        }
    }

    LaunchedEffect(currentIndex, usedHlsFallback) {
        val target = videos.getOrNull(currentIndex) ?: return@LaunchedEffect
        errorMsg = null
        isBuffering = true
        val url = if (!usedHlsFallback) {
            repository.buildVideoDirectUrl(target) ?: repository.buildVideoHlsUrl(target)
        } else {
            repository.buildVideoHlsUrl(target)
        }
        if (url.isNullOrBlank()) {
            errorMsg = "No playable video URL found for this extra"
            isBuffering = false
            return@LaunchedEffect
        }
        val builder = MediaItem.Builder().setUri(Uri.parse(url))
        if (url.contains(".m3u8")) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        videoPlayer.setMediaItem(builder.build())
        videoPlayer.prepare()
        videoPlayer.play()
        runCatching { playPauseFocus.requestFocus() }
    }

    DisposableEffect(videoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) {
                    if (currentIndex + 1 < videos.size) {
                        usedHlsFallback = false
                        currentIndex += 1
                    } else {
                        onBack()
                    }
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    aspectRatio = (videoSize.width.toFloat() / videoSize.height.toFloat()).coerceIn(1.0f, 2.4f)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!usedHlsFallback) {
                    usedHlsFallback = true
                } else {
                    isBuffering = false
                    errorMsg = "Video playback error (${error.errorCodeName})"
                }
            }
        }
        videoPlayer.addListener(listener)
        onDispose {
            videoPlayer.removeListener(listener)
        }
    }

    LaunchedEffect(Unit) {
        while (isActive) {
            positionMs = videoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = videoPlayer.duration.coerceAtLeast(currentVideo.duration ?: 0L)
            if (showHud && isPlaying && System.currentTimeMillis() - hudInteractMs > 5_000L) {
                showHud = false
            }
            delay(250L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    hudInteractMs = System.currentTimeMillis()
                    if (!showHud) {
                        showHud = true
                    }
                }
                false
            },
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    keepScreenOn = true
                    videoPlayer.setVideoSurfaceView(this)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio),
        )

        if (isBuffering && errorMsg == null) {
            CircularProgressIndicator(color = accentColor)
        }

        if (errorMsg != null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = errorMsg ?: "",
                    style = MaterialTheme.typography.headlineSmall,
                    color = AmpColors.ErrorSoft,
                )
                Spacer(Modifier.height(14.dp))
                AmpPillButton(
                    label = "Back to Artist",
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    selected = true,
                    accentColor = accentColor,
                    onClick = onBack,
                )
            }
        }

        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0x99000000), Color.Transparent, Color(0xCC000000))
                        )
                    )
                    .padding(horizontal = 36.dp, vertical = 24.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().align(Alignment.TopStart),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = currentVideo.title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = AmpColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "$artistName • ${if (usedHlsFallback) "HLS Stream" else "Direct Video"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = accentColor,
                        )
                    }
                    AmpPillButton(
                        label = "Back to Audio",
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        compact = true,
                        accentColor = accentColor,
                        onClick = onBack,
                    )
                }

                Column(
                    modifier = Modifier.fillMaxWidth().align(Alignment.BottomStart),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(5.dp),
                        color = accentColor,
                        trackColor = Color(0x44FFFFFF),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AmpPillButton(
                                label = "-15s",
                                icon = Icons.Rounded.Replay10,
                                compact = true,
                                accentColor = accentColor,
                                onClick = {
                                    hudInteractMs = System.currentTimeMillis()
                                    videoPlayer.seekTo((videoPlayer.currentPosition - 15_000L).coerceAtLeast(0L))
                                },
                            )
                            AmpPillButton(
                                label = if (isPlaying) "Pause" else "Play",
                                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                compact = true,
                                selected = true,
                                accentColor = accentColor,
                                modifier = Modifier.focusRequester(playPauseFocus),
                                onClick = {
                                    hudInteractMs = System.currentTimeMillis()
                                    if (videoPlayer.isPlaying) videoPlayer.pause() else videoPlayer.play()
                                },
                            )
                            AmpPillButton(
                                label = "+15s",
                                icon = Icons.Rounded.Forward10,
                                compact = true,
                                accentColor = accentColor,
                                onClick = {
                                    hudInteractMs = System.currentTimeMillis()
                                    videoPlayer.seekTo((videoPlayer.currentPosition + 15_000L).coerceAtMost(durationMs.coerceAtLeast(0L)))
                                },
                            )
                            if (videos.size > 1) {
                                AmpPillButton(
                                    label = "Next Video",
                                    icon = Icons.Rounded.SkipNext,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = {
                                        hudInteractMs = System.currentTimeMillis()
                                        usedHlsFallback = false
                                        currentIndex = (currentIndex + 1) % videos.size
                                    },
                                )
                            }
                        }
                        Text(
                            text = "${formatDurationMs(positionMs)} / ${formatDurationMs(durationMs)}",
                            style = MaterialTheme.typography.titleMedium,
                            color = AmpColors.TextPrimary,
                        )
                    }
                }
            }
        }
    }
}
