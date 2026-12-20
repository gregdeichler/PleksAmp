package com.amptv.plex.ui.components.visualizers

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.withTransform
import com.amptv.plex.audio.AudioSpectrumBus
import com.amptv.plex.audio.AudioVisualFrame
import com.amptv.plex.audio.DynamicPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Draw-phase-only 60fps clock & smoothed acoustic envelope holder.
 * [frameTick] must ONLY be read inside DrawScope (`Canvas` / `drawBehind`) so playback
 * animations produce ZERO Jetpack Compose recompositions per second.
 */
@Stable
class CinemaVisualClock {
    val frameTick: MutableLongState = mutableLongStateOf(0L)
    val scratchFrame: AudioVisualFrame = AudioVisualFrame()

    var timeSec: Float = 0f
    var orbitTimeSec: Float = 0f
    var smoothBass: Float = 0f
    var smoothSubBass: Float = 0f
    var smoothMid: Float = 0f
    var smoothTreble: Float = 0f
    var smoothEnergy: Float = 0f
    var smoothBeat: Float = 0f
    var slowFrameStreak: Int = 0
    var useReducedDetail: Boolean = false

    fun step(dtSec: Float, isPlaying: Boolean) {
        val dt = dtSec.coerceIn(0.001f, 0.05f)
        if (dtSec > 0.033f) {
            slowFrameStreak++
            if (slowFrameStreak >= 12) useReducedDetail = true
        } else if (slowFrameStreak > 0) {
            slowFrameStreak--
        }

        val live = if (isPlaying) AudioSpectrumBus.sampleInto(scratchFrame) else {
            scratchFrame.clear()
            false
        }
        val tSub = if (live) scratchFrame.subBassEnergy else 0f
        val tBass = if (live) scratchFrame.bassEnergy else 0f
        val tMid = if (live) scratchFrame.midEnergy else 0f
        val tTreble = if (live) scratchFrame.trebleEnergy else 0f
        val tEnergy = if (live) scratchFrame.energy else 0f
        val tBeat = if (live) scratchFrame.beatPulse else 0f

        smoothSubBass += (tSub - smoothSubBass) * (1f - exp(-(if (tSub > smoothSubBass) 20f else 6f) * dt))
        smoothBass += (tBass - smoothBass) * (1f - exp(-(if (tBass > smoothBass) 18f else 6.5f) * dt))
        smoothMid += (tMid - smoothMid) * (1f - exp(-7.5f * dt))
        smoothTreble += (tTreble - smoothTreble) * (1f - exp(-14f * dt))
        smoothEnergy += (tEnergy - smoothEnergy) * (1f - exp(-8f * dt))
        smoothBeat = if (tBeat > smoothBeat) {
            smoothBeat + (tBeat - smoothBeat) * 0.45f
        } else {
            smoothBeat * exp(-dt / 0.14f)
        }

        orbitTimeSec += dt
        val speedFactor = if (isPlaying) 1f + smoothEnergy * 0.35f else 0.40f
        timeSec += dt * speedFactor
        frameTick.longValue++
    }
}

@Composable
fun rememberCinemaVisualClock(isPlaying: Boolean, active: Boolean = true): CinemaVisualClock {
    val clock = remember { CinemaVisualClock() }
    LaunchedEffect(active, isPlaying) {
        if (!active) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (lastNanos == 0L) 0.016f else (now - lastNanos) / 1_000_000_000f
                lastNanos = now
                clock.step(dt, isPlaying)
            }
        }
    }
    return clock
}

/** Smooth 900ms crossfade across all 7 stops of [DynamicPalette] during track changes. */
@Composable
fun rememberAnimatedDynamicPalette(target: DynamicPalette): DynamicPalette {
    val spec = remember { tween<Color>(durationMillis = 900, easing = FastOutSlowInEasing) }
    val primary by animateColorAsState(target.primary, spec, label = "palPrimary")
    val secondary by animateColorAsState(target.secondary, spec, label = "palSecondary")
    val accent by animateColorAsState(target.accent, spec, label = "palAccent")
    val glow by animateColorAsState(target.glow, spec, label = "palGlow")
    val vibrantMid by animateColorAsState(target.vibrantMid, spec, label = "palVibrantMid")
    val complement by animateColorAsState(target.complement, spec, label = "palComplement")
    val highlight by animateColorAsState(target.highlight, spec, label = "palHighlight")
    return DynamicPalette(
        primary = primary,
        secondary = secondary,
        accent = accent,
        glow = glow,
        vibrantMid = vibrantMid,
        complement = complement,
        highlight = highlight,
    )
}

/**
 * Full-bleed living album-art liquid mesh backdrop.
 * - API 33+: Single-pass AGSL [RuntimeShader] domain-warped 4-lobe mesh with gradient-noise de-banding.
 * - API 26–32 (Verizon Stream TV primary path): Strict Mali-G31 overdraw-safe 3-orb Skia GPU mesh
 *   with unit-radius cached radial brushes modulated via `withTransform` (0 per-frame allocations).
 */
