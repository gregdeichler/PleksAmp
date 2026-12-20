package com.amptv.plex.ui.components.visualizers

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import com.amptv.plex.audio.DynamicPalette
import com.amptv.plex.audio.PcmAnalysisWorker
import com.amptv.plex.data.local.VuMeterTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val VU_START_DEG = -134f
private const val VU_END_DEG = -46f
private const val VU_SWEEP_DEG = VU_END_DEG - VU_START_DEG
private val VU_DB_KNOTS = floatArrayOf(-20f, -10f, -7f, -5f, -3f, -2f, -1f, 0f, 1f, 2f, 3f)
private val VU_LABELS = arrayOf("-20", "-10", "-7", "-5", "-3", "", "", "0", "", "", "+3")

/** 2nd-order damped spring needle physics (omegaN=17.5, zeta=0.76 -> authentic ~2.5% McIntosh overshoot). */
private class VuNeedlePhysics(
    private val omegaN: Float = 17.5f,
    private val zeta: Float = 0.76f,
) {
    var position: Float = 0f
        private set
    private var velocity: Float = 0f

    fun step(target: Float, dtSec: Float): Float {
        val clampedDt = dtSec.coerceIn(0.001f, 0.033f)
        val subDt = clampedDt * 0.5f
        val k = omegaN * omegaN
        val c = 2f * zeta * omegaN
        repeat(2) {
            val accel = k * (target - position) - c * velocity
            velocity += accel * subDt
            position += velocity * subDt
            if (position < -0.02f) {
                position = -0.02f
                if (velocity < 0f) velocity *= -0.15f
            }
            if (position > 1.035f) {
                position = 1.035f
                if (velocity > 0f) velocity *= -0.20f
            }
        }
        return position
    }
}

private data class VuThemeColors(
    val lampCore: Color,
    val dialMid: Color,
    val vignette: Color,
    val scaleInk: Color,
    val redZone: Color,
    val needleBody: Color,
    val needleTip: Color,
    val bezelTop: Color,
    val bezelMid: Color,
    val bezelBot: Color,
)

private fun resolveVuColors(theme: VuMeterTheme, palette: DynamicPalette): VuThemeColors = when (theme) {
    VuMeterTheme.MCINTOSH_CYAN -> VuThemeColors(
        lampCore = Color(0xFF00C4FF),
        dialMid = Color(0xFF00529B),
        vignette = Color(0xFF011428),
        scaleInk = Color(0xFFECF8FF),
        redZone = Color(0xFFFF2E43),
        needleBody = Color(0xFFE8F7FF),
        needleTip = Color(0xFFFF384B),
        bezelTop = Color(0xFF323842),
        bezelMid = Color(0xFF14171E),
        bezelBot = Color(0xFF252A33),
    )
    VuMeterTheme.NAGRA_TUNGSTEN -> VuThemeColors(
        lampCore = Color(0xFFFFD078),
        dialMid = Color(0xFFA4651E),
        vignette = Color(0xFF241406),
        scaleInk = Color(0xFF1B1108),
        redZone = Color(0xFFC91F24),
        needleBody = Color(0xFF16120E),
        needleTip = Color(0xFFD62828),
        bezelTop = Color(0xFF444850),
        bezelMid = Color(0xFF1F2229),
        bezelBot = Color(0xFF363A42),
    )
    VuMeterTheme.ALBUM_ADAPTIVE -> {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(palette.accent.toArgb(), hsl)
        hsl[2] = hsl[2].coerceIn(0.48f, 0.62f)
        val lamp = Color(ColorUtils.HSLToColor(hsl))
        VuThemeColors(
            lampCore = lamp,
            dialMid = palette.primary,
            vignette = Color(0xFF05070C),
            scaleInk = Color(0xFFF0F4FA),
            redZone = Color(0xFFFF3B4E),
            needleBody = Color(0xFFF5F7FA),
            needleTip = palette.accent,
            bezelTop = Color(0xFF2D323D),
            bezelMid = Color(0xFF12151C),
            bezelBot = Color(0xFF222630),
        )
    }
}

