package com.amptv.plex.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.amptv.plex.audio.AudioSpectrumBus
import com.amptv.plex.audio.DynamicPalette
import com.amptv.plex.audio.PlaybackController
import com.amptv.plex.audio.PlaybackProgress
import com.amptv.plex.audio.PlaybackUiState
import com.amptv.plex.data.local.AudioOutputMode
import com.amptv.plex.data.local.CinemaTimeoutOption
import com.amptv.plex.data.local.DjMode
import com.amptv.plex.data.local.EqPreset
import com.amptv.plex.data.local.VisualizerMode
import com.amptv.plex.data.local.VuMeterTheme
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.LinerNotesBundle
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.components.MiniEqualizerBars
import com.amptv.plex.ui.components.SavePlaylistDialog
import com.amptv.plex.ui.components.ampFocusHalo
import com.amptv.plex.ui.components.formatDurationMs
import com.amptv.plex.ui.components.visualizers.HarmonicHaloStage
import com.amptv.plex.ui.components.visualizers.LiquidCinemaMeshBackdrop
import com.amptv.plex.ui.components.visualizers.MasteringVuConsole
import com.amptv.plex.ui.components.visualizers.ReferenceTurntableView
import com.amptv.plex.ui.components.visualizers.SilkAuroraCanvas
import com.amptv.plex.ui.components.visualizers.StereoOscilloscopeCanvas
import com.amptv.plex.ui.components.visualizers.StudioRtaConsole
import com.amptv.plex.ui.components.visualizers.rememberAnimatedDynamicPalette
import com.amptv.plex.ui.components.visualizers.rememberCinemaVisualClock
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sin

data class CinemaMediaHudEvent(
    val id: Long,
    val label: String,
    val subtitle: String = "",
)

private val CinemaEaseOut = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)

private sealed interface QueueFocusTarget {
    data class Row(val uid: Long) : QueueFocusTarget
    data class Remove(val uid: Long) : QueueFocusTarget
    data object SaveButton : QueueFocusTarget
    data object CloseButton : QueueFocusTarget
}

private enum class SidePanel {
    NONE,
    QUEUE,
    ALBUM_TRACKS,
    LINER_NOTES,
    TOOLS,
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NowPlayingScreen(
    playbackState: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    controller: PlaybackController,
    repository: PlexRepository,
    ambientEnabledSetting: Boolean,
    visualizerMode: VisualizerMode,
    navRailFocusRequester: FocusRequester,
    onCycleVisualizer: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenConnectModal: () -> Unit = {},
    onPlayVideoExtras: (videos: List<PlexMetadata>, startIndex: Int, artistName: String) -> Unit = { _, _, _ -> },
    hasActiveConnectOrSync: Boolean = false,
    cinemaMode: Boolean = false,
    onCinemaModeChange: (Boolean) -> Unit = {},
    cinemaTimeout: CinemaTimeoutOption = if (ambientEnabledSetting) CinemaTimeoutOption.MIN_1 else CinemaTimeoutOption.OFF,
    cinemaLyricsEnabled: Boolean = true,
    vuMeterTheme: VuMeterTheme = VuMeterTheme.ALBUM_ADAPTIVE,
    cinemaMediaHudFlow: StateFlow<CinemaMediaHudEvent?> = remember { MutableStateFlow(null) },
    onClearCinemaHud: () -> Unit = {},
    primaryFocusRequester: FocusRequester = remember { FocusRequester() },
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val sessionState by repository.sessionFlow.collectAsState(initial = null)
    val telemetry by AudioSpectrumBus.telemetry.collectAsState()
    var sidePanel by remember { mutableStateOf(SidePanel.NONE) }
    var lastSidePanel by remember { mutableStateOf(SidePanel.NONE) }
    var showSignalPath by remember { mutableStateOf(false) }
    var wasShowingSignalPath by remember { mutableStateOf(false) }
    var showSavePlaylist by remember { mutableStateOf(false) }
    var wasShowingSavePlaylist by remember { mutableStateOf(false) }
    var showFullScreenLyrics by remember { mutableStateOf(false) }
    var wasShowingLyrics by remember { mutableStateOf(false) }
    var trackVideoExtras by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var lastInteractionTick by remember { mutableIntStateOf(0) }
    val saveQueueBtnFocus = remember { FocusRequester() }

    val trackKeyForExtras = playbackState.currentTrack?.resolvedRatingKey
    LaunchedEffect(trackKeyForExtras) {
        trackVideoExtras = emptyList()
        if (!trackKeyForExtras.isNullOrBlank()) {
            trackVideoExtras = runCatching { repository.getTrackExtras(trackKeyForExtras) }.getOrDefault(emptyList())
        }
    }

    BackHandler(enabled = showFullScreenLyrics) { showFullScreenLyrics = false }
    BackHandler(enabled = showSavePlaylist) { showSavePlaylist = false }
    BackHandler(enabled = showSignalPath) { showSignalPath = false }
    BackHandler(enabled = cinemaMode) {
        onCinemaModeChange(false)
        lastInteractionTick++
    }
    BackHandler(enabled = sidePanel != SidePanel.NONE) {
        sidePanel = SidePanel.NONE
    }

    // Configurable idle timeout -> smooth Cinema Mode entry
    LaunchedEffect(cinemaTimeout, playbackState.isPlaying, lastInteractionTick, cinemaMode, showSignalPath, showFullScreenLyrics, showSavePlaylist) {
        if (cinemaTimeout != CinemaTimeoutOption.OFF &&
            playbackState.isPlaying &&
            !cinemaMode &&
            !showSignalPath &&
            !showFullScreenLyrics &&
            !showSavePlaylist
        ) {
            delay(cinemaTimeout.delayMs)
            onCinemaModeChange(true)
        }
    }

    val animatedPalette = rememberAnimatedDynamicPalette(playbackState.palette)
    val accent = animatedPalette.accent
    val visualClock = rememberCinemaVisualClock(isPlaying = playbackState.isPlaying, active = true)

    val cinemaProgress by animateFloatAsState(
        targetValue = if (cinemaMode) 1f else 0f,
        animationSpec = tween(durationMillis = 750, easing = CinemaEaseOut),
        label = "cinemaProgress",
    )
    val consoleStartInset by animateDpAsState(
        targetValue = if (cinemaMode) 0.dp else 80.dp,
        animationSpec = tween(durationMillis = 750, easing = CinemaEaseOut),
        label = "consoleStartInset",
    )

    val track = playbackState.currentTrack
    val drawerOpen = sidePanel != SidePanel.NONE
    val playPauseFocus = primaryFocusRequester
    val cinemaExitFocus = remember { FocusRequester() }
    val drawerFocus = remember { FocusRequester() }
    val audioBadgeFocus = remember { FocusRequester() }
    val queuePillFocus = remember { FocusRequester() }
    val albumTracksPillFocus = remember { FocusRequester() }
    val gatefoldPillFocus = remember { FocusRequester() }
    val toolsPillFocus = remember { FocusRequester() }
    val lyricsPillFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos {}
        if (!cinemaMode) runCatching { playPauseFocus.requestFocus() }
    }
    LaunchedEffect(cinemaMode) {
        withFrameNanos {}
        if (cinemaMode) {
            runCatching { cinemaExitFocus.requestFocus() }
        } else {
            runCatching { playPauseFocus.requestFocus() }
        }
    }
    LaunchedEffect(sidePanel) {
        if (sidePanel != SidePanel.NONE) {
            lastSidePanel = sidePanel
            withFrameNanos {}
            runCatching { drawerFocus.requestFocus() }
        } else if (lastSidePanel != SidePanel.NONE) {
            val restore = when (lastSidePanel) {
                SidePanel.QUEUE -> queuePillFocus
                SidePanel.ALBUM_TRACKS -> albumTracksPillFocus
                SidePanel.LINER_NOTES -> gatefoldPillFocus
                SidePanel.TOOLS -> toolsPillFocus
                SidePanel.NONE -> playPauseFocus
            }
            lastSidePanel = SidePanel.NONE
            withFrameNanos {}
            runCatching { restore.requestFocus() }
        }
    }
    LaunchedEffect(showFullScreenLyrics) {
        if (wasShowingLyrics && !showFullScreenLyrics) {
            withFrameNanos {}
            runCatching { lyricsPillFocus.requestFocus() }
        }
        wasShowingLyrics = showFullScreenLyrics
    }
    LaunchedEffect(showSignalPath) {
        if (wasShowingSignalPath && !showSignalPath) {
            withFrameNanos {}
            runCatching { audioBadgeFocus.requestFocus() }
        }
        wasShowingSignalPath = showSignalPath
    }
    LaunchedEffect(showSavePlaylist) {
        if (wasShowingSavePlaylist && !showSavePlaylist) {
            withFrameNanos {}
            runCatching { if (sidePanel == SidePanel.QUEUE) saveQueueBtnFocus.requestFocus() else playPauseFocus.requestFocus() }
        }
        wasShowingSavePlaylist = showSavePlaylist
    }

    // Living-room Cinema Clock + HUD auto-dismiss
    var clockText by remember { mutableStateOf("") }
    LaunchedEffect(cinemaMode) {
        if (!cinemaMode) return@LaunchedEffect
        val fmt = SimpleDateFormat("h:mm", Locale.getDefault())
        while (true) {
            clockText = fmt.format(Date())
            delay(15_000L)
        }
    }
    val hudEvent by cinemaMediaHudFlow.collectAsState()
    LaunchedEffect(hudEvent?.id) {
        if (hudEvent != null) {
            delay(2_400L)
            onClearCinemaHud()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Layer 0: Full-bleed 960x540dp living liquid mesh (zero resize, zero duplicate AsyncImage!)
        LiquidCinemaMeshBackdrop(
            palette = animatedPalette,
            clock = visualClock,
            cinemaBoost = cinemaProgress,
            modifier = Modifier.fillMaxSize(),
        )

        if (track == null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(start = consoleStartInset),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Pick an album, artist, playlist, or station to start listening.",
                    style = MaterialTheme.typography.headlineMedium,
                    color = AmpColors.TextSecondary,
                )
            }
            return@Box
        }

