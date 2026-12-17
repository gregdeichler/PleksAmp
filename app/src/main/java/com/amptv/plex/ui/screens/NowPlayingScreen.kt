package com.amptv.plex.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import com.amptv.plex.data.local.DjMode
import com.amptv.plex.data.local.EqPreset
import com.amptv.plex.data.local.VisualizerMode
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.LinerNotesBundle
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.components.AudioVisualizer
import com.amptv.plex.ui.components.CinemaMeshBackdrop
import com.amptv.plex.ui.components.DualVuMeters
import com.amptv.plex.ui.components.MiniEqualizerBars
import com.amptv.plex.ui.components.SavePlaylistDialog
import com.amptv.plex.ui.components.VinylTurntableView
import com.amptv.plex.ui.components.formatDurationMs
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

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
    primaryFocusRequester: FocusRequester = remember { FocusRequester() },
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val sessionState by repository.sessionFlow.collectAsState(initial = null)
    val telemetry by AudioSpectrumBus.telemetry.collectAsState()
    var sidePanel by remember { mutableStateOf(SidePanel.NONE) }
    var ambientMode by remember { mutableStateOf(false) }
    var showSignalPath by remember { mutableStateOf(false) }
    var showSavePlaylist by remember { mutableStateOf(false) }
    var showFullScreenLyrics by remember { mutableStateOf(false) }
    var trackVideoExtras by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var lastInteractionTick by remember { mutableIntStateOf(0) }

    val trackKeyForExtras = playbackState.currentTrack?.resolvedRatingKey
    LaunchedEffect(trackKeyForExtras) {
        trackVideoExtras = emptyList()
        if (!trackKeyForExtras.isNullOrBlank()) {
            trackVideoExtras = runCatching { repository.getTrackExtras(trackKeyForExtras) }.getOrDefault(emptyList())
        }
    }

    BackHandler(enabled = showFullScreenLyrics) {
        showFullScreenLyrics = false
    }
    BackHandler(enabled = showSavePlaylist) {
        showSavePlaylist = false
    }
    BackHandler(enabled = showSignalPath) {
        showSignalPath = false
    }
    BackHandler(enabled = ambientMode) {
        ambientMode = false
        lastInteractionTick++
    }
    BackHandler(enabled = sidePanel != SidePanel.NONE) {
        sidePanel = SidePanel.NONE
    }

    LaunchedEffect(ambientEnabledSetting, playbackState.isPlaying, lastInteractionTick, ambientMode, showSignalPath, showFullScreenLyrics) {
        if (ambientEnabledSetting && playbackState.isPlaying && !ambientMode && !showSignalPath && !showFullScreenLyrics) {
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
        initialValue = -16f,
        targetValue = 16f,
        animationSpec = infiniteRepeatable(tween(24_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "driftX",
    )
    val driftY by driftTransition.animateFloat(
        initialValue = -10f,
        targetValue = 10f,
        animationSpec = infiniteRepeatable(tween(19_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "driftY",
    )

    val track = playbackState.currentTrack
    val backdropArtRequest = remember(playbackState.artworkUrl) {
        playbackState.artworkUrl?.let {
            ImageRequest.Builder(context)
                .data(it)
                .size(160)
                .crossfade(400)
                .build()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        CinemaMeshBackdrop(palette = animatedPalette, modifier = Modifier.fillMaxSize())
        if (backdropArtRequest != null) {
            AsyncImage(
                model = backdropArtRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.14f),
            )
        }

        if (track == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Pick an album, artist, playlist, or station to start listening.",
                    style = MaterialTheme.typography.headlineMedium,
                    color = AmpColors.TextSecondary,
                )
            }
            return@Box
        }

        if (ambientMode) {
            val ambientFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                runCatching { ambientFocus.requestFocus() }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .focusRequester(ambientFocus)
                    .focusable()
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown) {
                            ambientMode = false
                            lastInteractionTick++
                            true
                        } else false
                    }
                    .clickable {
                        ambientMode = false
                        lastInteractionTick++
                    }
                    .padding(horizontal = 44.dp, vertical = 20.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = driftX
                            translationY = driftY
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(38.dp),
                ) {
                    if (visualizerMode == VisualizerMode.VINYL) {
                        VinylTurntableView(
                            artworkUrl = playbackState.artworkUrl,
                            title = track.title,
                            isPlaying = playbackState.isPlaying,
                            accentColor = accent,
                            size = 250.dp,
                        )
                    } else {
                        AsyncImage(
                            model = playbackState.artworkUrl,
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(290.dp)
                                .clip(RoundedCornerShape(22.dp)),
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
                        Spacer(Modifier.height(18.dp))
                        if (visualizerMode == VisualizerMode.VU_METERS) {
                            DualVuMeters(isPlaying = playbackState.isPlaying, accentColor = accent, meterHeight = 68.dp)
                            Spacer(Modifier.height(12.dp))
                        } else if (visualizerMode == VisualizerMode.SPECTRUM || visualizerMode == VisualizerMode.WAVEFORM) {
                            AudioVisualizer(
                                mode = visualizerMode,
                                isPlaying = playbackState.isPlaying,
                                accentColor = accent,
                                modifier = Modifier
                                    .fillMaxWidth(0.84f)
                                    .height(54.dp),
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                        AmbientProgressBar(progressFlow = progressFlow, accent = accent)
                    }
                }
            }
            return@Box
        }

        val drawerOpen = sidePanel != SidePanel.NONE
        val playPauseFocus = primaryFocusRequester
        val drawerFocus = remember { FocusRequester() }
        val lyricsPillFocus = remember { FocusRequester() }

        LaunchedEffect(Unit) {
            runCatching { playPauseFocus.requestFocus() }
        }
        LaunchedEffect(sidePanel) {
            if (sidePanel != SidePanel.NONE) {
                delay(60L)
                runCatching { drawerFocus.requestFocus() }
            }
        }
        LaunchedEffect(showFullScreenLyrics) {
            if (!showFullScreenLyrics) {
                delay(60L)
                runCatching { lyricsPillFocus.requestFocus() }
            }
        }

        // Exact 960x540dp layout budget guarantees 368-376dp center console with zero clipping
        val leftStageWidth = if (drawerOpen) 168.dp else 300.dp
        val artSize = when {
            drawerOpen -> 140.dp
            visualizerMode == VisualizerMode.VINYL -> 182.dp
            visualizerMode == VisualizerMode.OFF -> 208.dp
            else -> 186.dp
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (drawerOpen) 18.dp else 24.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(if (drawerOpen) 14.dp else 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // LEFT STAGE: Artwork / Turntable + Real-Time Meter + Telemetry
            Column(
                modifier = Modifier
                    .width(leftStageWidth)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (visualizerMode == VisualizerMode.VINYL && !drawerOpen) {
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

                Spacer(Modifier.height(12.dp))

                when (visualizerMode) {
                    VisualizerMode.VU_METERS -> {
                        DualVuMeters(
                            isPlaying = playbackState.isPlaying,
                            accentColor = accent,
                            meterHeight = if (drawerOpen) 62.dp else 82.dp,
                        )
                    }
                    VisualizerMode.SPECTRUM, VisualizerMode.WAVEFORM -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0x88080A10),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
                        ) {
                            AudioVisualizer(
                                mode = visualizerMode,
                                isPlaying = playbackState.isPlaying,
                                accentColor = accent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(if (drawerOpen) 58.dp else 80.dp)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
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
                                .focusProperties { left = navRailFocusRequester }
                                .onFocusChanged { badgeFocused = it.isFocused }
                                .clickable {
                                    lastInteractionTick++
                                    showSignalPath = true
                                },
                            shape = RoundedCornerShape(999.dp),
                            color = if (badgeFocused) accent else accent.copy(alpha = 0.22f),
                            border = BorderStroke(if (badgeFocused) 1.5.dp else 1.dp, if (badgeFocused) accent else accent.copy(alpha = 0.65f)),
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
                                outMode == AudioOutputMode.DOLBY_BITSTREAM && telemetry.isActualBitstream -> "DOLBY AC-3"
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
                        onClick = {
                            lastInteractionTick++
                            sidePanel = if (sidePanel == SidePanel.LINER_NOTES) SidePanel.NONE else SidePanel.LINER_NOTES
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
                            modifier = Modifier.focusProperties { left = navRailFocusRequester },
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
                        .onKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                val moved = runCatching { focusManager.moveFocus(FocusDirection.Left) }.getOrDefault(false)
                                if (moved) true else runCatching { playPauseFocus.requestFocus(); true }.getOrDefault(false)
                            } else {
                                false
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
                            ambientEnabledSetting = ambientEnabledSetting,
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
                                ambientMode = true
                            },
                            onClose = { sidePanel = SidePanel.NONE },
                        )
                        SidePanel.NONE -> Unit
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
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (focused) accent.copy(alpha = 0.22f) else Color.Transparent,
        border = if (focused) BorderStroke(1.5.dp, accent) else null,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (focused) 8.dp else 0.dp, vertical = 2.dp),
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
private fun AmbientProgressBar(
    progressFlow: StateFlow<PlaybackProgress>,
    accent: Color,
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
            .fillMaxWidth(0.84f)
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
        border = when {
            scrubArmed -> BorderStroke(1.5.dp, accent)
            seekFocused -> BorderStroke(1.dp, accent)
            else -> null
        },
    ) {
        Column(Modifier.padding(horizontal = if (seekFocused) 8.dp else 0.dp, vertical = 4.dp)) {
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

@Composable
private fun QueuePanel(
    playbackState: PlaybackUiState,
    repository: PlexRepository,
    accent: Color,
    initialFocus: FocusRequester,
    onJump: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onMoveItem: (from: Int, to: Int) -> Unit,
    onClearUpcoming: () -> Unit,
    onSavePlaylist: () -> Unit,
    onClose: () -> Unit,
) {
    val listState = rememberLazyListState()
    var reorderMode by remember { mutableStateOf(false) }
    var armedUid by remember { mutableStateOf<Long?>(null) }

    BackHandler(enabled = armedUid != null) {
        armedUid = null
    }
    BackHandler(enabled = reorderMode && armedUid == null) {
        reorderMode = false
    }

    LaunchedEffect(playbackState.currentIndex) {
        if (!reorderMode && playbackState.currentIndex >= 0) {
            runCatching { listState.animateScrollToItem((playbackState.currentIndex - 1).coerceAtLeast(0)) }
        }
    }

    val entries = playbackState.queueEntries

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
                    onClick = onSavePlaylist,
                )
            }
            if (!reorderMode && playbackState.currentIndex in 0 until entries.lastIndex) {
                AmpPillButton(
                    label = "Clear",
                    compact = true,
                    accentColor = accent,
                    onClick = onClearUpcoming,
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
            contentPadding = PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(entries, key = { _, entry -> "q_${entry.uid}" }) { idx, entry ->
                val item = entry.track
                val isCurrent = idx == playbackState.currentIndex
                val isArmed = reorderMode && armedUid == entry.uid
                var focused by remember { mutableStateOf(false) }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        modifier = Modifier
                            .weight(1f)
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
                                            if (idx > 0) onMoveItem(idx, idx - 1)
                                            true
                                        }
                                        Key.DirectionDown -> {
                                            if (idx < entries.lastIndex) onMoveItem(idx, idx + 1)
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
                                .onFocusChanged { removeFocused = it.isFocused }
                                .clickable { onRemove(idx) },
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
    onWatchVideo: () -> Unit,
    onEnterAmbient: () -> Unit,
    onClose: () -> Unit,
) {
    val speedOptions = remember { listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f) }
    val scrollState = rememberScrollState()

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
                    modifier = Modifier.weight(1f),
                    onClick = onToggleAbLoop,
                )
                if (loopA != null && loopB == null) {
                    AmpPillButton(
                        label = "Reset",
                        compact = true,
                        accentColor = accent,
                        onClick = onClearAbLoop,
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
                    modifier = Modifier.weight(1f),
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
                        onClick = onClearBookmark,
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

            // Guaranteed unclipped OLED Ambient launch
            if (ambientEnabledSetting) {
                AmpPillButton(
                    label = "OLED Ambient Mode",
                    icon = Icons.Rounded.AutoAwesome,
                    compact = true,
                    accentColor = accent,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onEnterAmbient,
                )
            }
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