private class BakedVuAssets(
    val faceplate: ImageBitmap,
    val glassOverlay: ImageBitmap,
    val clipGlowBrush: Brush,
)

private fun bakeVuMeterAssets(
    wPx: Int,
    hPx: Int,
    channelLabel: String,
    colors: VuThemeColors,
    density: Float,
    isCinema: Boolean,
): BakedVuAssets {
    val w = wPx.coerceAtLeast(32)
    val h = hPx.coerceAtLeast(24)
    val wf = w.toFloat()
    val hf = h.toFloat()
    val bezelPad = if (isCinema) 7f * density else 4f * density
    val cornerR = if (isCinema) 12f * density else 7f * density
    val winLeft = bezelPad
    val winTop = bezelPad
    val winRight = wf - bezelPad
    val winBottom = hf - bezelPad
    val winW = winRight - winLeft
    val winH = winBottom - winTop
    val winR = (cornerR - 2f * density).coerceAtLeast(3f)

    // 1) Bake static faceplate
    val faceplate = ImageBitmap(w, h)
    val faceCanvas = ComposeCanvas(faceplate)
    val faceScope = CanvasDrawScope()
    faceScope.draw(Density(density), LayoutDirection.Ltr, faceCanvas, Size(wf, hf)) {
        // Anodized aluminum outer bezel
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(colors.bezelTop, colors.bezelMid, colors.bezelBot)),
            cornerRadius = CornerRadius(cornerR, cornerR),
        )
        // Brushed-metal horizontal micro lines
        var lineY = 2f * density
        while (lineY < hf) {
            drawLine(
                color = Color(0x07FFFFFF),
                start = Offset(0f, lineY),
                end = Offset(wf, lineY),
                strokeWidth = 1f,
            )
            lineY += 3f * density
        }
        // Subtle machined corner screws in Cinema mode
        if (isCinema) {
            val boltOff = 4.2f * density
            val boltR = 1.8f * density
            val bolts = arrayOf(
                Offset(boltOff, boltOff),
                Offset(wf - boltOff, boltOff),
                Offset(boltOff, hf - boltOff),
                Offset(wf - boltOff, hf - boltOff),
            )
            for (b in bolts) {
                drawCircle(Color(0xFF0A0C10), boltR + 0.6f, b)
                drawCircle(Color(0xFF565E6E), boltR, b)
                drawLine(Color(0xFF1A1E26), b + Offset(-boltR * 0.65f, 0f), b + Offset(boltR * 0.65f, 0f), 1f)
            }
        }
        // Dial cavity base
        drawRoundRect(
            color = colors.vignette,
            topLeft = Offset(winLeft, winTop),
            size = Size(winW, winH),
            cornerRadius = CornerRadius(winR, winR),
        )
        // Dual incandescent lamp hotspots inside dial window
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(colors.lampCore.copy(alpha = 0.88f), colors.dialMid.copy(alpha = 0.72f), Color.Transparent),
                center = Offset(winLeft + winW * 0.28f, winTop + winH * 0.16f),
                radius = winW * 0.62f,
            ),
            topLeft = Offset(winLeft, winTop),
            size = Size(winW, winH),
            cornerRadius = CornerRadius(winR, winR),
        )
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(colors.lampCore.copy(alpha = 0.82f), colors.dialMid.copy(alpha = 0.65f), Color.Transparent),
                center = Offset(winLeft + winW * 0.72f, winTop + winH * 0.16f),
                radius = winW * 0.62f,
            ),
            topLeft = Offset(winLeft, winTop),
            size = Size(winW, winH),
            cornerRadius = CornerRadius(winR, winR),
        )
        // Subtle corner vignette inside cavity
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(Color.Transparent, colors.vignette.copy(alpha = 0.72f)),
                center = Offset(winLeft + winW * 0.5f, winTop + winH * 0.55f),
                radius = winW * 0.66f,
            ),
            topLeft = Offset(winLeft, winTop),
            size = Size(winW, winH),
            cornerRadius = CornerRadius(winR, winR),
        )

        val pivotX = winLeft + winW * 0.5f
        val pivotY = winTop + winH * 1.24f
        val arcR = winH * 1.00f
        val arcRectTopLeft = Offset(pivotX - arcR, pivotY - arcR)
        val arcSize = Size(arcR * 2f, arcR * 2f)

        // Primary dB scale arc (-20..0 ink, 0..+3 thick red zone)
        val zeroNorm = PcmAnalysisWorker.vuDbToDialNorm(0f)
        val zeroDeg = VU_START_DEG + zeroNorm * VU_SWEEP_DEG
        drawArc(
            color = colors.scaleInk.copy(alpha = 0.85f),
            startAngle = VU_START_DEG,
            sweepAngle = zeroDeg - VU_START_DEG,
            useCenter = false,
            topLeft = arcRectTopLeft,
            size = arcSize,
            style = Stroke(width = if (isCinema) 2.6f * density else 1.5f * density, cap = StrokeCap.Round),
        )
        drawArc(
            color = colors.redZone,
            startAngle = zeroDeg,
            sweepAngle = VU_END_DEG - zeroDeg,
            useCenter = false,
            topLeft = arcRectTopLeft,
            size = arcSize,
            style = Stroke(width = if (isCinema) 6.5f * density else 3.8f * density, cap = StrokeCap.Butt),
        )

        // Secondary modulation arc beneath primary
        val subR = arcR * 0.84f
        drawArc(
            color = colors.scaleInk.copy(alpha = 0.42f),
            startAngle = VU_START_DEG,
            sweepAngle = zeroDeg - VU_START_DEG,
            useCenter = false,
            topLeft = Offset(pivotX - subR, pivotY - subR),
            size = Size(subR * 2f, subR * 2f),
            style = Stroke(width = 1.0f * density),
        )

        val nc = drawContext.canvas.nativeCanvas
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.scaleInk.toArgb()
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = if (isCinema) 10.5f * density else 6.6f * density
        }
        val redLabelPaint = Paint(labelPaint).apply { color = colors.redZone.toArgb() }
        val vuPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.scaleInk.copy(alpha = 0.88f).toArgb()
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textSize = if (isCinema) 22f * density else 11.5f * density
        }
        val chPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.scaleInk.copy(alpha = 0.62f).toArgb()
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = if (isCinema) 9.5f * density else 5.8f * density
            letterSpacing = 0.16f
        }

        // Major & minor radial ticks + dB numerals
        for (i in VU_DB_KNOTS.indices) {
            val db = VU_DB_KNOTS[i]
            val norm = PcmAnalysisWorker.vuDbToDialNorm(db)
            val rad = (VU_START_DEG + norm * VU_SWEEP_DEG) * (PI / 180.0)
            val c = cos(rad).toFloat()
            val s = sin(rad).toFloat()
            val isRed = db >= 0f
            val isMajor = VU_LABELS[i].isNotEmpty()
            val tickIn = arcR - (if (isMajor) (if (isCinema) 10f else 5.5f) else (if (isCinema) 6f else 3.5f)) * density
            val tickOut = arcR + (if (isMajor) 2.5f else 1.0f) * density
            drawLine(
                color = if (isRed) colors.redZone else colors.scaleInk.copy(alpha = if (isMajor) 0.92f else 0.56f),
                start = Offset(pivotX + c * tickIn, pivotY + s * tickIn),
                end = Offset(pivotX + c * tickOut, pivotY + s * tickOut),
                strokeWidth = (if (isMajor) 1.5f else 0.9f) * density,
                cap = StrokeCap.Round,
            )
            val txt = VU_LABELS[i]
            if (txt.isNotEmpty() && (isCinema || i in intArrayOf(0, 1, 4, 7, 10))) {
                val txR = arcR - (if (isCinema) 19f else 11.5f) * density
                nc.drawText(
                    txt,
                    pivotX + c * txR,
                    pivotY + s * txR + (labelPaint.textSize * 0.35f),
                    if (isRed) redLabelPaint else labelPaint,
                )
            }
        }

        // Centered VU hallmark & channel label
        nc.drawText("VU", pivotX, winTop + winH * 0.62f, vuPaint)
        nc.drawText(channelLabel, pivotX, winTop + winH * 0.78f, chPaint)

        // Unlit recessed Peak LED socket
        val ledCenter = Offset(winRight - (if (isCinema) 16f else 10f) * density, winTop + (if (isCinema) 14f else 9f) * density)
        val ledR = (if (isCinema) 4.2f else 2.8f) * density
        drawCircle(Color(0xAA000000), ledR + 1.2f * density, ledCenter)
        drawCircle(Color(0xFF3A0D12), ledR, ledCenter)
    }

    // 2) Bake glass overlay (drawn OVER the moving needle!)
    val glassOverlay = ImageBitmap(w, h)
    val glassCanvas = ComposeCanvas(glassOverlay)
    val glassScope = CanvasDrawScope()
    glassScope.draw(Density(density), LayoutDirection.Ltr, glassCanvas, Size(wf, hf)) {
        // Inner cavity top/left bevel shadow
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0x52000000), Color.Transparent),
                startY = winTop,
                endY = winTop + winH * 0.18f,
            ),
            topLeft = Offset(winLeft, winTop),
            size = Size(winW, winH),
            cornerRadius = CornerRadius(winR, winR),
        )
        // Diagonal curved-glass specular reflection sweep
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0x00FFFFFF),
                    Color(0x20FFFFFF),
                    Color(0x07FFFFFF),
                    Color(0x00FFFFFF),
                ),
                start = Offset(winLeft, winTop),
                end = Offset(winRight * 0.78f, winBottom),
            ),
            topLeft = Offset(winLeft, winTop),
            size = Size(winW, winH),
            cornerRadius = CornerRadius(winR, winR),
        )
        // Bottom curved pivot hood concealing needle hinge
        val hoodH = winH * (if (isCinema) 0.18f else 0.21f)
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(colors.bezelTop.copy(alpha = 0.85f), colors.bezelMid)),
            topLeft = Offset(winLeft + winW * 0.30f, winBottom - hoodH),
            size = Size(winW * 0.40f, hoodH + 2f),
            cornerRadius = CornerRadius(hoodH * 0.9f, hoodH * 0.9f),
        )
        // Outer recessed hairline border
        drawRoundRect(
            color = Color(0x40FFFFFF),
            topLeft = Offset(winLeft, winTop),
            size = Size(winW, winH),
            cornerRadius = CornerRadius(winR, winR),
            style = Stroke(width = 0.8f * density),
        )
    }

    val clipGlowBrush = Brush.radialGradient(
        colors = listOf(Color(0xFFFF2A3B), Color(0x88FF2A3B), Color.Transparent),
        center = Offset.Zero,
        radius = 1f,
    )
    return BakedVuAssets(faceplate, glassOverlay, clipGlowBrush)
}

