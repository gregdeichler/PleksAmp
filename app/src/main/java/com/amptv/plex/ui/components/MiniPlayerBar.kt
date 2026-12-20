package com.amptv.plex.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.amptv.plex.audio.AudioSpectrumBus
import com.amptv.plex.audio.PlaybackProgress
import com.amptv.plex.audio.PlaybackUiState
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.flow.StateFlow

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MiniPlayerBar(
    playbackState: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    miniBarGroupRequester: FocusRequester = remember { FocusRequester() },
    upTargetRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val track = playbackState.currentTrack ?: return
    val accent by animateColorAsState(playbackState.palette.accent, tween(650), label = "miniAccent")
    val bgTint by animateColorAsState(playbackState.palette.secondary, tween(650), label = "miniBg")
    val cardFocus = remember { FocusRequester() }
    var cardFocused by remember { mutableStateOf(false) }

    val artScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (cardFocused) 1.07f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 440f),
        label = "miniArtScale",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.horizontalGradient(
                    colors = listOf(Color(0xF5090B10), bgTint.copy(alpha = 0.94f), Color(0xF50A0C12))
                )
            )
            .focusRequester(miniBarGroupRequester)
            .focusProperties {
                if (upTargetRequester != null) up = upTargetRequester
                right = FocusRequester.Cancel
                down = FocusRequester.Cancel
            }
            .focusRestorer { cardFocus },
    ) {
        // Smoked-glass specular top rim
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.75.dp)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(accent.copy(alpha = 0.42f), Color(0x28FFFFFF), Color.Transparent)
                    )
                ),
        )
        KineticMiniProgressBar(
            progressFlow = progressFlow,
            isPlaying = playbackState.isPlaying,
            accentColor = accent,
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(cardFocus)
                    .clip(RoundedCornerShape(10.dp))
                    .ampFocusHalo(focused = cardFocused, accentColor = accent, cornerRadius = 10.dp)
                    .background(if (cardFocused) accent.copy(alpha = 0.16f) else Color.Transparent)
                    .onFocusChanged { cardFocused = it.isFocused }
                    .clickable(onClick = onOpenNowPlaying)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .graphicsLayer {
                            scaleX = artScale
                            scaleY = artScale
                        }
                        .clip(RoundedCornerShape(7.dp))
                        .background(AmpColors.SurfaceElevated),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!playbackState.artworkUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = playbackState.artworkUrl,
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (playbackState.isPlaying) {
                            MiniEqualizerBars(
                                isPlaying = true,
                                color = accent,
                                modifier = Modifier.size(14.dp, 12.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = AmpColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        val badge = playbackState.audioBadge
                        if (badge.isNotBlank()) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(5.dp),
                                color = accent.copy(alpha = 0.16f),
                                border = BorderStroke(0.5.dp, accent.copy(alpha = 0.45f)),
                            ) {
                                Text(
                                    text = badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = listOfNotNull(track.grandparentTitle, track.parentTitle).joinToString(" • "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AmpColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (cardFocused) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Now Playing ▸",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MiniTransportCircle(
                    icon = Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous",
                    accentColor = accent,
                    onClick = onSkipPrevious,
                )
                MiniTransportCircle(
                    icon = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                    accentColor = accent,
                    selected = true,
                    onClick = onTogglePlayPause,
                )
                MiniTransportCircle(
                    icon = Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    accentColor = accent,
                    onClick = onSkipNext,
                )
            }
        }
    }
}

@Composable
private fun MiniTransportCircle(
    icon: ImageVector,
    contentDescription: String,
    accentColor: Color,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (focused) 1.12f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 460f),
        label = "miniCircleScale",
    )
    val bg by animateColorAsState(
        targetValue = when {
            focused -> accentColor
            selected -> accentColor.copy(alpha = 0.24f)
            else -> AmpColors.SurfaceElevated
        },
        animationSpec = tween(140),
        label = "miniCircleBg",
    )
    val fg by animateColorAsState(
        targetValue = when {
            focused -> Color(0xFF100E08)
            selected -> accentColor
            else -> AmpColors.TextPrimary
        },
        animationSpec = tween(140),
        label = "miniCircleFg",
    )
    Surface(
        modifier = Modifier
            .size(34.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .ampFocusHalo(focused = focused, accentColor = accentColor, circular = true)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = bg,
        border = if (focused) null else BorderStroke(1.dp, if (selected) accentColor.copy(alpha = 0.45f) else AmpColors.Divider),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = fg,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun KineticMiniProgressBar(
    progressFlow: StateFlow<PlaybackProgress>,
    isPlaying: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val progress by progressFlow.collectAsState()
    val frac = if (progress.durationMs > 0L) {
        (progress.positionMs.toFloat() / progress.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val pulseTick = remember { mutableLongStateOf(0L) }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        while (true) {
            withFrameNanos { pulseTick.longValue++ }
        }
    }
    val brush = remember(accentColor) {
        Brush.horizontalGradient(listOf(accentColor.copy(alpha = 0.55f), accentColor, Color(0xFFFFF5DC)))
    }
    Canvas(modifier = modifier) {
        pulseTick.longValue
        drawRect(color = Color(0x28FFFFFF))
        val fillW = size.width * frac
        if (fillW > 0.5f) {
            drawRect(brush = brush, size = Size(fillW, size.height))
            val energy = if (isPlaying) AudioSpectrumBus.read().energy else 0f
            val tipR = (3.5.dp.toPx() + energy * 2.0.dp.toPx())
            drawCircle(
                color = accentColor.copy(alpha = 0.40f),
                radius = tipR * 1.8f,
                center = Offset(fillW, size.height * 0.5f),
            )
            drawCircle(
                color = Color(0xFFFFF5DC),
                radius = tipR * 0.65f,
                center = Offset(fillW, size.height * 0.5f),
            )
        }
    }
}
