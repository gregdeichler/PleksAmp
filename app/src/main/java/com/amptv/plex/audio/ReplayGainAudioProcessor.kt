package com.amptv.plex.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Custom Media3 AudioProcessor performing:
 * 1) Plex Loudness Leveling (ReplayGain) with 40ms smooth gain ramping & soft-knee peak limiting
 * 2) Support for 16-bit, 24-bit, 32-bit, and Float32 PCM hi-res lossless streams
 * 3) Real-time 256-point Radix-2 FFT with precomputed twiddle tables, Hann window, and
 *    sample-rate-aware logarithmic frequency binning plus stereo VU RMS & peak-hold levels.
 * Zero heap allocations inside queueInput() so TV playback stays completely glitch-free.
 */
@OptIn(UnstableApi::class)
class ReplayGainAudioProcessor : BaseAudioProcessor() {

    @Volatile
    var enabled: Boolean = true

    @Volatile
    var pureDirectBypass: Boolean = false

    @Volatile
    private var targetLinearGain: Float = 1.0f

    private var currentGain: Float = 1.0f
    private var gainRampPerFrame: Float = 0.001f

    private var inputEncoding: Int = C.ENCODING_PCM_16BIT
    private var channelCount: Int = 2
    private var sampleRate: Int = 44100

    private val smoothBands = FloatArray(AudioSpectrumBus.BAND_COUNT)
    private val peakBands = FloatArray(AudioSpectrumBus.BAND_COUNT)
    private var smoothLeftVu = 0f
    private var smoothRightVu = 0f
    private var leftPeakHold = 0f
    private var rightPeakHold = 0f