/**
 * Photorealistic Backlit Dual Analog VU Meters with pre-baked faceplate & curved glass overlay,
 * 2nd-order damped spring needle physics, cast shadow, hardware peak clip LEDs, and a slim
 * stereo phase correlation strip.
 */
@Composable
fun MasteringVuConsole(
    clock: CinemaVisualClock,
    palette: DynamicPalette,
    vuTheme: VuMeterTheme,
    isCinema: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = remember(vuTheme, palette) { resolveVuColors(vuTheme, palette) }
    val density = LocalDensity.current.density
    val leftNeedle = remember { VuNeedlePhysics() }
    val rightNeedle = remember { VuNeedlePhysics() }
    val needlePath = remember { Path() }
    val shadowPath = remember { Path() }
    val lastTickNs = remember { LongArray(1) }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(if (isCinema) 16.dp else 11.dp))
            .background(Color(0xCC0A0D12))
            .padding(if (isCinema) 10.dp else 5.dp),
        verticalArrangement = Arrangement.spacedBy(if (isCinema) 8.dp else 4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(if (isCinema) 14.dp else 6.dp),
        ) {
            SingleMasteringVuMeter(
                channelLabel = "LEFT",
                clock = clock,
                colors = colors,
                isLeft = true,
                isCinema = isCinema,
                density = density,
                physics = leftNeedle,
                needlePath = needlePath,
                shadowPath = shadowPath,
                lastTickRef = lastTickNs,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            SingleMasteringVuMeter(
                channelLabel = "RIGHT",
                clock = clock,
                colors = colors,
                isLeft = false,
                isCinema = isCinema,
                density = density,
                physics = rightNeedle,
                needlePath = needlePath,
                shadowPath = shadowPath,
                lastTickRef = null,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }

        // Stereo Phase Correlation Strip (-1 .. 0 .. +1)
        StereoCorrelationStrip(
            clock = clock,
            accentColor = palette.accent,
            height = if (isCinema) 12.dp else 7.dp,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SingleMasteringVuMeter(
    channelLabel: String,
    clock: CinemaVisualClock,
    colors: VuThemeColors,
    isLeft: Boolean,
    isCinema: Boolean,
    density: Float,
    physics: VuNeedlePhysics,
    needlePath: Path,
    shadowPath: Path,
    lastTickRef: LongArray?,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        val wPx = (maxWidth.value * density).toInt().coerceAtLeast(32)
        val hPx = (maxHeight.value * density).toInt().coerceAtLeast(24)
        val assets = remember(wPx, hPx, channelLabel, colors, isCinema) {
            bakeVuMeterAssets(wPx, hPx, channelLabel, colors, density, isCinema)
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val tick = clock.frameTick.longValue
            val frame = clock.scratchFrame
            val nowMs = (clock.orbitTimeSec * 1000f).toLong()
            val dt = if (lastTickRef != null) {
                val prev = lastTickRef[0]
                lastTickRef[0] = nowMs
                if (prev == 0L || tick <= 1L) 0.016f else ((nowMs - prev) / 1000f).coerceIn(0.001f, 0.033f)
            } else {
                0.016f
            }

            val targetVu = if (isLeft) frame.leftVu else frame.rightVu
            val peakHold = if (isLeft) frame.leftPeakHold else frame.rightPeakHold
            val isClip = if (isLeft) frame.leftClip else frame.rightClip
            val needleNorm = physics.step(targetVu, dt)

            val wf = size.width
            val hf = size.height
            val bezelPad = if (isCinema) 7f * density else 4f * density
            val winW = wf - bezelPad * 2f
            val winH = hf - bezelPad * 2f
            val pivotX = bezelPad + winW * 0.5f
            val pivotY = bezelPad + winH * 1.24f
            val arcR = winH * 1.00f

            // 1) Pre-baked faceplate
            drawImage(assets.faceplate)

            // 2) Subtle vintage lamp filament pulse on beat
            if (clock.smoothBeat > 0.02f) {
                drawRect(
                    color = colors.lampCore,
                    topLeft = Offset(bezelPad, bezelPad),
                    size = Size(winW, winH),
                    alpha = (0.055f * clock.smoothBeat).coerceAtMost(0.08f),
                )
            }

            // 3) Peak-hold ghost tick on arc
            if (peakHold > 0.04f) {
                val pRad = (VU_START_DEG + peakHold.coerceIn(0f, 1f) * VU_SWEEP_DEG) * (PI / 180.0)
                val pc = cos(pRad).toFloat()
                val ps = sin(pRad).toFloat()
                drawLine(
                    color = colors.redZone.copy(alpha = 0.78f),
                    start = Offset(pivotX + pc * (arcR - 8f * density), pivotY + ps * (arcR - 8f * density)),
                    end = Offset(pivotX + pc * (arcR + 2f * density), pivotY + ps * (arcR + 2f * density)),
                    strokeWidth = (if (isCinema) 2.2f else 1.4f) * density,
                    cap = StrokeCap.Round,
                )
            }

            // 4) Cast needle shadow + 5) Tapered precision needle
            val rad = (VU_START_DEG + needleNorm * VU_SWEEP_DEG) * (PI / 180.0)
            val ux = cos(rad).toFloat()
            val uy = sin(rad).toFloat()
            val nx = -uy
            val ny = ux
            val baseHalfW = (if (isCinema) 2.6f else 1.6f) * density
            val tipHalfW = (if (isCinema) 0.7f else 0.5f) * density
            val tipLen = arcR + (if (isCinema) 5f else 2.5f) * density
            val startLen = arcR * 0.24f

            val sdx = 3.2f * density
            val sdy = 4.0f * density
            shadowPath.reset()
            shadowPath.moveTo(pivotX + ux * startLen + nx * baseHalfW + sdx, pivotY + uy * startLen + ny * baseHalfW + sdy)
            shadowPath.lineTo(pivotX + ux * tipLen + nx * tipHalfW + sdx, pivotY + uy * tipLen + ny * tipHalfW + sdy)
            shadowPath.lineTo(pivotX + ux * tipLen - nx * tipHalfW + sdx, pivotY + uy * tipLen - ny * tipHalfW + sdy)
            shadowPath.lineTo(pivotX + ux * startLen - nx * baseHalfW + sdx, pivotY + uy * startLen - ny * baseHalfW + sdy)
            shadowPath.close()
            drawPath(shadowPath, Color(0x52000000))

            needlePath.reset()
            needlePath.moveTo(pivotX + ux * startLen + nx * baseHalfW, pivotY + uy * startLen + ny * baseHalfW)
            needlePath.lineTo(pivotX + ux * tipLen + nx * tipHalfW, pivotY + uy * tipLen + ny * tipHalfW)
            needlePath.lineTo(pivotX + ux * tipLen - nx * tipHalfW, pivotY + uy * tipLen - ny * tipHalfW)
            needlePath.lineTo(pivotX + ux * startLen - nx * baseHalfW, pivotY + uy * startLen - ny * baseHalfW)
            needlePath.close()
            drawPath(needlePath, colors.needleBody)

            // Bright red/accent needle tip
            val tipStart = tipLen * 0.80f
            drawLine(
                color = colors.needleTip,
                start = Offset(pivotX + ux * tipStart, pivotY + uy * tipStart),
                end = Offset(pivotX + ux * tipLen, pivotY + uy * tipLen),
                strokeWidth = (if (isCinema) 2.2f else 1.4f) * density,
                cap = StrokeCap.Round,
            )

            // 6) Hardware Peak Clip LED
            if (isClip) {
                val ledX = wf - bezelPad - (if (isCinema) 16f else 10f) * density
                val ledY = bezelPad + (if (isCinema) 14f else 9f) * density
                val ledR = (if (isCinema) 4.2f else 2.8f) * density
                drawCircle(
                    brush = assets.clipGlowBrush,
                    radius = 1f,
                    center = Offset.Zero,
                    alpha = 0f,
                )
                drawCircle(Color(0x80FF2A3B), ledR * 2.1f, Offset(ledX, ledY))
                drawCircle(Color(0xFFFF2A3B), ledR, Offset(ledX, ledY))
                drawCircle(Color(0xD8FFFFFF), ledR * 0.35f, Offset(ledX - ledR * 0.25f, ledY - ledR * 0.25f))
            }

            // 7) Pre-baked curved glass reflection + pivot hood OVER moving needle
            drawImage(assets.glassOverlay)
        }
    }
}

@Composable
private fun StereoCorrelationStrip(
    clock: CinemaVisualClock,
    accentColor: Color,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0x9912161E)),
    ) {
        clock.frameTick.longValue
        val corr = clock.scratchFrame.stereoCorrelation.coerceIn(-1f, 1f)
        val midX = size.width * 0.5f
        val cy = size.height * 0.5f
        val markerX = ((corr + 1f) * 0.5f) * (size.width - 8f) + 4f

        // Center zero-phase reference tick
        drawLine(Color(0x55FFFFFF), Offset(midX, 1f), Offset(midX, size.height - 1f), 1.5f)

        // Color-coded correlation bar
        val barColor = when {
            corr >= 0.2f -> accentColor
            corr >= -0.05f -> Color(0xFFFFC857)
            else -> Color(0xFFFF4B5C)
        }
        val barLeft = minOf(midX, markerX)
        val barW = kotlin.math.abs(markerX - midX).coerceAtLeast(3f)
        drawRoundRect(
            color = barColor.copy(alpha = 0.85f),
            topLeft = Offset(barLeft, 1.5f),
            size = Size(barW, (size.height - 3f).coerceAtLeast(2f)),
            cornerRadius = CornerRadius(4f, 4f),
        )
        drawCircle(Color(0xFFF5F7FA), radius = (size.height * 0.36f).coerceAtLeast(2f), center = Offset(markerX, cy))
    }
}

