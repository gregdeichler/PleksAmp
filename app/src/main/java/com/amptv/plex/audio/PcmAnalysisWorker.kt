package com.amptv.plex.audio

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.LockSupport
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Off-thread studio-grade DSP analyzer consuming [PcmRingBuffer] in 512-sample hops with
 * 1024-sample Hann windows (50% overlap, ~86 Hz updates at 44.1 kHz).
 *
 * Uses a packed 512-pt complex Radix-2 FFT to compute a 1024-pt real FFT (~2x faster than
 * a naive 1024-pt complex FFT) with zero heap allocations in the processing loop.
 *
 * Outputs:
 * - 64 perceptual log-spaced RTA bands (28 Hz .. 18 kHz) with +3 dB/oct pink tilt & gravity peak caps
 * - Macro energy bands (subBass, bass, mid, treble, energy)
 * - Adaptive half-wave rectified spectral-flux beat/onset detector
 * - IEC 60268-17 300ms VU ballistics mapped via non-linear -20..+3 dB LUT + hardware clip latch
 * - Smoothed Pearson stereo phase correlation (-1..+1) & M/S stereo width (0..1)
 * - Trigger-locked 128-point dual-channel PCM waveform (rising zero-crossing)
 */
class PcmAnalysisWorker(
    private val ringBuffer: PcmRingBuffer,
    private val timedMode: Boolean = false,
    private val threadName: String = if (timedMode) "PleksAmp-DSP-Offload" else "PleksAmp-DSP",
) {
    private val running = AtomicBoolean(false)
    @Volatile
    private var workerThread: Thread? = null
    private var lastResetEpoch: Int = ringBuffer.resetEpoch.get()

    // Sliding 1024-sample stereo window
    private val winL = FloatArray(FFT_REAL_SIZE)
    private val winR = FloatArray(FFT_REAL_SIZE)
    private val mono = FloatArray(FFT_REAL_SIZE)
    private val hopL = FloatArray(HOP_SIZE)
    private val hopR = FloatArray(HOP_SIZE)
    private var hopFill = 0

    // Packed 512-pt complex FFT buffers + LUTs
    private val fftRe = FloatArray(COMPLEX_SIZE)
    private val fftIm = FloatArray(COMPLEX_SIZE)
    private val mag = FloatArray(COMPLEX_SIZE + 1)
    private val prevLogMag = FloatArray(COMPLEX_SIZE + 1)
    private val hann = FloatArray(FFT_REAL_SIZE) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_REAL_SIZE - 1)))).toFloat()
    }
    private val bitRev = IntArray(COMPLEX_SIZE).also { lut ->
        var j = 0
        for (i in 0 until COMPLEX_SIZE) {
            lut[i] = j
            var bit = COMPLEX_SIZE shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
        }
    }
    private val twCos = FloatArray(COMPLEX_SIZE / 2) { k -> cos(-2.0 * PI * k / COMPLEX_SIZE).toFloat() }
    private val twSin = FloatArray(COMPLEX_SIZE / 2) { k -> sin(-2.0 * PI * k / COMPLEX_SIZE).toFloat() }
    private val unpackCos = FloatArray(COMPLEX_SIZE) { k -> cos(-2.0 * PI * k / FFT_REAL_SIZE).toFloat() }
    private val unpackSin = FloatArray(COMPLEX_SIZE) { k -> sin(-2.0 * PI * k / FFT_REAL_SIZE).toFloat() }

    // 64-band perceptual CSR filterbank (rebuilt only when sample rate changes)
    private var configuredRate = 0
    private val bandFreqs = FloatArray(AudioSpectrumBus.BAND_COUNT)
    private val bandBinStart = IntArray(AudioSpectrumBus.BAND_COUNT)
    private val bandBinEnd = IntArray(AudioSpectrumBus.BAND_COUNT)
    private val bandTiltDb = FloatArray(AudioSpectrumBus.BAND_COUNT)

    // Ballistics state
    private val smoothBands = FloatArray(AudioSpectrumBus.BAND_COUNT)
    private val peakBands = FloatArray(AudioSpectrumBus.BAND_COUNT)
    private val peakHoldTimer = FloatArray(AudioSpectrumBus.BAND_COUNT)
    private val peakVelocity = FloatArray(AudioSpectrumBus.BAND_COUNT)

    private var vuRmsL = 0f
    private var vuRmsR = 0f
    private var leftPeakHold = 0f
    private var rightPeakHold = 0f
    private var leftClipTimer = 0f
    private var rightClipTimer = 0f
    private var smoothCorr = 1f
    private var smoothWidth = 0f

    // Adaptive spectral-flux onset detector
    private val fluxHist = FloatArray(FLUX_HIST_LEN)
    private var fluxIdx = 0
    private var fluxSum = 0f
    private var beatPulse = 0f
    private var beatCooldownSec = 0f
    private var beatCounter = 0

    // Offload timed presentation clock tracking
    private var lastBasePtsUs = 0L
    private var hopsSinceAnchor = 0L

    init {
        rebuildFilterbank(44100)
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val t = Thread({ runLoop() }, threadName).apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
        workerThread = t
        t.start()
    }

    fun wake() {
        val t = workerThread
        if (t != null) LockSupport.unpark(t)
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        workerThread?.let { LockSupport.unpark(it) }
        workerThread = null
    }

    /** Directly analyze a synchronous hop (used by unit tests without spawning threads). */
    fun processBlockForTest(leftSamples: FloatArray, rightSamples: FloatArray, sampleRateHz: Int, outFrame: AudioVisualFrame) {
        if (configuredRate != sampleRateHz) rebuildFilterbank(sampleRateHz)
        val n = minOf(leftSamples.size, rightSamples.size, FFT_REAL_SIZE)
        winL.fill(0f)
        winR.fill(0f)
        System.arraycopy(leftSamples, 0, winL, FFT_REAL_SIZE - n, n)
        System.arraycopy(rightSamples, 0, winR, FFT_REAL_SIZE - n, n)
        System.arraycopy(leftSamples, 0, hopL, 0, minOf(n, HOP_SIZE))
        System.arraycopy(rightSamples, 0, hopR, 0, minOf(n, HOP_SIZE))
        analyzeWindow(sampleRateHz, 0L, outFrame)
    }

    private fun runLoop() {
        while (running.get()) {
            val epoch = ringBuffer.resetEpoch.get()
            if (epoch != lastResetEpoch) {
                lastResetEpoch = epoch
                clearState()
            }

            val sr = ringBuffer.effectiveSampleRate
            if (sr != configuredRate) {
                rebuildFilterbank(sr)
            }

            val needed = HOP_SIZE - hopFill
            val read = ringBuffer.drainInto(hopL, hopR, hopFill, needed)
            if (read <= 0) {
                LockSupport.parkNanos(IDLE_PARK_NANOS)
                continue
            }
            hopFill += read
            if (hopFill < HOP_SIZE) {
                continue
            }
            hopFill = 0

            // Shift 1024-sample window left by 512 and append new hop
            System.arraycopy(winL, HOP_SIZE, winL, 0, HOP_SIZE)
            System.arraycopy(winR, HOP_SIZE, winR, 0, HOP_SIZE)
            System.arraycopy(hopL, 0, winL, HOP_SIZE, HOP_SIZE)
            System.arraycopy(hopR, 0, winR, HOP_SIZE, HOP_SIZE)

            val ptsUs = if (timedMode) {
                val anchor = ringBuffer.latestPtsUs
                if (anchor > 0L && anchor != lastBasePtsUs) {
                    lastBasePtsUs = anchor
                    hopsSinceAnchor = 0L
                }
                val hopUs = (HOP_SIZE * 1_000_000L) / sr.coerceAtLeast(8000)
                val est = lastBasePtsUs + hopsSinceAnchor * hopUs
                hopsSinceAnchor++
                est
            } else {
                0L
            }

            if (timedMode) {
                val dst = AudioSpectrumBus.acquireTimedWriteSlot()
                analyzeWindow(sr, ptsUs, dst)
                AudioSpectrumBus.commitTimedWrite()
            } else {
                val slotIdx = AudioSpectrumBus.acquireWriteSlot()
                analyzeWindow(sr, 0L, AudioSpectrumBus.slotAt(slotIdx))
                AudioSpectrumBus.commitWrite(slotIdx)
            }
        }
    }

    private fun clearState() {
        winL.fill(0f)
        winR.fill(0f)
        hopL.fill(0f)
        hopR.fill(0f)
        hopFill = 0
        prevLogMag.fill(0f)
        smoothBands.fill(0f)
        peakBands.fill(0f)
        peakHoldTimer.fill(0f)
        peakVelocity.fill(0f)
        vuRmsL = 0f
        vuRmsR = 0f
        leftPeakHold = 0f
        rightPeakHold = 0f
        leftClipTimer = 0f
        rightClipTimer = 0f
        smoothCorr = 1f
        smoothWidth = 0f
        fluxHist.fill(0f)
        fluxIdx = 0
        fluxSum = 0f
        beatPulse = 0f
        beatCooldownSec = 0f
        lastBasePtsUs = 0L
        hopsSinceAnchor = 0L
    }

    private fun rebuildFilterbank(sampleRateHz: Int) {
        val sr = sampleRateHz.coerceAtLeast(8000)
        configuredRate = sr
        val minF = 28.0
        val maxF = min(18_000.0, sr * 0.45)
        val bandCount = AudioSpectrumBus.BAND_COUNT
        val ratio = (maxF / minF).coerceAtLeast(1.01)
        val binHz = sr.toDouble() / FFT_REAL_SIZE.toDouble()

        for (b in 0 until bandCount) {
            val fCenter = minF * ratio.pow(b.toDouble() / (bandCount - 1).toDouble())
            val fLow = if (b == 0) minF * 0.85 else minF * ratio.pow((b - 0.5) / (bandCount - 1).toDouble())
            val fHigh = if (b == bandCount - 1) maxF * 1.05 else minF * ratio.pow((b + 0.5) / (bandCount - 1).toDouble())
            bandFreqs[b] = fCenter.toFloat()
            bandBinStart[b] = (fLow / binHz).toInt().coerceIn(1, COMPLEX_SIZE - 1)
            bandBinEnd[b] = (fHigh / binHz).toInt().coerceIn(bandBinStart[b], COMPLEX_SIZE)
            // +3.0 dB/oct studio pink-noise tilt relative to 1 kHz
            val octaves = ln(fCenter / 1000.0) / LN2
            bandTiltDb[b] = (3.0 * octaves).toFloat().coerceIn(-4f, 9f)
        }
    }

    private fun analyzeWindow(sampleRateHz: Int, ptsUs: Long, out: AudioVisualFrame) {
        val dt = HOP_SIZE.toFloat() / sampleRateHz.coerceAtLeast(8000).toFloat()

        // 1) Mono Hann-windowed signal + packed complex input (re=m[2k], im=m[2k+1])
        for (i in 0 until FFT_REAL_SIZE) {
            mono[i] = 0.5f * (winL[i] + winR[i])
        }
        for (k in 0 until COMPLEX_SIZE) {
            val i0 = k shl 1
            val i1 = i0 + 1
            fftRe[k] = mono[i0] * hann[i0]
            fftIm[k] = mono[i1] * hann[i1]
        }

        // 2) In-place 512-pt Radix-2 Cooley-Tukey FFT
        runComplexFft512()

        // 3) Hermitian unpack to 1024-pt real FFT magnitudes (bins 0..512)
        val normScale = 2.0f / COMPLEX_SIZE.toFloat() // Coherent Hann compensation
        val dc = abs(fftRe[0] + fftIm[0]) * 0.5f * normScale
        val nyq = abs(fftRe[0] - fftIm[0]) * 0.5f * normScale
        mag[0] = dc
        mag[COMPLEX_SIZE] = nyq
        for (k in 1 until COMPLEX_SIZE / 2) {
            val mk = COMPLEX_SIZE - k
            val zkr = fftRe[k]
            val zki = fftIm[k]
            val zmkr = fftRe[mk]
            val zmki = fftIm[mk]
            val evenRe = 0.5f * (zkr + zmkr)
            val evenIm = 0.5f * (zki - zmki)
            val oddRe = 0.5f * (zki + zmki)
            val oddIm = -0.5f * (zkr - zmkr)
            val wr = unpackCos[k]
            val wi = unpackSin[k]
            val tr = wr * oddRe - wi * oddIm
            val ti = wr * oddIm + wi * oddRe
            val xRe = evenRe + tr
            val xIm = evenIm + ti
            mag[k] = sqrt(xRe * xRe + xIm * xIm) * normScale
            val xMkRe = evenRe - tr
            val xMkIm = -(evenIm - ti)
            mag[mk] = sqrt(xMkRe * xMkRe + xMkIm * xMkIm) * normScale
        }
        run {
            val k = COMPLEX_SIZE / 2
            val zkr = fftRe[k]
            val zki = fftIm[k]
            mag[k] = sqrt(zkr * zkr + zki * zki) * normScale
        }

        // 4) 64 perceptual log-spaced bands with sub-bin linear interpolation for low bass
        val binHz = sampleRateHz.toFloat() / FFT_REAL_SIZE.toFloat()
        val alphaAtt = 1f - exp(-dt / 0.018f)
        val alphaRel = 1f - exp(-dt / 0.140f)
        var subBassSum = 0f
        var bassSum = 0f
        var midSum = 0f
        var trebleSum = 0f
        var subBassCnt = 0
        var bassCnt = 0
        var midCnt = 0
        var trebleCnt = 0

        for (b in 0 until AudioSpectrumBus.BAND_COUNT) {
            val start = bandBinStart[b]
            val end = bandBinEnd[b]
            val bandMag: Float = if (start == end) {
                val fracBin = (bandFreqs[b] / binHz).coerceIn(1f, (COMPLEX_SIZE - 1).toFloat())
                val i0 = fracBin.toInt()
                val frac = fracBin - i0
                mag[i0] * (1f - frac) + mag[i0 + 1] * frac
            } else {
                var sum = 0f
                var peak = 0f
                var cnt = 0
                for (k in start..end) {
                    val m = mag[k]
                    sum += m
                    if (m > peak) peak = m
                    cnt++
                }
                val avg = if (cnt > 0) sum / cnt else 0f
                avg * 0.55f + peak * 0.45f
            }

            val db = 20f * log10(bandMag + 1e-6f) + bandTiltDb[b]
            val target = ((db + 60f) / 60f).coerceIn(0f, 1f)
            val prev = smoothBands[b]
            val alpha = if (target > prev) alphaAtt else alphaRel
            val smoothed = prev + (target - prev) * alpha
            smoothBands[b] = smoothed

            if (smoothed >= peakBands[b]) {
                peakBands[b] = smoothed
                peakHoldTimer[b] = 0.42f
                peakVelocity[b] = 0f
            } else if (peakHoldTimer[b] > 0f) {
                peakHoldTimer[b] -= dt
            } else {
                peakVelocity[b] += 2.4f * dt
                peakBands[b] = (peakBands[b] - peakVelocity[b] * dt).coerceAtLeast(smoothed)
            }

            val f = bandFreqs[b]
            if (f <= 95f) { subBassSum += smoothed; subBassCnt++ }
            if (f <= 185f) { bassSum += smoothed; bassCnt++ }
            if (f in 250f..2500f) { midSum += smoothed; midCnt++ }
            if (f >= 4000f) { trebleSum += smoothed; trebleCnt++ }
        }

        // 5) Half-wave rectified spectral-flux beat/onset detector
        var bassFlux = 0f
        var fullFlux = 0f
        val fluxLimit = min(200, COMPLEX_SIZE)
        for (k in 1..fluxLimit) {
            val lm = ln(1f + 12f * mag[k])
            val d = lm - prevLogMag[k]
            prevLogMag[k] = lm
            if (d > 0f) {
                if (k <= 8) bassFlux += d else fullFlux += d
            }
        }
        val flux = bassFlux * 0.7f + fullFlux * 0.04f
        fluxSum -= fluxHist[fluxIdx]
        fluxHist[fluxIdx] = flux
        fluxSum += flux
        fluxIdx = (fluxIdx + 1) % FLUX_HIST_LEN
        val meanFlux = fluxSum / FLUX_HIST_LEN.toFloat()
        val threshold = meanFlux * 1.48f + 0.09f
        beatCooldownSec = max(0f, beatCooldownSec - dt)
        if (flux > threshold && beatCooldownSec <= 0f) {
            beatPulse = 1f
            beatCooldownSec = 0.140f
            beatCounter++
        } else {
            beatPulse *= exp(-dt / 0.120f)
        }

        // 6) IEC 60268-17 300ms VU ballistics & hardware clip latch over newest hop
        var sumL2 = 0.0
        var sumR2 = 0.0
        var maxAbsL = 0f
        var maxAbsR = 0f
        for (i in 0 until HOP_SIZE) {
            val l = hopL[i]
            val r = hopR[i]
            sumL2 += l * l
            sumR2 += r * r
            val al = abs(l)
            val ar = abs(r)
            if (al > maxAbsL) maxAbsL = al
            if (ar > maxAbsR) maxAbsR = ar
        }
        val rmsL = sqrt(sumL2 / HOP_SIZE).toFloat()
        val rmsR = sqrt(sumR2 / HOP_SIZE).toFloat()
        val vuAlpha = 1f - exp(-dt / 0.085f)
        vuRmsL += (rmsL - vuRmsL) * vuAlpha
        vuRmsR += (rmsR - vuRmsR) * vuAlpha

        val vuDbL = 20f * log10(vuRmsL + 1e-6f) + 14.0f
        val vuDbR = 20f * log10(vuRmsR + 1e-6f) + 14.0f
        val leftVuNorm = vuDbToDialNorm(vuDbL)
        val rightVuNorm = vuDbToDialNorm(vuDbR)

        leftPeakHold = if (leftVuNorm >= leftPeakHold) leftVuNorm else max(leftVuNorm, leftPeakHold - 0.12f * dt)
        rightPeakHold = if (rightVuNorm >= rightPeakHold) rightVuNorm else max(rightVuNorm, rightPeakHold - 0.12f * dt)

        leftClipTimer = if (maxAbsL >= 0.966f || vuDbL >= 2.5f) 0.65f else max(0f, leftClipTimer - dt)
        rightClipTimer = if (maxAbsR >= 0.966f || vuDbR >= 2.5f) 0.65f else max(0f, rightClipTimer - dt)

        // 7) Stereo phase correlation (-1..+1) & M/S stereo width (0..1)
        var dotLR = 0.0
        var winL2 = 0.0
        var winR2 = 0.0
        var mid2 = 0.0
        var side2 = 0.0
        for (i in 0 until FFT_REAL_SIZE) {
            val l = winL[i].toDouble()
            val r = winR[i].toDouble()
            dotLR += l * r
            winL2 += l * l
            winR2 += r * r
            val m = l + r
            val s = l - r
            mid2 += m * m
            side2 += s * s
        }
        val corrDenom = sqrt(winL2 * winR2)
        val instCorr = if (corrDenom > 1e-9) (dotLR / corrDenom).toFloat().coerceIn(-1f, 1f) else 1f
        val midRms = sqrt(mid2)
        val sideRms = sqrt(side2)
        val instWidth = (sideRms / (midRms + sideRms + 1e-6)).toFloat().coerceIn(0f, 1f)
        val stereoAlpha = 1f - exp(-dt / 0.25f)
        smoothCorr += (instCorr - smoothCorr) * stereoAlpha
        smoothWidth += (instWidth - smoothWidth) * stereoAlpha

        // 8) Zero-crossing trigger-locked 128-pt dual-channel PCM waveform
        var triggerIdx = 0
        var bestSlope = 0f
        for (i in 0 until 256) {
            val a = mono[i]
            val b = mono[i + 1]
            if (a <= 0f && b > 0f) {
                val slope = b - a
                if (slope > bestSlope) {
                    bestSlope = slope
                    triggerIdx = i
                }
            }
        }
        for (p in 0 until AudioSpectrumBus.WAVE_POINTS) {
            val s0 = triggerIdx + (p shl 1)
            val s1 = s0 + 1
            out.waveLeft[p] = 0.5f * (winL[s0] + winL[s1])
            out.waveRight[p] = 0.5f * (winR[s0] + winR[s1])
        }

        // 9) Commit frame fields
        System.arraycopy(smoothBands, 0, out.bands, 0, AudioSpectrumBus.BAND_COUNT)
        System.arraycopy(peakBands, 0, out.peaks, 0, AudioSpectrumBus.BAND_COUNT)
        out.leftVu = leftVuNorm
        out.rightVu = rightVuNorm
        out.leftPeakHold = leftPeakHold
        out.rightPeakHold = rightPeakHold
        out.leftClip = leftClipTimer > 0f
        out.rightClip = rightClipTimer > 0f
        out.stereoCorrelation = smoothCorr
        out.stereoWidth = smoothWidth
        out.subBassEnergy = if (subBassCnt > 0) (subBassSum / subBassCnt).coerceIn(0f, 1f) else 0f
        out.bassEnergy = if (bassCnt > 0) (bassSum / bassCnt).coerceIn(0f, 1f) else 0f
        out.midEnergy = if (midCnt > 0) (midSum / midCnt).coerceIn(0f, 1f) else 0f
        out.trebleEnergy = if (trebleCnt > 0) (trebleSum / trebleCnt).coerceIn(0f, 1f) else 0f
        out.energy = ((leftVuNorm + rightVuNorm) * 0.5f).coerceIn(0f, 1f)
        out.beatPulse = beatPulse
        out.beatCounter = beatCounter
        out.presentationTimeUs = ptsUs
        out.isLiveSignal = (maxAbsL > 0.0005f || maxAbsR > 0.0005f || out.energy > 0.003f)
    }

    private fun runComplexFft512() {
        val n = COMPLEX_SIZE
        for (i in 0 until n) {
            val j = bitRev[i]
            if (i < j) {
                val tr = fftRe[i]; fftRe[i] = fftRe[j]; fftRe[j] = tr
                val ti = fftIm[i]; fftIm[i] = fftIm[j]; fftIm[j] = ti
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
                    val wr = twCos[tIdx]
                    val wi = twSin[tIdx]
                    val uRe = fftRe[i + k]
                    val uIm = fftIm[i + k]
                    val idx2 = i + k + half
                    val vRe = fftRe[idx2] * wr - fftIm[idx2] * wi
                    val vIm = fftRe[idx2] * wi + fftIm[idx2] * wr
                    fftRe[i + k] = uRe + vRe
                    fftIm[i + k] = uIm + vIm
                    fftRe[idx2] = uRe - vRe
                    fftIm[idx2] = uIm - vIm
                }
                i += len
            }
            len = len shl 1
        }
    }

    companion object {
        const val FFT_REAL_SIZE = 1024
        const val COMPLEX_SIZE = 512
        const val HOP_SIZE = 512
        private const val FLUX_HIST_LEN = 43
        private const val IDLE_PARK_NANOS = 8_000_000L
        private val LN2 = ln(2.0)

        private val VU_DB_KNOTS = floatArrayOf(-20f, -10f, -7f, -5f, -3f, -2f, -1f, 0f, 1f, 2f, 3f)
        private val VU_NORM_KNOTS = floatArrayOf(0.00f, 0.21f, 0.33f, 0.45f, 0.58f, 0.65f, 0.72f, 0.79f, 0.86f, 0.93f, 1.00f)

        /** Non-linear IEC 60268-17 / McIntosh-Nagra VU scale mapping (-20..+3 dB -> 0..1 dial position). */
        fun vuDbToDialNorm(db: Float): Float {
            if (db <= VU_DB_KNOTS[0]) return 0f
            val last = VU_DB_KNOTS.lastIndex
            if (db >= VU_DB_KNOTS[last]) return 1f
            for (i in 0 until last) {
                if (db <= VU_DB_KNOTS[i + 1]) {
                    val t = (db - VU_DB_KNOTS[i]) / (VU_DB_KNOTS[i + 1] - VU_DB_KNOTS[i])
                    return VU_NORM_KNOTS[i] + t * (VU_NORM_KNOTS[i + 1] - VU_NORM_KNOTS[i])
                }
            }
            return 1f
        }
    }
}
