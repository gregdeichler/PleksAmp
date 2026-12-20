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

/**
 * Custom Media3 AudioProcessor performing:
 * 1) Optional Mono downmix (-6 dB coherent sum)
 * 2) Plex Loudness Leveling (ReplayGain) + ReplayGain Preamp (-6..+6 dB) with 40ms smooth gain ramping
 * 3) Stereo L/R Balance (-1..+1, 0 dB center cosine taper) & soft-knee peak limiting
 * 4) Bit-exact identity byte-copy when Pure Direct is active or all DSP parameters have settled at unity
 * 5) Zero-stall SPSC ring-buffer push to the off-thread [PcmAnalysisWorker] (~18µs on audio thread,
 *    zero FFT/sqrt/ln/allocations on ExoPlayer's playback thread!)
 */
@OptIn(UnstableApi::class)
class ReplayGainAudioProcessor(
    private val timedMode: Boolean = false,
) : BaseAudioProcessor() {

    @Volatile
    var enabled: Boolean = false

    @Volatile
    var pureDirectBypass: Boolean = true

    @Volatile
    var monoDownmix: Boolean = false

    @Volatile
    var visualizerCaptureEnabled: Boolean = false

    @Volatile
    var forceOffloadBypass: Boolean = false

    @Volatile
    private var preampDb: Float = 0f

    @Volatile
    private var balance: Float = 0f

    @Volatile
    private var trackGainDb: Float? = null

    @Volatile
    private var trackPeak: Float? = null

    @Volatile
    private var targetLinearGain: Float = 1.0f

    @Volatile
    private var targetLeftPan: Float = 1.0f

    @Volatile
    private var targetRightPan: Float = 1.0f

    @Volatile
    private var nextCapturePtsUs: Long = 0L

    private var currentGain: Float = 1.0f
    private var currentLeftPan: Float = 1.0f
    private var currentRightPan: Float = 1.0f
    private var gainRampPerFrame: Float = 0.001f
    private var deClickRamp: Float = 1.0f
    private var deClickRampPerFrame: Float = 0.005f

    private val frameScratch = FloatArray(MAX_CHANNELS)
    private var extraChannelScratch = FloatArray(MAX_CHANNELS)

    private var inputEncoding: Int = C.ENCODING_PCM_16BIT
    private var channelCount: Int = 2
    private var sampleRate: Int = 44100

    private val ringBuffer = PcmRingBuffer()
    private val analysisWorker = PcmAnalysisWorker(ringBuffer, timedMode = timedMode)
    private var workerStarted: Boolean = false

    fun setCapturePresentationTimeUs(ptsUs: Long) {
        nextCapturePtsUs = ptsUs
    }

    private fun ensureWorkerStarted() {
        if (!workerStarted) {
            workerStarted = true
            analysisWorker.start()
        }
    }

    fun releaseAnalyzer() {
        if (workerStarted) {
            workerStarted = false
            analysisWorker.stop()
        }
        ringBuffer.reset()
    }

    fun setLoudnessEnabled(value: Boolean) {
        if (enabled != value) {
            enabled = value
            recomputeTargetGain()
        }
    }

    fun setTrackLoudness(gainDb: Float?, peak: Float?) {
        trackGainDb = gainDb
        trackPeak = peak
        recomputeTargetGain()
    }

    fun setPreampDb(db: Float) {
        val clamped = db.coerceIn(-6f, 6f)
        if (abs(clamped - preampDb) > 0.001f) {
            preampDb = clamped
            recomputeTargetGain()
        }
    }

    fun setBalance(value: Float) {
        val b = value.coerceIn(-1f, 1f)
        balance = b
        val (lPan, rPan) = computeBalanceGains(b)
        targetLeftPan = lPan
        targetRightPan = rPan
    }

    private fun recomputeTargetGain() {
        targetLinearGain = computeTargetGain(
            loudnessEnabled = enabled,
            gainDb = trackGainDb,
            peak = trackPeak,
            preampDb = preampDb,
        )
    }

    fun shouldBypassCompletely(): Boolean = forceOffloadBypass

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val supported = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_24BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_32BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (!supported || shouldBypassCompletely()) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        inputEncoding = inputAudioFormat.encoding
        channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        if (channelCount > MAX_CHANNELS && (channelCount - MAX_CHANNELS) > extraChannelScratch.size) {
            extraChannelScratch = FloatArray(channelCount - MAX_CHANNELS)
        }
        sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        // ~40ms smooth gain/pan ramp + ~5ms seek/resume de-click fade-in
        gainRampPerFrame = (1f / (0.040f * sampleRate)).coerceIn(0.00005f, 0.01f)
        deClickRampPerFrame = (1f / (0.005f * sampleRate)).coerceIn(0.0005f, 0.05f)
        ringBuffer.configure(sampleRate)
        recomputeTargetGain()
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val desiredGain = if (pureDirectBypass) 1.0f else computeTargetGain(enabled, trackGainDb, trackPeak, preampDb)
        val desiredLeft = if (pureDirectBypass) 1.0f else targetLeftPan
        val desiredRight = if (pureDirectBypass) 1.0f else targetRightPan
        val doMono = monoDownmix && !pureDirectBypass && channelCount >= 2

        val hasGainWork = abs(desiredGain - 1f) > EPS || abs(currentGain - 1f) > EPS || deClickRamp < 0.9995f
        val hasPanWork = channelCount >= 2 && (
            abs(desiredLeft - 1f) > EPS || abs(desiredRight - 1f) > EPS ||
                abs(currentLeftPan - 1f) > EPS || abs(currentRightPan - 1f) > EPS
            )
        val bitExact = !hasGainWork && !hasPanWork && !doMono
        val captureViz = visualizerCaptureEnabled && !forceOffloadBypass

        // Pure bit-exact byte copy fast-path (only once any active ramp has smoothly reached unity)
        if (forceOffloadBypass || (bitExact && !captureViz)) {
            currentGain = 1.0f
            currentLeftPan = 1.0f
            currentRightPan = 1.0f
            deClickRamp = 1.0f
            val outputBuffer = replaceOutputBuffer(remaining)
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }

        val bytesPerSample = when (inputEncoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> return
        }
        val frameBytes = bytesPerSample * channelCount
        val totalFrames = remaining / frameBytes
        if (totalFrames <= 0) {
            val outputBuffer = replaceOutputBuffer(remaining)
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }
        val outputBuffer = replaceOutputBuffer(remaining)
        if (captureViz) ensureWorkerStarted()

        if (bitExact) {
            // Bit-exact byte copy + non-destructive tap into lock-free ring buffer (zero audio mutation!)
            currentGain = 1.0f
            currentLeftPan = 1.0f
            currentRightPan = 1.0f
            deClickRamp = 1.0f
            val startPos = inputBuffer.position()
            for (frameIdx in 0 until totalFrames) {
                val frameBase = startPos + frameIdx * frameBytes
                val l = readNormalizedAt(inputBuffer, frameBase)
                val r = if (channelCount >= 2) readNormalizedAt(inputBuffer, frameBase + bytesPerSample) else l
                ringBuffer.pushFrame(l, r)
            }
            ringBuffer.commitProducer(nextCapturePtsUs)
            analysisWorker.wake()

            inputBuffer.position(startPos)
            outputBuffer.put(inputBuffer)
        } else {
            val activeCh = channelCount.coerceAtMost(MAX_CHANNELS)
            for (frameIdx in 0 until totalFrames) {
                currentGain = rampToward(currentGain, desiredGain, gainRampPerFrame)
                currentLeftPan = rampToward(currentLeftPan, desiredLeft, gainRampPerFrame)
                currentRightPan = rampToward(currentRightPan, desiredRight, gainRampPerFrame)
                if (deClickRamp < 1.0f) {
                    deClickRamp = (deClickRamp + deClickRampPerFrame).coerceAtMost(1.0f)
                }

                for (ch in 0 until activeCh) {
                    frameScratch[ch] = readNormalizedSample(inputBuffer)
                }
                val extraChannels = (channelCount - activeCh).coerceAtLeast(0)
                for (e in 0 until extraChannels) {
                    extraChannelScratch[e] = readNormalizedSample(inputBuffer)
                }

                if (doMono) {
                    if (activeCh == 2) {
                        val m = 0.5f * (frameScratch[0] + frameScratch[1])
                        frameScratch[0] = m
                        frameScratch[1] = m
                    } else {
                        var sum = 0f
                        for (ch in 0 until activeCh) sum += frameScratch[ch]
                        val m = sum / activeCh.toFloat()
                        for (ch in 0 until activeCh) frameScratch[ch] = m
                    }
                }

                val g = currentGain * deClickRamp
                for (ch in 0 until activeCh) {
                    val pan = when (ch) {
                        0 -> currentLeftPan
                        1 -> currentRightPan
                        else -> 1.0f
                    }
                    val outNorm = softLimit(frameScratch[ch] * g * pan)
                    frameScratch[ch] = outNorm
                    writeNormalizedSample(outputBuffer, outNorm)
                }
                for (e in 0 until extraChannels) {
                    writeNormalizedSample(outputBuffer, extraChannelScratch[e])
                }

                if (captureViz) {
                    val l = frameScratch[0]
                    val r = if (activeCh >= 2) frameScratch[1] else l
                    ringBuffer.pushFrame(l, r)
                }
            }
            if (captureViz) {
                ringBuffer.commitProducer(nextCapturePtsUs)
                analysisWorker.wake()
            }
            while (inputBuffer.hasRemaining()) {
                outputBuffer.put(inputBuffer.get())
            }
        }

        outputBuffer.flip()
    }

    private inline fun rampToward(current: Float, target: Float, step: Float): Float {
        val diff = target - current
        return if (abs(diff) <= step) target else current + if (diff > 0f) step else -step
    }

    private fun readNormalizedAt(buf: ByteBuffer, byteOffset: Int): Float {
        return when (inputEncoding) {
            C.ENCODING_PCM_16BIT -> buf.getShort(byteOffset) / 32768.0f
            C.ENCODING_PCM_24BIT -> {
                val b0 = buf.get(byteOffset).toInt() and 0xFF
                val b1 = buf.get(byteOffset + 1).toInt() and 0xFF
                val b2 = buf.get(byteOffset + 2).toInt()
                val sample24 = b0 or (b1 shl 8) or (b2 shl 16)
                sample24 / 8388608.0f
            }
            C.ENCODING_PCM_32BIT -> (buf.getInt(byteOffset).toDouble() / 2147483648.0).toFloat()
            C.ENCODING_PCM_FLOAT -> buf.getFloat(byteOffset)
            else -> 0f
        }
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
        if (pureDirectBypass || forceOffloadBypass) {
            currentGain = 1.0f
            currentLeftPan = 1.0f
            currentRightPan = 1.0f
            deClickRamp = 1.0f
        } else {
            currentGain = targetLinearGain
            currentLeftPan = targetLeftPan
            currentRightPan = targetRightPan
            // 5ms fade-in prevents digital click on mid-waveform seek resume
            deClickRamp = 0f
        }
        ringBuffer.reset()
        if (!timedMode) {
            AudioSpectrumBus.reset()
        } else {
            AudioSpectrumBus.clearTimedQueue()
        }
    }

    override fun onReset() {
        currentGain = 1.0f
        currentLeftPan = 1.0f
        currentRightPan = 1.0f
        deClickRamp = 1.0f
        ringBuffer.reset()
        if (!timedMode) {
            AudioSpectrumBus.reset()
        } else {
            AudioSpectrumBus.clearTimedQueue()
        }
    }

    companion object {
        private const val MAX_CHANNELS = 8
        private const val EPS = 0.0005f

        fun computeTargetGain(
            loudnessEnabled: Boolean,
            gainDb: Float?,
            peak: Float?,
            preampDb: Float,
        ): Float {
            val rgLinear = if (loudnessEnabled && gainDb != null) {
                var g = 10.0.pow(gainDb.toDouble() / 20.0).toFloat()
                if (peak != null && peak > 0f && g * peak > 0.98f) {
                    g = 0.98f / peak
                }
                g
            } else {
                1.0f
            }
            val preampLinear = if (abs(preampDb) > 0.01f) {
                10.0.pow(preampDb.coerceIn(-6f, 6f).toDouble() / 20.0).toFloat()
            } else {
                1.0f
            }
            return (rgLinear * preampLinear).coerceIn(0.10f, 3.5f)
        }

        /** Constant-center (0 dB center, smooth cosine taper) L/R balance gains. */
        fun computeBalanceGains(balance: Float): Pair<Float, Float> {
            val b = balance.coerceIn(-1f, 1f)
            return if (abs(b) < 0.005f) {
                1.0f to 1.0f
            } else if (b < 0f) {
                1.0f to cos((-b) * (PI / 2.0)).toFloat().coerceIn(0f, 1f)
            } else {
                cos(b * (PI / 2.0)).toFloat().coerceIn(0f, 1f) to 1.0f
            }
        }

        /** Smooth soft-knee peak limiter preventing hard digital clipping on EQ/Preamp boosts. */
        fun softLimit(sample: Float): Float {
            val a = abs(sample)
            if (a <= 0.95f) return sample
            val excess = a - 0.95f
            val compressed = 0.95f + 0.049f * (excess / (excess + 0.08f))
            return if (sample >= 0f) compressed else -compressed
        }
    }
}