private class BakedRtaAssets(
    val backdrop: ImageBitmap,
    val ledMask: ImageBitmap,
    val barBrush: Brush,
    val reflBrush: Brush,
)

private fun bakeRtaAssets(
    wPx: Int,
    hPx: Int,
    accent: Color,
    density: Float,
    isCinema: Boolean,
): BakedRtaAssets {
    val w = wPx.coerceAtLeast(64)
    val h = hPx.coerceAtLeast(32)
    val wf = w.toFloat()
    val hf = h.toFloat()
    val padX = (if (isCinema) 14f else 6f) * density
    val padTop = (if (isCinema) 10f else 5f) * density
    val baseY = hf * 0.78f

    // 1) Pre-baked anodized analyzer backdrop + dB graticule
    val backdrop = ImageBitmap(w, h)
    val bdScope = CanvasDrawScope()
    bdScope.draw(Density(density), LayoutDirection.Ltr, ComposeCanvas(backdrop), Size(wf, hf)) {
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(Color(0xFF0A0D14), Color(0xFF05070D))),
            cornerRadius = CornerRadius((if (isCinema) 14f else 9f) * density, (if (isCinema) 14f else 9f) * density),
        )
        val dbLevels = floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1.0f)
        for (lvl in dbLevels) {
            val y = padTop + (baseY - padTop) * lvl
            drawLine(
                color = if (lvl == 1.0f) Color(0x40FFFFFF) else Color(0x16FFFFFF),
                start = Offset(padX, y),
                end = Offset(wf - padX, y),
                strokeWidth = 1f,
            )
        }
        // Subtle vertical octave divisions
        val octFracs = floatArrayOf(0.14f, 0.34f, 0.54f, 0.74f, 0.90f)
        for (frac in octFracs) {
            val x = padX + (wf - padX * 2f) * frac
            drawLine(
                color = Color(0x11FFFFFF),
                start = Offset(x, padTop),
                end = Offset(x, baseY),
                strokeWidth = 1f,
            )
        }
        if (isCinema) {
            val labels = arrayOf("63Hz", "250Hz", "1kHz", "4kHz", "16kHz")
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x7AFFFFFF
                textAlign = Paint.Align.CENTER
                textSize = 8.5f * density
                typeface = Typeface.MONOSPACE
            }
            val nc = drawContext.canvas.nativeCanvas
            for (i in labels.indices) {
                val x = padX + (wf - padX * 2f) * octFracs[i]
                nc.drawText(labels[i], x, hf - 4f * density, paint)
            }
        }
    }

    // 2) Single-blit horizontal LED segmentation mask (12x faster than 768 drawRoundRect calls!)
    val ledMask = ImageBitmap(w, h)
    val maskScope = CanvasDrawScope()
    maskScope.draw(Density(density), LayoutDirection.Ltr, ComposeCanvas(ledMask), Size(wf, hf)) {
        val slitStep = (if (isCinema) 5.5f else 4.2f) * density
        val slitH = (if (isCinema) 1.5f else 1.1f) * density
        var y = padTop
        while (y < baseY) {
            drawRect(
                color = Color(0xDC05070D),
                topLeft = Offset(0f, y),
                size = Size(wf, slitH),
            )
            y += slitStep
        }
        // Mirror floor vertical dissolve
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0x9A05070D), Color(0xF805070D)),
                startY = baseY + 1f,
                endY = hf,
            ),
            topLeft = Offset(0f, baseY + 1f),
            size = Size(wf, (hf - baseY).coerceAtLeast(1f)),
        )
    }

    val barBrush = Brush.verticalGradient(
        colorStops = arrayOf(
            0.00f to Color(0xFFFF3347),
            0.16f to Color(0xFFFFB830),
            0.42f to accent,
            1.00f to accent.copy(alpha = 0.28f),
        ),
        startY = padTop,
        endY = baseY,
    )
    val reflBrush = Brush.verticalGradient(
        colors = listOf(accent.copy(alpha = 0.36f), Color.Transparent),
        startY = baseY + 2f,
        endY = hf,
    )
    return BakedRtaAssets(backdrop, ledMask, barBrush, reflBrush)
}

