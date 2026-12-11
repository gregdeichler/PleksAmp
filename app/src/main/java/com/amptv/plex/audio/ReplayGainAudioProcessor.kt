package com.amptv.plex.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Single-pass Media3 PCM DSP processor:
 * 1. Applies Plex ReplayGain loudness leveling (dB gain + peak limiter).
 * 2. Computes 32 smooth spectrum bands with falling peak-hold caps.
 * 3. Computes true stereo Left / Right RMS levels for analog VU meters.
 */
@UnstableApi
class ReplayGainAudioProcessor : BaseAudioProcessor() {

    @Volatile
    var enabled: Boolean = true

    @Volatile
    private var linearScale: Float = 1.0f

    private var channelCount: Int = 2
    private val smoothedBands = FloatArray(AudioSpectrumBus.BAND_COUNT)
    private val peakHoldBands = FloatArray(AudioSpectrumBus.BAND_COUNT)
    private val scratchBands = FloatArray(AudioSpectrumBus.BAND_COUNT)
    private var smoothedLeftVu: Float = 0f
    private var smoothedRightVu: Float = 0f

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
            return AudioFormat.NOT_SET
        }
        channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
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
        var leftSumSq = 0.0
        var rightSumSq = 0.0
        var leftCount = 0
        var rightCount = 0

        while (inputBuffer.remaining() >= 2) {
            val rawSample = inputBuffer.short.toInt()
            val scaled = if (scale == 1.0f) {
                rawSample
            } else {
                (rawSample * scale).roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            }
            outputBuffer.putShort(scaled.toShort())

            val norm = scaled / 32768.0
            val absNorm = abs(norm).toFloat()

            if (channelCount >= 2) {
                if (idx % channelCount == 0) {
                    leftSumSq += norm * norm
                    leftCount++
                } else if (idx % channelCount == 1) {
                    rightSumSq += norm * norm
                    rightCount++
                }
            } else {
                leftSumSq += norm * norm
                leftCount++
            }

            val band = (idx / bandSize).coerceIn(0, AudioSpectrumBus.BAND_COUNT - 1)
            if (absNorm > scratchBands[band]) {
                scratchBands[band] = absNorm
            }
            idx++
        }
        outputBuffer.flip()

        var energyAccum = 0f
        for (b in 0 until AudioSpectrumBus.BAND_COUNT) {
            val shaped = sqrt(scratchBands[b].coerceIn(0f, 1f))
            val prev = smoothedBands[b]
            val next = if (shaped > prev) prev * 0.30f + shaped * 0.70f else prev * 0.78f + shaped * 0.22f
            smoothedBands[b] = next
            energyAccum += next

            peakHoldBands[b] = if (next >= peakHoldBands[b]) {
                next
            } else {
                (peakHoldBands[b] - 0.016f).coerceAtLeast(next)
            }
        }

        val rawLeft = if (leftCount > 0) sqrt(leftSumSq / leftCount).toFloat() else 0f
        val rawRight = if (rightCount > 0) sqrt(rightSumSq / rightCount).toFloat() else rawLeft
        val vuLeftTarget = (sqrt(rawLeft) * 1.25f).coerceIn(0f, 1f)
        val vuRightTarget = (sqrt(rawRight) * 1.25f).coerceIn(0f, 1f)

        smoothedLeftVu = if (vuLeftTarget > smoothedLeftVu) {
            smoothedLeftVu * 0.35f + vuLeftTarget * 0.65f
        } else {
            smoothedLeftVu * 0.82f + vuLeftTarget * 0.18f
        }
        smoothedRightVu = if (vuRightTarget > smoothedRightVu) {
            smoothedRightVu * 0.35f + vuRightTarget * 0.65f
        } else {
            smoothedRightVu * 0.82f + vuRightTarget * 0.18f
        }

        AudioSpectrumBus.publish(
            AudioVisualFrame(
                bands = smoothedBands.copyOf(),
                peaks = peakHoldBands.copyOf(),
                leftVu = smoothedLeftVu,
                rightVu = smoothedRightVu,
                energy = (energyAccum / AudioSpectrumBus.BAND_COUNT).coerceIn(0f, 1f),
            )
        )
    }

    override fun onFlush() {
        smoothedBands.fill(0f)
        peakHoldBands.fill(0f)
        smoothedLeftVu = 0f
        smoothedRightVu = 0f
        AudioSpectrumBus.reset()
    }
}
