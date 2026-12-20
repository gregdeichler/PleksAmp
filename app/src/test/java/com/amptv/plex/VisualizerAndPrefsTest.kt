package com.amptv.plex

import com.amptv.plex.audio.AudioVisualFrame
import com.amptv.plex.data.local.CinemaTimeoutOption
import com.amptv.plex.data.local.VisualizerMode
import com.amptv.plex.data.local.VuMeterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualizerAndPrefsTest {

    @Test
    fun visualizerMode_fromStoredNameHandlesAllAndLegacyFallback() {
        assertEquals(VisualizerMode.VINYL, VisualizerMode.fromStoredName(null))
        assertEquals(VisualizerMode.VINYL, VisualizerMode.fromStoredName(""))
        assertEquals(VisualizerMode.VINYL, VisualizerMode.fromStoredName("NON_EXISTENT_MODE"))

        for (mode in VisualizerMode.entries) {
            assertEquals(mode, VisualizerMode.fromStoredName(mode.name))
        }

        // Cycles cleanly through all 7 modes back to start
        var cur = VisualizerMode.VINYL
        repeat(VisualizerMode.entries.size) { cur = cur.next() }
        assertEquals(VisualizerMode.VINYL, cur)
        assertEquals(7, VisualizerMode.entries.size)
    }

    @Test
    fun visualizerMode_needsFullSpectrumMatchesModes() {
        assertTrue(VisualizerMode.HALO.needsFullSpectrum)
        assertTrue(VisualizerMode.VU_METERS.needsFullSpectrum)
        assertTrue(VisualizerMode.SPECTRUM.needsFullSpectrum)
        assertTrue(VisualizerMode.AURORA.needsFullSpectrum)
        assertTrue(VisualizerMode.WAVEFORM.needsFullSpectrum)
        assertFalse(VisualizerMode.VINYL.needsFullSpectrum)
        assertFalse(VisualizerMode.OFF.needsFullSpectrum)
    }

    @Test
    fun cinemaTimeoutOption_roundTripsAndCycles() {
        for (opt in CinemaTimeoutOption.entries) {
            assertEquals(opt, CinemaTimeoutOption.fromDelayMs(opt.delayMs))
        }
        assertEquals(CinemaTimeoutOption.MIN_1, CinemaTimeoutOption.fromDelayMs(999_999L))
        var cur = CinemaTimeoutOption.SEC_30
        repeat(CinemaTimeoutOption.entries.size) { cur = cur.next() }
        assertEquals(CinemaTimeoutOption.SEC_30, cur)
    }

    @Test
    fun vuMeterTheme_roundTripsAndCycles() {
        for (theme in VuMeterTheme.entries) {
            assertEquals(theme, VuMeterTheme.fromStoredName(theme.name))
        }
        assertEquals(VuMeterTheme.ALBUM_ADAPTIVE, VuMeterTheme.fromStoredName("UNKNOWN"))
        var cur = VuMeterTheme.ALBUM_ADAPTIVE
        repeat(VuMeterTheme.entries.size) { cur = cur.next() }
        assertEquals(VuMeterTheme.ALBUM_ADAPTIVE, cur)
    }

    @Test
    fun audioVisualFrame_lerpAndClearBehavePredictably() {
        val a = AudioVisualFrame().apply {
            bands[0] = 0.0f
            waveLeft[0] = -0.8f
            stereoCorrelation = 1.0f
            beatPulse = 0.0f
            isLiveSignal = true
        }
        val b = AudioVisualFrame().apply {
            bands[0] = 1.0f
            waveLeft[0] = 0.8f
            stereoCorrelation = -1.0f
            beatPulse = 1.0f
            isLiveSignal = true
        }
        val out = AudioVisualFrame()
        out.lerpFrom(a, b, 0.25f)
        assertEquals(0.25f, out.bands[0], 0.0001f)
        assertEquals(-0.8f, out.waveLeft[0], 0.0001f) // snaps to nearest frame (<0.5 -> a)
        assertEquals(0.5f, out.stereoCorrelation, 0.0001f)
        assertEquals(0.25f, out.beatPulse, 0.0001f)

        out.lerpFrom(a, b, 0.75f)
        assertEquals(0.8f, out.waveLeft[0], 0.0001f) // snaps to b

        out.clear()
        assertEquals(0f, out.bands[0], 0.0001f)
        assertEquals(0f, out.waveLeft[0], 0.0001f)
        assertFalse(out.isLiveSignal)
    }
}
