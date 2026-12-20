package com.amptv.plex

import com.amptv.plex.audio.AudioSpectrumBus
import com.amptv.plex.audio.AudioVisualFrame
import com.amptv.plex.audio.PcmAnalysisWorker
import com.amptv.plex.audio.PcmRingBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class PcmDspPipelineTest {

    @Test
    fun ringBuffer_decimatesHiResAndHandlesWraparound() {
        val ring = PcmRingBuffer()
        ring.configure(96_000)
        assertEquals(48_000, ring.effectiveSampleRate)

        for (i in 0 until 1000) {
            ring.pushFrame(0.5f, -0.5f)
        }
        ring.commitProducer(ptsUs = 123_456L)
        assertEquals(500, ring.availableToRead())
        assertEquals(123_456L, ring.latestPtsUs)

        val outL = FloatArray(500)
        val outR = FloatArray(500)
        val drained = ring.drainInto(outL, outR, 0, 500)
        assertEquals(500, drained)
        assertEquals(0.5f, outL[0], 0.0001f)
        assertEquals(-0.5f, outR[499], 0.0001f)

        // 192 kHz -> 4x decimation
        ring.configure(192_000)
        assertEquals(48_000, ring.effectiveSampleRate)
        for (i in 0 until 40) {
            ring.pushFrame(1f, 0.25f)
        }
        ring.commitProducer()
        assertEquals(10, ring.availableToRead())

        // Wraparound beyond CAPACITY (8192) keeps latest samples
        ring.configure(44_100)
        val overflowCount = PcmRingBuffer.CAPACITY + 256
        for (i in 0 until overflowCount) {
            val v = i.toFloat()
            ring.pushFrame(v, -v)
        }
        ring.commitProducer()
        val avail = ring.availableToRead()
        assertEquals(PcmRingBuffer.CAPACITY - 1, avail)
        val wrapL = FloatArray(avail)
        val wrapR = FloatArray(avail)
        val read = ring.drainInto(wrapL, wrapR, 0, avail)
        assertEquals(avail, read)
        assertEquals((overflowCount - 1).toFloat(), wrapL[avail - 1], 0.001f)
        assertEquals(-(overflowCount - 1).toFloat(), wrapR[avail - 1], 0.001f)
    }

    @Test
    fun analysisWorker_detectsSinePeakStereoCorrelationAndWaveform() {
        val ring = PcmRingBuffer()
        val worker = PcmAnalysisWorker(ring)
        val sr = 44_100
        val n = PcmAnalysisWorker.FFT_REAL_SIZE

        // 1) In-phase 1 kHz sine -> correlation ~ +1.0, peak in mid band > low/high
        val monoL = FloatArray(n) { i -> (sin(2.0 * PI * 1000.0 * i / sr) * 0.7).toFloat() }
        val monoR = FloatArray(n) { i -> monoL[i] }
        val monoOut = AudioVisualFrame()
        // Feed a couple blocks so VU ballistics warm up
        repeat(4) { worker.processBlockForTest(monoL, monoR, sr, monoOut) }

        assertTrue("Expected live signal", monoOut.isLiveSignal)
        assertTrue("Expected mono correlation near +1.0, got ${monoOut.stereoCorrelation}", monoOut.stereoCorrelation > 0.9f)
        assertTrue("Expected mono width near 0, got ${monoOut.stereoWidth}", monoOut.stereoWidth < 0.1f)
        assertTrue("Expected mid energy > bass energy", monoOut.midEnergy > monoOut.bassEnergy)
        assertTrue("Expected leftVu > 0", monoOut.leftVu > 0.05f)
        assertTrue("Expected waveLeft non-zero", monoOut.waveLeft.any { kotlin.math.abs(it) > 0.1f })

        // 2) Phase-inverted stereo 440 Hz sine -> correlation moves strongly negative
        val invL = FloatArray(n) { i -> (sin(2.0 * PI * 440.0 * i / sr) * 0.7).toFloat() }
        val invR = FloatArray(n) { i -> -invL[i] }
        val invOut = AudioVisualFrame()
        repeat(80) { worker.processBlockForTest(invL, invR, sr, invOut) }
        assertTrue("Expected inverted stereo correlation < -0.5, got ${invOut.stereoCorrelation}", invOut.stereoCorrelation < -0.5f)
        assertTrue("Expected inverted stereo width > 0.5, got ${invOut.stereoWidth}", invOut.stereoWidth > 0.5f)
    }

    @Test
    fun vuDbToDialNorm_matchesIecKnots() {
        assertEquals(0.0f, PcmAnalysisWorker.vuDbToDialNorm(-30f), 0.0001f)
        assertEquals(0.0f, PcmAnalysisWorker.vuDbToDialNorm(-20f), 0.0001f)
        assertEquals(0.21f, PcmAnalysisWorker.vuDbToDialNorm(-10f), 0.0001f)
        assertEquals(0.79f, PcmAnalysisWorker.vuDbToDialNorm(0f), 0.0001f)
        assertEquals(1.0f, PcmAnalysisWorker.vuDbToDialNorm(3f), 0.0001f)
        assertEquals(1.0f, PcmAnalysisWorker.vuDbToDialNorm(9f), 0.0001f)
        // Midpoint between -1 dB (0.72) and 0 dB (0.79)
        assertEquals(0.755f, PcmAnalysisWorker.vuDbToDialNorm(-0.5f), 0.001f)
    }

    @Test
    fun spectrumBus_offloadTimedQueueLinearlyInterpolates() {
        AudioSpectrumBus.reset()
        AudioSpectrumBus.clearTimedQueue()
        var mockClockUs = 1_000_000L
        AudioSpectrumBus.offloadClockUsProvider = { mockClockUs }
        AudioSpectrumBus.offloadTimedMode = true
        AudioSpectrumBus.avrSyncOffsetUs = 0L

        try {
            val f1 = AudioSpectrumBus.acquireTimedWriteSlot()
            f1.clear()
            f1.presentationTimeUs = 1_000_000L
            f1.bands[4] = 0.2f
            f1.leftVu = 0.1f
            f1.isLiveSignal = true
            AudioSpectrumBus.commitTimedWrite()

            val f2 = AudioSpectrumBus.acquireTimedWriteSlot()
            f2.clear()
            f2.presentationTimeUs = 1_100_000L
            f2.bands[4] = 0.8f
            f2.leftVu = 0.9f
            f2.isLiveSignal = true
            AudioSpectrumBus.commitTimedWrite()

            val sampled = AudioVisualFrame()
            mockClockUs = 1_050_000L
            assertTrue(AudioSpectrumBus.sampleInto(sampled))
            assertEquals(0.5f, sampled.bands[4], 0.001f)
            assertEquals(0.5f, sampled.leftVu, 0.001f)
            assertEquals(1_050_000L, sampled.presentationTimeUs)

            // Reset restores non-timed mode and clears signal
            AudioSpectrumBus.reset()
            assertFalse(AudioSpectrumBus.sampleInto(sampled))
        } finally {
            AudioSpectrumBus.offloadTimedMode = false
            AudioSpectrumBus.offloadClockUsProvider = null
            AudioSpectrumBus.reset()
        }
    }
}
