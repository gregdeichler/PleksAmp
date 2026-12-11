package com.amptv.plex.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.amptv.plex.audio.AudioSpectrumBus
import com.amptv.plex.data.local.VisualizerMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
fun AudioVisualizer(
    mode: VisualizerMode,
    isPlaying: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    if (mode == VisualizerMode.OFF) return

    var bands by remember { mutableStateOf(FloatArray(AudioSpectrumBus.BAND_COUNT)) }

    LaunchedEffect(isPlaying, mode) {
        while (isActive) {
            bands = if (isPlaying) {
                AudioSpectrumBus.read()
            } else {
                FloatArray(AudioSpectrumBus.BAND_COUNT) { idx -> bands[idx] * 0.82f }
            }
            delay(33L) // ~30fps: silky on TV without starving Compose layout
        }
    }

    Canvas(modifier = modifier) {
        val count = bands.size
        if (count == 0) return@Canvas

        when (mode) {
            VisualizerMode.SPECTRUM -> {
                val gap = 6f
                val totalGap = gap * (count - 1)
                val barWidth = ((size.width - totalGap) / count).coerceAtLeast(4f)
                val maxHeight = size.height

                for (i in 0 until count) {
                    val level = bands[i].coerceIn(0.06f, 1f)
                    val barHeight = maxHeight * level
                    val x = i * (barWidth + gap)
                    val y = maxHeight - barHeight

                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(accentColor, accentColor.copy(alpha = 0.28f)),
                            startY = y,
                            endY = maxHeight,
                        ),
                        topLeft = Offset(x, y),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                    )
                }
            }

            VisualizerMode.PULSE -> {
                val avgEnergy = bands.average().toFloat().coerceIn(0.05f, 1f)
                val bassEnergy = bands.take(6).average().toFloat().coerceIn(0.05f, 1f)
                val center = Offset(size.width / 2f, size.height / 2f)
                val baseRadius = (size.minDimension * 0.25f) + (size.minDimension * 0.45f * avgEnergy)
                val outerRadius = (size.minDimension * 0.35f) + (size.minDimension * 0.6f * bassEnergy)

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accentColor.copy(alpha = 0.32f), Color.Transparent),
                        center = center,
                        radius = outerRadius,
                    ),
                    radius = outerRadius,
                    center = center,
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accentColor.copy(alpha = 0.55f), Color.Transparent),
                        center = center,
                        radius = baseRadius,
                    ),
                    radius = baseRadius,
                    center = center,
                )
            }

            VisualizerMode.OFF -> Unit
        }
    }
}
