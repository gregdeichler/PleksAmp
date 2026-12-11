package com.amptv.plex.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.amptv.plex.audio.AudioSpectrumBus
import com.amptv.plex.audio.AudioVisualFrame
import com.amptv.plex.audio.DynamicPalette
import com.amptv.plex.data.local.VisualizerMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun CinemaMeshBackdrop(
    palette: DynamicPalette,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "meshDrift")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(26_000, easing = LinearEasing), RepeatMode.Restart),
        label = "meshPhase",
    )

    Canvas(modifier = modifier) {
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(palette.secondary, Color(0xFF07080C), Color(0xFF040507)),
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            )
        )

        val orb1 = Offset(
            x = size.width * (0.26f + 0.08f * cos(phase)),
            y = size.height * (0.30f + 0.10f * sin(phase)),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(palette.primary.copy(alpha = 0.72f), Color.Transparent),
                center = orb1,
                radius = size.maxDimension * 0.58f,
            ),
            radius = size.maxDimension * 0.58f,
            center = orb1,
        )

        val orb2 = Offset(
            x = size.width * (0.76f + 0.09f * sin(phase * 0.8f)),
            y = size.height * (0.68f + 0.08f * cos(phase * 0.8f)),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(palette.glow.copy(alpha = 0.52f), Color.Transparent),
                center = orb2,
                radius = size.maxDimension * 0.52f,
            ),
            radius = size.maxDimension * 0.52f,
            center = orb2,
        )

        val orb3 = Offset(
            x = size.width * (0.52f + 0.06f * cos(phase * 1.2f)),
            y = size.height * (0.18f + 0.06f * sin(phase * 1.2f)),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(palette.accent.copy(alpha = 0.22f), Color.Transparent),
                center = orb3,
                radius = size.maxDimension * 0.42f,
            ),
            radius = size.maxDimension * 0.42f,
            center = orb3,
        )
    }
}