        // Layer 1: Full-bleed Silk Aurora backdrop when AURORA mode is active in Cinema or Console
        if (visualizerMode == VisualizerMode.AURORA) {
            SilkAuroraCanvas(
                clock = visualClock,
                palette = animatedPalette,
                isCinema = cinemaMode || cinemaProgress > 0.35f,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = if (drawerOpen && cinemaProgress < 0.05f) 0.42f else (0.58f + cinemaProgress * 0.42f)
                    },
            )
        }

        // Layer 2: Interactive Studio Console (fades & glides smoothly out in Cinema Mode — zero unmount!)
        val leftStageWidth = if (drawerOpen) 168.dp else 300.dp
        val artSize = when {
            drawerOpen -> 140.dp
            visualizerMode == VisualizerMode.VINYL -> 204.dp
            visualizerMode == VisualizerMode.HALO -> 136.dp
            visualizerMode == VisualizerMode.OFF -> 208.dp
            else -> 186.dp
        }
        val consoleInteractive = !cinemaMode && !showFullScreenLyrics

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = consoleStartInset)
                .graphicsLayer {
                    val fadeT = (1f - (cinemaProgress / 0.45f)).coerceIn(0f, 1f)
                    alpha = fadeT
                    translationY = cinemaProgress * 22.dp.toPx()
                }
                .then(
                    if (!consoleInteractive) {
                        Modifier.focusProperties {
                            canFocus = false
                            enter = { FocusRequester.Cancel }
                        }
                    } else Modifier
                )
                .focusGroup()
                .padding(horizontal = if (drawerOpen) 18.dp else 24.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(if (drawerOpen) 14.dp else 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // LEFT STAGE: Artwork / Turntable / Halo + Studio Visualizer + Telemetry
            Column(
                modifier = Modifier
                    .width(leftStageWidth)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                when {
                    visualizerMode == VisualizerMode.VINYL && !drawerOpen -> {
                        ReferenceTurntableView(
                            artworkUrl = playbackState.artworkUrl,
                            title = track.title,
                            isPlaying = playbackState.isPlaying,
                            progressFlow = progressFlow,
                            clock = visualClock,
                            palette = animatedPalette,
                            size = artSize,
                        )
                    }
                    visualizerMode == VisualizerMode.HALO && !drawerOpen -> {
                        HarmonicHaloStage(
                            artworkUrl = playbackState.artworkUrl,
                            title = track.title,
                            clock = visualClock,
                            palette = animatedPalette,
                            stageSize = 248.dp,
                            artSize = artSize,
                        )
                    }
                    else -> {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            shadowElevation = 24.dp,
                            border = BorderStroke(1.dp, Color(0x38FFFFFF)),
                        ) {
                            AsyncImage(
                                model = playbackState.artworkUrl,
                                contentDescription = track.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(artSize),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                when (visualizerMode) {
                    VisualizerMode.VU_METERS -> {
                        MasteringVuConsole(
                            clock = visualClock,
                            palette = animatedPalette,
                            vuTheme = vuMeterTheme,
                            isCinema = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (drawerOpen) 66.dp else 94.dp),
                        )
                    }
                    VisualizerMode.SPECTRUM -> {
                        StudioRtaConsole(
                            clock = visualClock,
                            palette = animatedPalette,
                            barCount = if (drawerOpen) 36 else 64,
                            isCinema = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (drawerOpen) 58.dp else 82.dp),
                        )
                    }
                    VisualizerMode.WAVEFORM -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0x88080A10),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
                        ) {
                            StereoOscilloscopeCanvas(
                                clock = visualClock,
                                palette = animatedPalette,
                                isCinema = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(if (drawerOpen) 56.dp else 78.dp)
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                    }
                    else -> Unit
                }

                if (!drawerOpen) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0x88090B12),
                        border = BorderStroke(1.dp, AmpColors.DividerSubtle),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = playbackState.signalPath.sourceFormat,
                                style = MaterialTheme.typography.labelMedium,
                                color = accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${playbackState.signalPath.transport} • ${playbackState.signalPath.loudnessGain}",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmpColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // RIGHT STUDIO CONSOLE: Metadata, Seek, Transport, 2-Row Action Grid
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when (ev.key) {
                            Key.DirectionLeft -> {
                                val moved = runCatching { focusManager.moveFocus(FocusDirection.Left) }.getOrDefault(false)
                                if (moved) true else runCatching { navRailFocusRequester.requestFocus(); true }.getOrDefault(false)
                            }
                            Key.DirectionRight -> if (drawerOpen) {
                                val moved = runCatching { focusManager.moveFocus(FocusDirection.Right) }.getOrDefault(false)
                                if (moved) true else runCatching { drawerFocus.requestFocus(); true }.getOrDefault(false)
                            } else false
                            else -> false
                        }
                    },
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (playbackState.audioBadge.isNotBlank()) {
                        var badgeFocused by remember { mutableStateOf(false) }
                        Surface(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .focusRequester(audioBadgeFocus)
                                .focusProperties { left = navRailFocusRequester }
                                .ampFocusHalo(focused = badgeFocused, accentColor = accent, cornerRadius = 999.dp)
                                .onFocusChanged { badgeFocused = it.isFocused }
                                .clickable {
                                    lastInteractionTick++
                                    showSignalPath = true
                                },
                            shape = RoundedCornerShape(999.dp),
                            color = if (badgeFocused) accent else accent.copy(alpha = 0.22f),
                            border = if (badgeFocused) null else BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                        ) {
                            val outMode = sessionState?.audioOutputMode ?: AudioOutputMode.PCM_DIRECT
                            val pureOn = sessionState?.pureDirectEnabled == true
                            val anyDspOn = !pureOn && outMode == AudioOutputMode.PCM_DIRECT && (
                                (sessionState?.eqPreset ?: EqPreset.FLAT) != EqPreset.FLAT ||
                                    sessionState?.loudnessLevelingEnabled == true ||
                                    kotlin.math.abs(sessionState?.replayGainPreampDb ?: 0f) > 0.05f ||
                                    kotlin.math.abs(sessionState?.stereoBalance ?: 0f) > 0.05f ||
                                    sessionState?.monoDownmixEnabled == true
                                )
                            val badgePrefix = when {
                                outMode == AudioOutputMode.DOLBY_BITSTREAM && telemetry.isActualBitstream -> "DOLBY"
                                outMode == AudioOutputMode.DOLBY_BITSTREAM && telemetry.audioTrackEncoding != 0 -> "PCM FALLBACK"
                                outMode == AudioOutputMode.DOLBY_BITSTREAM -> "DOLBY"
                                outMode == AudioOutputMode.HW_OFFLOAD && telemetry.isActualOffload -> "HW OFFLOAD"
                                outMode == AudioOutputMode.HW_OFFLOAD -> "PCM"
                                pureOn -> "PURE DIRECT"
                                anyDspOn -> "DSP"
                                else -> "PCM"
                            }
                            Text(
                                text = if (drawerOpen) {
                                    playbackState.audioBadge
                                } else {
                                    "$badgePrefix • ${playbackState.audioBadge}"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (badgeFocused) Color(0xFF101012) else AmpColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    AmpPillButton(
                        label = if (drawerOpen) "Notes" else "Gatefold",
                        icon = Icons.AutoMirrored.Rounded.MenuBook,
                        compact = true,
                        selected = sidePanel == SidePanel.LINER_NOTES,
                        accentColor = accent,
                        modifier = Modifier.focusRequester(gatefoldPillFocus),
                        onClick = {
                            lastInteractionTick++
                            sidePanel = if (sidePanel == SidePanel.LINER_NOTES) SidePanel.NONE else SidePanel.LINER_NOTES
                        },
                    )
                    AmpPillButton(
                        label = "Cinema",
                        icon = Icons.Rounded.AutoAwesome,
                        compact = true,
                        selected = false,
                        accentColor = accent,
                        onClick = {
                            sidePanel = SidePanel.NONE
                            lastInteractionTick++
                            onCinemaModeChange(true)
                        },
                    )
                    if (!drawerOpen) {
                        val toolBadges = buildList {
                            if (kotlin.math.abs(playbackState.playbackSpeed - 1.0f) > 0.02f) {
                                add("%.2f".format(playbackState.playbackSpeed).trimEnd('0').trimEnd('.') + "×")
                            }
                            if (playbackState.abLoopStartMs != null && playbackState.abLoopEndMs != null) {
                                add("A–B")
                            }
                            playbackState.sleepTimerRemainingSec?.let { add("${(it + 59) / 60}m") }
                        }
                        if (toolBadges.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = accent.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                            ) {
                                Text(
                                    text = toolBadges.joinToString(" • "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))

                Text(
                    text = track.title,
                    style = if (drawerOpen) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge,
                    color = AmpColors.TextPrimary,
                    maxLines = if (drawerOpen) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))

                val artistName = track.grandparentTitle ?: track.parentTitle ?: ""
                val artistKey = track.grandparentRatingKey
                if (!artistKey.isNullOrBlank() && artistName.isNotBlank()) {
                    MetadataJumpLink(
                        label = artistName,
                        icon = Icons.Rounded.Person,
                        textColor = accent,
                        accent = accent,
                        isHeadline = !drawerOpen,
                        navRailFocusRequester = navRailFocusRequester,
                        onClick = { onOpenArtist(artistKey) },
                    )
                } else if (artistName.isNotBlank()) {
                    Text(
                        text = artistName,
                        style = MaterialTheme.typography.titleLarge,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val albumTitle = listOfNotNull(track.parentTitle, track.year?.toString()).joinToString(" • ")
                val albumKey = track.parentRatingKey
                if (!albumKey.isNullOrBlank() && albumTitle.isNotBlank()) {
                    MetadataJumpLink(
                        label = albumTitle,
                        icon = Icons.Rounded.Album,
                        textColor = AmpColors.TextSecondary,
                        accent = accent,
                        isHeadline = false,
                        navRailFocusRequester = navRailFocusRequester,
                        onClick = { onOpenAlbum(albumKey) },
                    )
                } else if (albumTitle.isNotBlank()) {
                    Text(
                        text = albumTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = AmpColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.height(6.dp))
                StarRatingBar(
                    rating = playbackState.currentStarRating,
                    accent = accent,
                    navRailFocusRequester = navRailFocusRequester,
                    onRate = { stars ->
                        lastInteractionTick++
                        val next = if (stars == playbackState.currentStarRating) 0 else stars
                        controller.rateCurrentTrack(next)
                    },
                )

                Spacer(Modifier.height(10.dp))
                NowPlayingSeekBar(
                    progressFlow = progressFlow,
                    accent = accent,
                    navRailFocusRequester = navRailFocusRequester,
                    abLoopStartMs = playbackState.abLoopStartMs,
                    abLoopEndMs = playbackState.abLoopEndMs,
                    bookmarkMs = playbackState.activeBookmarkMs,
                    onSeekBy = { ms -> lastInteractionTick++; controller.seekBy(ms) },
                )
                Spacer(Modifier.height(10.dp))

                val nextTrack = playbackState.nextTrack
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TransportCircleButton(
                        icon = Icons.Rounded.Shuffle,
                        contentDescription = "Shuffle",
                        active = playbackState.shuffleEnabled,
                        accent = accent,
                        modifier = Modifier.focusProperties { left = navRailFocusRequester },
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
                        modifier = Modifier.focusRequester(playPauseFocus),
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

                    if (nextTrack != null && !drawerOpen) {
                        var nextUpFocused by remember { mutableStateOf(false) }
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .onFocusChanged { nextUpFocused = it.isFocused }
                                .clickable {
                                    lastInteractionTick++
                                    sidePanel = SidePanel.QUEUE
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = if (nextUpFocused) accent.copy(alpha = 0.22f) else Color(0x440B0D14),
                            border = BorderStroke(1.dp, if (nextUpFocused) accent else AmpColors.DividerSubtle),
                        ) {
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                Text(
                                    text = if (playbackState.shuffleEnabled) "NEXT UP (SHUFFLED)" else "NEXT UP",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent.copy(alpha = 0.9f),
                                )
                                Text(
                                    text = nextTrack.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (nextUpFocused) Color.White else AmpColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                val toolsActive = kotlin.math.abs(playbackState.playbackSpeed - 1.0f) > 0.02f ||
                    playbackState.abLoopStartMs != null ||
                    playbackState.sleepTimerRemainingSec != null ||
                    playbackState.activeBookmarkMs != null ||
                    trackVideoExtras.isNotEmpty()

                // Exact 2-Row x 4-Pill Studio Action Grid: zero wrapping or clipping even with drawer open
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(if (drawerOpen) 6.dp else 8.dp)) {
                        AmpPillButton(
                            label = if (drawerOpen) "Viz" else visualizerMode.label,
                            icon = Icons.Rounded.GraphicEq,
                            compact = true,
                            selected = visualizerMode != VisualizerMode.OFF,
                            accentColor = accent,
                            modifier = Modifier.focusProperties { left = navRailFocusRequester },
                            onClick = { lastInteractionTick++; onCycleVisualizer() },
                        )
                        AmpPillButton(
                            label = if (drawerOpen) "DJ" else playbackState.djMode.label,
                            icon = Icons.Rounded.SmartToy,
                            compact = true,
                            selected = playbackState.djMode != DjMode.OFF,
                            accentColor = accent,
                            onClick = { lastInteractionTick++; controller.cycleDjMode() },
                        )
                        AmpPillButton(
                            label = if (drawerOpen) "Queue" else "Up Next",
                            icon = Icons.AutoMirrored.Rounded.QueueMusic,
                            compact = true,
                            selected = sidePanel == SidePanel.QUEUE,
                            accentColor = accent,
                            modifier = Modifier.focusRequester(queuePillFocus),
                            onClick = {
                                lastInteractionTick++
                                sidePanel = if (sidePanel == SidePanel.QUEUE) SidePanel.NONE else SidePanel.QUEUE
                            },
                        )
                        AmpPillButton(
                            label = "Lyrics",
                            icon = Icons.Rounded.Lyrics,
                            compact = true,
                            selected = showFullScreenLyrics,
                            accentColor = accent,
                            modifier = Modifier.focusRequester(lyricsPillFocus),
                            onClick = {
                                lastInteractionTick++
                                showFullScreenLyrics = true
                            },
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(if (drawerOpen) 6.dp else 8.dp)) {
                        AmpPillButton(
                            label = if (drawerOpen) "Album" else "Album Tracks",
                            icon = Icons.Rounded.LibraryMusic,
                            compact = true,
                            selected = sidePanel == SidePanel.ALBUM_TRACKS,
                            accentColor = accent,
                            modifier = Modifier
                                .focusRequester(albumTracksPillFocus)
                                .focusProperties { left = navRailFocusRequester },
                            onClick = {
                                lastInteractionTick++
                                sidePanel = if (sidePanel == SidePanel.ALBUM_TRACKS) SidePanel.NONE else SidePanel.ALBUM_TRACKS
                            },
                        )
                        AmpPillButton(
                            label = if (drawerOpen) "Radio" else "Track Radio",
                            icon = Icons.Rounded.Radio,
                            compact = true,
                            accentColor = accent,
                            onClick = { lastInteractionTick++; controller.startTrackRadio() },
                        )
                        AmpPillButton(
                            label = if (drawerOpen) "Cast" else "Connect",
                            icon = Icons.Rounded.Cast,
                            compact = true,
                            selected = hasActiveConnectOrSync,
                            accentColor = accent,
                            onClick = {
                                lastInteractionTick++
                                onOpenConnectModal()
                            },
                        )
                        AmpPillButton(
                            label = "Tools",
                            icon = Icons.Rounded.Tune,
                            compact = true,
                            selected = sidePanel == SidePanel.TOOLS || toolsActive,
                            accentColor = accent,
                            modifier = Modifier.focusRequester(toolsPillFocus),
                            onClick = {
                                lastInteractionTick++
                                sidePanel = if (sidePanel == SidePanel.TOOLS) SidePanel.NONE else SidePanel.TOOLS
                            },
                        )
                    }
                }
            }

            // RIGHT DRAWER: Queue / Album Tracks / Gatefold Liner Notes / Tools
            if (drawerOpen) {
                Surface(
                    modifier = Modifier
                        .width(if (sidePanel == SidePanel.LINER_NOTES) 280.dp else 272.dp)
                        .fillMaxHeight()
                        .focusGroup()
                        .onKeyEvent { ev ->
                            if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                            when (ev.key) {
                                Key.DirectionLeft -> {
                                    val moved = runCatching { focusManager.moveFocus(FocusDirection.Left) }.getOrDefault(false)
                                    if (moved) true else runCatching { playPauseFocus.requestFocus(); true }.getOrDefault(false)
                                }
                                Key.DirectionRight -> {
                                    runCatching { focusManager.moveFocus(FocusDirection.Right) }
                                    true // move right inside drawer if possible, otherwise trap right edge
                                }
                                else -> false
                            }
                        },
                    shape = RoundedCornerShape(20.dp),
                    color = Color(0xB8080A10),
                    border = BorderStroke(1.dp, AmpColors.Divider),
                ) {
                    when (sidePanel) {
                        SidePanel.QUEUE -> QueuePanel(
                            playbackState = playbackState,
                            repository = repository,
                            accent = accent,
                            initialFocus = drawerFocus,
                            saveBtnFocus = saveQueueBtnFocus,
                            onJump = { lastInteractionTick++; controller.jumpToQueueIndex(it) },
                            onRemove = { lastInteractionTick++; controller.removeFromQueue(it) },
                            onMoveItem = { from, to ->
                                lastInteractionTick++
                                controller.moveQueueItem(from, to)
                            },
                            onClearUpcoming = { lastInteractionTick++; controller.clearUpcomingQueue() },
                            onSavePlaylist = { lastInteractionTick++; showSavePlaylist = true },
                            onClose = { sidePanel = SidePanel.NONE },
                        )
                        SidePanel.ALBUM_TRACKS -> AlbumTracksDrawer(
                            albumRatingKey = track.parentRatingKey,
                            albumTitle = track.parentTitle ?: "Album",
                            currentTrackKey = track.resolvedRatingKey,
                            isPlaying = playbackState.isPlaying,
                            repository = repository,
                            accent = accent,
                            initialFocus = drawerFocus,
                            onPlayFromIndex = { tracks, idx ->
                                lastInteractionTick++
                                controller.playTracks(tracks, idx, false)
                            },
                            onClose = { sidePanel = SidePanel.NONE },
                        )
                        SidePanel.LINER_NOTES -> LinerNotesPanel(
                            track = track,
                            sectionId = sessionState?.musicSectionId,
                            repository = repository,
                            accent = accent,
                            initialFocus = drawerFocus,
                            onOpenAlbum = onOpenAlbum,
                            onClose = { sidePanel = SidePanel.NONE },
                        )
                        SidePanel.TOOLS -> ToolsSidePanel(
                            playbackState = playbackState,
                            ambientEnabledSetting = cinemaTimeout != CinemaTimeoutOption.OFF,
                            vuMeterTheme = vuMeterTheme,
                            cinemaLyricsEnabled = cinemaLyricsEnabled,
                            videoExtras = trackVideoExtras,
                            accent = accent,
                            initialFocus = drawerFocus,
                            onSetSpeed = { spd -> lastInteractionTick++; controller.setPlaybackSpeed(spd) },
                            onToggleAbLoop = { lastInteractionTick++; controller.toggleAbLoopPoint() },
                            onClearAbLoop = { lastInteractionTick++; controller.clearAbLoop() },
                            onSetSleepMinutes = { mins -> lastInteractionTick++; controller.setSleepTimerMinutes(mins) },
                            onDropBookmark = { lastInteractionTick++; controller.dropManualBookmark() },
                            onJumpBookmark = { lastInteractionTick++; controller.jumpToBookmark() },
                            onClearBookmark = { lastInteractionTick++; controller.clearCurrentBookmark() },
                            onCycleVuTheme = { scope.launch { repository.setVuMeterTheme(vuMeterTheme.next()) } },
                            onToggleCinemaLyrics = { scope.launch { repository.setCinemaLyricsEnabled(!cinemaLyricsEnabled) } },
                            onWatchVideo = {
                                if (trackVideoExtras.isNotEmpty()) {
                                    onPlayVideoExtras(
                                        trackVideoExtras,
                                        0,
                                        track.grandparentTitle ?: track.parentTitle ?: "Artist",
                                    )
                                }
                            },
                            onEnterAmbient = {
                                sidePanel = SidePanel.NONE
                                onCinemaModeChange(true)
                            },
                            onClose = { sidePanel = SidePanel.NONE },
                        )
                        SidePanel.NONE -> Unit
                    }
                }
            }
        }

        // Layer 3: Full-Bleed Cinema Screensaver Overlay (unified tree, Lissajous orbit, clock, lyrics, Up Next, HUD)
        if (cinemaProgress > 0.01f) {
            val orbitModifier = Modifier.graphicsLayer {
                visualClock.frameTick.longValue
                val t = visualClock.orbitTimeSec
                translationX = sin(t * 0.057f) * 20f * density * cinemaProgress
                translationY = sin(t * 0.0806f + 1.0472f) * 12f * density * cinemaProgress
                alpha = ((cinemaProgress - 0.18f) / 0.82f).coerceIn(0f, 1f)
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (cinemaMode) {
                            Modifier
                                .focusRequester(cinemaExitFocus)
                                .focusable()
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    // Media keys stay handled by Activity without exiting Cinema Mode!
                                    when (ev.key) {
                                        Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause,
                                        Key.MediaNext, Key.MediaPrevious, Key.MediaFastForward,
                                        Key.MediaRewind, Key.VolumeUp, Key.VolumeDown, Key.VolumeMute -> false
                                        else -> {
                                            onCinemaModeChange(false)
                                            lastInteractionTick++
                                            true
                                        }
                                    }
                                }
                                .clickable {
                                    onCinemaModeChange(false)
                                    lastInteractionTick++
                                }
                        } else {
                            Modifier
                        }
                    )
                    .padding(horizontal = 44.dp, vertical = 28.dp),
            ) {
                // Top-right minimalist tabular living-room clock (counter-phase Lissajous offset)
                if (clockText.isNotEmpty()) {
                    Text(
                        text = clockText,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontFeatureSettings = "tnum",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Light,
                        ),
                        color = AmpColors.TextPrimary.copy(alpha = 0.72f),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .graphicsLayer {
                                visualClock.frameTick.longValue
                                val t = visualClock.orbitTimeSec
                                translationX = -sin(t * 0.057f) * 12f * density * cinemaProgress
                                translationY = -sin(t * 0.0806f + 1.0472f) * 7f * density * cinemaProgress
                                alpha = ((cinemaProgress - 0.30f) / 0.70f).coerceIn(0f, 1f)
                            },
                    )
                }

                // Cinema Stage Composition tailored to each winning visualizer
                when (visualizerMode) {
                    VisualizerMode.HALO -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(orbitModifier),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            HarmonicHaloStage(
                                artworkUrl = playbackState.artworkUrl,
                                title = track.title,
                                clock = visualClock,
                                palette = animatedPalette,
                                stageSize = 310.dp,
                                artSize = 172.dp,
                            )
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.headlineLarge,
                                color = AmpColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = listOfNotNull(track.grandparentTitle ?: track.parentTitle, track.parentTitle?.takeIf { it != track.grandparentTitle }).joinToString(" • "),
                                style = MaterialTheme.typography.titleLarge,
                                color = accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (cinemaLyricsEnabled) {
                                Spacer(Modifier.height(8.dp))
                                CinemaLyricGlide(playbackState = playbackState, progressFlow = progressFlow, accent = accent)
                            }
                            Spacer(Modifier.height(12.dp))
                            AmbientProgressBar(progressFlow = progressFlow, accent = accent, widthFraction = 0.56f)
                        }
                    }
                    VisualizerMode.VU_METERS, VisualizerMode.SPECTRUM -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(orbitModifier),
                            verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (visualizerMode == VisualizerMode.VU_METERS) {
                                MasteringVuConsole(
                                    clock = visualClock,
                                    palette = animatedPalette,
                                    vuTheme = vuMeterTheme,
                                    isCinema = true,
                                    modifier = Modifier
                                        .fillMaxWidth(0.90f)
                                        .height(250.dp),
                                )
                            } else {
                                StudioRtaConsole(
                                    clock = visualClock,
                                    palette = animatedPalette,
                                    barCount = 64,
                                    isCinema = true,
                                    modifier = Modifier
                                        .fillMaxWidth(0.92f)
                                        .height(246.dp),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(0.90f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(22.dp),
                            ) {
                                AsyncImage(
                                    model = playbackState.artworkUrl,
                                    contentDescription = track.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(92.dp)
                                        .clip(RoundedCornerShape(14.dp)),
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.headlineLarge,
                                        color = AmpColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = listOfNotNull(track.grandparentTitle, track.parentTitle, track.year?.toString()).joinToString(" • "),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = accent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    AmbientProgressBar(progressFlow = progressFlow, accent = accent, widthFraction = 1f)
                                }
                            }
                        }
                    }
                    else -> {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(orbitModifier),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(40.dp),
                        ) {
                            if (visualizerMode == VisualizerMode.VINYL) {
                                ReferenceTurntableView(
                                    artworkUrl = playbackState.artworkUrl,
                                    title = track.title,
                                    isPlaying = playbackState.isPlaying,
                                    progressFlow = progressFlow,
                                    clock = visualClock,
                                    palette = animatedPalette,
                                    size = 264.dp,
                                )
                            } else {
                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    shadowElevation = 28.dp,
                                    border = BorderStroke(1.dp, Color(0x36FFFFFF)),
                                ) {
                                    AsyncImage(
                                        model = playbackState.artworkUrl,
                                        contentDescription = track.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(294.dp),
                                    )
                                }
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
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = listOfNotNull(track.parentTitle, track.year?.toString()).joinToString(" • "),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = AmpColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (visualizerMode == VisualizerMode.WAVEFORM) {
                                    Spacer(Modifier.height(16.dp))
                                    StereoOscilloscopeCanvas(
                                        clock = visualClock,
                                        palette = animatedPalette,
                                        isCinema = true,
                                        modifier = Modifier
                                            .fillMaxWidth(0.92f)
                                            .height(104.dp),
                                    )
                                }
                                if (cinemaLyricsEnabled) {
                                    Spacer(Modifier.height(14.dp))
                                    CinemaLyricGlide(playbackState = playbackState, progressFlow = progressFlow, accent = accent)
                                }
                                Spacer(Modifier.height(16.dp))
                                AmbientProgressBar(progressFlow = progressFlow, accent = accent, widthFraction = 0.88f)
                            }
                        }
                    }
                }

                // Final-15-second subtle "Up Next" ghost preview pill
                CinemaUpNextPill(
                    cinemaMode = cinemaMode,
                    playbackState = playbackState,
                    progressFlow = progressFlow,
                    accent = accent,
                    modifier = Modifier.align(Alignment.BottomEnd),
                )

                // Floating Apple-TV-style media-key HUD toast (does NOT exit Cinema Mode!)
                AnimatedVisibility(
                    visible = cinemaMode && hudEvent != null,
                    enter = fadeIn(tween(180)) + slideInVertically { it / 2 },
                    exit = fadeOut(tween(260)) + slideOutVertically { it / 2 },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp),
                ) {
                    val ev = hudEvent
                    if (ev != null) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xD80A0C12),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
                            shadowElevation = 18.dp,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                                Text(ev.label, style = MaterialTheme.typography.titleMedium, color = AmpColors.TextPrimary)
                                if (ev.subtitle.isNotBlank()) {
                                    Text("• ${ev.subtitle}", style = MaterialTheme.typography.bodyMedium, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showFullScreenLyrics) {
            FullScreenLyricsOverlay(
                playbackState = playbackState,
                progressFlow = progressFlow,
                controller = controller,
                onDismiss = { showFullScreenLyrics = false },
            )
        }

        if (showSignalPath) {
            val closeFocus = remember { FocusRequester() }
            Dialog(
                onDismissRequest = { showSignalPath = false },
                properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
                LaunchedEffect(Unit) {
                    withFrameNanos {}
                    delay(30L)
                    runCatching { closeFocus.requestFocus() }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xCC050608)),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        modifier = Modifier.width(660.dp),
                        shape = RoundedCornerShape(24.dp),
                        color = AmpColors.SurfaceElevated,
                        border = BorderStroke(1.5.dp, accent),
                        shadowElevation = 28.dp,
                    ) {
                        Column(
                            modifier = Modifier.padding(28.dp),
                            verticalArrangement = Arrangement.spacedBy(11.dp),
                        ) {
                            val sess = sessionState
                            val outputMode = sess?.audioOutputMode ?: AudioOutputMode.PCM_DIRECT
                            val nonPcm = outputMode != AudioOutputMode.PCM_DIRECT
                            val directOn = sess?.pureDirectEnabled == true
                            val dspBypassed = directOn || nonPcm
                            val crossfadeOpt = sess?.crossfadeOption ?: com.amptv.plex.data.local.CrossfadeOption.OFF
                            val preampDb = sess?.replayGainPreampDb ?: 0f
                            val bal = sess?.stereoBalance ?: 0f
                            val monoOn = sess?.monoDownmixEnabled == true
                            val eqPreset = sess?.eqPreset ?: EqPreset.FLAT

                            fun applySignalDspAction(
                                featureName: String,
                                autoDisablePureDirect: Boolean,
                                block: suspend () -> Unit,
                            ) {
                                if (nonPcm) {
                                    controller.showToast("Switch Output Mode to PCM to use EQ & DSP")
                                    return
                                }
                                scope.launch {
                                    if (autoDisablePureDirect && directOn) {
                                        repository.setPureDirect(false)
                                        controller.showToast("Pure Direct turned OFF to apply $featureName")
                                    }
                                    block()
                                }
                            }

                            Text("Audio Signal Path & Live DSP", style = MaterialTheme.typography.headlineMedium, color = accent)
                            SignalPathStep("1. Source", playbackState.signalPath.sourceFormat)
                            SignalPathStep("2. Transport", playbackState.signalPath.transport)
                            SignalPathStep("3. Parametric EQ & Loudness", "${telemetry.eqLabel} • ${playbackState.signalPath.loudnessGain}")
                            SignalPathStep("4. Decoder & Output", playbackState.signalPath.outputEngine)
                            val hdmiSummary = buildString {
                                append(if (telemetry.hdmiAc3Supported) "AC-3 ✓" else "AC-3 ✗")
                                append(" • ")
                                append(if (telemetry.hdmiEac3Supported) "E-AC-3 ✓" else "E-AC-3 ✗")
                                if (telemetry.hdmiDtsSupported) append(" • DTS ✓")
                                append(" • ${telemetry.hdmiMaxChannels}ch max")
                            }
                            SignalPathStep("5. TV HDMI Capabilities", hdmiSummary)

                            val outputWarn = telemetry.outputModeWarning
                            if (!outputWarn.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = AmpColors.ErrorSoft.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, AmpColors.ErrorSoft.copy(alpha = 0.55f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = outputWarn,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AmpColors.ErrorSoft,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    )
                                }
                            }

                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AmpPillButton(
                                    label = "Output: ${outputMode.shortLabel}",
                                    icon = Icons.Rounded.HighQuality,
                                    compact = true,
                                    selected = nonPcm,
                                    accentColor = accent,
                                    onClick = { scope.launch { repository.setAudioOutputMode(outputMode.next()) } },
                                )
                                AmpPillButton(
                                    label = "Pure Direct: ${if (directOn) "ON" else "OFF"}",
                                    icon = Icons.Rounded.HighQuality,
                                    compact = true,
                                    selected = directOn && !nonPcm,
                                    accentColor = accent,
                                    onClick = { scope.launch { repository.setPureDirect(!directOn) } },
                                )
                                AmpPillButton(
                                    label = "Fade: ${crossfadeOpt.label}",
                                    icon = Icons.Rounded.Tune,
                                    compact = true,
                                    selected = crossfadeOpt != com.amptv.plex.data.local.CrossfadeOption.OFF && !dspBypassed,
                                    accentColor = accent,
                                    onClick = {
                                        val nextFade = crossfadeOpt.next()
                                        applySignalDspAction(
                                            "Crossfade",
                                            autoDisablePureDirect = nextFade != com.amptv.plex.data.local.CrossfadeOption.OFF,
                                        ) {
                                            repository.setCrossfadeOption(nextFade)
                                        }
                                    },
                                )
                                val cyclePresets = listOf(
                                    EqPreset.FLAT,
                                    EqPreset.LATE_NIGHT,
                                    EqPreset.WARM_VINYL,
                                    EqPreset.ACOUSTIC,
                                    EqPreset.BASS_LIFT,
                                )
                                val curIdx = cyclePresets.indexOf(eqPreset)
                                val nextEq = if (curIdx < 0) EqPreset.FLAT else cyclePresets[(curIdx + 1) % cyclePresets.size]
                                AmpPillButton(
                                    label = "EQ: ${eqPreset.label}",
                                    icon = Icons.Rounded.Equalizer,
                                    compact = true,
                                    selected = !dspBypassed && eqPreset != EqPreset.FLAT,
                                    accentColor = accent,
                                    onClick = {
                                        applySignalDspAction(
                                            nextEq.label,
                                            autoDisablePureDirect = nextEq != EqPreset.FLAT,
                                        ) {
                                            repository.setEqPreset(nextEq)
                                        }
                                    },
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AmpPillButton(
                                    label = "Preamp -",
                                    compact = true,
                                    accentColor = accent,
                                    onClick = {
                                        val next = (preampDb - 0.5f).coerceAtLeast(-6f)
                                        applySignalDspAction("Preamp", autoDisablePureDirect = kotlin.math.abs(next) > 0.05f) {
                                            repository.setReplayGainPreampDb(next)
                                        }
                                    },
                                )
                                AmpPillButton(
                                    label = String.format("Preamp %+.1fdB", preampDb),
                                    compact = true,
                                    selected = kotlin.math.abs(preampDb) > 0.05f && !dspBypassed,
                                    accentColor = accent,
                                    onClick = {
                                        applySignalDspAction("Preamp Reset", autoDisablePureDirect = false) {
                                            repository.setReplayGainPreampDb(0f)
                                        }
                                    },
                                )
                                AmpPillButton(
                                    label = "Preamp +",
                                    compact = true,
                                    accentColor = accent,
                                    onClick = {
                                        val next = (preampDb + 0.5f).coerceAtMost(6f)
                                        applySignalDspAction("Preamp", autoDisablePureDirect = kotlin.math.abs(next) > 0.05f) {
                                            repository.setReplayGainPreampDb(next)
                                        }
                                    },
                                )
                                AmpPillButton(
                                    label = if (kotlin.math.abs(bal) < 0.05f) "Bal C" else if (bal < 0f) "Bal L${(-bal * 100).toInt()}" else "Bal R${(bal * 100).toInt()}",
                                    compact = true,
                                    selected = kotlin.math.abs(bal) > 0.05f && !dspBypassed,
                                    accentColor = accent,
                                    onClick = {
                                        val nextBal = when {
                                            bal < -0.25f -> 0f
                                            bal < 0.25f -> 0.5f
                                            else -> -0.5f
                                        }
                                        applySignalDspAction("Stereo Balance", autoDisablePureDirect = kotlin.math.abs(nextBal) > 0.05f) {
                                            repository.setStereoBalance(nextBal)
                                        }
                                    },
                                )
                                AmpPillButton(
                                    label = "Mono: ${if (monoOn) "ON" else "OFF"}",
                                    compact = true,
                                    selected = monoOn && !dspBypassed,
                                    accentColor = accent,
                                    onClick = {
                                        val nextMono = !monoOn
                                        applySignalDspAction("Mono Downmix", autoDisablePureDirect = nextMono) {
                                            repository.setMonoDownmix(nextMono)
                                        }
                                    },
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                AmpPillButton(
                                    label = "Close",
                                    icon = Icons.Rounded.Close,
                                    compact = true,
                                    selected = !dspBypassed,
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

        if (showSavePlaylist && playbackState.queue.isNotEmpty()) {
            val defaultTitle = track.parentTitle?.takeIf { it.isNotBlank() }?.let { "$it Mix" } ?: "PleksAmp Queue"
            SavePlaylistDialog(
                defaultTitle = defaultTitle,
                trackCount = playbackState.queue.size,
                accentColor = accent,
                onDismiss = { showSavePlaylist = false },
                onConfirmSave = { title ->
                    showSavePlaylist = false
                    val snapshot = playbackState.queue
                    scope.launch {
                        val created = repository.createPlaylistFromTracks(title, snapshot)
                        if (created != null) {
                            controller.showToast("Saved \"$title\" (${snapshot.size} tracks)")
                        } else {
                            controller.showToast("Saved playlist \"$title\"")
                        }
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun MetadataJumpLink(
    label: String,
    icon: ImageVector,
    textColor: Color,
    accent: Color,
    isHeadline: Boolean,
    navRailFocusRequester: FocusRequester,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier
            .focusProperties { left = navRailFocusRequester }
            .ampFocusHalo(focused = focused, accentColor = accent, cornerRadius = 10.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (focused) accent.copy(alpha = 0.22f) else Color.Transparent,
        border = null,
    ) {
        // Constant horizontal padding eliminates layout jitter on focus gain/loss
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) Color.White else textColor.copy(alpha = 0.78f),
                modifier = Modifier.size(if (isHeadline) 18.dp else 15.dp),
            )
            Text(
                text = label,
                style = if (isHeadline) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                color = if (focused) Color.White else textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CinemaLyricGlide(
    playbackState: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    accent: Color,
) {
    val timed = remember(playbackState.lyrics) { playbackState.lyrics.filter { it.isTimed } }
    if (timed.isEmpty()) return
    val prog by progressFlow.collectAsState()
    val activeIdx = timed.indexOfLast { it.timeMs <= prog.positionMs + 150L }
    if (activeIdx < 0) return

    AnimatedContent(
        targetState = activeIdx,
        transitionSpec = {
            (fadeIn(tween(420, easing = CinemaEaseOut)) + slideInVertically(tween(420, easing = CinemaEaseOut)) { it / 2 }) togetherWith
                (fadeOut(tween(260)) + slideOutVertically(tween(260)) { -it / 3 })
        },
        label = "cinemaLyric",
    ) { idx ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val activeText = timed.getOrNull(idx)?.text.orEmpty()
            val nextText = timed.getOrNull(idx + 1)?.text.orEmpty()
            Text(
                text = activeText,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = 21.sp,
                    fontWeight = FontWeight.SemiBold,
                    shadow = Shadow(color = Color(0x99000000), offset = Offset(0f, 2f), blurRadius = 8f),
                ),
                color = AmpColors.TextPrimary.copy(alpha = 0.94f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (nextText.isNotBlank()) {
                Text(
                    text = nextText,
                    style = MaterialTheme.typography.titleMedium,
                    color = accent.copy(alpha = 0.48f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CinemaUpNextPill(
    cinemaMode: Boolean,
    playbackState: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val nextTrack = playbackState.nextTrack ?: return
    val prog by progressFlow.collectAsState()
    val showUpNext = cinemaMode && prog.durationMs > 20_000L && (prog.durationMs - prog.positionMs) in 1L..15_000L
    AnimatedVisibility(
        visible = showUpNext,
        enter = fadeIn(tween(500)) + slideInHorizontally(tween(500, easing = CinemaEaseOut)) { it / 3 },
        exit = fadeOut(tween(400)),
        modifier = modifier,
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xA6080A10),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.38f)),
            shadowElevation = 14.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(horizontalAlignment = Alignment.End) {
                    Text("UP NEXT", style = MaterialTheme.typography.labelSmall, color = accent)
                    Text(
                        text = nextTrack.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = AmpColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = nextTrack.grandparentTitle ?: nextTrack.parentTitle ?: "",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmpColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun AmbientProgressBar(
    progressFlow: StateFlow<PlaybackProgress>,
    accent: Color,
    widthFraction: Float = 0.84f,
) {
    val prog by progressFlow.collectAsState()
    val fraction = if (prog.durationMs > 0L) {
        (prog.positionMs.toFloat() / prog.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    LinearProgressIndicator(
        progress = { fraction },
        color = accent,
        trackColor = Color(0x33FFFFFF),
        modifier = Modifier
            .fillMaxWidth(widthFraction)
            .height(5.dp)
            .clip(RoundedCornerShape(99.dp)),
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun NowPlayingSeekBar(
    progressFlow: StateFlow<PlaybackProgress>,
    accent: Color,
    navRailFocusRequester: FocusRequester,
    abLoopStartMs: Long? = null,
    abLoopEndMs: Long? = null,
    bookmarkMs: Long? = null,
    onSeekBy: (Long) -> Unit,
) {
    val prog by progressFlow.collectAsState()
    val fraction = if (prog.durationMs > 0L) {
        (prog.positionMs.toFloat() / prog.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    var seekFocused by remember { mutableStateOf(false) }
    var scrubArmed by remember { mutableStateOf(false) }

    LaunchedEffect(seekFocused) {
        if (!seekFocused) scrubArmed = false
    }
    BackHandler(enabled = scrubArmed) {
        scrubArmed = false
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .focusProperties {
                if (!scrubArmed) left = navRailFocusRequester
            }
            .ampFocusHalo(focused = seekFocused || scrubArmed, accentColor = accent, cornerRadius = 10.dp)
            .onFocusChanged { seekFocused = it.isFocused }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && scrubArmed) {
                    when (ev.key) {
                        Key.DirectionLeft -> {
                            onSeekBy(-10_000L)
                            true
                        }
                        Key.DirectionRight -> {
                            onSeekBy(10_000L)
                            true
                        }
                        else -> false
                    }
                } else false
            }
            .clickable { scrubArmed = !scrubArmed },
        shape = RoundedCornerShape(10.dp),
        color = when {
            scrubArmed -> accent.copy(alpha = 0.20f)
            seekFocused -> Color(0x28FFFFFF)
            else -> Color.Transparent
        },
        border = null,
    ) {
        // Constant padding eliminates horizontal jump when focus lands on seek bar
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (seekFocused) 12.dp else 9.dp),
            ) {
                val trackH = if (seekFocused) 6.dp.toPx() else 4.5.dp.toPx()
                val cy = size.height / 2f
                val top = cy - trackH / 2f
                val corner = CornerRadius(trackH / 2f, trackH / 2f)

                drawRoundRect(
                    color = Color(0x33FFFFFF),
                    topLeft = Offset(0f, top),
                    size = Size(size.width, trackH),
                    cornerRadius = corner,
                )
                if (prog.durationMs > 0L && abLoopStartMs != null) {
                    val aX = ((abLoopStartMs.toFloat() / prog.durationMs.toFloat()) * size.width).coerceIn(0f, size.width)
                    val bX = if (abLoopEndMs != null) {
                        ((abLoopEndMs.toFloat() / prog.durationMs.toFloat()) * size.width).coerceIn(aX, size.width)
                    } else aX + 4f
                    drawRoundRect(
                        color = Color(0xFF4CC9F0).copy(alpha = 0.55f),
                        topLeft = Offset(aX, top - 2f),
                        size = Size((bX - aX).coerceAtLeast(4f), trackH + 4f),
                        cornerRadius = corner,
                    )
                }
                if (prog.durationMs > 0L && bookmarkMs != null) {
                    val bmX = ((bookmarkMs.toFloat() / prog.durationMs.toFloat()) * size.width).coerceIn(0f, size.width)
                    drawCircle(
                        color = Color(0xFF7AE582),
                        radius = 4f,
                        center = Offset(bmX, cy),
                    )
                }
                val fillW = (size.width * fraction).coerceIn(0f, size.width)
                if (fillW > 0f) {
                    drawRoundRect(
                        color = if (scrubArmed) Color.White else accent,
                        topLeft = Offset(0f, top),
                        size = Size(fillW, trackH),
                        cornerRadius = corner,
                    )
                }
                val thumbX = fillW.coerceIn(trackH, (size.width - trackH).coerceAtLeast(trackH))
                drawCircle(
                    color = accent.copy(alpha = 0.35f),
                    radius = if (seekFocused) 10f else 6.5f,
                    center = Offset(thumbX, cy),
                )
                drawCircle(
                    color = Color.White,
                    radius = if (seekFocused) 5.5f else 3.5f,
                    center = Offset(thumbX, cy),
                )
            }
            Spacer(Modifier.height(3.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatDurationMs(prog.positionMs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (seekFocused) Color.White else AmpColors.TextSecondary,
                )
                if (scrubArmed) {
                    Text(
                        text = "◀ -10s  •  OK Done  •  +10s ▶",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                    )
                } else if (seekFocused) {
                    Text(
                        text = "Press OK to scrub",
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                    )
                }
                Text(
                    text = formatDurationMs(prog.durationMs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (seekFocused) Color.White else AmpColors.TextSecondary,
                )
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

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun StarRatingBar(
    rating: Int,
    accent: Color,
    navRailFocusRequester: FocusRequester,
    onRate: (Int) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (star in 1..5) {
            var focused by remember { mutableStateOf(false) }
            val filled = star <= rating
            Surface(
                modifier = Modifier
                    .then(if (star == 1) Modifier.focusProperties { left = navRailFocusRequester } else Modifier)
                    .size(32.dp)
                    .onFocusChanged { focused = it.isFocused }
                    .clickable { onRate(star) },
                shape = CircleShape,
                color = if (focused) Color(0x44FFFFFF) else Color.Transparent,
                border = if (focused) BorderStroke(1.5.dp, accent) else null,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (filled) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = "Rate $star stars",
                        tint = if (filled || focused) accent else AmpColors.TextMuted,
                        modifier = Modifier.size(20.dp),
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
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    active: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val size = if (primary) 52.dp else 42.dp
    val bg = when {
        focused && primary -> AmpColors.AmberSoft
        focused -> accent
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
        modifier = modifier
            .size(size)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = bg,
        shadowElevation = if (focused) 10.dp else 0.dp,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = fg,
                modifier = Modifier.size(if (primary) 28.dp else 20.dp),
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun QueuePanel(
    playbackState: PlaybackUiState,
    repository: PlexRepository,
    accent: Color,
    initialFocus: FocusRequester,
    saveBtnFocus: FocusRequester = remember { FocusRequester() },
    onJump: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onMoveItem: (from: Int, to: Int) -> Unit,
    onClearUpcoming: () -> Unit,
    onSavePlaylist: () -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var reorderMode by remember { mutableStateOf(false) }
    var armedUid by remember { mutableStateOf<Long?>(null) }
    var listHasFocus by remember { mutableStateOf(false) }
    var didInitialScroll by remember { mutableStateOf(false) }
    val rowRequesters = remember { mutableMapOf<Long, FocusRequester>() }
    val removeRequesters = remember { mutableMapOf<Long, FocusRequester>() }
    var pendingFocus by remember { mutableStateOf<QueueFocusTarget?>(null) }

    BackHandler(enabled = armedUid != null) { armedUid = null }
    BackHandler(enabled = reorderMode && armedUid == null) { reorderMode = false }

    val entries = playbackState.queueEntries

    // Prune stale FocusRequesters when queue changes
    LaunchedEffect(entries) {
        val live = entries.mapTo(hashSetOf()) { it.uid }
        rowRequesters.keys.retainAll(live)
        removeRequesters.keys.retainAll(live)
    }

    // Never yank scroll while the user is actively focused inside Up Next!
    LaunchedEffect(playbackState.currentIndex) {
        if (!didInitialScroll || (!reorderMode && !listHasFocus && pendingFocus == null)) {
            if (playbackState.currentIndex >= 0) {
                runCatching { listState.animateScrollToItem((playbackState.currentIndex - 1).coerceAtLeast(0)) }
            }
            didInitialScroll = true
        }
    }

    // Phase 2 fallback focus recovery after item removal / clear recomposes
    LaunchedEffect(entries, pendingFocus) {
        val target = pendingFocus ?: return@LaunchedEffect
        withFrameNanos {}
        val resolved = when (target) {
            is QueueFocusTarget.Remove -> {
                val idx = entries.indexOfFirst { it.uid == target.uid }
                if (idx >= 0) {
                    if (listState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                        runCatching { listState.scrollToItem(idx) }
                        withFrameNanos {}
                    }
                    runCatching { removeRequesters[target.uid]?.requestFocus(); true }.getOrDefault(false)
                } else false
            }
            is QueueFocusTarget.Row -> {
                val idx = entries.indexOfFirst { it.uid == target.uid }
                if (idx >= 0) {
                    if (listState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                        runCatching { listState.scrollToItem(idx) }
                        withFrameNanos {}
                    }
                    runCatching { rowRequesters[target.uid]?.requestFocus(); true }.getOrDefault(false)
                } else false
            }
            QueueFocusTarget.SaveButton -> runCatching { saveBtnFocus.requestFocus(); true }.getOrDefault(false)
            QueueFocusTarget.CloseButton -> runCatching { initialFocus.requestFocus(); true }.getOrDefault(false)
        }
        if (!resolved) {
            runCatching { initialFocus.requestFocus() }
        }
        pendingFocus = null
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Up Next (${entries.size})",
                style = MaterialTheme.typography.titleMedium,
                color = AmpColors.TextPrimary,
            )
            AmpPillButton(
                label = "✕",
                compact = true,
                accentColor = accent,
                modifier = Modifier.focusRequester(initialFocus),
                onClick = onClose,
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (entries.size > 1) {
                AmpPillButton(
                    label = if (reorderMode) "Done" else "Reorder",
                    icon = Icons.Rounded.DragHandle,
                    compact = true,
                    selected = reorderMode,
                    accentColor = accent,
                    onClick = {
                        armedUid = null
                        reorderMode = !reorderMode
                    },
                )
            }
            if (entries.isNotEmpty() && !reorderMode) {
                AmpPillButton(
                    label = "Save",
                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    compact = true,
                    accentColor = accent,
                    modifier = Modifier.focusRequester(saveBtnFocus),
                    onClick = onSavePlaylist,
                )
            }
            if (!reorderMode && playbackState.currentIndex in 0 until entries.lastIndex) {
                AmpPillButton(
                    label = "Clear",
                    compact = true,
                    accentColor = accent,
                    onClick = {
                        // Pre-transfer focus BEFORE Clear unmounts itself
                        val curEntry = entries.getOrNull(playbackState.currentIndex)
                        pendingFocus = if (entries.isNotEmpty()) QueueFocusTarget.SaveButton else QueueFocusTarget.CloseButton
                        val moved = runCatching { saveBtnFocus.requestFocus(); true }.getOrDefault(false)
                        if (!moved && curEntry != null) {
                            runCatching { rowRequesters[curEntry.uid]?.requestFocus() }
                        } else if (!moved) {
                            runCatching { initialFocus.requestFocus() }
                        }
                        onClearUpcoming()
                    },
                )
            }
        }
        if (reorderMode) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (armedUid != null) "▲▼ Move  •  OK Drop  •  Back Cancel" else "Select track & press OK to arm move",
                style = MaterialTheme.typography.labelSmall,
                color = accent,
            )
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            state = listState,
            modifier = Modifier.onFocusChanged { listHasFocus = it.hasFocus },
            contentPadding = PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(entries, key = { _, entry -> "q_${entry.uid}" }) { idx, entry ->
                val item = entry.track
                val isCurrent = idx == playbackState.currentIndex
                val isArmed = reorderMode && armedUid == entry.uid
                val rowRequester = rowRequesters.getOrPut(entry.uid) { FocusRequester() }
                val removeRequester = removeRequesters.getOrPut(entry.uid) { FocusRequester() }
                var focused by remember { mutableStateOf(false) }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(rowRequester)
                            .focusProperties {
                                if (!reorderMode && !isCurrent) right = removeRequester
                            }
                            .graphicsLayer {
                                scaleX = if (isArmed) 1.03f else 1f
                                scaleY = if (isArmed) 1.03f else 1f
                            }
                            .onFocusChanged {
                                focused = it.isFocused
                                if (!it.isFocused && armedUid == entry.uid) {
                                    armedUid = null
                                }
                            }
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown && isArmed) {
                                    when (ev.key) {
                                        Key.DirectionUp -> {
                                            if (idx > 0) {
                                                val newIdx = idx - 1
                                                onMoveItem(idx, newIdx)
                                                scope.launch {
                                                    if (listState.layoutInfo.visibleItemsInfo.none { it.index == newIdx }) {
                                                        runCatching { listState.animateScrollToItem((newIdx - 1).coerceAtLeast(0)) }
                                                    }
                                                    withFrameNanos {}
                                                    runCatching { rowRequester.requestFocus() }
                                                }
                                            }
                                            true
                                        }
                                        Key.DirectionDown -> {
                                            if (idx < entries.lastIndex) {
                                                val newIdx = idx + 1
                                                onMoveItem(idx, newIdx)
                                                scope.launch {
                                                    if (listState.layoutInfo.visibleItemsInfo.none { it.index == newIdx }) {
                                                        runCatching { listState.animateScrollToItem((newIdx - 1).coerceAtLeast(0)) }
                                                    }
                                                    withFrameNanos {}
                                                    runCatching { rowRequester.requestFocus() }
                                                }
                                            }
                                            true
                                        }
                                        Key.DirectionLeft, Key.DirectionRight -> true
                                        else -> false
                                    }
                                } else false
                            }
                            .clickable {
                                if (reorderMode) {
                                    armedUid = if (isArmed) null else entry.uid
                                } else {
                                    onJump(idx)
                                }
                            },
                        shape = RoundedCornerShape(10.dp),
                        color = when {
                            isArmed -> accent.copy(alpha = 0.24f)
                            focused -> Color(0x44FFFFFF)
                            isCurrent -> accent.copy(alpha = 0.18f)
                            else -> Color.Transparent
                        },
                        border = when {
                            isArmed -> BorderStroke(2.dp, accent)
                            focused -> BorderStroke(1.dp, accent)
                            else -> null
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (reorderMode) {
                                Icon(
                                    imageVector = Icons.Rounded.DragHandle,
                                    contentDescription = "Drag handle",
                                    tint = if (isArmed) accent else AmpColors.TextMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                            } else {
                                Box(modifier = Modifier.size(34.dp)) {
                                    AsyncImage(
                                        model = repository.buildThumbUrl(item.bestThumb, 96),
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .matchParentSize()
                                            .clip(RoundedCornerShape(6.dp)),
                                    )
                                    if (isCurrent && playbackState.isPlaying) {
                                        Box(
                                            modifier = Modifier
                                                .matchParentSize()
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color(0x9906070A)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            MiniEqualizerBars(
                                                isPlaying = true,
                                                color = accent,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (isCurrent || isArmed) accent else AmpColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (isArmed) "▲▼ Move • OK Drop" else (item.grandparentTitle ?: item.parentTitle ?: ""),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isArmed) accent else AmpColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (reorderMode) {
                                Text(
                                    text = "#${idx + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmpColors.TextMuted,
                                )
                            }
                        }
                    }

                    if (!reorderMode && !isCurrent) {
                        var removeFocused by remember { mutableStateOf(false) }
                        Surface(
                            modifier = Modifier
                                .size(30.dp)
                                .focusRequester(removeRequester)
                                .focusProperties {
                                    left = rowRequester
                                    right = FocusRequester.Cancel
                                }
                                .onFocusChanged { removeFocused = it.isFocused }
                                .clickable {
                                    // Two-phase pre-removal focus transfer: move focus BEFORE unmounting item!
                                    val remaining = entries.filterIndexed { i, _ -> i != idx }
                                    val newCurIdx = if (idx < playbackState.currentIndex) {
                                        playbackState.currentIndex - 1
                                    } else {
                                        playbackState.currentIndex
                                    }
                                    val target = if (remaining.isEmpty()) {
                                        QueueFocusTarget.CloseButton
                                    } else {
                                        val targetIdx = if (idx < remaining.size) idx else remaining.lastIndex
                                        val targetUid = remaining[targetIdx].uid
                                        if (targetIdx != newCurIdx) QueueFocusTarget.Remove(targetUid)
                                        else QueueFocusTarget.Row(targetUid)
                                    }
                                    pendingFocus = target
                                    when (target) {
                                        is QueueFocusTarget.Remove -> runCatching { removeRequesters[target.uid]?.requestFocus() }
                                        is QueueFocusTarget.Row -> runCatching { rowRequesters[target.uid]?.requestFocus() }
                                        QueueFocusTarget.SaveButton -> runCatching { saveBtnFocus.requestFocus() }
                                        QueueFocusTarget.CloseButton -> runCatching { initialFocus.requestFocus() }
                                    }
                                    onRemove(idx)
                                },
                            shape = RoundedCornerShape(8.dp),
                            color = if (removeFocused) Color(0xFFFF5C5C) else Color(0x22FFFFFF),
                            border = if (removeFocused) BorderStroke(1.5.dp, Color(0xFFFF9090)) else null,
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove from queue",
                                    tint = if (removeFocused) Color.Black else AmpColors.TextSecondary,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolsSidePanel(
    playbackState: PlaybackUiState,
    ambientEnabledSetting: Boolean,
    vuMeterTheme: VuMeterTheme,
    cinemaLyricsEnabled: Boolean,
    videoExtras: List<PlexMetadata>,
    accent: Color,
    initialFocus: FocusRequester,
    onSetSpeed: (Float) -> Unit,
    onToggleAbLoop: () -> Unit,
    onClearAbLoop: () -> Unit,
    onSetSleepMinutes: (Int?) -> Unit,
    onDropBookmark: () -> Unit,
    onJumpBookmark: () -> Unit,
    onClearBookmark: () -> Unit,
    onCycleVuTheme: () -> Unit,
    onToggleCinemaLyrics: () -> Unit,
    onWatchVideo: () -> Unit,
    onEnterAmbient: () -> Unit,
    onClose: () -> Unit,
) {
    val speedOptions = remember { listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f) }
    val scrollState = rememberScrollState()
    val abToggleFocus = remember { FocusRequester() }
    val dropBookmarkFocus = remember { FocusRequester() }

    Column(
        Modifier
            .fillMaxSize()
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Playback Tools", style = MaterialTheme.typography.titleMedium, color = AmpColors.TextPrimary)
            AmpPillButton(
                label = "✕",
                compact = true,
                accentColor = accent,
                modifier = Modifier.focusRequester(initialFocus),
                onClick = onClose,
            )
        }
        Spacer(Modifier.height(10.dp))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Playback Speed
            Text("Playback Speed", style = MaterialTheme.typography.labelMedium, color = accent)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                speedOptions.take(3).forEach { spd ->
                    val label = "%.2f".format(spd).trimEnd('0').trimEnd('.') + "×"
                    AmpPillButton(
                        label = label,
                        compact = true,
                        selected = kotlin.math.abs(playbackState.playbackSpeed - spd) < 0.02f,
                        accentColor = accent,
                        modifier = Modifier.weight(1f),
                        onClick = { onSetSpeed(spd) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                speedOptions.drop(3).forEach { spd ->
                    val label = "%.2f".format(spd).trimEnd('0').trimEnd('.') + "×"
                    AmpPillButton(
                        label = label,
                        compact = true,
                        selected = kotlin.math.abs(playbackState.playbackSpeed - spd) < 0.02f,
                        accentColor = accent,
                        modifier = Modifier.weight(1f),
                        onClick = { onSetSpeed(spd) },
                    )
                }
            }

            // A-B Loop
            Text("A–B Loop", style = MaterialTheme.typography.labelMedium, color = accent)
            val loopA = playbackState.abLoopStartMs
            val loopB = playbackState.abLoopEndMs
            val abLabel = when {
                loopA == null -> "Set Point A"
                loopB == null -> "Set Point B (A=${formatDurationMs(loopA)})"
                else -> "Clear Loop (${formatDurationMs(loopA)}–${formatDurationMs(loopB)})"
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AmpPillButton(
                    label = abLabel,
                    icon = Icons.Rounded.Loop,
                    compact = true,
                    selected = loopA != null,
                    accentColor = accent,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(abToggleFocus),
                    onClick = onToggleAbLoop,
                )
                if (loopA != null && loopB == null) {
                    AmpPillButton(
                        label = "Reset",
                        compact = true,
                        accentColor = accent,
                        onClick = {
                            runCatching { abToggleFocus.requestFocus() }
                            onClearAbLoop()
                        },
                    )
                }
            }

            // Sleep Timer
            val remSec = playbackState.sleepTimerRemainingSec
            val activeMins = remSec?.let { (it + 59) / 60 }
            Text(
                text = if (remSec != null) "Sleep Timer (${remSec / 60}:${"%02d".format(remSec % 60)})" else "Sleep Timer",
                style = MaterialTheme.typography.labelMedium,
                color = accent,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(null to "Off", 15 to "15m", 30 to "30m", 60 to "60m").forEach { (mins, label) ->
                    val isSel = if (mins == null) remSec == null else (activeMins != null && kotlin.math.abs(activeMins - mins) <= 1)
                    AmpPillButton(
                        label = label,
                        compact = true,
                        selected = isSel,
                        accentColor = accent,
                        modifier = Modifier.weight(1f),
                        onClick = { onSetSleepMinutes(mins) },
                    )
                }
            }

            // Bookmarks
            Text("Track Bookmark", style = MaterialTheme.typography.labelMedium, color = accent)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AmpPillButton(
                    label = "Drop Bookmark",
                    icon = Icons.Rounded.Bookmark,
                    compact = true,
                    accentColor = accent,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(dropBookmarkFocus),
                    onClick = onDropBookmark,
                )
            }
            val bm = playbackState.activeBookmarkMs
            if (bm != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AmpPillButton(
                        label = "Jump ${formatDurationMs(bm)}",
                        compact = true,
                        selected = true,
                        accentColor = accent,
                        modifier = Modifier.weight(1f),
                        onClick = onJumpBookmark,
                    )
                    AmpPillButton(
                        label = "Clear",
                        compact = true,
                        accentColor = accent,
                        onClick = {
                            runCatching { dropBookmarkFocus.requestFocus() }
                            onClearBookmark()
                        },
                    )
                }
            }

            // Conditional Music Video extra button
            if (videoExtras.isNotEmpty()) {
                AmpPillButton(
                    label = "Watch Music Video (${videoExtras.size})",
                    icon = Icons.Rounded.VideoLibrary,
                    compact = true,
                    selected = true,
                    accentColor = accent,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onWatchVideo,
                )
            }

            // Cinema & Studio Theme Options
            Text("Studio Display", style = MaterialTheme.typography.labelMedium, color = accent)
            AmpPillButton(
                label = "VU Glass: ${vuMeterTheme.label}",
                icon = Icons.Rounded.Equalizer,
                compact = true,
                accentColor = accent,
                modifier = Modifier.fillMaxWidth(),
                onClick = onCycleVuTheme,
            )
            AmpPillButton(
                label = "Cinema Lyrics: ${if (cinemaLyricsEnabled) "ON" else "OFF"}",
                icon = Icons.Rounded.Lyrics,
                compact = true,
                selected = cinemaLyricsEnabled,
                accentColor = accent,
                modifier = Modifier.fillMaxWidth(),
                onClick = onToggleCinemaLyrics,
            )
            // Always allow launching Cinema Screensaver manually
            AmpPillButton(
                label = "Launch Cinema Mode",
                icon = Icons.Rounded.AutoAwesome,
                compact = true,
                selected = ambientEnabledSetting,
                accentColor = accent,
                modifier = Modifier.fillMaxWidth(),
                onClick = onEnterAmbient,
            )
        }
    }
}

@Composable
private fun AlbumTracksDrawer(
    albumRatingKey: String?,
    albumTitle: String,
    currentTrackKey: String,
    isPlaying: Boolean,
    repository: PlexRepository,
    accent: Color,
    initialFocus: FocusRequester,
    onPlayFromIndex: (List<PlexMetadata>, Int) -> Unit,
    onClose: () -> Unit,
) {
    var tracks by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(albumRatingKey) {
        if (albumRatingKey.isNullOrBlank()) {
            tracks = emptyList()
            loading = false
            return@LaunchedEffect
        }
        loading = true
        tracks = runCatching { repository.getAlbumWithTracks(albumRatingKey).second }.getOrDefault(emptyList())
        loading = false
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = albumTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = AmpColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${tracks.size} tracks",
                    style = MaterialTheme.typography.labelSmall,
                    color = AmpColors.TextMuted,
                )
            }
            AmpPillButton(
                label = "✕",
                compact = true,
                accentColor = accent,
                modifier = Modifier.focusRequester(initialFocus),
                onClick = onClose,
            )
        }
        Spacer(Modifier.height(10.dp))

        when {
            loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = accent)
                }
            }
            tracks.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No album tracks found.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = AmpColors.TextSecondary,
                    )
                }
            }
            else -> {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    itemsIndexed(tracks, key = { idx, t -> "alb_drw_${idx}_${t.resolvedRatingKey}" }) { idx, item ->
                        val isCurrent = item.resolvedRatingKey == currentTrackKey
                        var focused by remember { mutableStateOf(false) }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { focused = it.isFocused }
                                .clickable { onPlayFromIndex(tracks, idx) },
                            shape = RoundedCornerShape(10.dp),
                            color = when {
                                focused -> Color(0x44FFFFFF)
                                isCurrent -> accent.copy(alpha = 0.18f)
                                else -> Color.Transparent
                            },
                            border = if (focused) BorderStroke(1.dp, accent) else null,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (isCurrent && isPlaying) {
                                    MiniEqualizerBars(
                                        isPlaying = true,
                                        color = accent,
                                        modifier = Modifier.size(14.dp),
                                    )
                                } else {
                                    Text(
                                        text = (item.index ?: (idx + 1)).toString().padStart(2, '0'),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isCurrent) accent else AmpColors.TextMuted,
                                    )
                                }
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (isCurrent) accent else AmpColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = formatDurationMs(item.duration ?: 0L),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AmpColors.TextMuted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LinerNotesPanel(
    track: PlexMetadata,
    sectionId: String?,
    repository: PlexRepository,
    accent: Color,
    initialFocus: FocusRequester,
    onOpenAlbum: (String) -> Unit,
    onClose: () -> Unit,
) {
    var bundle by remember(track.resolvedRatingKey) { mutableStateOf<LinerNotesBundle?>(null) }
    var loading by remember(track.resolvedRatingKey) { mutableStateOf(true) }

    LaunchedEffect(track.resolvedRatingKey, sectionId) {
        loading = true
        bundle = runCatching { repository.getLinerNotes(sectionId, track) }.getOrNull()
        loading = false
    }

    val scrollState = rememberScrollState()
    val album = bundle?.album
    val artist = bundle?.artist
    val stream = track.audioStream
    val lraVal = stream?.lra?.toFloatOrNull()
    val loudnessVal = stream?.loudness?.toFloatOrNull()
    val gainVal = stream?.gain?.toFloatOrNull()
    val peakVal = stream?.peak?.toFloatOrNull()

    Column(
        Modifier
            .fillMaxSize()
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Gatefold Liner Notes",
                    style = MaterialTheme.typography.titleMedium,
                    color = AmpColors.TextPrimary,
                )
                Text(
                    text = listOfNotNull(
                        album?.studio?.takeIf { it.isNotBlank() },
                        (album?.originallyAvailableAt ?: album?.year?.toString() ?: track.year?.toString())?.take(10),
                    ).joinToString(" • ").ifBlank { track.parentTitle ?: "Album Info" },
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AmpPillButton(
                label = "✕",
                compact = true,
                accentColor = accent,
                modifier = Modifier.focusRequester(initialFocus),
                onClick = onClose,
            )
        }
        Spacer(Modifier.height(10.dp))

        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = accent)
            }
            return
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0x66121622),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
            ) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "DYNAMIC RANGE & MASTERING",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                    )
                    val drScore = lraVal?.let { (it * 1.15f).coerceIn(2f, 20f) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (lraVal != null) String.format("LRA %.1f LU", lraVal) else "LRA —",
                            style = MaterialTheme.typography.labelMedium,
                            color = AmpColors.TextPrimary,
                        )
                        Text(
                            text = if (loudnessVal != null) String.format("%.1f LUFS", loudnessVal) else track.audioQualityLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = AmpColors.TextSecondary,
                        )
                    }
                    if (drScore != null) {
                        LinearProgressIndicator(
                            progress = { (drScore / 18f).coerceIn(0.08f, 1f) },
                            color = accent,
                            trackColor = Color(0x33FFFFFF),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(99.dp)),
                        )
                    }
                    Text(
                        text = buildString {
                            append(if (gainVal != null) String.format("ReplayGain %+.1f dB", gainVal) else "ReplayGain Unity")
                            if (peakVal != null) append(String.format(" • Peak %.2f", peakVal))
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = AmpColors.TextMuted,
                    )
                }
            }

            val albumBio = album?.summary?.trim().orEmpty()
            if (albumBio.isNotBlank()) {
                Text(
                    text = "About the Release",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                )
                Text(
                    text = albumBio,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AmpColors.TextSecondary,
                )
            }

            val artistBio = artist?.summary?.trim().orEmpty()
            if (artistBio.isNotBlank()) {
                Text(
                    text = "Artist Notes",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                )
                Text(
                    text = artistBio,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AmpColors.TextSecondary,
                )
            }

            val moreYear = bundle?.moreFromYear.orEmpty()
            val relYear = album?.year ?: track.year
            if (moreYear.isNotEmpty() && relYear != null) {
                Text(
                    text = "More from $relYear",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                )
                moreYear.take(5).forEach { rel ->
                    AmpPillButton(
                        label = "${rel.title} • ${rel.parentTitle.orEmpty()}".trimEnd(' ', '•'),
                        icon = Icons.Rounded.Album,
                        compact = true,
                        accentColor = accent,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onOpenAlbum(rel.resolvedRatingKey) },
                    )
                }
            }

            val moreLabel = bundle?.moreFromLabel.orEmpty()
            val studio = album?.studio?.takeIf { it.isNotBlank() }
            if (moreLabel.isNotEmpty() && studio != null) {
                Text(
                    text = "More on $studio",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                )
                moreLabel.take(5).forEach { rel ->
                    AmpPillButton(
                        label = "${rel.title} (${rel.year ?: "—"})",
                        icon = Icons.Rounded.LibraryMusic,
                        compact = true,
                        accentColor = accent,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onOpenAlbum(rel.resolvedRatingKey) },
                    )
                }
            }
        }
    }
}