/**
 * Precision 64-band Studio RTA analyzer with single-blit horizontal LED segmentation mask,
 * luminous gravity peak-hold caps, and mirrored floor reflection.
 */
@Composable
fun StudioRtaConsole(
    clock: CinemaVisualClock,
    palette: DynamicPalette,
    barCount: Int = 64,
    isCinema: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    BoxWithConstraints(modifier = modifier) {
        val wPx = (maxWidth.value * density).toInt().coerceAtLeast(64)
        val hPx = (maxHeight.value * density).toInt().coerceAtLeast(32)
        val assets = remember(wPx, hPx, palette.accent, isCinema) {
            bakeRtaAssets(wPx, hPx, palette.accent, density, isCinema)
        }
        val effectiveBars = barCount.coerceIn(16, 64)

        Canvas(modifier = Modifier.fillMaxSize()) {
            clock.frameTick.longValue
            val frame = clock.scratchFrame
            val padX = (if (isCinema) 14f else 6f) * density
            val padTop = (if (isCinema) 10f else 5f) * density
            val baseY = size.height * 0.78f
            val maxBarH = (baseY - padTop).coerceAtLeast(8f)
            val usableW = (size.width - padX * 2f).coerceAtLeast(16f)
            val colPitch = usableW / effectiveBars.toFloat()
            val barW = (colPitch - (if (isCinema) 1.6f else 1.2f) * density).coerceAtLeast(1.5f)
            val capH = (if (isCinema) 2.6f else 1.8f) * density

            drawImage(assets.backdrop)

            for (i in 0 until effectiveBars) {
                val bandIdx = if (effectiveBars == 64) i else ((i * 64) / effectiveBars).coerceIn(0, 63)
                val v = frame.bands[bandIdx].coerceIn(0f, 1f)
                val p = frame.peaks[bandIdx].coerceIn(v, 1f)
                val x = padX + i * colPitch
                val barH = (v * maxBarH).coerceAtLeast(2f)

                drawRect(
                    brush = assets.barBrush,
                    topLeft = Offset(x, baseY - barH),
                    size = Size(barW, barH),
                )
                // Mirrored floor reflection
                val reflH = (barH * 0.22f).coerceAtMost((size.height - baseY - 2f).coerceAtLeast(0f))
                if (reflH > 1f) {
                    drawRect(
                        brush = assets.reflBrush,
                        topLeft = Offset(x, baseY + 2f),
                        size = Size(barW, reflH),
                    )
                }
                // Luminous gravity peak cap
                if (p > 0.03f) {
                    val capY = baseY - (p * maxBarH) - capH
                    drawRect(
                        color = palette.accent.copy(alpha = 0.24f),
                        topLeft = Offset(x - 1f, capY - 1.5f),
                        size = Size(barW + 2f, capH + 3f),
                    )
                    drawRect(
                        color = Color(0xFFFFF6DC),
                        topLeft = Offset(x, capY),
                        size = Size(barW, capH),
                    )
                }
            }

            // Single-blit LED segmentation mask + mirror fade
            drawImage(assets.ledMask)
        }
    }
}
