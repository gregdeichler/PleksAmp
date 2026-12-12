package com.amptv.plex.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import com.amptv.plex.audio.DynamicPalette
import com.amptv.plex.audio.PlaybackController
import com.amptv.plex.audio.PlaybackUiState
import com.amptv.plex.data.local.DjMode
import com.amptv.plex.data.local.VisualizerMode
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.components.AudioVisualizer
import com.amptv.plex.ui.components.CinemaMeshBackdrop
import com.amptv.plex.ui.components.DualVuMeters
import com.amptv.plex.ui.components.VinylTurntableView
import com.amptv.plex.ui.components.formatDurationMs
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.delay

private enum class SidePanel {
    NONE,
    QUEUE,
    LYRICS,
}

@Composable
fun NowPlayingScreen(
    playbackState: PlaybackUiState,
    controller: PlaybackController,
    ambientEnabledSetting: Boolean,
    visualizerMode: VisualizerMode,
    onCycleVisualizer: () -> Unit,
) {
    var sidePanel by remember { mutableStateOf(SidePanel.NONE) }
    var ambientMode by remember { mutableStateOf(false) }
    var showSignalPath by remember { mutableStateOf(false) }
    var lastInteractionTick by remember { mutableStateOf(0) }

    LaunchedEffect(ambientEnabledSetting, playbackState.isPlaying, lastInteractionTick, ambientMode, showSignalPath) {
        if (ambientEnabledSetting && playbackState.isPlaying && !ambientMode && !showSignalPath) {
            delay(60_000L)
            ambientMode = true
        }
    }

    val primaryBg by animateColorAsState(playbackState.palette.primary, tween(900), label = "bgPrimary")
    val secondaryBg by animateColorAsState(playbackState.palette.secondary, tween(900), label = "bgSecondary")
    val accent by animateColorAsState(playbackState.palette.accent, tween(900), label = "bgAccent")
    val glow by animateColorAsState(playbackState.palette.glow, tween(900), label = "bgGlow")

    val animatedPalette = remember(primaryBg, secondaryBg, accent, glow) {
        DynamicPalette(primaryBg, secondaryBg, accent, glow)
    }

    val driftTransition = rememberInfiniteTransition(label = "oledDrift")
    val driftX by driftTransition.animateFloat(
        initialValue = -14f,
        targetValue = 14f,
        animationSpec = infiniteRepeatable(tween(24_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "driftX",
    )
    val driftY by driftTransition.animateFloat(
        initialValue = -8f,
        targetValue = 8f,
        animationSpec = infiniteRepeatable(tween(19_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "driftY",
    )

    val track = playbackState.currentTrack
    val progress = if (playbackState.durationMs > 0L) {
        (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Box(modifier = Modifier.fillMaxSize()) {
        CinemaMeshBackdrop(palette = animatedPalette, modifier = Modifier.fillMaxSize())

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(enabled = ambientMode) {
                    ambientMode = false
                    lastInteractionTick++
                }
                .padding(horizontal = 40.dp, vertical = 14.dp),
        ) {
            if (track == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Pick an album, playlist, or station to start listening.",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextSecondary,
                    )
                }
                return@Box
            }

            if (ambientMode) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .offset(x = driftX.dp, y = driftY.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(42.dp),
                ) {
                    if (visualizerMode == VisualizerMode.VINYL) {
                        VinylTurntableView(
                            artworkUrl = playbackState.artworkUrl,
                            title = track.title,
                            isPlaying = playbackState.isPlaying,
                            accentColor = accent,
                            size = 310.dp,
                        )
                    } else {
                        AsyncImage(
                            model = playbackState.artworkUrl,
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(340.dp)
                                .clip(RoundedCornerShape(24.dp)),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.displaySmall,
                            color = AmpColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = track.grandparentTitle ?: track.parentTitle ?: "",
                            style = MaterialTheme.typography.headlineMedium,
                            color = accent,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = listOfNotNull(track.parentTitle, track.year?.toString()).joinToString(" • "),
                            style = MaterialTheme.typography.titleLarge,
                            color = AmpColors.TextSecondary,
                        )
                        Spacer(Modifier.height(22.dp))
                        if (visualizerMode == VisualizerMode.VU_METERS) {
                            DualVuMeters(isPlaying = playbackState.isPlaying, accentColor = accent)
                            Spacer(Modifier.height(14.dp))
                        } else if (visualizerMode == VisualizerMode.SPECTRUM || visualizerMode == VisualizerMode.WAVEFORM) {
                            AudioVisualizer(
                                mode = visualizerMode,
                                isPlaying = playbackState.isPlaying,
                                accentColor = accent,
                                modifier = Modifier.fillMaxWidth(0.78f).height(54.dp),
                            )
                            Spacer(Modifier.height(14.dp))
                        }
                        LinearProgressIndicator(
                            progress = { progress },
                            color = accent,
                            trackColor = Color(0x33FFFFFF),
                            modifier = Modifier.fillMaxWidth(0.78f).height(5.dp).clip(RoundedCornerShape(99.dp)),
                        )
                    }
                }
                return@Box
            }

            val compactForVu = visualizerMode == VisualizerMode.VU_METERS
            val artSize = when {
                sidePanel != SidePanel.NONE -> 152.dp
                compactForVu -> 144.dp
                visualizerMode == VisualizerMode.SPECTRUM || visualizerMode == VisualizerMode.WAVEFORM -> 184.dp
                else -> 212.dp
            }

            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1.2f).fillMaxHeight(),
                ) {
                    // Flexible top section so bottom seek/transport/pill controls can NEVER be squished
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.Center,
                    ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        if (visualizerMode == VisualizerMode.VINYL && sidePanel == SidePanel.NONE) {
                            VinylTurntableView(
                                artworkUrl = playbackState.artworkUrl,
                                title = track.title,
                                isPlaying = playbackState.isPlaying,
                                accentColor = accent,
                                size = artSize,
                            )
                        } else {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                shadowElevation = 24.dp,
                                border = BorderStroke(1.dp, Color(0x33FFFFFF)),
                            ) {
                                AsyncImage(
                                    model = playbackState.artworkUrl,
                                    contentDescription = track.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(artSize),
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            if (playbackState.audioBadge.isNotBlank()) {
                                var badgeFocused by remember { mutableStateOf(false) }
                                Surface(
                                    modifier = Modifier
                                        .onFocusChanged { badgeFocused = it.isFocused }
                                        .clickable {
                                            lastInteractionTick++
                                            showSignalPath = true
                                        }
                                        .focusable(),
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (badgeFocused) accent else accent.copy(alpha = 0.22f),
                                    border = BorderStroke(1.dp, if (badgeFocused) Color.White else accent.copy(alpha = 0.65f)),
                                ) {
                                    Text(
                                        text = "${playbackState.audioBadge}  •  Signal Path",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (badgeFocused) Color(0xFF101012) else AmpColors.TextPrimary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                            }

                            Text(
                                text = track.title,
                                style = if (compactForVu) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge,
                                color = AmpColors.TextPrimary,
                                maxLines = if (compactForVu) 1 else 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = track.grandparentTitle ?: track.parentTitle ?: "",
                                style = MaterialTheme.typography.headlineSmall,
                                color = accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = listOfNotNull(track.parentTitle, track.year?.toString()).joinToString(" • "),
                                style = MaterialTheme.typography.titleMedium,
                                color = AmpColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(8.dp))
                            StarRatingBar(
                                rating = playbackState.currentStarRating,
                                accent = accent,
                                onRate = { stars ->
                                    lastInteractionTick++
                                    val next = if (stars == playbackState.currentStarRating) 0 else stars
                                    controller.rateCurrentTrack(next)
                                },
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    when (visualizerMode) {
                        VisualizerMode.VU_METERS -> {
                            DualVuMeters(
                                isPlaying = playbackState.isPlaying,
                                accentColor = accent,
                                meterHeight = 58.dp,
                            )
                        }
                        VisualizerMode.SPECTRUM, VisualizerMode.WAVEFORM -> {
                            AudioVisualizer(
                                mode = visualizerMode,
                                isPlaying = playbackState.isPlaying,
                                accentColor = accent,
                                modifier = Modifier.fillMaxWidth().height(46.dp),
                            )
                        }
                        else -> Unit
                    }
                    }

                    Spacer(Modifier.height(6.dp))
                    var seekFocused by remember { mutableStateOf(false) }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { seekFocused = it.isFocused }
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown) {
                                    when (ev.key) {
                                        Key.DirectionLeft -> {
                                            lastInteractionTick++
                                            controller.seekBy(-10_000L)
                                            true
                                        }
                                        Key.DirectionRight -> {
                                            lastInteractionTick++
                                            controller.seekBy(10_000L)
                                            true
                                        }
                                        else -> false
                                    }
                                } else false
                            }
                            .clickable { lastInteractionTick++; controller.togglePlayPause() }
                            .focusable(),
                        shape = RoundedCornerShape(10.dp),
                        color = if (seekFocused) Color(0x28FFFFFF) else Color.Transparent,
                        border = if (seekFocused) BorderStroke(1.dp, accent) else null,
                    ) {
                        Column(Modifier.padding(horizontal = if (seekFocused) 8.dp else 0.dp, vertical = 4.dp)) {
                            LinearProgressIndicator(
                                progress = { progress },
                                color = if (seekFocused) Color.White else accent,
                                trackColor = Color(0x33FFFFFF),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(if (seekFocused) 8.dp else 6.dp)
                                    .clip(RoundedCornerShape(99.dp)),
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(formatDurationMs(playbackState.positionMs), style = MaterialTheme.typography.bodyMedium, color = if (seekFocused) Color.White else AmpColors.TextSecondary)
                                if (seekFocused) {
                                    Text("◀ -10s   •   +10s ▶", style = MaterialTheme.typography.labelMedium, color = accent)
                                }
                                Text(formatDurationMs(playbackState.durationMs), style = MaterialTheme.typography.bodyMedium, color = if (seekFocused) Color.White else AmpColors.TextSecondary)
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    val nextTrack = playbackState.queue.getOrNull(playbackState.currentIndex + 1)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        TransportCircleButton(
                            icon = Icons.Rounded.Shuffle,
                            contentDescription = "Shuffle",
                            active = playbackState.shuffleEnabled,
                            accent = accent,
                            onClick = { lastInteractionTick++; controller.toggleShuffle() },
                        )
                        TransportCircleButton(
                            icon = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous",
                            accent = accent,
                            onClick = { lastInteractionTick++; controller.skipPrevious() },
                        )
                        TransportCircleButton(
                            icon = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Play or Pause",
                            primary = true,
                            accent = accent,
                            onClick = { lastInteractionTick++; controller.togglePlayPause() },
                        )
                        TransportCircleButton(
                            icon = Icons.Rounded.SkipNext,
                            contentDescription = "Next",
                            accent = accent,
                            onClick = { lastInteractionTick++; controller.skipNext() },
                        )
                        TransportCircleButton(
                            icon = if (playbackState.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            contentDescription = "Repeat",
                            active = playbackState.repeatMode != Player.REPEAT_MODE_OFF,
                            accent = accent,
                            onClick = { lastInteractionTick++; controller.cycleRepeatMode() },
                        )
                        if (nextTrack != null && sidePanel == SidePanel.NONE) {
                            Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(
                                    text = "NEXT UP",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent.copy(alpha = 0.85f),
                                )
                                Text(
                                    text = nextTrack.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AmpColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    val sleepLabel = playbackState.sleepTimerRemainingSec?.let {
                        val m = (it + 59) / 60
                        "Sleep ${m}m"
                    } ?: "Sleep"

                    LazyRow(
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(end = 16.dp),
                    ) {
                        item {
                            AmpPillButton(
                                label = visualizerMode.label,
                                icon = Icons.Rounded.GraphicEq,
                                selected = visualizerMode != VisualizerMode.OFF,
                                accentColor = accent,
                                onClick = { lastInteractionTick++; onCycleVisualizer() },
                            )
                        }
                        item {
                            AmpPillButton(
                                label = playbackState.djMode.label,
                                icon = Icons.Rounded.SmartToy,
                                selected = playbackState.djMode != DjMode.OFF,
                                accentColor = accent,
                                onClick = { lastInteractionTick++; controller.cycleDjMode() },
                            )
                        }
                        item {
                            AmpPillButton(
                                label = "Up Next",
                                icon = Icons.Rounded.QueueMusic,
                                selected = sidePanel == SidePanel.QUEUE,
                                accentColor = accent,
                                onClick = {
                                    lastInteractionTick++
                                    sidePanel = if (sidePanel == SidePanel.QUEUE) SidePanel.NONE else SidePanel.QUEUE
                                },
                            )
                        }
                        item {
                            AmpPillButton(
                                label = "Lyrics",
                                icon = Icons.Rounded.Lyrics,
                                selected = sidePanel == SidePanel.LYRICS,
                                accentColor = accent,
                                onClick = {
                                    lastInteractionTick++
                                    sidePanel = if (sidePanel == SidePanel.LYRICS) SidePanel.NONE else SidePanel.LYRICS
                                },
                            )
                        }
                        item {
                            AmpPillButton(
                                label = "Track Radio",
                                icon = Icons.Rounded.Radio,
                                accentColor = accent,
                                onClick = { lastInteractionTick++; controller.startTrackRadio() },
                            )
                        }
                        item {
                            AmpPillButton(
                                label = sleepLabel,
                                icon = Icons.Rounded.Bedtime,
                                selected = playbackState.sleepTimerRemainingSec != null,
                                accentColor = accent,
                                onClick = { lastInteractionTick++; controller.cycleSleepTimer() },
                            )
                        }
                        if (ambientEnabledSetting) {
                            item {
                                AmpPillButton(
                                    label = "Ambient",
                                    icon = Icons.Rounded.AutoAwesome,
                                    accentColor = accent,
                                    onClick = { ambientMode = true },
                                )
                            }
                        }
                    }
                }

                if (sidePanel != SidePanel.NONE) {
                    Surface(
                        modifier = Modifier.weight(0.78f).fillMaxHeight(),
                        shape = RoundedCornerShape(22.dp),
                        color = Color(0x990A0B0E),
                        border = BorderStroke(1.dp, AmpColors.Divider),
                    ) {
                        when (sidePanel) {
                            SidePanel.QUEUE -> QueuePanel(
                                playbackState = playbackState,
                                accent = accent,
                                onJump = { lastInteractionTick++; controller.jumpToQueueIndex(it) },
                                onClearUpcoming = { lastInteractionTick++; controller.clearUpcomingQueue() },
                            )
                            SidePanel.LYRICS -> LyricsPanel(
                                playbackState = playbackState,
                                accent = accent,
                                onSeekTo = { ms -> lastInteractionTick++; controller.seekTo(ms) },
                            )
                            SidePanel.NONE -> Unit
                        }
                    }
                }
            }
        }

        if (showSignalPath) {
            val closeFocus = remember { FocusRequester() }
            Dialog(
                onDismissRequest = { showSignalPath = false },
                properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
                LaunchedEffect(Unit) {
                    runCatching { closeFocus.requestFocus() }
                }
                Box(
                    modifier = Modifier.fillMaxSize().background(Color(0xCC050608)),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = AmpColors.SurfaceElevated,
                        border = BorderStroke(1.5.dp, accent),
                        shadowElevation = 28.dp,
                    ) {
                        Column(
                            modifier = Modifier.padding(30.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text("Audio Signal Path", style = MaterialTheme.typography.headlineMedium, color = accent)
                            SignalPathStep("1. Source", playbackState.signalPath.sourceFormat)
                            SignalPathStep("2. Transport", playbackState.signalPath.transport)
                            SignalPathStep("3. Loudness DSP", playbackState.signalPath.loudnessGain)
                            SignalPathStep("4. Output Stage", playbackState.signalPath.outputEngine)
                            Spacer(Modifier.height(6.dp))
                            AmpPillButton(
                                label = "Close",
                                icon = Icons.Rounded.Close,
                                selected = true,
                                accentColor = accent,
                                modifier = Modifier.focusRequester(closeFocus),
                                onClick = { showSignalPath = false },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SignalPathStep(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = AmpColors.TextMuted)
        Text(value, style = MaterialTheme.typography.titleMedium, color = AmpColors.TextPrimary)
    }
}

@Composable
private fun StarRatingBar(
    rating: Int,
    accent: Color,
    onRate: (Int) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (star in 1..5) {
            var focused by remember { mutableStateOf(false) }
            val filled = star <= rating
            Surface(
                modifier = Modifier
                    .size(34.dp)
                    .onFocusChanged { focused = it.isFocused }
                    .clickable { onRate(star) }
                    .focusable(),
                shape = CircleShape,
                color = if (focused) Color(0x44FFFFFF) else Color.Transparent,
                border = if (focused) BorderStroke(1.5.dp, accent) else null,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (filled) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = "Rate $star stars",
                        tint = if (filled || focused) accent else AmpColors.TextMuted,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TransportCircleButton(
    icon: ImageVector,
    contentDescription: String,
    accent: Color,
    onClick: () -> Unit,
    primary: Boolean = false,
    active: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val size = if (primary) 56.dp else 44.dp
    val bg = when {
        focused -> Color.White
        primary -> accent
        active -> accent.copy(alpha = 0.25f)
        else -> Color(0x33FFFFFF)
    }
    val fg = when {
        focused || primary -> Color(0xFF101012)
        active -> accent
        else -> AmpColors.TextPrimary
    }

    Surface(
        modifier = Modifier
            .size(size)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .focusable(),
        shape = CircleShape,
        color = bg,
        border = if (focused) BorderStroke(2.5.dp, accent) else null,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = fg,
                modifier = Modifier.size(if (primary) 30.dp else 22.dp),
            )
        }
    }
}

@Composable
private fun QueuePanel(
    playbackState: PlaybackUiState,
    accent: Color,
    onJump: (Int) -> Unit,
    onClearUpcoming: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Up Next (${playbackState.queue.size})",
                style = MaterialTheme.typography.titleLarge,
                color = AmpColors.TextPrimary,
            )
            if (playbackState.currentIndex in 0 until playbackState.queue.lastIndex) {
                AmpPillButton(
                    label = "Clear",
                    accentColor = accent,
                    onClick = onClearUpcoming,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        LazyColumn(
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(playbackState.queue, key = { idx, t -> "${idx}_${t.ratingKey}" }) { idx, item ->
                val isCurrent = idx == playbackState.currentIndex
                var focused by remember { mutableStateOf(false) }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused }
                        .clickable { onJump(idx) }
                        .focusable(),
                    shape = RoundedCornerShape(10.dp),
                    color = when {
                        focused -> Color(0x44FFFFFF)
                        isCurrent -> accent.copy(alpha = 0.18f)
                        else -> Color.Transparent
                    },
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isCurrent) accent else AmpColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = item.grandparentTitle ?: item.parentTitle ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AmpColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsPanel(
    playbackState: PlaybackUiState,
    accent: Color,
    onSeekTo: (Long) -> Unit,
) {
    val lines = playbackState.lyrics
    val activeIdx = remember(lines, playbackState.positionMs) {
        lines.indexOfLast { it.timeMs <= playbackState.positionMs }
    }
    val listState = rememberLazyListState()

    LaunchedEffect(activeIdx) {
        if (activeIdx >= 0) {
            listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
        }
    }

    Column(Modifier.fillMaxSize().padding(22.dp)) {
        Text("Concert Lyrics", style = MaterialTheme.typography.titleLarge, color = AmpColors.TextPrimary)
        Text("Click any line to jump", style = MaterialTheme.typography.bodyMedium, color = AmpColors.TextMuted)
        Spacer(Modifier.height(12.dp))
        if (lines.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No timed lyrics available for this track.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = AmpColors.TextSecondary,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                itemsIndexed(lines, key = { idx, l -> "${idx}_${l.timeMs}" }) { idx, line ->
                    val isCurrent = idx == activeIdx
                    var focused by remember { mutableStateOf(false) }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focused = it.isFocused }
                            .clickable { onSeekTo(line.timeMs) }
                            .focusable(),
                        shape = RoundedCornerShape(10.dp),
                        color = if (focused) Color(0x33FFFFFF) else Color.Transparent,
                    ) {
                        Text(
                            text = line.text,
                            style = if (isCurrent) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            color = when {
                                focused -> Color.White
                                isCurrent -> accent
                                else -> AmpColors.TextSecondary.copy(alpha = 0.65f)
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}