@Composable
fun VinylTurntableView(
    artworkUrl: String?,
    title: String,
    isPlaying: Boolean,
    accentColor: Color,
    size: Dp = 220.dp,
    modifier: Modifier = Modifier,
) {
    var rotationDeg by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying) {
        while (isActive && isPlaying) {
            rotationDeg = (rotationDeg + 2.2f) % 360f
            delay(16L)
        }
    }

    val slideFraction by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.35f,
        animationSpec = tween(700),
        label = "vinylSlide",
    )
    val tonearmAngle by animateFloatAsState(
        targetValue = if (isPlaying) 24f else 4f,
        animationSpec = tween(550),
        label = "tonearmAngle",
    )

    Box(
        modifier = modifier
            .width(size + (size * 0.44f))
            .height(size),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = size * (0.36f * slideFraction))
                .size(size * 0.94f)
                .rotate(rotationDeg),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = this.size.minDimension / 2f
                val center = Offset(r, r)

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF1F2127), Color(0xFF0A0B0E), Color(0xFF191B20), Color(0xFF08090C)),
                        center = center,
                        radius = r,
                    ),
                    radius = r,
                    center = center,
                )

                for (g in 4..13) {
                    val grooveR = r * (0.42f + g * 0.042f)
                    drawCircle(
                        color = Color(0x26FFFFFF),
                        radius = grooveR,
                        center = center,
                        style = Stroke(width = 1.2f),
                    )
                }

                drawArc(
                    color = accentColor.copy(alpha = 0.16f),
                    startAngle = -35f,
                    sweepAngle = 55f,
                    useCenter = false,
                    style = Stroke(width = r * 0.32f),
                    topLeft = Offset(center.x - r * 0.68f, center.y - r * 0.68f),
                    size = Size(r * 1.36f, r * 1.36f),
                )
            }

            Surface(
                modifier = Modifier.size(size * 0.34f),
                shape = CircleShape,
                border = BorderStroke(2.dp, accentColor.copy(alpha = 0.85f)),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    AsyncImage(
                        model = artworkUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Surface(
                        modifier = Modifier.size(12.dp),
                        shape = CircleShape,
                        color = Color(0xFF0B0C10),
                        border = BorderStroke(1.dp, Color(0x88FFFFFF)),
                    ) {}
                }
            }
        }

        Canvas(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(size * 0.56f)
                .offset(x = 6.dp, y = (-6).dp),
        ) {
            val pivot = Offset(this.size.width * 0.78f, this.size.height * 0.18f)
            val rad = Math.toRadians((115.0 + tonearmAngle))
            val armLen = this.size.minDimension * 0.76f
            val tip = Offset(
                x = pivot.x + (cos(rad) * armLen).toFloat(),
                y = pivot.y + (sin(rad) * armLen).toFloat(),
            )
            drawCircle(color = Color(0xFFCFD6E4), radius = 11f, center = pivot)
            drawLine(
                color = Color(0xFFE2E8F0),
                start = pivot,
                end = tip,
                strokeWidth = 5f,
                cap = StrokeCap.Round,
            )
            drawCircle(color = accentColor, radius = 6f, center = tip)
        }

        Surface(
            modifier = Modifier.size(size),
            shape = RoundedCornerShape(18.dp),
            shadowElevation = 28.dp,
            border = BorderStroke(1.dp, Color(0x44FFFFFF)),
        ) {
            AsyncImage(
                model = artworkUrl,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun DualVuMeters(
    isPlaying: Boolean,
    accentColor: Color,
    meterHeight: Dp = 70.dp,
    modifier: Modifier = Modifier,
) {
    var frame by remember { mutableStateOf(AudioVisualFrame()) }

    LaunchedEffect(isPlaying) {
        while (isActive) {
            frame = if (isPlaying) AudioSpectrumBus.read() else AudioVisualFrame()
            delay(33L)
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SingleVuMeter(
            channelLabel = "LEFT CH",
            level = frame.leftVu,
            accentColor = accentColor,
            modifier = Modifier.weight(1f).height(meterHeight),
        )
        SingleVuMeter(
            channelLabel = "RIGHT CH",
            level = frame.rightVu,
            accentColor = accentColor,
            modifier = Modifier.weight(1f).height(meterHeight),
        )
    }
}

@Composable
private fun SingleVuMeter(
    channelLabel: String,
    level: Float,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Color(0xAA0C0D12),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
    ) {
        Box(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val pivot = Offset(size.width / 2f, size.height * 1.24f)
                val arcRadius = size.height * 1.02f

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accentColor.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width / 2f, size.height * 0.55f),
                        radius = size.width * 0.65f,
                    ),
                    radius = size.width * 0.65f,
                    center = Offset(size.width / 2f, size.height * 0.55f),
                )

                drawArc(
                    color = Color(0x66FFFFFF),
                    startAngle = -132f,
                    sweepAngle = 62f,
                    useCenter = false,
                    topLeft = Offset(pivot.x - arcRadius, pivot.y - arcRadius),
                    size = Size(arcRadius * 2f, arcRadius * 2f),
                    style = Stroke(width = 2.5f, cap = StrokeCap.Round),
                )
                drawArc(
                    color = Color(0xFFFF4D4F),
                    startAngle = -70f,
                    sweepAngle = 22f,
                    useCenter = false,
                    topLeft = Offset(pivot.x - arcRadius, pivot.y - arcRadius),
                    size = Size(arcRadius * 2f, arcRadius * 2f),
                    style = Stroke(width = 3.5f, cap = StrokeCap.Round),
                )

                for (t in 0..8) {
                    val deg = -132.0 + t * (84.0 / 8.0)
                    val rad = Math.toRadians(deg)
                    val inner = arcRadius - 7f
                    val outer = arcRadius + 3f
                    drawLine(
                        color = if (t >= 7) Color(0xFFFF4D4F) else Color(0xAAFFFFFF),
                        start = Offset(pivot.x + (cos(rad) * inner).toFloat(), pivot.y + (sin(rad) * inner).toFloat()),
                        end = Offset(pivot.x + (cos(rad) * outer).toFloat(), pivot.y + (sin(rad) * outer).toFloat()),
                        strokeWidth = 1.8f,
                    )
                }

                val needleDeg = -132.0 + (level.coerceIn(0f, 1f) * 84.0)
                val needleRad = Math.toRadians(needleDeg)
                val needleEnd = Offset(
                    x = pivot.x + (cos(needleRad) * (arcRadius + 2f)).toFloat(),
                    y = pivot.y + (sin(needleRad) * (arcRadius + 2f)).toFloat(),
                )
                drawLine(
                    color = if (level > 0.82f) Color(0xFFFF5C5C) else accentColor,
                    start = pivot,
                    end = needleEnd,
                    strokeWidth = 3f,
                    cap = StrokeCap.Round,
                )
            }

            Column(
                modifier = Modifier.align(Alignment.BottomCenter),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "VU  •  $channelLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xBBFFFFFF),
                )
            }
        }
    }
}

