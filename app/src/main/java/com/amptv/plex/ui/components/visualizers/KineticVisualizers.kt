package com.amptv.plex.ui.components.visualizers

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

/**
 * Gallery-grade audiophile vinyl platter featuring:
 * - Calm, luxurious 36°/s spin (1 revolution every 10s) with smooth 900ms inertia spin-up/down
 * - Soft radial plinth drop shadow, subtle bass-reactive accent halo, and brushed dark-titanium bezel
 * - Rotating 180g vinyl pressing with 7-stop lacquer sheen, dead-wax band, 48 fine micro-grooves & 3 track gaps
 * - Generous circular center LP label with recessed double press ring & 3D brushed-steel spindle
 * - Stationary smooth anisotropic sweepGradient reflections across the spinning grooves (zero hard wedges)
 */
@Suppress("UNUSED_PARAMETER")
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
    var rotationDeg by remember { mutableFloatStateOf(0f) }
    val angularVelocity by animateFloatAsState(
        targetValue = if (isPlaying) 36f else 0f,
        animationSpec = tween(900),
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

    val platterSize = size * 1.14f
    val discSize = platterSize * 0.945f
    val labelSize = platterSize * 0.465f
    val artRequest = remember(artworkUrl) {
        ImageRequest.Builder(context)
            .data(artworkUrl)
            .size(512)
            .crossfade(350)
            .build()
    }

    Box(
        modifier = modifier.size(platterSize),
        contentAlignment = Alignment.Center,
    ) {
        // Layer 1: Plinth shadow, subtle bass-reactive accent halo, brushed dark-titanium platter bezel
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val cx = this.size.width * 0.5f
                    val cy = this.size.height * 0.5f
                    val center = Offset(cx, cy)
                    val r = this.size.minDimension * 0.5f
                    val shadowCenter = Offset(cx, cy + r * 0.045f)
                    val shadowBrush = Brush.radialGradient(
                        colors = listOf(Color(0xC2000000), Color(0x52000000), Color.Transparent),
                        center = shadowCenter,
                        radius = r * 1.03f,
                    )
                    val bezelBrush = Brush.linearGradient(
                        colors = listOf(Color(0xFF2E3442), Color(0xFF12151D), Color(0xFF222834)),
                        start = Offset.Zero,
                        end = Offset(this.size.width, this.size.height),
                    )
                    val bezelRimStroke = Stroke(width = 1.2f)
                    val haloStroke = Stroke(width = 3.2f)
                    onDrawBehind {
                        clock.frameTick.longValue
                        drawCircle(brush = shadowBrush, radius = r * 1.03f, center = shadowCenter)
                        drawCircle(
                            color = palette.accent.copy(alpha = 0.08f + clock.smoothBass * 0.12f),
                            radius = r * 1.005f,
                            center = center,
                            style = haloStroke,
                        )
                        drawCircle(brush = bezelBrush, radius = r * 0.99f, center = center)
                        drawCircle(
                            color = Color(0x2EFFFFFF),
                            radius = r * 0.985f,
                            center = center,
                            style = bezelRimStroke,
                        )
                    }
                },
        )

        // Layer 2: Rotating 180g audiophile vinyl pressing
        Box(
            modifier = Modifier
                .size(discSize)
                .graphicsLayer { rotationZ = rotationDeg }
                .drawWithCache {
                    val r = this.size.minDimension * 0.5f
                    val center = Offset(r, r)
                    val vinylBrush = Brush.radialGradient(
                        0.0f to Color(0xFF090A0E),
                        0.44f to Color(0xFF07080C),
                        0.52f to Color(0xFF161922),
                        0.68f to Color(0xFF080A0F),
                        0.84f to Color(0xFF141821),
                        0.94f to Color(0xFF0A0B10),
                        1.0f to Color(0xFF050608),
                        center = center,
                        radius = r,
                    )
                    val deadWaxBrush = Brush.radialGradient(
                        0.45f to Color(0xFF07080C),
                        0.505f to Color(0xFF12141C),
                        0.53f to Color.Transparent,
                        center = center,
                        radius = r,
                    )
                    val runOutStroke = Stroke(width = 0.8f)
                    val fineStroke = Stroke(width = 0.65f)
                    val boldStroke = Stroke(width = 0.85f)
                    val outerBevelStroke = Stroke(width = 1.3f)
                    onDrawBehind {
                        drawCircle(brush = vinylBrush, radius = r, center = center)
                        drawCircle(brush = deadWaxBrush, radius = r * 0.53f, center = center)
                        drawCircle(
                            color = Color(0x16FFFFFF),
                            radius = r * 0.495f,
                            center = center,
                            style = runOutStroke,
                        )
                        // 48 ultra-fine micro-grooves with 3 realistic silent track-separator bands
                        for (g in 0 until 48) {
                            if (g in 13..14 || g in 27..28 || g in 39..40) continue
                            val grooveR = r * (0.535f + (g / 47f) * 0.42f)
                            val alpha = when {
                                g % 6 == 0 -> 0.095f
                                g % 2 == 0 -> 0.055f
                                else -> 0.03f
                            }
                            drawCircle(
                                color = Color.White.copy(alpha = alpha),
                                radius = grooveR,
                                center = center,
                                style = if (g % 6 == 0) boldStroke else fineStroke,
                            )
                        }
                        drawCircle(
                            color = Color(0x28FFFFFF),
                            radius = r - 0.8f,
                            center = center,
                            style = outerBevelStroke,
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            // Layer 3: Generous circular center LP label + recessed press ring + 3D brushed-steel spindle
            Box(
                modifier = Modifier
                    .size(labelSize)
                    .clip(CircleShape)
                    .background(Color(0xFF12151E)),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = artRequest,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val lr = this.size.minDimension * 0.5f
                            val lc = Offset(lr, lr)
                            val rimStroke = Stroke(width = 2.0f)
                            val innerDarkStroke = Stroke(width = 1.4f)
                            val innerLightStroke = Stroke(width = 0.9f)
                            val spindleHoleR = (lr * 0.125f).coerceAtLeast(8f)
                            val spindlePinR = (lr * 0.085f).coerceAtLeast(5.5f)
                            val spindleBrush = Brush.radialGradient(
                                colors = listOf(Color(0xFFF3F6FC), Color(0xFFA0AAB8), Color(0xFF474E5C)),
                                center = Offset(lc.x - spindlePinR * 0.25f, lc.y - spindlePinR * 0.25f),
                                radius = spindlePinR * 1.15f,
                            )
                            val catchLightCenter = Offset(lc.x - spindlePinR * 0.28f, lc.y - spindlePinR * 0.28f)
                            onDrawBehind {
                                drawCircle(
                                    color = palette.accent.copy(alpha = 0.62f),
                                    radius = lr - 1f,
                                    center = lc,
                                    style = rimStroke,
                                )
                                drawCircle(
                                    color = Color(0x38000000),
                                    radius = lr * 0.44f,
                                    center = lc,
                                    style = innerDarkStroke,
                                )
                                drawCircle(
                                    color = Color(0x33FFFFFF),
                                    radius = lr * 0.43f,
                                    center = lc,
                                    style = innerLightStroke,
                                )
                                drawCircle(color = Color(0xFF0A0B0E), radius = spindleHoleR, center = lc)
                                drawCircle(brush = spindleBrush, radius = spindlePinR, center = lc)
                                drawCircle(
                                    color = Color(0xCCFFFFFF),
                                    radius = spindlePinR * 0.28f,
                                    center = catchLightCenter,
                                )
                            }
                        },
                )
            }
        }

        // Layer 4: Stationary smooth anisotropic sweepGradient reflections across the spinning grooves
        Box(
            modifier = Modifier
                .size(discSize)
                .drawWithCache {
                    val r = this.size.minDimension * 0.5f
                    val center = Offset(r, r)
                    val grooveMidR = r * 0.74f
                    val sheenStroke = Stroke(width = r * 0.44f)
                    val sheenBrush = Brush.sweepGradient(
                        0.00f to Color.Transparent,
                        0.06f to Color(0x1CFFFFFF),
                        0.12f to palette.accent.copy(alpha = 0.11f),
                        0.19f to Color.Transparent,
                        0.44f to Color.Transparent,
                        0.50f to Color.Transparent,
                        0.56f to Color(0x16FFFFFF),
                        0.62f to palette.accent.copy(alpha = 0.08f),
                        0.69f to Color.Transparent,
                        0.94f to Color.Transparent,
                        1.00f to Color.Transparent,
                        center = center,
                    )
                    onDrawBehind {
                        val shimmerDeg = -32f + 1.4f * sin(rotationDeg * 2f * PI / 180.0).toFloat()
                        rotate(degrees = shimmerDeg, pivot = center) {
                            drawCircle(
                                brush = sheenBrush,
                                radius = grooveMidR,
                                center = center,
                                style = sheenStroke,
                            )
                        }
                    }
                },
        )
    }
}
