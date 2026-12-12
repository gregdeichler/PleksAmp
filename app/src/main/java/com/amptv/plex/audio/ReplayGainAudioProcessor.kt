package com.amptv.plex.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Custom Media3 AudioProcessor that performs:
 * 1) Plex Loudness Leveling (ReplayGain) with soft peak limiting
 * 2) Real-time 256-point Radix-2 FFT with Hann window & logarithmic frequency binning (40Hz - 16kHz)
 *    plus true stereo Left/Right RMS VU levels for the Analog VU Meters.
 * Zero heap allocations inside queueInput() so TV playback stays glitch-free.
 */
@OptIn(UnstableApi::class)
class ReplayGainAudioProcessor : BaseAudioProcessor() {

    @Volatile
    var enabled: Boolean = true

    @Volatile
    private var linearGain: Float = 1.0f

    private var channelCount: Int = 2
    private val smoothBands = FloatArray(AudioSpectrumBus.BAND_COUNT)
    private val peakBands = FloatArray(AudioSpectrumBus.BAND_COUNT)
    private var smoothLeftVu = 0f
    private var smoothRightVu = 0f

    // Pre-allocated 256-point FFT buffers & Hann window (zero GC in audio callback)
    private val fftSize = 256
    private val fftRe = FloatArray(fftSize)
    private val fftIm = FloatArray(fftSize)
    private val hannWindow = FloatArray(fftSize) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (fftSize - 1)))).toFloat()
    }
    private val binBounds = IntArray(AudioSpectrumBus.BAND_COUNT + 1) { b ->
        // Logarithmic mapping from bin 1 (~170Hz/step) to bin 127 (Nyquist)
        val frac = b.toDouble() / AudioSpectrumBus.BAND_COUNT.toDouble()
        val bin = (1.0 * (127.0).pow(frac)).toInt()
        bin.coerceIn(1, fftSize / 2)
    }

    fun setTrackLoudness(gainDb: Float?, peak: Float?) {
        if (gainDb == null) {
            linearGain = 1.0f
            return
        }
        var gain = 10.0.pow(gainDb.toDouble() / 20.0).toFloat()
        if (peak != null && peak > 0f && gain * peak > 0.98f) {
            gain = 0.98f / peak
        }
        linearGain = gain.coerceIn(0.15f, 3.5f)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val outputBuffer = replaceOutputBuffer(remaining)
        val gain = if (enabled) linearGain else 1.0f
        val applyGain = kotlin.math.abs(gain - 1.0f) > 0.005f

        val totalSamples = remaining / 2
        val totalFrames = (totalSamples / channelCount).coerceAtLeast(1)
        val sampleStride = (totalFrames / fftSize).coerceAtLeast(1)
        var fftWriteIdx = 0

        var leftSumSq = 0.0
        var rightSumSq = 0.0
        var vuFrameCount = 0

        var sampleIndex = 0
        while (inputBuffer.hasRemaining()) {
            val raw = inputBuffer.short
            val processed = if (applyGain) {
                val scaled = (raw * gain).toInt()
                scaled.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            } else {
                raw
            }
            outputBuffer.putShort(processed)

            val norm = processed / 32768.0
            val ch = sampleIndex % channelCount
            if (ch == 0) {
                leftSumSq += norm * norm
                if (channelCount == 1) rightSumSq += norm * norm
                val frameIdx = sampleIndex / channelCount
                if (fftWriteIdx < fftSize && frameIdx % sampleStride == 0) {
                    fftRe[fftWriteIdx] = (norm * hannWindow[fftWriteIdx]).toFloat()
                    fftIm[fftWriteIdx] = 0f
                    fftWriteIdx++
                }
                vuFrameCount++
            } else if (ch == 1) {
                rightSumSq += norm * norm
            }
            sampleIndex++
        }

        // Zero-pad if buffer was shorter than fftSize
        while (fftWriteIdx < fftSize) {
            fftRe[fftWriteIdx] = 0f
            fftIm[fftWriteIdx] = 0f
            fftWriteIdx++
        }

        runRadix2Fft(fftRe, fftIm)

        val bandCount = AudioSpectrumBus.BAND_COUNT
        for (b in 0 until bandCount) {
            val startBin = binBounds[b].coerceIn(1, fftSize / 2 - 1)
            val endBin = binBounds[b + 1].coerceIn(startBin + 1, fftSize / 2)
            var magSum = 0f
            var count = 0
            for (k in startBin until endBin) {
                val re = fftRe[k]
                val im = fftIm[k]
                magSum += sqrt(re * re + im * im)
                count++
            }
            val avgMag = if (count > 0) magSum / count else 0f
            // Perceptual dB scaling with slight treble lift so highs dance alongside bass
            val trebleBoost = 1f + (b.toFloat() / bandCount) * 1.4f
            val target = (ln(1.0 + avgMag * 2.2 * trebleBoost) / ln(18.0)).toFloat().coerceIn(0f, 1f)

            val prev = smoothBands[b]
            val smoothed = if (target > prev) {
                prev * 0.42f + target * 0.58f
            } else {
                prev * 0.78f + target * 0.22f
            }
            smoothBands[b] = smoothed

            val prevPeak = peakBands[b]
            peakBands[b] = if (smoothed >= prevPeak) {
                smoothed
            } else {
                (prevPeak - 0.022f).coerceAtLeast(smoothed)
            }
        }

        val leftRms = if (vuFrameCount > 0) (sqrt(leftSumSq / vuFrameCount) * 2.6).toFloat().coerceIn(0f, 1f) else 0f
        val rightRms = if (vuFrameCount > 0) (sqrt(rightSumSq / vuFrameCount) * 2.6).toFloat().coerceIn(0f, 1f) else 0f
        smoothLeftVu = if (leftRms > smoothLeftVu) smoothLeftVu * 0.35f + leftRms * 0.65f else smoothLeftVu * 0.80f + leftRms * 0.20f
        smoothRightVu = if (rightRms > smoothRightVu) smoothRightVu * 0.35f + rightRms * 0.65f else smoothRightVu * 0.80f + rightRms * 0.20f

        AudioSpectrumBus.publish(
            AudioVisualFrame(
                bands = smoothBands.copyOf(),
                peaks = peakBands.copyOf(),
                leftVu = smoothLeftVu,
                rightVu = smoothRightVu,
                energy = (smoothLeftVu + smoothRightVu) * 0.5f,
            )
        )
        outputBuffer.flip()
    }

    private fun runRadix2Fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }

        var len = 2
        while (len <= n) {
            val half = len shr 1
            val ang = (-2.0 * PI / len)
            val wLenRe = cos(ang).toFloat()
            val wLenIm = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var wRe = 1f
                var wIm = 0f
                for (k in 0 until half) {
                    val uRe = re[i + k]
                    val uIm = im[i + k]
                    val vRe = re[i + k + half] * wRe - im[i + k + half] * wIm
                    val vIm = re[i + k + half] * wIm + im[i + k + half] * wRe
                    re[i + k] = uRe + vRe
                    im[i + k] = uIm + vIm
                    re[i + k + half] = uRe - vRe
                    im[i + k + half] = uIm - vIm
                    val nextWRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextWRe
                }
                i += len
            }
            len = len shl 1
        }
    }

    override fun onReset() {
        smoothBands.fill(0f)
        peakBands.fill(0f)
        smoothLeftVu = 0f
        smoothRightVu = 0f
        AudioSpectrumBus.reset()
    }
}