@Composable
fun AudioVisualizer(
    mode: VisualizerMode,
    isPlaying: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    if (mode != VisualizerMode.SPECTRUM && mode != VisualizerMode.WAVEFORM) return

    var frame by remember { mutableStateOf(AudioVisualFrame()) }

    LaunchedEffect(isPlaying, mode) {
        while (isActive) {
            frame = if (isPlaying) {
                AudioSpectrumBus.read()
            } else {
                AudioVisualFrame(
                    bands = FloatArray(AudioSpectrumBus.BAND_COUNT) { idx -> frame.bands[idx] * 0.82f },
                    peaks = FloatArray(AudioSpectrumBus.BAND_COUNT) { idx -> frame.peaks[idx] * 0.86f },
                )
            }
            delay(33L)
        }
    }

    Canvas(modifier = modifier) {
        val count = frame.bands.size
        if (count == 0) return@Canvas

        when (mode) {
            VisualizerMode.SPECTRUM -> {
                // Precision 64-column hi-fi LED analyzer (slender segmented bars, no floating lines)
                val columns = 64
                val gap = 4.5f
                val barWidth = ((size.width - gap * (columns - 1)) / columns).coerceIn(2f, 6.5f)
                val totalUsed = columns * barWidth + (columns - 1) * gap
                val startX = ((size.width - totalUsed) / 2f).coerceAtLeast(0f)
                val maxHeight = size.height
                val segHeight = 4.5f
                val segGap = 2.5f
                val segPitch = segHeight + segGap
                val maxSegments = (maxHeight / segPitch).toInt().coerceAtLeast(1)

                for (col in 0 until columns) {
                    val fPos = col.toFloat() / (columns - 1) * (count - 1)
                    val lo = fPos.toInt().coerceIn(0, count - 1)
                    val hi = (lo + 1).coerceIn(0, count - 1)
                    val frac = fPos - lo
                    val level = (frame.bands[lo] * (1f - frac) + frame.bands[hi] * frac).coerceIn(0.03f, 1f)

                    val activeSegments = (level * maxSegments).toInt().coerceAtLeast(1)
                    val x = startX + col * (barWidth + gap)

                    for (s in 0 until activeSegments) {
                        val ratio = s.toFloat() / maxSegments.toFloat()
                        val segY = maxHeight - ((s + 1) * segPitch) + segGap
                        val segColor = when {
                            ratio > 0.82f -> Color(0xFFFFF2CC)
                            ratio > 0.55f -> accentColor
                            else -> accentColor.copy(alpha = 0.42f + ratio * 0.85f)
                        }
                        drawRoundRect(
                            color = segColor,
                            topLeft = Offset(x, segY),
                            size = Size(barWidth, segHeight),
                            cornerRadius = CornerRadius(1.5f, 1.5f),
                        )
                    }
                }
            }

            VisualizerMode.WAVEFORM -> {
                val midY = size.height / 2f
                val stepX = size.width / (count - 1).coerceAtLeast(1)
                val pathTop = Path()
                val pathBottom = Path()
                for (i in 0 until count) {
                    val x = i * stepX
                    val amp = frame.bands[i].coerceIn(0.04f, 1f) * (size.height * 0.46f)
                    if (i == 0) {
                        pathTop.moveTo(x, midY - amp)
                        pathBottom.moveTo(x, midY + amp)
                    } else {
                        val prevX = (i - 1) * stepX
                        val cx = (prevX + x) / 2f
                        val prevAmp = frame.bands[i - 1].coerceIn(0.04f, 1f) * (size.height * 0.46f)
                        pathTop.cubicTo(cx, midY - prevAmp, cx, midY - amp, x, midY - amp)
                        pathBottom.cubicTo(cx, midY + prevAmp, cx, midY + amp, x, midY + amp)
                    }
                }
                drawPath(pathTop, color = accentColor, style = Stroke(width = 3.5f, cap = StrokeCap.Round))
                drawPath(pathBottom, color = accentColor.copy(alpha = 0.45f), style = Stroke(width = 2.5f, cap = StrokeCap.Round))
            }

            else -> Unit
        }
    }
}
