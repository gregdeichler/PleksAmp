package com.amptv.plex.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.amptv.plex.audio.PlaybackProgress
import com.amptv.plex.audio.PlaybackUiState
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.flow.StateFlow

@Composable
fun MiniPlayerBar(
    playbackState: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    navRailFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val track = playbackState.currentTrack ?: return
    val focusManager = LocalFocusManager.current
    val accent = playbackState.palette.accent
    val bgTint = playbackState.palette.primary.copy(alpha = 0.28f)
    var cardFocused by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 4.dp),
        shape = RoundedCornerShape(14.dp),
        color = AmpColors.SurfaceGlass,
        border = BorderStroke(
            width = if (cardFocused) 2.dp else 1.dp,
            color = if (cardFocused) accent else AmpColors.Divider,
        ),
        shadowElevation = 10.dp,
    ) {
        Column(
            modifier = Modifier.background(
                Brush.horizontalGradient(
                    colors = listOf(bgTint, Color.Transparent, Color.Transparent)
                )
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .onKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft && navRailFocusRequester != null) {
                            val moved = runCatching { focusManager.moveFocus(FocusDirection.Left) }.getOrDefault(false)
                            if (moved) true else runCatching {
                                navRailFocusRequester.requestFocus()
                                true
                            }.getOrDefault(false)
                        } else {
                            false
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (cardFocused) accent.copy(alpha = 0.16f) else Color.Transparent)
                        .onFocusChanged { cardFocused = it.isFocused }
                        .clickable(onClick = onOpenNowPlaying)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.size(38.dp)) {
                        AsyncImage(
                            model = playbackState.artworkUrl,
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .matchParentSize()
                                .clip(RoundedCornerShape(7.dp)),
                        )
                        if (playbackState.isPlaying) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(2.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(Color(0xCC06070A))
                                    .padding(2.dp),
                            ) {
                                MiniEqualizerBars(
                                    isPlaying = true,
                                    color = accent,
                                    modifier = Modifier.size(10.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = AmpColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = listOfNotNull(
                                track.grandparentTitle ?: track.parentTitle,
                                track.parentTitle?.takeIf { !track.grandparentTitle.isNullOrBlank() && it != track.grandparentTitle },
                                playbackState.audioBadge.takeIf { it.isNotBlank() },
                            ).joinToString(" • "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                AmpPillButton(
                    label = "Prev",
                    icon = Icons.Rounded.SkipPrevious,
                    compact = true,
                    accentColor = accent,
                    onClick = onSkipPrevious,
                )
                AmpPillButton(
                    label = if (playbackState.isPlaying) "Pause" else "Play",
                    icon = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    compact = true,
                    selected = playbackState.isPlaying,
                    accentColor = accent,
                    onClick = onTogglePlayPause,
                )
                AmpPillButton(
                    label = "Next",
                    icon = Icons.Rounded.SkipNext,
                    compact = true,
                    accentColor = accent,
                    onClick = onSkipNext,
                )
            }

            MiniProgressStrip(progressFlow = progressFlow, accent = accent)
        }
    }
}

@Composable
private fun MiniProgressStrip(
    progressFlow: StateFlow<PlaybackProgress>,
    accent: Color,
) {
    val progressState by progressFlow.collectAsState()
    val fraction = if (progressState.durationMs > 0L) {
        (progressState.positionMs.toFloat() / progressState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    LinearProgressIndicator(
        progress = { fraction },
        color = accent,
        trackColor = Color(0x22FFFFFF),
        modifier = Modifier
            .fillMaxWidth()
            .height(2.5.dp),
    )
}
