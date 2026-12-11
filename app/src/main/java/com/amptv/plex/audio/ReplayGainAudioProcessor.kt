package com.amptv.plex.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Single-pass Media3 PCM processor that:
 * 1. Applies Plex ReplayGain loudness leveling (gain in dB with peak protection).
 * 2. Computes 24 smooth real-time visualizer bands for the TV Now Playing display.
 */
@UnstableApi
class ReplayGainAudioProcessor : BaseAudioProcessor() {

    @Volatile
    var enabled: Boolean = true

    @Volatile
    private var linearScale: Float = 1.0f

    private val smoothedBands = FloatArray(AudioSpectrumBus.BAND_COUNT)
    private val scratchBands = FloatArray(AudioSpectrumBus.BAND_COUNT)

    fun setTrackLoudness(gainDb: Float?, peak: Float?) {
        if (gainDb == null || !enabled) {
            linearScale = 1.0f
            return
        }
        val rawGain = 10.0.pow(gainDb / 20.0).toFloat()
        val safePeak = if (peak != null && peak > 0.01f) 1.0f / peak else 1.5f
        linearScale = min(rawGain, safePeak).coerceIn(0.15f, 2.0f)
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val scale = if (enabled) linearScale else 1.0f
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val sampleCount = remaining / 2
        val outputBuffer = replaceOutputBuffer(remaining)

        scratchBands.fill(0f)
        val bandSize = (sampleCount / AudioSpectrumBus.BAND_COUNT).coerceAtLeast(1)

        var idx = 0
        while (inputBuffer.remaining() >= 2) {
            val rawSample = inputBuffer.short.toInt()
            val scaled = if (scale == 1.0f) {
                rawSample
            } else {
                (rawSample * scale).roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            }
            outputBuffer.putShort(scaled.toShort())

            val band = (idx / bandSize).coerceIn(0, AudioSpectrumBus.BAND_COUNT - 1)
            val norm = abs(scaled) / 32768f
            if (norm > scratchBands[band]) {
                scratchBands[band] = norm
            }
            idx++
        }
        outputBuffer.flip()

        for (b in 0 until AudioSpectrumBus.BAND_COUNT) {
            val shaped = sqrt(scratchBands[b].coerceIn(0f, 1f))
            // Fast attack, smooth living-room decay
            smoothedBands[b] = if (shaped > smoothedBands[b]) {
                smoothedBands[b] * 0.35f + shaped * 0.65f
            } else {
                smoothedBands[b] * 0.78f + shaped * 0.22f
            }
        }
        AudioSpectrumBus.publish(smoothedBands)
    }

    override fun onFlush() {
        smoothedBands.fill(0f)
        AudioSpectrumBus.reset()
    }
}
