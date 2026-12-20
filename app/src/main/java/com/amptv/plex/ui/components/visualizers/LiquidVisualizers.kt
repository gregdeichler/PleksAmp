package com.amptv.plex.ui.components.visualizers

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.amptv.plex.audio.AudioSpectrumBus
import com.amptv.plex.audio.DynamicPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private class SilkAuroraState(moteCount: Int = 20) {
    val ribbonPaths = Array(3) { Path() }
    val ribbonFillPaths = Array(3) { Path() }
    val knotX = FloatArray(12)
    val knotY = FloatArray(12)

    // Pre-allocated Struct-of-Arrays bokeh dust motes (zero GC)
    val moteX = FloatArray(moteCount)
    val moteY = FloatArray(moteCount)
    val moteR = FloatArray(moteCount)
    val moteVy = FloatArray(moteCount)
    val motePhase = FloatArray(moteCount)
    val moteBaseAlpha = FloatArray(moteCount)

    init {
        val rng = Random(4042)
        for (i in 0 until moteCount) {
            moteX[i] = rng.nextFloat()
            moteY[i] = rng.nextFloat()
            moteR[i] = 0.008f + rng.nextFloat() * 0.018f
            moteVy[i] = 0.012f + rng.nextFloat() * 0.022f
            motePhase[i] = rng.nextFloat() * TAU_F
            moteBaseAlpha[i] = 0.08f + rng.nextFloat() * 0.16f
        }
    }
}

/**
 * Apple Music-inspired "Silk Aurora" visualizer: 3 frequency-driven cubic-Bezier silk ribbons
 * with 3-pass additive BlendMode.Plus bloom (zero BlurMaskFilter) and beat-synced bokeh motes.
 */
