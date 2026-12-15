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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.amptv.plex.audio.AudioSpectrumBus
import com.amptv.plex.audio.DynamicPalette
import com.amptv.plex.data.local.VisualizerMode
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

    Box(
        modifier = modifier.drawWithCache {
            val maxDim = size.maxDimension.coerceAtLeast(1f)
            val baseBrush = Brush.linearGradient(
                colors = listOf(palette.secondary, Color(0xFF06070B), Color(0xFF030407)),
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            )
            val orb1Radius = maxDim * 0.62f
            val orb1Brush = Brush.radialGradient(
                colors = listOf(palette.primary.copy(alpha = 0.78f), Color.Transparent),
                center = Offset.Zero,
                radius = orb1Radius,
            )
            val orb2Radius = maxDim * 0.56f
            val orb2Brush = Brush.radialGradient(
                colors = listOf(palette.glow.copy(alpha = 0.54f), Color.Transparent),
                center = Offset.Zero,
                radius = orb2Radius,
            )
            val orb3Radius = maxDim * 0.44f
            val orb3Brush = Brush.radialGradient(
                colors = listOf(palette.accent.copy(alpha = 0.24f), Color.Transparent),
                center = Offset.Zero,
                radius = orb3Radius,
            )
            val vignetteBrush = Brush.radialGradient(
                colors = listOf(Color.Transparent, Color(0x88030407)),
                center = Offset(size.width * 0.5f, size.height * 0.5f),
                radius = maxDim * 0.78f,
            )

            onDrawBehind {
                drawRect(brush = baseBrush)

                val p1x = size.width * (0.26f + 0.08f * cos(phase))
                val p1y = size.height * (0.30f + 0.10f * sin(phase))
                withTransform({ translate(left = p1x, top = p1y) }) {
                    drawCircle(brush = orb1Brush, radius = orb1Radius, center = Offset.Zero)
                }

                val p2x = size.width * (0.76f + 0.09f * sin(phase * 0.8f))
                val p2y = size.height * (0.68f + 0.08f * cos(phase * 0.8f))
                withTransform({ translate(left = p2x, top = p2y) }) {
                    drawCircle(brush = orb2Brush, radius = orb2Radius, center = Offset.Zero)
                }

                val p3x = size.width * (0.52f + 0.06f * cos(phase * 1.2f))
                val p3y = size.height * (0.18f + 0.06f * sin(phase * 1.2f))
                withTransform({ translate(left = p3x, top = p3y) }) {
                    drawCircle(brush = orb3Brush, radius = orb3Radius, center = Offset.Zero)
                }

                drawRect(brush = vignetteBrush)
            }
        }
    )
}