    private val fftSize = 256
    private val fftRe = FloatArray(fftSize)
    private val fftIm = FloatArray(fftSize)
    private val hannWindow = FloatArray(fftSize) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (fftSize - 1)))).toFloat()
    }
    private val twiddleCos = FloatArray(fftSize / 2) { idx ->
        cos(-2.0 * PI * idx / fftSize).toFloat()
    }
    private val twiddleSin = FloatArray(fftSize / 2) { idx ->
        sin(-2.0 * PI * idx / fftSize).toFloat()
    }
    private val binBounds = IntArray(AudioSpectrumBus.BAND_COUNT + 1)

    init {
        recomputeBinBounds(44100)
    }

    private fun recomputeBinBounds(rate: Int) {
        val nyquist = (rate / 2.0).coerceAtLeast(1000.0)
        val minFreq = 45.0.coerceAtMost(nyquist * 0.35)
        val maxFreq = min(16_000.0, nyquist * 0.96)
        val ratio = maxFreq / minFreq
        for (b in 0..AudioSpectrumBus.BAND_COUNT) {
            val frac = b.toDouble() / AudioSpectrumBus.BAND_COUNT.toDouble()
            val freq = minFreq * ratio.pow(frac)
            val bin = (freq * fftSize / rate.toDouble()).toInt().coerceIn(1, fftSize / 2)
            binBounds[b] = bin
        }
    }

    fun setTrackLoudness(gainDb: Float?, peak: Float?) {
        if (gainDb == null) {
            targetLinearGain = 1.0f
            return
        }
        var gain = 10.0.pow(gainDb.toDouble() / 20.0).toFloat()
        if (peak != null && peak > 0f && gain * peak > 0.98f) {
            gain = 0.98f / peak
        }
        targetLinearGain = gain.coerceIn(0.15f, 3.5f)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val supported = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_24BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_32BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (!supported) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        inputEncoding = inputAudioFormat.encoding
        channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        gainRampPerFrame = (1f / (0.040f * sampleRate)).coerceIn(0.00005f, 0.01f)
        recomputeBinBounds(sampleRate)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val bytesPerSample = when (inputEncoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> return
        }
        val frameBytes = bytesPerSample * channelCount
        val totalFrames = (remaining / frameBytes).coerceAtLeast(1)
        val outputBuffer = replaceOutputBuffer(remaining)

        val desiredGain = if (enabled && !pureDirectBypass) targetLinearGain else 1.0f
        val bitExact = pureDirectBypass || !enabled
        val sampleStride = (totalFrames / fftSize).coerceAtLeast(1)
        var fftWriteIdx = 0

        var leftSumSq = 0.0
        var rightSumSq = 0.0
        var vuFrameCount = 0

        if (bitExact) {
            val startPos = inputBuffer.position()
            for (frameIdx in 0 until totalFrames) {
                for (ch in 0 until channelCount) {
                    val norm = readNormalizedSample(inputBuffer)
                    if (ch == 0) {
                        leftSumSq += norm * norm
                        if (channelCount == 1) rightSumSq += norm * norm
                        if (fftWriteIdx < fftSize && frameIdx % sampleStride == 0) {
                            fftRe[fftWriteIdx] = norm * hannWindow[fftWriteIdx]
                            fftIm[fftWriteIdx] = 0f
                            fftWriteIdx++
                        }
                        vuFrameCount++
                    } else if (ch == 1) {
                        rightSumSq += norm * norm
                    }
                }
            }
            inputBuffer.position(startPos)
            outputBuffer.put(inputBuffer)
        } else {
            for (frameIdx in 0 until totalFrames) {
                // Smoothly ramp gain per frame to prevent clicks/pops on track switch or live toggle
                val diff = desiredGain - currentGain
                if (abs(diff) <= gainRampPerFrame) {
                    currentGain = desiredGain
                } else {
                    currentGain += if (diff > 0f) gainRampPerFrame else -gainRampPerFrame
                }
                val gain = currentGain
                val applyGain = abs(gain - 1.0f) > 0.002f

                for (ch in 0 until channelCount) {
                    val norm = readNormalizedSample(inputBuffer)
                    val outNorm = if (applyGain) softLimit(norm * gain) else norm
                    writeNormalizedSample(outputBuffer, outNorm)

                    if (ch == 0) {
                        leftSumSq += outNorm * outNorm
                        if (channelCount == 1) rightSumSq += outNorm * outNorm
                        if (fftWriteIdx < fftSize && frameIdx % sampleStride == 0) {
                            fftRe[fftWriteIdx] = outNorm * hannWindow[fftWriteIdx]
                            fftIm[fftWriteIdx] = 0f
                            fftWriteIdx++
                        }
                        vuFrameCount++
                    } else if (ch == 1) {
                        rightSumSq += outNorm * outNorm
                    }
                }
            }
            // Copy any trailing partial bytes safely (should not occur on aligned PCM)
            while (inputBuffer.hasRemaining()) {
                outputBuffer.put(inputBuffer.get())
            }
        }

        while (fftWriteIdx < fftSize) {
            fftRe[fftWriteIdx] = 0f
            fftIm[fftWriteIdx] = 0f
            fftWriteIdx++
        }

        runRadix2Fft(fftRe, fftIm)

        val bandCount = AudioSpectrumBus.BAND_COUNT
        var bassSum = 0f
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
            val trebleBoost = 1f + (b.toFloat() / bandCount) * 1.45f
            val target = (ln(1.0 + avgMag * 2.25 * trebleBoost) / ln(18.0)).toFloat().coerceIn(0f, 1f)

            val prev = smoothBands[b]
            val smoothed = if (target > prev) {
                prev * 0.40f + target * 0.60f
            } else {
                prev * 0.78f + target * 0.22f
            }
            smoothBands[b] = smoothed
            if (b < 5) bassSum += smoothed

            val prevPeak = peakBands[b]
            peakBands[b] = if (smoothed >= prevPeak) {
                smoothed
            } else {
                (prevPeak - 0.018f).coerceAtLeast(smoothed)
            }
        }

        val leftRms = if (vuFrameCount > 0) (sqrt(leftSumSq / vuFrameCount) * 2.6).toFloat().coerceIn(0f, 1f) else 0f
        val rightRms = if (vuFrameCount > 0) (sqrt(rightSumSq / vuFrameCount) * 2.6).toFloat().coerceIn(0f, 1f) else 0f
        smoothLeftVu = if (leftRms > smoothLeftVu) smoothLeftVu * 0.34f + leftRms * 0.66f else smoothLeftVu * 0.80f + leftRms * 0.20f
        smoothRightVu = if (rightRms > smoothRightVu) smoothRightVu * 0.34f + rightRms * 0.66f else smoothRightVu * 0.80f + rightRms * 0.20f

        leftPeakHold = if (smoothLeftVu >= leftPeakHold) smoothLeftVu else (leftPeakHold - 0.008f).coerceAtLeast(smoothLeftVu)
        rightPeakHold = if (smoothRightVu >= rightPeakHold) smoothRightVu else (rightPeakHold - 0.008f).coerceAtLeast(smoothRightVu)

        val (slotIdx, frame) = AudioSpectrumBus.beginWrite()
        System.arraycopy(smoothBands, 0, frame.bands, 0, bandCount)
        System.arraycopy(peakBands, 0, frame.peaks, 0, bandCount)
        frame.leftVu = smoothLeftVu
        frame.rightVu = smoothRightVu
        frame.leftPeakHold = leftPeakHold
        frame.rightPeakHold = rightPeakHold
        frame.energy = (smoothLeftVu + smoothRightVu) * 0.5f
        frame.bassEnergy = (bassSum / 5f).coerceIn(0f, 1f)
        AudioSpectrumBus.commitWrite(slotIdx)

        outputBuffer.flip()
    }

    private fun readNormalizedSample(buf: ByteBuffer): Float {
        return when (inputEncoding) {
            C.ENCODING_PCM_16BIT -> buf.short / 32768.0f
            C.ENCODING_PCM_24BIT -> {
                val b0 = buf.get().toInt() and 0xFF
                val b1 = buf.get().toInt() and 0xFF
                val b2 = buf.get().toInt() // signed high byte
                val sample24 = b0 or (b1 shl 8) or (b2 shl 16)
                sample24 / 8388608.0f
            }
            C.ENCODING_PCM_32BIT -> (buf.int.toDouble() / 2147483648.0).toFloat()
            C.ENCODING_PCM_FLOAT -> buf.float
            else -> 0f
        }
    }

    private fun writeNormalizedSample(buf: ByteBuffer, norm: Float) {
        val clamped = norm.coerceIn(-1f, 1f)
        when (inputEncoding) {
            C.ENCODING_PCM_16BIT -> {
                val s = (clamped * 32767.0f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                buf.putShort(s.toShort())
            }
            C.ENCODING_PCM_24BIT -> {
                val s = (clamped * 8388607.0f).toInt().coerceIn(-8388608, 8388607)
                buf.put((s and 0xFF).toByte())
                buf.put(((s ushr 8) and 0xFF).toByte())
                buf.put(((s ushr 16) and 0xFF).toByte())
            }
            C.ENCODING_PCM_32BIT -> {
                val s = (clamped.toDouble() * 2147483647.0).toLong().coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
                buf.putInt(s)
            }
            C.ENCODING_PCM_FLOAT -> buf.putFloat(clamped)
        }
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
            val stride = n / len
            var i = 0
            while (i < n) {
                for (k in 0 until half) {
                    val tIdx = k * stride
                    val wRe = twiddleCos[tIdx]
                    val wIm = twiddleSin[tIdx]
                    val uRe = re[i + k]
                    val uIm = im[i + k]
                    val vRe = re[i + k + half] * wRe - im[i + k + half] * wIm
                    val vIm = re[i + k + half] * wIm + im[i + k + half] * wRe
                    re[i + k] = uRe + vRe
                    im[i + k] = uIm + vIm
                    re[i + k + half] = uRe - vRe
                    im[i + k + half] = uIm - vIm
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
        leftPeakHold = 0f
        rightPeakHold = 0f
        AudioSpectrumBus.reset()
    }

    companion object {
        /**
         * Smooth soft-knee peak limiter above +/-0.92 FS so ReplayGain boosts never hard-clip.
         */
        fun softLimit(value: Float): Float {
            val av = abs(value)
            if (av <= 0.92f) return value
            val sign = if (value >= 0f) 1f else -1f
            val x = ((av - 0.92f) / 0.08f).coerceAtMost(4f)
            // Fast Padé approximant of tanh(x)
            val x2 = x * x
            val th = (x * (27f + x2) / (27f + 9f * x2)).coerceIn(0f, 1f)
            return sign * (0.92f + 0.08f * th)
        }
    }
}
