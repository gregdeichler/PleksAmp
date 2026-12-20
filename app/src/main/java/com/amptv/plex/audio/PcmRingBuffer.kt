package com.amptv.plex.audio

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Lock-free Single-Producer / Single-Consumer (SPSC) stereo PCM ring buffer bridging
 * ExoPlayer's real-time audio thread and the dedicated [PcmAnalysisWorker] DSP thread.
 *
 * Zero heap allocations in [pushFrame] / [drainInto]. Automatically applies a lightweight
 * 2-tap (for >52 kHz) or 4-tap (for >104 kHz) box-filter decimation so the effective FFT
 * sample rate stays around 44.1–48 kHz (~43 Hz bin resolution) even on 96/192 kHz Hi-Res tracks.
 */
class PcmRingBuffer {
    private val left = FloatArray(CAPACITY)
    private val right = FloatArray(CAPACITY)
    private val writeIndex = AtomicLong(0L)
    private val readIndex = AtomicLong(0L)
    val resetEpoch = AtomicInteger(0)

    @Volatile
    var effectiveSampleRate: Int = 44100
        private set

    @Volatile
    var latestPtsUs: Long = 0L
        private set

    private var decimationFactor: Int = 1
    private var accumL: Float = 0f
    private var accumR: Float = 0f
    private var accumCount: Int = 0

    // Producer-local cursor avoids atomic read-modify-write per sample
    private var producerLocalWrite: Long = 0L

    fun configure(sampleRateHz: Int) {
        val sr = sampleRateHz.coerceAtLeast(8000)
        decimationFactor = when {
            sr > 104_000 -> 4
            sr > 52_000 -> 2
            else -> 1
        }
        effectiveSampleRate = (sr / decimationFactor).coerceAtLeast(8000)
        reset()
    }

    fun pushFrame(l: Float, r: Float) {
        val factor = decimationFactor
        if (factor == 1) {
            val w = producerLocalWrite
            val slot = (w and MASK.toLong()).toInt()
            left[slot] = l
            right[slot] = r
            producerLocalWrite = w + 1L
            return
        }
        accumL += l
        accumR += r
        accumCount++
        if (accumCount >= factor) {
            val inv = 1f / factor.toFloat()
            val w = producerLocalWrite
            val slot = (w and MASK.toLong()).toInt()
            left[slot] = accumL * inv
            right[slot] = accumR * inv
            producerLocalWrite = w + 1L
            accumL = 0f
            accumR = 0f
            accumCount = 0
        }
    }

    fun commitProducer(ptsUs: Long = 0L) {
        if (ptsUs > 0L) {
            latestPtsUs = ptsUs
        }
        val w = producerLocalWrite
        val r = readIndex.get()
        // If consumer falls far behind, advance read cursor to keep latest audio
        if (w - r > CAPACITY - 1L) {
            readIndex.lazySet(w - (CAPACITY - 1L))
        }
        writeIndex.set(w)
    }

    fun availableToRead(): Int {
        val w = writeIndex.get()
        val r = readIndex.get()
        return (w - r).coerceIn(0L, CAPACITY.toLong()).toInt()
    }

    /**
     * Reads up to [maxFrames] stereo frames into [dstL] / [dstR] starting at [dstOffset].
     * Returns number of frames actually read.
     */
    fun drainInto(dstL: FloatArray, dstR: FloatArray, dstOffset: Int, maxFrames: Int): Int {
        val w = writeIndex.get()
        val r = readIndex.get()
        val avail = (w - r).coerceIn(0L, CAPACITY.toLong()).toInt()
        val count = minOf(avail, maxFrames)
        if (count <= 0) return 0
        var cur = r
        for (i in 0 until count) {
            val slot = (cur and MASK.toLong()).toInt()
            dstL[dstOffset + i] = left[slot]
            dstR[dstOffset + i] = right[slot]
            cur++
        }
        readIndex.set(cur)
        return count
    }

    fun reset() {
        accumL = 0f
        accumR = 0f
        accumCount = 0
        latestPtsUs = 0L
        val cur = writeIndex.get()
        producerLocalWrite = cur
        readIndex.set(cur)
        resetEpoch.incrementAndGet()
    }

    companion object {
        const val CAPACITY = 8192
        const val MASK = CAPACITY - 1
    }
}
