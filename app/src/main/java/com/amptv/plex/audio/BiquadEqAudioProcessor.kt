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
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Zero-allocation 10-band ISO octave peaking EQ + optional "Late Night" living-room
 * dynamic range compressor (DRC).
 *
 * When [bypass] is true (Pure Direct or flat 0 dB with DRC off), input PCM is copied
 * byte-for-byte into the output buffer without arithmetic modification.
 */
@OptIn(UnstableApi::class)
class BiquadEqAudioProcessor : BaseAudioProcessor() {

    @Volatile
    var forceOffloadBypass: Boolean = false

    @Volatile
    var bypass: Boolean = true

    @Volatile
    var lateNightDrc: Boolean = false

    private val targetBandsDb = FloatArray(BAND_COUNT)
    private val activeBandsDb = FloatArray(BAND_COUNT)

    // Per-band Direct Form II Transposed coefficients
    private val b0 = DoubleArray(BAND_COUNT)
    private val b1 = DoubleArray(BAND_COUNT)
    private val b2 = DoubleArray(BAND_COUNT)
    private val a1 = DoubleArray(BAND_COUNT)
    private val a2 = DoubleArray(BAND_COUNT)

    // Pre-allocated state arrays up to MAX_CHANNELS x BAND_COUNT (zero allocations in queueInput)
    private val z1 = DoubleArray(MAX_CHANNELS * BAND_COUNT)
    private val z2 = DoubleArray(MAX_CHANNELS * BAND_COUNT)
    private val frameSamples = DoubleArray(MAX_CHANNELS)

    private var inputEncoding: Int = C.ENCODING_PCM_16BIT
    private var actualChannelCount: Int = 2
    private var channelCount: Int = 2
    private var sampleRate: Int = 44100
    private var drcEnvelope: Double = 0.0
    private var wasProcessing: Boolean = false

    @Volatile
    private var coeffsDirty: Boolean = true

    private fun isAllFlat(): Boolean {
        for (i in 0 until BAND_COUNT) {
            if (abs(targetBandsDb[i]) > 0.05f) return false
        }
        return true
    }

    fun setBands(bandsDb: List<Float>) {
        if (bandsDb.size != BAND_COUNT) return
        for (i in 0 until BAND_COUNT) {
            targetBandsDb[i] = bandsDb[i].coerceIn(-12f, 12f)
        }
        coeffsDirty = true
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val supported = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_24BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_32BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (!supported || forceOffloadBypass) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        inputEncoding = inputAudioFormat.encoding
        actualChannelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        channelCount = actualChannelCount.coerceAtMost(MAX_CHANNELS)
        sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        coeffsDirty = true
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val allZero = isAllFlat()

        if (forceOffloadBypass || bypass || (allZero && !lateNightDrc)) {
            if (wasProcessing) {
                z1.fill(0.0)
                z2.fill(0.0)
                drcEnvelope = 0.0
                wasProcessing = false
            }
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
            return
        }

        wasProcessing = true
        if (coeffsDirty) {
            for (i in 0 until BAND_COUNT) {
                activeBandsDb[i] = targetBandsDb[i]
                if (abs(activeBandsDb[i]) <= 0.05f) {
                    for (ch in 0 until MAX_CHANNELS) {
                        val idx = ch * BAND_COUNT + i
                        z1[idx] = 0.0
                        z2[idx] = 0.0
                    }
                }
                val c = computePeakingCoefficients(
                    freqHz = BAND_FREQUENCIES[i].toDouble(),
                    sampleRate = sampleRate.toDouble(),
                    gainDb = activeBandsDb[i].toDouble(),
                )
                b0[i] = c[0]
                b1[i] = c[1]
                b2[i] = c[2]
                a1[i] = c[3]
                a2[i] = c[4]
            }
            coeffsDirty = false
        }

        val bytesPerSample = when (inputEncoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> return
        }
        val frameBytes = bytesPerSample * actualChannelCount
        val totalFrames = remaining / frameBytes
        if (totalFrames <= 0) {
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
            return
        }
        val outputBuffer = replaceOutputBuffer(remaining)
        val drcActive = lateNightDrc
        val applyEq = !allZero

        for (frame in 0 until totalFrames) {
            var framePeak = 0.0
            for (ch in 0 until channelCount) {
                var sample = readNormalizedSample(inputBuffer).toDouble()
                if (applyEq) {
                    val chOffset = ch * BAND_COUNT
                    for (band in 0 until BAND_COUNT) {
                        if (abs(activeBandsDb[band]) <= 0.05f) continue
                        val idx = chOffset + band
                        val y = b0[band] * sample + z1[idx]
                        z1[idx] = b1[band] * sample - a1[band] * y + z2[idx]
                        z2[idx] = b2[band] * sample - a2[band] * y
                        sample = y
                    }
                }
                frameSamples[ch] = sample
                val absS = abs(sample)
                if (absS > framePeak) framePeak = absS
            }
            val sharedGain = if (drcActive) {
                // Linked stereo/multichannel envelope so both channels compress identically without image shifting
                val coeff = if (framePeak > drcEnvelope) 0.015 else 0.00025
                drcEnvelope = drcEnvelope * (1.0 - coeff) + framePeak * coeff
                if (drcEnvelope > 0.125) {
                    val compressed = 0.125 + (drcEnvelope - 0.125) / 3.0
                    (compressed / drcEnvelope) * 1.48
                } else {
                    1.48
                }
            } else {
                1.0
            }
            for (ch in 0 until channelCount) {
                val limited = ReplayGainAudioProcessor.softLimit((frameSamples[ch] * sharedGain).toFloat())
                writeNormalizedSample(outputBuffer, limited)
            }
            for (ch in channelCount until actualChannelCount) {
                val passthroughSample = readNormalizedSample(inputBuffer)
                writeNormalizedSample(outputBuffer, passthroughSample)
            }
        }

        while (inputBuffer.hasRemaining()) {
            outputBuffer.put(inputBuffer.get())
        }
        outputBuffer.flip()
    }

