package com.amptv.plex.ui.components.visualizers

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.amptv.plex.audio.DynamicPalette
import com.amptv.plex.audio.PlaybackProgress
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private class HarmonicHaloState {
    val cosLut = FloatArray(64) { i -> cos(-PI / 2.0 + i * (2.0 * PI / 64.0)).toFloat() }
    val sinLut = FloatArray(64) { i -> sin(-PI / 2.0 + i * (2.0 * PI / 64.0)).toFloat() }
    val tipX = FloatArray(64)
    val tipY = FloatArray(64)
    val innerRingPath = Path()
    val auraPath = Path()

    // 4-slot pooled beat shockwave ring buffer
    val waveProgress = FloatArray(4) { -1f }
    val waveStrength = FloatArray(4)
    var waveWriteIdx = 0
    var lastBeatCounter = -1
    var lastFrameSec = 0f

    fun stepShockwaves(beatCounter: Int, beatPulse: Float, timeSec: Float) {
        val dt = (timeSec - lastFrameSec).coerceIn(0.001f, 0.05f)
        lastFrameSec = timeSec
        if (lastBeatCounter >= 0 && beatCounter != lastBeatCounter && beatPulse > 0.25f) {
            waveProgress[waveWriteIdx] = 0f
            waveStrength[waveWriteIdx] = beatPulse.coerceIn(0.45f, 1f)
            waveWriteIdx = (waveWriteIdx + 1) and 3
        }
        lastBeatCounter = beatCounter
        for (i in 0..3) {
            if (waveProgress[i] >= 0f) {
                val next = waveProgress[i] + dt / 0.85f
                waveProgress[i] = if (next >= 1f) -1f else next
            }
        }
    }
}

/**
 * Spotify / Audiophile "Harmonic Halo" polar visualizer framing circular album artwork with:
 * - cached sub-bass breathing aura
 * - 2-harmonic inner liquid ring
 * - 64-spoke stereo-mirrored polar capsules (auto-steps to 32 on slow frames) + outer aura ribbon
 * - 4-slot pooled beat shockwave ripples
 */
