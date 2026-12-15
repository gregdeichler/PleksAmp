package com.amptv.plex

import com.amptv.plex.audio.AudioSpectrumBus
import com.amptv.plex.audio.BiquadEqAudioProcessor
import com.amptv.plex.audio.PlaybackController
import com.amptv.plex.audio.RampParser
import com.amptv.plex.audio.ReplayGainAudioProcessor
import com.amptv.plex.data.local.EqPreset
import com.amptv.plex.data.plex.LrcParser
import com.amptv.plex.data.plex.PlexMedia
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.plex.PlexPart
import com.amptv.plex.data.plex.PlexStream
import com.amptv.plex.data.plex.PlexTag
import com.amptv.plex.data.repository.PlexRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CoreTests {

    @Test
    fun lrcParser_parsesAndSortsTimestamps() {
        val raw = """
            [00:12.50]Second line
            [00:03.2]First line
            [01:05.125]Third line
            [invalid] ignored
        """.trimIndent()
        val parsed = LrcParser.parse(raw)
        assertEquals(3, parsed.size)
        assertEquals(3_200L, parsed[0].timeMs)
        assertEquals("First line", parsed[0].text)
        assertTrue(parsed[0].isTimed)
        assertEquals(12_500L, parsed[1].timeMs)
        assertEquals(65_125L, parsed[2].timeMs)
    }

    @Test
    fun lrcParser_parseOrPlainFallsBackToUntimedLines() {
        val plain = """
            Line one of chorus
            
            Line two of chorus
        """.trimIndent()
        val parsed = LrcParser.parseOrPlain(plain)
        assertEquals(2, parsed.size)
        assertFalse(parsed[0].isTimed)
        assertEquals("Line one of chorus", parsed[0].text)
        assertEquals("Line two of chorus", parsed[1].text)
    }

    @Test
    fun plexMetadata_formatsAudioQualityAndGenres() {
        val meta = PlexMetadata(
            ratingKey = "42",
            type = "track",
            title = "Test Track",
            genres = listOf(PlexTag("Jazz"), PlexTag("Ambient"), PlexTag("Electronic")),
            media = listOf(
                PlexMedia(
                    audioCodec = "alac",
                    audioChannels = 2,
                    parts = listOf(
                        PlexPart(
                            key = "/library/parts/1/file.m4a",
                            streams = listOf(
                                PlexStream(
                                    streamType = 2,
                                    codec = "alac",
                                    bitDepth = 24,
                                    samplingRate = 96000,
                                    channels = 2,
                                )
                            )
                        )
                    )
                )
            ),
        )
        assertEquals("ALAC • 24-bit / 96kHz", meta.audioQualityLabel)
        assertEquals("Stereo", meta.channelLabel)
        assertEquals("Jazz • Ambient", meta.genreSummary)
    }

    @Test
    fun buildLosslessTranscodeUrl_containsFlacCodecAndMetadataPath() {
        val url = PlexRepository.buildLosslessTranscodeUrl(
            serverBaseUrl = "http://192.168.1.10:32400/",
            serverToken = "secret-token",
            clientId = "amptv-123",
            trackRatingKey = "98765",
        )
        assertTrue(url.startsWith("http://192.168.1.10:32400/music/:/transcode/universal/start.flac?"))
        assertTrue(url.contains("audioCodec=flac"))
        assertTrue(url.contains("directPlay=0"))
        assertTrue(url.contains("98765"))
        assertTrue(url.contains("X-Plex-Token=secret-token"))
    }

    @Test
    fun softKneeLimiter_preservesLinearRegionAndBoundsPeaks() {
        assertEquals(0.5f, ReplayGainAudioProcessor.softLimit(0.5f), 0.0001f)
        assertEquals(-0.85f, ReplayGainAudioProcessor.softLimit(-0.85f), 0.0001f)
        val clippedPos = ReplayGainAudioProcessor.softLimit(1.8f)
        val clippedNeg = ReplayGainAudioProcessor.softLimit(-2.5f)
        assertTrue("Expected soft-limited positive peak <= 1.0, got $clippedPos", clippedPos in 0.92f..1.0f)
        assertTrue("Expected soft-limited negative peak >= -1.0, got $clippedNeg", clippedNeg in -1.0f..-0.92f)
        assertTrue(abs(clippedPos) > 0.96f)
    }

    @Test
    fun spectrumBus_tripleBufferPublishesWithoutOverlap() {
        AudioSpectrumBus.reset()
        val (slot, frame) = AudioSpectrumBus.beginWrite()
        frame.bands[0] = 0.77f
        frame.leftVu = 0.64f
        frame.bassEnergy = 0.81f
        AudioSpectrumBus.commitWrite(slot)

        val readBack = AudioSpectrumBus.read()
        assertEquals(0.77f, readBack.bands[0], 0.0001f)
        assertEquals(0.64f, readBack.leftVu, 0.0001f)
        assertEquals(0.81f, readBack.bassEnergy, 0.0001f)
    }

    @Test
    fun scrobbleThreshold_capsAtFifteenSecondsAndHandlesShortTracks() {
        assertEquals(15_000L, PlaybackController.computeScrobbleThresholdMs(240_000L))
        assertEquals(15_000L, PlaybackController.computeScrobbleThresholdMs(0L))
        assertEquals(5_000L, PlaybackController.computeScrobbleThresholdMs(10_000L))
        assertEquals(3_000L, PlaybackController.computeScrobbleThresholdMs(2_000L))
    }

    @Test
    fun biquadEq_unityAtZeroDbAndBoostsOrCutsTargetBand() {
        val unity = BiquadEqAudioProcessor.computePeakingCoefficients(1000.0, 44100.0, 0.0)
        assertEquals(1.0, unity[0], 1e-6)
        assertEquals(0.0, unity[1], 1e-6)
        assertEquals(0.0, unity[2], 1e-6)

        val boostBands = listOf(0f, 0f, 0f, 0f, 0f, 6.0f, 0f, 0f, 0f, 0f)
        val cutBands = listOf(0f, 0f, 0f, 0f, 0f, -6.0f, 0f, 0f, 0f, 0f)
        val magBoost = BiquadEqAudioProcessor.evaluateMagnitudeDb(1000.0, 44100.0, boostBands)
        val magCut = BiquadEqAudioProcessor.evaluateMagnitudeDb(1000.0, 44100.0, cutBands)
        assertEquals(6.0, magBoost, 0.15)
        assertEquals(-6.0, magCut, 0.15)
    }

    @Test
    fun rampParser_parsesPlexRampAndFallsBackGracefully() {
        assertEquals(1_000L, RampParser.parseStartFadeMs(null))
        assertEquals(2_400L, RampParser.parseEndFadeMs(""))
        assertEquals(900L, RampParser.parseStartFadeMs("-90.00 0.00;-12.00 0.90;0.00 2.50"))
        assertEquals(3_200L, RampParser.parseEndFadeMs("0.00 0.00;-6.00 1.40;-24.00 3.20;-90.00 4.10"))
    }

    @Test
    fun eqPreset_hasTenBandsAndLateNightEnablesDrc() {
        EqPreset.entries.forEach { preset ->
            assertEquals("Preset ${preset.name} must have 10 bands", 10, preset.bandsDb.size)
        }
        assertTrue(EqPreset.LATE_NIGHT.lateNightDrc)
        assertFalse(EqPreset.FLAT.lateNightDrc)
    }
}