@Composable
fun LiquidCinemaMeshBackdrop(
    palette: DynamicPalette,
    clock: CinemaVisualClock,
    cinemaBoost: Float = 0f,
    modifier: Modifier = Modifier,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        LiquidCinemaAgslMesh(palette = palette, clock = clock, cinemaBoost = cinemaBoost, modifier = modifier)
    } else {
        LiquidCinemaSkiaMesh(palette = palette, clock = clock, cinemaBoost = cinemaBoost, modifier = modifier)
    }
}

@Composable
private fun LiquidCinemaSkiaMesh(
    palette: DynamicPalette,
    clock: CinemaVisualClock,
    cinemaBoost: Float,
    modifier: Modifier = Modifier,
) {
    val deepBase = remember(palette.secondary) {
        Color(
            red = palette.secondary.red * 0.45f,
            green = palette.secondary.green * 0.45f,
            blue = palette.secondary.blue * 0.50f,
            alpha = 1f,
        )
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val baseBrush = Brush.linearGradient(
                    colors = listOf(Color(0xFF040508), deepBase, Color(0xFF06070B)),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                // Unit-radius brushes scaled via withTransform (strict 3-orb cap for Mali-G31 MP2 <= 4.5x overdraw)
                val orbPrimaryBrush = Brush.radialGradient(
                    colors = listOf(palette.primary.copy(alpha = 0.88f), Color.Transparent),
                    center = Offset.Zero,
                    radius = 1f,
                )
                val orbVibrantBrush = Brush.radialGradient(
                    colors = listOf(palette.vibrantMid.copy(alpha = 0.72f), palette.glow.copy(alpha = 0.25f), Color.Transparent),
                    center = Offset.Zero,
                    radius = 1f,
                )
                val orbAccentBrush = Brush.radialGradient(
                    colors = listOf(palette.accent.copy(alpha = 0.52f), palette.complement.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset.Zero,
                    radius = 1f,
                )
                val vignetteBrush = Brush.radialGradient(
                    colors = listOf(Color.Transparent, Color(0x94030407)),
                    center = Offset(size.width * 0.48f, size.height * 0.48f),
                    radius = maxOf(size.width, size.height) * 0.74f,
                )

                onDrawBehind {
                    // Read tick ONLY inside DrawScope -> 0 Compose recompositions/sec
                    clock.frameTick.longValue
                    val t = clock.timeSec
                    val w = size.width
                    val h = size.height
                    val maxDim = maxOf(w, h)
                    val boost = 1f + cinemaBoost * 0.18f
                    val beatScale = 1f + clock.smoothBeat * 0.14f + clock.smoothSubBass * 0.06f

                    drawRect(brush = baseBrush)

                    // Orb 1: Deep primary anchor drifting slowly left-upper
                    val x1 = w * (0.28f + 0.14f * cos(t * 0.13f))
                    val y1 = h * (0.34f + 0.14f * sin(t * 0.11f))
                    val r1 = maxDim * 0.62f * beatScale
                    withTransform({
                        translate(x1, y1)
                        scale(r1, r1 * 0.88f)
                    }) {
                        drawCircle(brush = orbPrimaryBrush, radius = 1f, alpha = (0.78f * boost).coerceAtMost(0.95f))
                    }

                    // Orb 2: Vibrant Mid / Vocal Warmth counter-orbiting right-lower
                    val x2 = w * (0.72f + 0.13f * sin(t * 0.10f + 1.2f))
                    val y2 = h * (0.66f + 0.14f * cos(t * 0.09f + 0.7f))
                    val r2 = maxDim * 0.56f * (1f + clock.smoothMid * 0.12f)
                    withTransform({
                        translate(x2, y2)
                        scale(r2, r2 * 0.92f)
                    }) {
                        drawCircle(brush = orbVibrantBrush, radius = 1f, alpha = (0.40f + clock.smoothMid * 0.28f).coerceAtMost(0.76f) * boost.coerceAtMost(1.1f))
                    }

                    // Orb 3: Accent + Treble shimmer lobe sweeping gently across horizon
                    val x3 = w * (0.50f + 0.22f * cos(t * 0.16f + 2.4f))
                    val y3 = h * (0.42f + 0.18f * sin(t * 0.14f + 1.9f))
                    val r3 = maxDim * 0.44f * (1f + clock.smoothTreble * 0.15f + clock.smoothBeat * 0.08f)
                    withTransform({
                        translate(x3, y3)
                        scale(r3 * 1.18f, r3 * 0.78f)
                    }) {
                        drawCircle(brush = orbAccentBrush, radius = 1f, alpha = (0.20f + clock.smoothTreble * 0.22f + clock.smoothBeat * 0.10f).coerceAtMost(0.56f))
                    }

                    drawRect(brush = vignetteBrush)
                }
            },
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun LiquidCinemaAgslMesh(
    palette: DynamicPalette,
    clock: CinemaVisualClock,
    cinemaBoost: Float,
    modifier: Modifier = Modifier,
) {
    val shader = remember { RuntimeShader(LIQUID_MESH_AGSL) }
    val brush = remember(shader) { ShaderBrush(shader) }
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                clock.frameTick.longValue
                shader.setFloatUniform("uResolution", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                shader.setFloatUniform("uTime", clock.timeSec)
                shader.setFloatUniform("uBeat", clock.smoothBeat + clock.smoothSubBass * 0.4f)
                shader.setFloatUniform("uVocal", clock.smoothMid)
                shader.setFloatUniform("uTreble", clock.smoothTreble)
                shader.setFloatUniform("uBoost", cinemaBoost)
                shader.setFloatUniform("uBase", palette.secondary.red * 0.35f, palette.secondary.green * 0.35f, palette.secondary.blue * 0.40f)
                shader.setFloatUniform("uC0", palette.primary.red, palette.primary.green, palette.primary.blue)
                shader.setFloatUniform("uC1", palette.vibrantMid.red, palette.vibrantMid.green, palette.vibrantMid.blue)
                shader.setFloatUniform("uC2", palette.accent.red, palette.accent.green, palette.accent.blue)
                shader.setFloatUniform("uC3", palette.complement.red, palette.complement.green, palette.complement.blue)
                shader.setFloatUniform("uHi", palette.highlight.red, palette.highlight.green, palette.highlight.blue)
                drawRect(brush = brush)
            },
    )
}

private const val LIQUID_MESH_AGSL = """
uniform float2 uResolution;
uniform float uTime;
uniform float uBeat;
uniform float uVocal;
uniform float uTreble;
uniform float uBoost;
uniform float3 uBase;
uniform float3 uC0;
uniform float3 uC1;
uniform float3 uC2;
uniform float3 uC3;
uniform float3 uHi;

float ign(float2 p) {
    return fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715))));
}

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / uResolution;
    float aspect = uResolution.x / uResolution.y;
    float2 p = float2((uv.x - 0.5) * aspect, uv.y - 0.5);
    float t = uTime * 0.24;

    // Gentle domain warp
    float2 wp = p + float2(
        0.10 * sin(p.y * 2.3 + t * 1.1),
        0.09 * cos(p.x * 2.1 - t * 0.9)
    );

    float breathe = 1.0 + uBeat * 0.14;
    float2 l0 = float2(-0.34 * cos(t * 0.7), -0.18 * sin(t * 0.6));
    float2 l1 = float2(0.42 * sin(t * 0.55 + 1.1), 0.22 * cos(t * 0.48 + 0.6));
    float2 l2 = float2(0.18 * cos(t * 0.8 + 2.3), -0.10 * sin(t * 0.72 + 1.8));
    float2 l3 = float2(-0.28 * sin(t * 0.5 + 3.0), 0.26 * cos(t * 0.62 + 2.1));

    float w0 = exp(-dot(wp - l0, wp - l0) * (2.6 / breathe));
    float w1 = exp(-dot(wp - l1, wp - l1) * (2.9 / breathe)) * (0.72 + uVocal * 0.36);
    float w2 = exp(-dot(wp - l2, wp - l2) * (3.8 / breathe)) * (0.48 + uBeat * 0.26);
    float w3 = exp(-dot(wp - l3, wp - l3) * (3.6 / breathe)) * (0.34 + uVocal * 0.18);

    float3 col = uBase * 0.25;
    col = mix(col, uC0, clamp(w0 * (0.85 + 0.15 * uBoost), 0.0, 0.95));
    col = mix(col, uC1, clamp(w1 * 0.72, 0.0, 0.85));
    col += uC2 * (w2 * (0.28 + 0.16 * uBoost));
    col += uC3 * (w3 * 0.22);

    // Subtle treble specular veil
    float sheen = pow(max(0.0, sin(wp.x * 4.8 + t * 1.4) * cos(wp.y * 4.3 - t * 1.1)), 4.0);
    col += uHi * (sheen * uTreble * 0.11);

    // Soft cinema vignette
    float dist = length(float2((uv.x - 0.5) * 1.15, (uv.y - 0.5) * 1.08));
    float vig = 1.0 - smoothstep(0.32, 0.95, dist) * 0.58;
    col *= vig;

    // 1.5/255 interleaved gradient noise dithering eliminates 8-bit HDMI banding
    col += (ign(fragCoord) - 0.5) * (1.5 / 255.0);
    return half4(clamp(col, 0.0, 1.0), 1.0);
}
"""

internal const val TAU_F = (2.0 * PI).toFloat()