@Composable
fun HarmonicHaloStage(
    artworkUrl: String?,
    title: String,
    clock: CinemaVisualClock,
    palette: DynamicPalette,
    stageSize: Dp,
    artSize: Dp,
    modifier: Modifier = Modifier,
) {
    val state = remember { HarmonicHaloState() }
    val context = LocalContext.current
    val artRequest = remember(artworkUrl) {
        ImageRequest.Builder(context)
            .data(artworkUrl)
            .size(512)
            .crossfade(350)
            .build()
    }

    Box(
        modifier = modifier.size(stageSize),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val maxR = size.minDimension * 0.5f
                    val auraBrush = Brush.radialGradient(
                        colors = listOf(
                            palette.accent.copy(alpha = 0.34f),
                            palette.glow.copy(alpha = 0.18f),
                            Color.Transparent,
                        ),
                        center = Offset.Zero,
                        radius = maxR,
                    )
                    val ribbonFill = Brush.radialGradient(
                        colors = listOf(palette.accent.copy(alpha = 0.24f), palette.complement.copy(alpha = 0.08f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.5f),
                        radius = maxR,
                    )
                    onDrawBehind {
                        clock.frameTick.longValue
                        val frame = clock.scratchFrame
                        state.stepShockwaves(frame.beatCounter, frame.beatPulse, clock.orbitTimeSec)

                        val cx = size.width * 0.5f
                        val cy = size.height * 0.5f
                        val center = Offset(cx, cy)
                        val artR = (artSize.toPx() * 0.5f)
                        val maxDim = size.minDimension
                        val rInner = artR * (1.07f + clock.smoothBass * 0.045f)
                        val rBase = artR * 1.15f
                        val maxBarLen = (maxR - rBase).coerceAtLeast(10f) * 0.88f

                        // Layer 0: Sub-bass breathing aura
                        withTransform({
                            translate(cx, cy)
                            val s = 0.90f + clock.smoothBass * 0.16f + clock.smoothBeat * 0.07f
                            scale(s, s)
                        }) {
                            drawCircle(brush = auraBrush, radius = maxR, center = Offset.Zero)
                        }

                        // Layer 1: Inner 2-harmonic breathing liquid ring
                        state.innerRingPath.reset()
                        val phase = clock.timeSec
                        for (i in 0 until 64) {
                            val theta = i * (TAU_F / 64f)
                            val rMod = rInner +
                                clock.smoothBass * (maxDim * 0.014f) * sin(3f * theta + phase * 1.4f) +
                                clock.smoothEnergy * (maxDim * 0.008f) * cos(5f * theta - phase * 2.1f)
                            val px = cx + state.cosLut[i] * rMod
                            val py = cy + state.sinLut[i] * rMod
                            if (i == 0) state.innerRingPath.moveTo(px, py) else state.innerRingPath.lineTo(px, py)
                        }
                        state.innerRingPath.close()
                        drawPath(
                            state.innerRingPath,
                            color = palette.accent.copy(alpha = 0.22f + clock.smoothBass * 0.24f),
                            style = Stroke(width = 7.5f),
                        )
                        drawPath(
                            state.innerRingPath,
                            color = lerp(palette.accent, palette.highlight, clock.smoothBeat * 0.55f),
                            style = Stroke(width = 2.0f),
                        )

                        // Layer 2: Stereo-mirrored polar spokes (dynamic 64 -> 32 step-down on slow frames)
                        val spokeStep = if (clock.useReducedDetail) 2 else 1
                        val spokeCount = 64 / spokeStep
                        val barW = ((2f * PI.toFloat() * rBase) / spokeCount.toFloat() * 0.44f).coerceIn(2.0f, 5.2f)
                        for (i in 0 until 64 step spokeStep) {
                            val mirIdx = if (i < 32) i * 2 else (63 - i) * 2
                            val amp = frame.bands[mirIdx.coerceIn(0, 63)]
                            val peak = frame.peaks[mirIdx.coerceIn(0, 63)]
                            val len = (0.04f + amp * 0.96f) * maxBarLen
                            val rStart = rBase - len * 0.08f
                            val rEnd = rBase + len
                            val c = state.cosLut[i]
                            val s = state.sinLut[i]
                            state.tipX[i] = cx + c * rEnd
                            state.tipY[i] = cy + s * rEnd

                            val spokeColor = lerp(palette.accent, palette.highlight, (amp * 0.85f).coerceIn(0f, 1f))
                            drawLine(
                                color = spokeColor,
                                start = Offset(cx + c * rStart, cy + s * rStart),
                                end = Offset(state.tipX[i], state.tipY[i]),
                                strokeWidth = barW,
                                cap = StrokeCap.Round,
                            )
                            if (peak > amp + 0.05f) {
                                val pr = rBase + peak * maxBarLen
                                drawCircle(
                                    color = palette.highlight.copy(alpha = 0.82f),
                                    radius = barW * 0.44f,
                                    center = Offset(cx + c * pr, cy + s * pr),
                                )
                            }
                        }

                        // Smooth outer aura Bezier ribbon
                        state.auraPath.reset()
                        val firstIdx = 0
                        val lastIdx = 64 - spokeStep
                        val initMx = (state.tipX[lastIdx] + state.tipX[firstIdx]) * 0.5f
                        val initMy = (state.tipY[lastIdx] + state.tipY[firstIdx]) * 0.5f
                        state.auraPath.moveTo(initMx, initMy)
                        for (i in 0 until 64 step spokeStep) {
                            val next = (i + spokeStep) % 64
                            val mx = (state.tipX[i] + state.tipX[next]) * 0.5f
                            val my = (state.tipY[i] + state.tipY[next]) * 0.5f
                            state.auraPath.quadraticTo(state.tipX[i], state.tipY[i], mx, my)
                        }
                        state.auraPath.close()
                        drawPath(state.auraPath, brush = ribbonFill, alpha = 0.24f)
                        drawPath(state.auraPath, color = palette.glow.copy(alpha = 0.36f), style = Stroke(width = 3.5f))

                        // Layer 3: Pooled beat shockwave ripples
                        for (slot in 0..3) {
                            val prog = state.waveProgress[slot]
                            if (prog >= 0f) {
                                val eased = 1f - (1f - prog) * (1f - prog) * (1f - prog)
                                val waveR = rInner + eased * (maxR * 0.98f - rInner)
                                val alpha = (1f - prog) * (1f - prog) * 0.58f * state.waveStrength[slot]
                                drawCircle(
                                    color = palette.accent.copy(alpha = alpha),
                                    radius = waveR,
                                    center = center,
                                    style = Stroke(width = 3.5f * (1f - prog) + 0.8f),
                                )
                            }
                        }
                    }
                },
        ) {}

        // Floating circular album artwork breathing subtly with sub-bass
        AsyncImage(
            model = artRequest,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(artSize)
                .graphicsLayer {
                    clock.frameTick.longValue
                    val s = 1f + clock.smoothBass * 0.028f
                    scaleX = s
                    scaleY = s
                }
                .clip(CircleShape)
                .border(1.4.dp, Color(0x44FFFFFF), CircleShape)
                .background(Color(0xFF10131C)),
        )
    }
}