    private fun readNormalizedSample(buf: ByteBuffer): Float {
        return when (inputEncoding) {
            C.ENCODING_PCM_16BIT -> buf.short / 32768.0f
            C.ENCODING_PCM_24BIT -> {
                val b0 = buf.get().toInt() and 0xFF
                val b1 = buf.get().toInt() and 0xFF
                val b2 = buf.get().toInt()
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

    override fun onFlush() {
        z1.fill(0.0)
        z2.fill(0.0)
        drcEnvelope = 0.0
        coeffsDirty = true
    }

    override fun onReset() {
        z1.fill(0.0)
        z2.fill(0.0)
        drcEnvelope = 0.0
        coeffsDirty = true
    }

    companion object {
        const val BAND_COUNT = 10
        private const val MAX_CHANNELS = 8
        val BAND_FREQUENCIES = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
        val BAND_LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

        /**
         * Robert Bristow-Johnson Audio EQ Cookbook peaking filter coefficients:
         * returns [b0, b1, b2, a1, a2] normalized by a0.
         */
        fun computePeakingCoefficients(
            freqHz: Double,
            sampleRate: Double,
            gainDb: Double,
            q: Double = 1.41,
        ): DoubleArray {
            if (abs(gainDb) < 0.01 || freqHz >= sampleRate * 0.49) {
                return doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0)
            }
            val a = 10.0.pow(gainDb / 40.0)
            val omega = 2.0 * PI * freqHz / sampleRate
            val sinW = sin(omega)
            val cosW = cos(omega)
            val alpha = sinW / (2.0 * q)

            val a0 = 1.0 + alpha / a
            val b0 = (1.0 + alpha * a) / a0
            val b1 = (-2.0 * cosW) / a0
            val b2 = (1.0 - alpha * a) / a0
            val a1 = (-2.0 * cosW) / a0
            val a2 = (1.0 - alpha / a) / a0
            return doubleArrayOf(b0, b1, b2, a1, a2)
        }

        /** Evaluates magnitude response |H(e^jw)| at a probe frequency (useful for UI curves & tests). */
        fun evaluateMagnitudeDb(
            probeFreqHz: Double,
            sampleRate: Double,
            bandsDb: List<Float>,
        ): Double {
            if (bandsDb.size != BAND_COUNT || probeFreqHz >= sampleRate * 0.49) return 0.0
            val w = 2.0 * PI * probeFreqHz / sampleRate
            val cosW = cos(w)
            val sinW = sin(w)
            val cos2W = cos(2.0 * w)
            val sin2W = sin(2.0 * w)
            var totalMag = 1.0
            for (i in 0 until BAND_COUNT) {
                val g = bandsDb[i].toDouble()
                if (abs(g) < 0.01) continue
                val c = computePeakingCoefficients(BAND_FREQUENCIES[i].toDouble(), sampleRate, g)
                val numRe = c[0] + c[1] * cosW + c[2] * cos2W
                val numIm = -c[1] * sinW - c[2] * sin2W
                val denRe = 1.0 + c[3] * cosW + c[4] * cos2W
                val denIm = -c[3] * sinW - c[4] * sin2W
                val mag = sqrt((numRe * numRe + numIm * numIm) / (denRe * denRe + denIm * denIm).coerceAtLeast(1e-12))
                totalMag *= mag
            }
            return (20.0 * kotlin.math.log10(totalMag.coerceAtLeast(1e-6)))
        }
    }
}