@Composable
fun SilkAuroraCanvas(
    clock: CinemaVisualClock,
    palette: DynamicPalette,
    isCinema: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val moteCount = if (isCinema) 20 else 10
    val state = remember(moteCount) { SilkAuroraState(moteCount) }
    val outerHaloStroke = remember(density, isCinema) {
        Stroke(width = (if (isCinema) 18f else 9f) * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val midBloomStroke = remember(density, isCinema) {
        Stroke(width = (if (isCinema) 6.5f else 3.8f) * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val coreSilkStroke = remember(density, isCinema) {
        Stroke(width = (if (isCinema) 2.2f else 1.5f) * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val r0Brush = Brush.horizontalGradient(listOf(palette.primary, palette.accent, palette.primary))
                val r1Brush = Brush.horizontalGradient(listOf(palette.accent, palette.complement, palette.highlight, palette.accent))
                val r2Brush = Brush.horizontalGradient(listOf(palette.complement, palette.highlight, palette.accent))
                val fill0 = Brush.verticalGradient(listOf(palette.accent.copy(alpha = 0.30f), Color.Transparent), 0f, size.height)
                val fill1 = Brush.verticalGradient(listOf(palette.complement.copy(alpha = 0.24f), Color.Transparent), 0f, size.height)
                val fill2 = Brush.verticalGradient(listOf(palette.highlight.copy(alpha = 0.16f), Color.Transparent), 0f, size.height)
                val bokehBrush = Brush.radialGradient(
                    colors = listOf(palette.highlight.copy(alpha = 0.90f), palette.accent.copy(alpha = 0.35f), Color.Transparent),
                    center = Offset.Zero,
                    radius = 1f,
                )
                val ribbonBrushes = arrayOf(r0Brush, r1Brush, r2Brush)
                val fillBrushes = arrayOf(fill0, fill1, fill2)

                onDrawBehind {
                    clock.frameTick.longValue
                    val frame = clock.scratchFrame
                    val w = size.width
                    val h = size.height
                    val t = clock.timeSec
                    val knots = 10
                    val stepX = w / (knots - 1).toFloat()

                    val baselineFracs = floatArrayOf(0.72f, 0.56f, 0.41f)
                    val ampScales = floatArrayOf(if (isCinema) 0.20f else 0.30f, if (isCinema) 0.17f else 0.26f, if (isCinema) 0.13f else 0.22f)
                    val speedMult = floatArrayOf(0.65f, 1.05f, 1.65f)
                    val bandStarts = intArrayOf(0, 14, 38)
                    val bandSpans = intArrayOf(14, 24, 26)
                    val energies = floatArrayOf(clock.smoothBass, clock.smoothMid, clock.smoothTreble)

                    for (r in 0..2) {
                        val baseY = h * baselineFracs[r]
                        val amp = h * ampScales[r]
                        val sp = speedMult[r]
                        val bStart = bandStarts[r]
                        val bSpan = bandSpans[r]
                        val strokePath = state.ribbonPaths[r]
                        val fillPath = state.ribbonFillPaths[r]
                        strokePath.reset()
                        fillPath.reset()

                        for (k in 0 until knots) {
                            val u = k.toFloat() / (knots - 1).toFloat()
                            val edgeTaper = sin(u * PI).toFloat()
                            val binIdx = (bStart + (u * (bSpan - 1)).toInt()).coerceIn(0, AudioSpectrumBus.BAND_COUNT - 1)
                            val bandAmp = frame.bands[binIdx] * 0.72f + energies[r] * 0.28f
                            val wave = sin(k * 0.92f + t * sp) * 0.55f + cos(k * 1.45f - t * sp * 0.7f) * 0.45f
                            val breath = (0.04f + bandAmp * 0.96f) * amp * (0.35f + 0.65f * edgeTaper)
                            state.knotX[k] = k * stepX
                            state.knotY[k] = baseY + wave * breath - bandAmp * amp * 0.25f * edgeTaper
                        }

                        strokePath.moveTo(state.knotX[0], state.knotY[0])
                        for (k in 0 until knots - 1) {
                            val x0 = state.knotX[k]
                            val y0 = state.knotY[k]
                            val x1 = state.knotX[k + 1]
                            val y1 = state.knotY[k + 1]
                            val cx = (x0 + x1) * 0.5f
                            strokePath.cubicTo(cx, y0, cx, y1, x1, y1)
                        }

                        fillPath.addPath(strokePath)
                        fillPath.lineTo(w, h)
                        fillPath.lineTo(0f, h)
                        fillPath.close()

                        // Pass 1: Translucent silk veil fill
                        drawPath(fillPath, brush = fillBrushes[r], alpha = (0.20f + energies[r] * 0.24f).coerceAtMost(0.48f))
                        // Pass 2: Soft additive halo (no BlurMaskFilter)
                        drawPath(strokePath, brush = ribbonBrushes[r], alpha = (0.14f + energies[r] * 0.16f).coerceAtMost(0.34f), style = outerHaloStroke, blendMode = BlendMode.Plus)
                        // Pass 3: Mid bloom + hot core filament
                        drawPath(strokePath, brush = ribbonBrushes[r], alpha = (0.38f + energies[r] * 0.30f).coerceAtMost(0.72f), style = midBloomStroke, blendMode = BlendMode.Plus)
                        drawPath(strokePath, color = palette.highlight, alpha = (0.68f + energies[r] * 0.28f).coerceAtMost(0.95f), style = coreSilkStroke)
                    }

                    // Beat-synced floating bokeh dust motes (SoA zero-alloc)
                    val beatBoost = clock.smoothBeat
                    for (i in 0 until moteCount) {
                        val y = (state.moteY[i] - (t * state.moteVy[i] * (1f + beatBoost * 0.45f))) % 1f
                        val wrappedY = if (y < 0f) y + 1f else y
                        val driftX = state.moteX[i] + sin(t * 0.4f + state.motePhase[i]) * 0.025f
                        val rPx = state.moteR[i] * minOf(w, h) * (1f + beatBoost * 0.45f)
                        val a = (state.moteBaseAlpha[i] * (0.7f + 0.3f * sin(t * 1.8f + state.motePhase[i])) + beatBoost * 0.18f).coerceIn(0f, 0.52f)
                        withTransform({
                            translate(driftX * w, wrappedY * h)
                            scale(rPx, rPx)
                        }) {
                            drawCircle(brush = bokehBrush, radius = 1f, alpha = a, blendMode = BlendMode.Plus)
                        }
                    }
                }
            },
    ) {}
}

private class StereoScopeState {
    val trailPathsL = Array(4) { Path() }
    val trailPathsR = Array(4) { Path() }
    var cursor = 0
    val hannTaper = FloatArray(AudioSpectrumBus.WAVE_POINTS) { i ->
        val edge = 14
        when {
            i < edge -> sin((i / edge.toFloat()) * (PI / 2.0)).toFloat()
            i >= AudioSpectrumBus.WAVE_POINTS - edge -> sin(((AudioSpectrumBus.WAVE_POINTS - 1 - i) / edge.toFloat()) * (PI / 2.0)).toFloat()
            else -> 1f
        }
    }
}

/**
 * True Dual-Channel Stereo CRT/OLED Phosphor Oscilloscope driven by real zero-crossing
 * trigger-locked PCM waveforms (Left = accent, Right = complement) with 4-slot Path
 * ring-buffer afterglow persistence.
 */
@Composable
fun StereoOscilloscopeCanvas(
    clock: CinemaVisualClock,
    palette: DynamicPalette,
    isCinema: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val state = remember { StereoScopeState() }
    val haloStroke = remember(density, isCinema) {
        Stroke(width = (if (isCinema) 11f else 6.5f) * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val bodyStroke = remember(density, isCinema) {
        Stroke(width = (if (isCinema) 3.4f else 2.2f) * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val coreStroke = remember(density, isCinema) {
        Stroke(width = (if (isCinema) 1.3f else 0.9f) * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val trailStroke = remember(density, isCinema) {
        Stroke(width = (if (isCinema) 2.2f else 1.6f) * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val coreColorL = remember(palette.highlight) { lerp(palette.highlight, Color.White, 0.55f) }
    val coreColorR = remember(palette.complement) { lerp(palette.complement, Color.White, 0.65f) }

    Canvas(modifier = modifier.fillMaxSize()) {
        clock.frameTick.longValue
        val frame = clock.scratchFrame
        val w = size.width
        val h = size.height
        val cy = h * 0.5f
        val maxAmp = h * 0.42f
        val n = AudioSpectrumBus.WAVE_POINTS
        val stepX = w / (n - 1).toFloat()

        // Minimalist center graticule reticle
        drawLine(Color(0x16FFFFFF), Offset(0f, cy), Offset(w, cy), 1f)
        drawLine(Color(0x0DFFFFFF), Offset(0f, cy - maxAmp * 0.5f), Offset(w, cy - maxAmp * 0.5f), 1f)
        drawLine(Color(0x0DFFFFFF), Offset(0f, cy + maxAmp * 0.5f), Offset(w, cy + maxAmp * 0.5f), 1f)

        // Write live frame into current ring slot
        val slot = state.cursor
        val curL = state.trailPathsL[slot]
        val curR = state.trailPathsR[slot]
        curL.reset()
        curR.reset()

        val hasLive = frame.isLiveSignal
        val idleTime = clock.timeSec
        var prevLx = 0f
        var prevLy = cy
        var prevRx = 0f
        var prevRy = cy
        for (i in 0 until n) {
            val taper = state.hannTaper[i]
            val x = i * stepX
            val sL = if (hasLive) {
                (frame.waveLeft[i] * 1.45f).coerceIn(-1f, 1f)
            } else {
                sin(idleTime * 2.1f + i * 0.14f) * 0.08f
            }
            val sR = if (hasLive) {
                (frame.waveRight[i] * 1.45f).coerceIn(-1f, 1f)
            } else {
                cos(idleTime * 1.8f + i * 0.14f) * 0.08f
            }
            val ly = cy - sL * maxAmp * taper
            val ry = cy - sR * maxAmp * taper
            if (i == 0) {
                curL.moveTo(x, ly)
                curR.moveTo(x, ry)
            } else {
                curL.quadraticTo(prevLx, prevLy, (prevLx + x) * 0.5f, (prevLy + ly) * 0.5f)
                curR.quadraticTo(prevRx, prevRy, (prevRx + x) * 0.5f, (prevRy + ry) * 0.5f)
            }
            prevLx = x
            prevLy = ly
            prevRx = x
            prevRy = ry
        }
        curL.lineTo(prevLx, prevLy)
        curR.lineTo(prevRx, prevRy)

        // Draw decaying CRT phosphor afterglow (oldest -> newest)
        val trailAlphas = floatArrayOf(0.08f, 0.16f, 0.28f)
        for (age in 3 downTo 1) {
            val idx = (slot - age + 4) and 3
            val a = trailAlphas[3 - age]
            drawPath(state.trailPathsR[idx], palette.complement.copy(alpha = a), style = trailStroke, blendMode = BlendMode.Plus)
            drawPath(state.trailPathsL[idx], palette.accent.copy(alpha = a), style = trailStroke, blendMode = BlendMode.Plus)
        }

        // Right channel beam (complement)
        drawPath(curR, palette.complement.copy(alpha = 0.14f), style = haloStroke, blendMode = BlendMode.Plus)
        drawPath(curR, palette.complement.copy(alpha = 0.78f), style = bodyStroke, blendMode = BlendMode.Plus)
        drawPath(curR, coreColorR.copy(alpha = 0.90f), style = coreStroke)

        // Left channel beam (primary accent)
        drawPath(curL, palette.accent.copy(alpha = 0.16f), style = haloStroke, blendMode = BlendMode.Plus)
        drawPath(curL, palette.accent.copy(alpha = 0.85f), style = bodyStroke, blendMode = BlendMode.Plus)
        drawPath(curL, coreColorL.copy(alpha = 0.95f), style = coreStroke)

        state.cursor = (slot + 1) and 3
    }
}
