package com.amptv.plex.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.amptv.plex.audio.PlaybackController
import com.amptv.plex.audio.PlaybackProgress
import com.amptv.plex.audio.PlaybackUiState
import com.amptv.plex.data.plex.LyricLine
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.components.formatDurationMs
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

@Composable
fun FullScreenLyricsOverlay(
    playbackState: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    controller: PlaybackController,
    onDismiss: () -> Unit,
) {
    val track = playbackState.currentTrack
    val lyrics = playbackState.lyrics
    val progress by progressFlow.collectAsState()
    val accent = playbackState.palette.accent
    val listState = rememberLazyListState()

    var followEnabled by remember { mutableStateOf(true) }
    var userBrowsing by remember { mutableStateOf(false) }
    var lastBrowseEventMs by remember { mutableLongStateOf(0L) }
    var resumeBtnFocused by remember { mutableStateOf(false) }
    var listHasFocus by remember { mutableStateOf(false) }
    val closeFocus = remember { FocusRequester() }
    val followToggleFocus = remember { FocusRequester() }
    val activeFocus = remember { FocusRequester() }

    val activeIdx = remember(lyrics, progress.positionMs) {
        if (lyrics.none { it.isTimed }) -1
        else lyrics.indexOfLast { it.isTimed && it.timeMs <= progress.positionMs + 150L }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
    BackHandler(onBack = onDismiss)

    // Revert to AUTO_FOLLOWING after 6s idle while browsing (never while Resume button holds focus!)
    LaunchedEffect(userBrowsing, lastBrowseEventMs, followEnabled, resumeBtnFocused) {
        if (userBrowsing && followEnabled && !resumeBtnFocused) {
            delay(6_000L)
            if (!resumeBtnFocused) userBrowsing = false
        }
    }

    // Never recycle a focused lyric line out from under D-pad focus
    LaunchedEffect(activeIdx, userBrowsing, followEnabled, listHasFocus) {
        if (!userBrowsing && followEnabled && activeIdx >= 0 && !listHasFocus) {
            runCatching { listState.animateScrollToItem(activeIdx.coerceAtLeast(0)) }
        }
    }

    LaunchedEffect(lyrics.isNotEmpty()) {
        withFrameNanos {}
        delay(30L)
        if (lyrics.isNotEmpty()) {
            if (activeIdx > 0) runCatching { listState.scrollToItem(activeIdx) }
            withFrameNanos {}
            val focused = runCatching { activeFocus.requestFocus(); true }.getOrDefault(false)
            if (!focused) runCatching { closeFocus.requestFocus() }
        } else {
            runCatching { closeFocus.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusGroup()
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && (ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight)) {
                    // Trap left/right edges so nothing ever escapes overlay
                    false
                } else false
            }
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        playbackState.palette.primary.copy(alpha = 0.85f),
                        Color(0xF507090F),
                        Color(0xFA05060A),
                    )
                )
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 40.dp, vertical = 20.dp),
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (playbackState.artworkUrl != null) {
                    AsyncImage(
                        model = playbackState.artworkUrl,
                        contentDescription = track?.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = track?.title ?: "Lyrics",
                        style = MaterialTheme.typography.titleLarge,
                        color = AmpColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOfNotNull(track?.grandparentTitle, formatDurationMs(progress.positionMs) + " / " + formatDurationMs(progress.durationMs))
                            .joinToString(" • "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AmpColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                AmpPillButton(
                    label = if (followEnabled) "Follow: ON" else "Follow: OFF",
                    icon = Icons.Rounded.Lyrics,
                    compact = true,
                    selected = followEnabled,
                    accentColor = accent,
                    modifier = Modifier.focusRequester(followToggleFocus),
                    onClick = {
                        followEnabled = !followEnabled
                        if (followEnabled) userBrowsing = false
                    },
                )
                AmpPillButton(
                    label = "Close",
                    icon = Icons.Rounded.Close,
                    compact = true,
                    accentColor = accent,
                    modifier = Modifier.focusRequester(closeFocus),
                    onClick = onDismiss,
                )
            }

            Spacer(Modifier.height(10.dp))

            when {
                playbackState.lyricsLoading -> {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = accent)
                    }
                }
                lyrics.isEmpty() -> {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "No synced or plain lyrics available for this track",
                            style = MaterialTheme.typography.headlineSmall,
                            color = AmpColors.TextSecondary,
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .onFocusChanged { listHasFocus = it.hasFocus }
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown &&
                                    (ev.key == Key.DirectionUp || ev.key == Key.DirectionDown)
                                ) {
                                    userBrowsing = true
                                    lastBrowseEventMs = System.currentTimeMillis()
                                }
                                false
                            },
                        contentPadding = PaddingValues(vertical = 150.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val trackKey = track?.resolvedRatingKey ?: "trk"
                        itemsIndexed(
                            items = lyrics,
                            key = { idx, line -> "fs_lyr_${trackKey}_${idx}_${line.timeMs}" },
                        ) { idx, line: LyricLine ->
                            val isActive = idx == activeIdx
                            var isFocused by remember { mutableStateOf(false) }
                            val textColor by animateColorAsState(
                                targetValue = when {
                                    isActive -> accent
                                    isFocused -> AmpColors.TextPrimary
                                    else -> AmpColors.TextSecondary.copy(alpha = 0.62f)
                                },
                                animationSpec = tween(200),
                                label = "fsLyricColor",
                            )
                            val targetLineFocus = if (isActive || (activeIdx < 0 && idx == 0)) {
                                Modifier.focusRequester(activeFocus)
                            } else Modifier

                            Surface(
                                modifier = targetLineFocus
                                    .fillMaxWidth()
                                    .onFocusChanged {
                                        isFocused = it.isFocused
                                        if (it.isFocused) {
                                            lastBrowseEventMs = System.currentTimeMillis()
                                        }
                                    }
                                    .clickable {
                                        if (line.isTimed) {
                                            controller.seekTo(line.timeMs)
                                            if (!playbackState.isPlaying) controller.setPlayPause(true)
                                            userBrowsing = false
                                        }
                                    },
                                shape = RoundedCornerShape(14.dp),
                                color = when {
                                    isFocused -> AmpColors.SurfaceElevated.copy(alpha = 0.88f)
                                    isActive -> accent.copy(alpha = 0.12f)
                                    else -> Color.Transparent
                                },
                                border = if (isFocused) BorderStroke(1.5.dp, accent.copy(alpha = 0.85f)) else null,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = line.text,
                                        color = textColor,
                                        fontSize = when {
                                            isActive -> 26.sp
                                            isFocused -> 24.sp
                                            else -> 20.sp
                                        },
                                        lineHeight = 32.sp,
                                        fontWeight = if (isActive || isFocused) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (line.isTimed && (isFocused || isActive)) {
                                        Text(
                                            text = if (isFocused) "${formatDurationMs(line.timeMs)} • OK to jump" else formatDurationMs(line.timeMs),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = accent,
                                            modifier = Modifier.padding(start = 16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "▲▼ Browse lines  •  OK Jump to lyric  •  Back Close",
                    style = MaterialTheme.typography.labelMedium,
                    color = AmpColors.TextMuted,
                )
                if (userBrowsing && followEnabled) {
                    AmpPillButton(
                        label = "Resume Auto-Follow",
                        icon = Icons.Rounded.LockOpen,
                        compact = true,
                        accentColor = accent,
                        modifier = Modifier.onFocusChanged { resumeBtnFocused = it.isFocused },
                        onClick = {
                            val ok = runCatching { activeFocus.requestFocus(); true }.getOrDefault(false)
                            if (!ok) runCatching { followToggleFocus.requestFocus() }
                            resumeBtnFocused = false
                            userBrowsing = false
                        },
                    )
                }
            }
        }
    }
    }
}