private class StrobeLut {
    val cos72 = FloatArray(72) { i -> cos(i * 5.0 * PI / 180.0).toFloat() }
    val sin72 = FloatArray(72) { i -> sin(i * 5.0 * PI / 180.0).toFloat() }
    val tonearmPath = Path()
}

/**
 * Technics SL-1200G / McIntosh-grade "Reference Turntable" featuring:
 * - Smooth 33 1/3 RPM inertia spin-up/down
 * - 72 machined die-cast strobe dots illuminated by a beat-pulsing pilot lamp at 215°
 * - Dual-lobe anisotropic micro-groove specular sheen with diffraction fringes
 * - Precision brushed-aluminum S-shaped tonearm tracking live song progress (isolated child composable!)
 */
@Composable
fun ReferenceTurntableView(
    artworkUrl: String?,
    title: String,
    isPlaying: Boolean,
    progressFlow: StateFlow<PlaybackProgress>,
    clock: CinemaVisualClock,
    palette: DynamicPalette,
    size: Dp = 196.dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lut = remember { StrobeLut() }
    var rotationDeg by remember { mutableFloatStateOf(0f) }
    var angularVelDegPerSec by remember { mutableFloatStateOf(if (isPlaying) 200f else 0f) }

    LaunchedEffect(isPlaying) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (lastNs == 0L) 0.016f else ((now - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNs = now
                val targetVel = if (isPlaying) 200f else 0f // 33 1/3 RPM = 200 deg/sec
                val accel = if (isPlaying) 260f else 190f
                if (angularVelDegPerSec < targetVel) {
                    angularVelDegPerSec = (angularVelDegPerSec + accel * dt).coerceAtMost(targetVel)
                } else if (angularVelDegPerSec > targetVel) {
                    angularVelDegPerSec = (angularVelDegPerSec - accel * dt).coerceAtLeast(targetVel)
                }
                if (angularVelDegPerSec > 0.2f) {
                    rotationDeg = (rotationDeg + angularVelDegPerSec * dt) % 360f
                }
            }
            if (!isPlaying && angularVelDegPerSec <= 0.2f) break
        }
    }

    val labelSize = size * 0.36f
    val stageW = size * 1.24f
    val stageH = size * 1.08f
    val artRequest = remember(artworkUrl) {
        ImageRequest.Builder(context)
            .data(artworkUrl)
            .size(360)
            .crossfade(350)
            .build()
    }

    Box(
        modifier = modifier.size(stageW, stageH),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier.size(size),
            contentAlignment = Alignment.Center,
        ) {
            // Static shadow + under-platter glow + vinyl grooves + machined strobe rim
            Canvas(modifier = Modifier.fillMaxSize()) {
                clock.frameTick.longValue
                val cx = this.size.width * 0.5f
                val cy = this.size.height * 0.5f
                val center = Offset(cx, cy)
                val r = this.size.minDimension * 0.5f

                // Warm plinth contact shadow & beat-reactive under-platter glow
                drawCircle(Color(0xB8000000), r * 0.99f, Offset(cx, cy + r * 0.055f))
                drawCircle(
                    color = palette.accent.copy(alpha = 0.12f + clock.smoothBass * 0.14f),
                    radius = r * 1.02f,
                    center = center,
                    style = Stroke(width = 4.5f),
                )

                // Machined die-cast platter rim
                drawCircle(Color(0xFF171B24), r * 0.975f, center)
                drawCircle(Color(0xFF3E4554), r * 0.975f, center, style = Stroke(width = 1.6f))

                // 72 rotating strobe dots + stationary 215° pilot lamp optical boost
                val lampDeg = 215f
                val rDotOut = r * 0.945f
                val rDotIn = r * 0.918f
                val pilotBoost = 0.65f + clock.smoothBeat * 0.35f
                for (i in 0 until 72) {
                    val deg = (i * 5f + rotationDeg) % 360f
                    var delta = abs(deg - lampDeg)
                    if (delta > 180f) delta = 360f - delta
                    val nearLamp = if (delta < 26f) {
                        val t = 1f - delta / 26f
                        t * t * pilotBoost
                    } else 0f
                    val dotColor = if (nearLamp > 0.02f) {
                        lerp(Color(0xFF5C6575), palette.accent, (nearLamp * 0.95f).coerceIn(0f, 1f))
                    } else {
                        Color(0xFF474E5C)
                    }
                    val dotR = (r * 0.0085f).coerceAtLeast(1.1f) * (1f + nearLamp * 0.45f)
                    val c = lut.cos72[i]
                    val s = lut.sin72[i]
                    val radRot = (rotationDeg * PI / 180.0)
                    val cr = cos(radRot).toFloat()
                    val sr = sin(radRot).toFloat()
                    val rx = c * cr - s * sr
                    val ry = c * sr + s * cr
                    drawCircle(dotColor, dotR, Offset(cx + rx * rDotOut, cy + ry * rDotOut))
                    if (i and 1 == 0) {
                        drawCircle(dotColor.copy(alpha = 0.72f), dotR * 0.85f, Offset(cx + rx * rDotIn, cy + ry * rDotIn))
                    }
                }

                // Stationary strobe pilot lamp at 215°
                val lampRad = lampDeg * (PI / 180.0)
                val lx = cx + cos(lampRad).toFloat() * (r * 0.99f)
                val ly = cy + sin(lampRad).toFloat() * (r * 0.99f)
                drawCircle(
                    color = palette.accent.copy(alpha = 0.24f * pilotBoost),
                    radius = r * 0.09f,
                    center = Offset(lx, ly),
                )
                drawCircle(
                    color = lerp(Color(0xFFFF8A2B), palette.accent, 0.5f).copy(alpha = pilotBoost),
                    radius = r * 0.018f,
                    center = Offset(lx, ly),
                )

                // Deep 180g vinyl pressing surface
                drawCircle(Color(0xFF07080B), r * 0.895f, center)
                drawCircle(Color(0xFF1F232C), r * 0.895f, center, style = Stroke(width = 1.2f))

                // 32 micro-grooves with 4 mirror-gloss track separator bands
                val innerR = r * 0.39f
                val outerR = r * 0.86f
                for (g in 0 until 32) {
                    val f = g / 31f
                    val gr = innerR + (outerR - innerR) * f
                    val isSeparator = g == 6 || g == 13 || g == 21 || g == 27
                    drawCircle(
                        color = if (isSeparator) Color(0x2AFFFFFF) else Color(0x11FFFFFF),
                        radius = gr,
                        center = center,
                        style = Stroke(width = if (isSeparator) 1.4f else 0.7f),
                    )
                }

                // Dual-lobe anisotropic bowtie specular sheen with subtle diffraction fringes
                val shimmerDeg = 1.6f * sin((rotationDeg * 2f * PI / 180.0)).toFloat()
                rotate(degrees = -32f + shimmerDeg, pivot = center) {
                    drawArc(
                        color = Color(0x26FFFFFF),
                        startAngle = -24f,
                        sweepAngle = 48f,
                        useCenter = true,
                        topLeft = Offset(cx - r * 0.88f, cy - r * 0.88f),
                        size = androidx.compose.ui.geometry.Size(r * 1.76f, r * 1.76f),
                    )
                    drawArc(
                        color = palette.accent.copy(alpha = 0.09f),
                        startAngle = -30f,
                        sweepAngle = 9f,
                        useCenter = true,
                        topLeft = Offset(cx - r * 0.88f, cy - r * 0.88f),
                        size = androidx.compose.ui.geometry.Size(r * 1.76f, r * 1.76f),
                    )
                    drawArc(
                        color = Color(0x109CD8FF),
                        startAngle = 21f,
                        sweepAngle = 9f,
                        useCenter = true,
                        topLeft = Offset(cx - r * 0.88f, cy - r * 0.88f),
                        size = androidx.compose.ui.geometry.Size(r * 1.76f, r * 1.76f),
                    )
                    drawArc(
                        color = Color(0x1EFFFFFF),
                        startAngle = 156f,
                        sweepAngle = 48f,
                        useCenter = true,
                        topLeft = Offset(cx - r * 0.88f, cy - r * 0.88f),
                        size = androidx.compose.ui.geometry.Size(r * 1.76f, r * 1.76f),
                    )
                }
            }

            // Rotating center record label (album artwork)
            Box(
                modifier = Modifier
                    .size(labelSize)
                    .graphicsLayer { rotationZ = rotationDeg }
                    .clip(CircleShape)
                    .background(Color(0xFF1A1E28))
                    .border(1.5.dp, Color(0x40FFFFFF), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = artRequest,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Brushed aluminum spindle cap
            Box(
                modifier = Modifier
                    .size(size * 0.048f)
                    .clip(CircleShape)
                    .background(Color(0xFFD8DFE8))
                    .border(1.dp, Color(0xFF282D38), CircleShape),
            )
        }

        // Isolated child composable collects progressFlow so 1–4Hz progress ticks NEVER recompose the platter!
        TonearmOverlay(
            progressFlow = progressFlow,
            isPlaying = isPlaying,
            palette = palette,
            platterSize = size,
            tonearmPath = lut.tonearmPath,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun TonearmOverlay(
    progressFlow: StateFlow<PlaybackProgress>,
    isPlaying: Boolean,
    palette: DynamicPalette,
    platterSize: Dp,
    tonearmPath: Path,
    modifier: Modifier = Modifier,
) {
    val progress by progressFlow.collectAsState()
    val frac = if (progress.durationMs > 0L) {
        (progress.positionMs.toFloat() / progress.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val targetAngle = if (!isPlaying && frac < 0.005f) {
        3.0f // Parked on cradle
    } else {
        17.5f + frac * 22.0f // Tracks outer lead-in -> inner run-out groove
    }
    val armAngle by animateFloatAsState(
        targetValue = targetAngle,
        animationSpec = tween(durationMillis = 750, easing = FastOutSlowInEasing),
        label = "tonearmAngle",
    )

    Canvas(modifier = modifier) {
        val r = platterSize.toPx() * 0.5f
        val pivot = Offset(r * 2.02f, this.size.height * 0.20f)
        val armLen = r * 1.18f

        // Gimbal turret base
        drawCircle(Color(0x90000000), r * 0.19f, pivot + Offset(2f, 4f))
        drawCircle(Color(0xFF202530), r * 0.18f, pivot)
        drawCircle(Color(0xFF566074), r * 0.18f, pivot, style = Stroke(width = 1.6f))
        drawCircle(Color(0xFF9EA9BA), r * 0.11f, pivot, style = Stroke(width = 1.2f))

        rotate(degrees = armAngle, pivot = pivot) {
            // Counterweight behind pivot
            drawRoundRect(
                color = Color(0xFF6B7587),
                topLeft = Offset(pivot.x - r * 0.065f, pivot.y - r * 0.22f),
                size = androidx.compose.ui.geometry.Size(r * 0.13f, r * 0.14f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f),
            )

            // S-shaped brushed aluminum arm tube
            tonearmPath.reset()
            tonearmPath.moveTo(pivot.x, pivot.y)
            tonearmPath.cubicTo(
                pivot.x + r * 0.14f, pivot.y + armLen * 0.32f,
                pivot.x - r * 0.14f, pivot.y + armLen * 0.66f,
                pivot.x - r * 0.08f, pivot.y + armLen,
            )

            // 3D floating drop shadow
            translate(left = 4f, top = 6f) {
                drawPath(tonearmPath, Color(0x56000000), style = Stroke(width = 8f, cap = StrokeCap.Round))
            }
            // Dark anodized edge + brushed aluminum body + specular ridge
            drawPath(tonearmPath, Color(0xFF242A35), style = Stroke(width = 6.4f, cap = StrokeCap.Round))
            drawPath(tonearmPath, Color(0xFFD0D9E6), style = Stroke(width = 4.2f, cap = StrokeCap.Round))
            drawPath(tonearmPath, Color(0xDEFFFFFF), style = Stroke(width = 1.1f, cap = StrokeCap.Round))

            // Headshell, cartridge & stylus glint
            val tip = Offset(pivot.x - r * 0.08f, pivot.y + armLen)
            rotate(degrees = 18f, pivot = tip) {
                drawRoundRect(
                    color = Color(0xFF313847),
                    topLeft = Offset(tip.x - r * 0.045f, tip.y - 2f),
                    size = androidx.compose.ui.geometry.Size(r * 0.09f, r * 0.16f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f),
                )
                drawLine(
                    color = Color(0xFFD0D9E6),
                    start = Offset(tip.x + r * 0.045f, tip.y + r * 0.04f),
                    end = Offset(tip.x + r * 0.105f, tip.y + r * 0.02f),
                    strokeWidth = 2.0f,
                    cap = StrokeCap.Round,
                )
                if (isPlaying) {
                    drawCircle(
                        color = palette.accent.copy(alpha = 0.85f),
                        radius = 2.8f,
                        center = Offset(tip.x, tip.y + r * 0.135f),
                    )
                }
            }
        }
        // Center gimbal jewel screw
        drawCircle(Color(0xFFCCD5E3), r * 0.045f, pivot)
    }
}