@Composable
fun VinylTurntableView(
    artworkUrl: String?,
    title: String,
    isPlaying: Boolean,
    accentColor: Color,
    size: Dp = 200.dp,
    modifier: Modifier = Modifier,
) {
    var rotationDeg by remember { mutableFloatStateOf(0f) }
    // Authentic 33 1/3 RPM platter angular speed (~42 deg/s) with smooth inertia spin-up/down
    val angularVelocity by animateFloatAsState(
        targetValue = if (isPlaying) 42f else 0f,
        animationSpec = tween(700),
        label = "platterSpeed",
    )
    LaunchedEffect(angularVelocity > 0.1f) {
        if (angularVelocity <= 0.1f) return@LaunchedEffect
        var lastNanos = withFrameNanos { it }
        while (angularVelocity > 0.1f) {
            val now = withFrameNanos { it }
            val dtSec = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastNanos = now
            rotationDeg = (rotationDeg + angularVelocity * dtSec) % 360f
        }
    }

    val platterSize = size * 1.12f

    Box(
        modifier = modifier.size(platterSize),
        contentAlignment = Alignment.Center,
    ) {
        // 1. Recessed ambient plinth shadow & brushed dark-titanium platter bezel
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val center = Offset(cx, cy)
            val r = this.size.minDimension / 2f

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xBB000000), Color(0x55000000), Color.Transparent),
                    center = Offset(cx, cy + r * 0.04f),
                    radius = r * 1.03f,
                ),
                radius = r * 1.03f,
                center = Offset(cx, cy + r * 0.04f),
            )
            // Outer turntable platter bezel lip
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF2B313E), Color(0xFF13161E), Color(0xFF202530)),
                    start = Offset.Zero,
                    end = Offset(this.size.width, this.size.height),
                ),
                radius = r * 0.99f,
                center = center,
            )
            drawCircle(
                color = Color(0x28FFFFFF),
                radius = r * 0.985f,
                center = center,
                style = Stroke(width = 1.2f),
            )
        }

        // 2. Rotating 12-inch audiophile LP with 44 micro-grooves, track bands, dead-wax, label & spindle
        Box(
            modifier = Modifier
                .size(platterSize * 0.955f)
                .graphicsLayer { rotationZ = rotationDeg }
                .drawWithCache {
                    val r = this.size.minDimension / 2f
                    val center = Offset(r, r)
                    val vinylBrush = Brush.radialGradient(
                        0.0f to Color(0xFF0A0B0F),
                        0.45f to Color(0xFF08090D),
                        0.52f to Color(0xFF151720),
                        0.76f to Color(0xFF090A0F),
                        0.93f to Color(0xFF13161E),
                        1.0f to Color(0xFF050609),
                        center = center,
                        radius = r,
                    )
                    val deadWaxBrush = Brush.radialGradient(
                        0.44f to Color(0xFF07080C),
                        0.50f to Color(0xFF12141B),
                        0.53f to Color.Transparent,
                        center = center,
                        radius = r,
                    )
                    onDrawBehind {
                        drawCircle(brush = vinylBrush, radius = r, center = center)
                        // Subtle darker dead-wax run-out groove near label
                        drawCircle(brush = deadWaxBrush, radius = r * 0.53f, center = center)
                        drawCircle(
                            color = Color(0x16FFFFFF),
                            radius = r * 0.495f,
                            center = center,
                            style = Stroke(width = 0.8f),
                        )
                        // 44 fine micro-grooves with realistic track-separator silent bands
                        for (g in 0 until 44) {
                            if (g in 13..14 || g in 26..27 || g in 37..38) continue
                            val grooveR = r * (0.525f + (g / 43f) * 0.435f)
                            val alpha = when {
                                g % 5 == 0 -> 0.11f
                                g % 2 == 0 -> 0.06f
                                else -> 0.035f
                            }
                            drawCircle(
                                color = Color.White.copy(alpha = alpha),
                                radius = grooveR,
                                center = center,
                                style = Stroke(width = if (g % 5 == 0) 0.85f else 0.65f),
                            )
                        }
                        // Outer pressed vinyl bevel
                        drawCircle(
                            color = Color(0x28FFFFFF),
                            radius = r - 0.8f,
                            center = center,
                            style = Stroke(width = 1.4f),
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            // Circular center LP label with album art + inner press ring + 3D brushed-steel spindle
            Box(
                modifier = Modifier
                    .size(platterSize * 0.46f)
                    .clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = artworkUrl,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val lr = this.size.minDimension / 2f
                    val lc = Offset(lr, lr)
                    // Pressed label edge & subtle inner die ring
                    drawCircle(
                        color = accentColor.copy(alpha = 0.65f),
                        radius = lr - 1f,
                        center = lc,
                        style = Stroke(width = 2.2f),
                    )
                    drawCircle(
                        color = Color(0x38000000),
                        radius = lr * 0.44f,
                        center = lc,
                        style = Stroke(width = 1.4f),
                    )
                    drawCircle(
                        color = Color(0x33FFFFFF),
                        radius = lr * 0.43f,
                        center = lc,
                        style = Stroke(width = 0.9f),
                    )
                    // 3D brushed-steel center spindle
                    val spindleHoleR = (lr * 0.13f).coerceAtLeast(8f)
                    val spindlePinR = (lr * 0.085f).coerceAtLeast(5.5f)
                    drawCircle(color = Color(0xFF0A0B0E), radius = spindleHoleR, center = lc)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFFF3F6FC), Color(0xFFA0AAB8), Color(0xFF474E5C)),
                            center = Offset(lc.x - spindlePinR * 0.25f, lc.y - spindlePinR * 0.25f),
                            radius = spindlePinR * 1.1f,
                        ),
                        radius = spindlePinR,
                        center = lc,
                    )
                    drawCircle(
                        color = Color(0xCCFFFFFF),
                        radius = spindlePinR * 0.28f,
                        center = Offset(lc.x - spindlePinR * 0.28f, lc.y - spindlePinR * 0.28f),
                    )
                }
            }
        }

        // 3. Stationary studio anisotropic light reflections across the spinning grooves
        Canvas(modifier = Modifier.size(platterSize * 0.955f)) {
            val r = this.size.minDimension / 2f
            val center = Offset(r, r)
            val grooveMidR = r * 0.72f
            drawCircle(
                brush = Brush.sweepGradient(
                    0.00f to Color.Transparent,
                    0.07f to Color(0x16FFFFFF),
                    0.13f to accentColor.copy(alpha = 0.10f),
                    0.20f to Color.Transparent,
                    0.50f to Color.Transparent,
                    0.57f to Color(0x12FFFFFF),
                    0.63f to accentColor.copy(alpha = 0.07f),
                    0.70f to Color.Transparent,
                    1.00f to Color.Transparent,
                    center = center,
                ),
                radius = grooveMidR,
                center = center,
                style = Stroke(width = r * 0.46f),
            )
        }
    }
}

@Composable
fun DualVuMeters(
    isPlaying: Boolean,
    accentColor: Color,
    meterHeight: Dp = 78.dp,
    modifier: Modifier = Modifier,
) {
    var frameTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(isPlaying) {
        if (!isPlaying) {
            frameTick = 0L
            return@LaunchedEffect
        }
        while (true) {
            withFrameNanos {
                frameTick++
            }
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SingleVuMeter(
            channelLabel = "LEFT CH",
            isLeft = true,
            isPlaying = isPlaying,
            frameTick = frameTick,
            accentColor = accentColor,
            modifier = Modifier
                .weight(1f)
                .height(meterHeight),
        )
        SingleVuMeter(
            channelLabel = "RIGHT CH",
            isLeft = false,
            isPlaying = isPlaying,
            frameTick = frameTick,
            accentColor = accentColor,
            modifier = Modifier
                .weight(1f)
                .height(meterHeight),
        )
    }
}

@Composable
private fun SingleVuMeter(
    channelLabel: String,
    isLeft: Boolean,
    isPlaying: Boolean,
    frameTick: Long,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val lampColor = remember(accentColor) { accentColor.copy(alpha = 0.22f) }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Color(0xBB0A0C12),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.48f)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                @Suppress("UNUSED_VARIABLE")
                val tick = frameTick
                val frame = if (isPlaying) AudioSpectrumBus.read() else null
                val level = if (frame != null) (if (isLeft) frame.leftVu else frame.rightVu) else 0f
                val peakHold = if (frame != null) (if (isLeft) frame.leftPeakHold else frame.rightPeakHold) else 0f

                val pivot = Offset(size.width / 2f, size.height * 1.24f)
                val arcRadius = size.height * 1.02f

                drawCircle(
                    color = lampColor,
                    radius = size.width * 0.45f,
                    center = Offset(size.width / 2f, size.height * 0.62f),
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

                val peakHot = peakHold > 0.84f
                val ledPos = Offset(size.width - 10f, 10f)
                if (peakHot) {
                    drawCircle(
                        color = Color(0x66FF4D4F),
                        radius = 9f,
                        center = ledPos,
                    )
                }
                drawCircle(
                    color = if (peakHot) Color(0xFFFF4D4F) else Color(0x33FFFFFF),
                    radius = 4f,
                    center = ledPos,
                )
            }

            Column(
                modifier = Modifier.align(Alignment.BottomCenter),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "VU  •  $channelLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xC8FFFFFF),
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

    var frameTick by remember { mutableLongStateOf(0L) }
    val pathTop = remember { Path() }
    val pathBottom = remember { Path() }
    val pathFill = remember { Path() }
    val waveFillBrush = remember(accentColor) {
        Brush.verticalGradient(
            colors = listOf(
                accentColor.copy(alpha = 0.24f),
                accentColor.copy(alpha = 0.06f),
                accentColor.copy(alpha = 0.24f),
            )
        )
    }

    LaunchedEffect(isPlaying, mode) {
        if (!isPlaying) {
            frameTick = 0L
            return@LaunchedEffect
        }
        while (true) {
            withFrameNanos {
                frameTick++
            }
        }
    }

    Canvas(modifier = modifier) {
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick
        val frame = if (isPlaying) AudioSpectrumBus.read() else null
        val bands = frame?.bands
        val peaks = frame?.peaks
        val count = bands?.size ?: AudioSpectrumBus.BAND_COUNT

        when (mode) {
            VisualizerMode.SPECTRUM -> {
                val columns = 40
                val gap = 4.5f
                val barWidth = ((size.width - gap * (columns - 1)) / columns).coerceIn(2.5f, 8f)
                val totalUsed = columns * barWidth + (columns - 1) * gap
                val startX = ((size.width - totalUsed) / 2f).coerceAtLeast(0f)
                val maxHeight = size.height * 0.88f
                val segHeight = 4.5f
                val segGap = 2.5f
                val segPitch = segHeight + segGap
                val maxSegments = (maxHeight / segPitch).toInt().coerceAtLeast(1)

                for (col in 0 until columns) {
                    val fPos = col.toFloat() / (columns - 1) * (count - 1)
                    val lo = fPos.toInt().coerceIn(0, count - 1)
                    val hi = (lo + 1).coerceIn(0, count - 1)
                    val frac = fPos - lo
                    val level = if (bands != null) {
                        (bands[lo] * (1f - frac) + bands[hi] * frac).coerceIn(0.03f, 1f)
                    } else 0.03f
                    val peakLevel = if (peaks != null) {
                        (peaks[lo] * (1f - frac) + peaks[hi] * frac).coerceIn(0.03f, 1f)
                    } else 0.03f

                    val activeSegments = (level * maxSegments).toInt().coerceAtLeast(1)
                    val peakSegment = (peakLevel * maxSegments).toInt().coerceIn(activeSegments, maxSegments)
                    val x = startX + col * (barWidth + gap)

                    for (s in 0 until activeSegments) {
                        val ratio = s.toFloat() / maxSegments.toFloat()
                        val segY = maxHeight - ((s + 1) * segPitch) + segGap
                        val segColor = when {
                            ratio > 0.82f -> Color(0xFFFFF4D2)
                            ratio > 0.55f -> accentColor
                            else -> accentColor.copy(alpha = 0.40f + ratio * 0.85f)
                        }
                        drawRoundRect(
                            color = segColor,
                            topLeft = Offset(x, segY),
                            size = Size(barWidth, segHeight),
                            cornerRadius = CornerRadius(1.5f, 1.5f),
                        )
                    }

                    if (isPlaying && peakSegment > activeSegments) {
                        val capY = maxHeight - (peakSegment * segPitch) + segGap
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.88f),
                            topLeft = Offset(x, capY),
                            size = Size(barWidth, 2.5f),
                            cornerRadius = CornerRadius(1f, 1f),
                        )
                    }

                    val reflH = (level * size.height * 0.10f).coerceAtLeast(1.5f)
                    drawRoundRect(
                        color = accentColor.copy(alpha = 0.16f),
                        topLeft = Offset(x, maxHeight + 2f),
                        size = Size(barWidth, reflH),
                        cornerRadius = CornerRadius(1.5f, 1.5f),
                    )
                }
            }

            VisualizerMode.WAVEFORM -> {
                val midY = size.height / 2f
                val stepX = size.width / (count - 1).coerceAtLeast(1)
                pathTop.reset()
                pathBottom.reset()
                pathFill.reset()

                for (i in 0 until count) {
                    val x = i * stepX
                    val raw = bands?.get(i) ?: 0.04f
                    val amp = raw.coerceIn(0.04f, 1f) * (size.height * 0.44f)
                    if (i == 0) {
                        pathTop.moveTo(x, midY - amp)
                        pathBottom.moveTo(x, midY + amp)
                        pathFill.moveTo(x, midY - amp)
                    } else {
                        val prevX = (i - 1) * stepX
                        val cx = (prevX + x) / 2f
                        val prevAmp = (bands?.get(i - 1) ?: 0.04f).coerceIn(0.04f, 1f) * (size.height * 0.44f)
                        pathTop.cubicTo(cx, midY - prevAmp, cx, midY - amp, x, midY - amp)
                        pathBottom.cubicTo(cx, midY + prevAmp, cx, midY + amp, x, midY + amp)
                        pathFill.cubicTo(cx, midY - prevAmp, cx, midY - amp, x, midY - amp)
                    }
                }
                for (i in (count - 1) downTo 0) {
                    val x = i * stepX
                    val amp = (bands?.get(i) ?: 0.04f).coerceIn(0.04f, 1f) * (size.height * 0.44f)
                    if (i == count - 1) {
                        pathFill.lineTo(x, midY + amp)
                    } else {
                        val nextX = (i + 1) * stepX
                        val cx = (nextX + x) / 2f
                        val nextAmp = (bands?.get(i + 1) ?: 0.04f).coerceIn(0.04f, 1f) * (size.height * 0.44f)
                        pathFill.cubicTo(cx, midY + nextAmp, cx, midY + amp, x, midY + amp)
                    }
                }
                pathFill.close()

                drawPath(path = pathFill, brush = waveFillBrush)
                drawPath(pathTop, color = accentColor, style = Stroke(width = 3.2f, cap = StrokeCap.Round))
                drawPath(pathBottom, color = accentColor.copy(alpha = 0.55f), style = Stroke(width = 2.4f, cap = StrokeCap.Round))
            }

            else -> Unit
        }
    }
}
