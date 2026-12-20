package com.amptv.plex

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import com.amptv.plex.audio.AudioSpectrumBus
import com.amptv.plex.audio.BiquadEqAudioProcessor
import com.amptv.plex.audio.BookmarkPolicy
import com.amptv.plex.audio.ExternalScrobblePolicy
import com.amptv.plex.audio.PlaybackController
import com.amptv.plex.audio.RampParser
import com.amptv.plex.audio.ReconnectDecision
import com.amptv.plex.audio.SilentAnalysisAudioSink
import com.amptv.plex.audio.StreamReconnectPolicy
import com.amptv.plex.audio.ReplayGainAudioProcessor
import com.amptv.plex.data.local.CrossfadeOption
import com.amptv.plex.data.local.EqPreset
import com.amptv.plex.data.local.PlayHistoryEntity
import com.amptv.plex.data.plex.LrcParser
import com.amptv.plex.data.plex.PlexHeaderInterceptor
import com.amptv.plex.data.plex.PlexHeaders
import com.amptv.plex.data.plex.PlexMedia
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.plex.PlexPart
import com.amptv.plex.data.plex.PlexStream
import com.amptv.plex.data.plex.PlexTag
import com.amptv.plex.data.repository.DolbyStreamFormat
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.discovery.ArtistMixBuilder
import com.amptv.plex.discovery.ReplayStatsEngine
import com.amptv.plex.discovery.ReplayTimeframe
import com.amptv.plex.discovery.SonicAdventureEngine
import com.amptv.plex.lan.ClockSample
import com.amptv.plex.lan.DriftAction
import com.amptv.plex.lan.LightweightHttpServer
import com.amptv.plex.lan.MultiBoxSyncEngine
import com.amptv.plex.lan.PlexCompanionRoutes
import com.amptv.plex.lan.PlexGdmResponder
import com.amptv.plex.lan.WebRemoteRoutes
import com.amptv.plex.scrobble.LastFmSigner
import com.amptv.plex.scrobble.ListenBrainzClient
import com.amptv.plex.scrobble.ScrobbleTrackPayload
import com.amptv.plex.ui.components.generateQrMatrix
import com.amptv.plex.ui.screens.VoiceAction
import com.amptv.plex.ui.screens.VoiceCommandParser
import com.amptv.plex.update.GitHubReleaseAsset
import com.amptv.plex.update.GitHubUpdateManager
import com.amptv.plex.update.SemVer
import okhttp3.Connection
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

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
        assertTrue(url.contains("hasMDE=1"))
        assertTrue(url.contains("directPlay=0"))
        assertTrue(url.contains("X-Plex-Client-Profile-Extra="))
        assertTrue(url.contains("X-Plex-Session-Identifier=amptv-123-98765"))
        assertTrue(url.contains("X-Plex-Client-Identifier=amptv-123"))
        assertTrue(url.contains("X-Plex-Token=secret-token"))

        val seekUrl = PlexRepository.buildLosslessTranscodeUrl(
            serverBaseUrl = "http://192.168.1.10:32400/",
            serverToken = "secret-token",
            clientId = "amptv-123",
            trackRatingKey = "98765",
            offsetSeconds = 72,
        )
        assertTrue(seekUrl.contains("&offset=72"))
    }

    @Test
    fun plexHeaderInterceptor_omitsJsonAcceptForAudioStreams() {
        val streamMap = PlexHeaders.asMap("cid-99", "tok-88", includeJsonAccept = false)
        assertNull(streamMap["Accept"])
        assertEquals("cid-99", streamMap["X-Plex-Client-Identifier"])
        assertEquals("tok-88", streamMap["X-Plex-Token"])
        assertEquals(PlexHeaders.PRODUCT, streamMap["X-Plex-Product"])
        assertEquals(PlexHeaders.PLATFORM, streamMap["X-Plex-Platform"])

        val interceptor = PlexHeaderInterceptor(
            clientIdProvider = { "cid-99" },
            tokenProvider = { "tok-88" },
            includeJsonAccept = false,
        )
        var capturedRequest: Request? = null
        val fakeChain = object : Interceptor.Chain {
            private val initial = Request.Builder().url("http://192.168.1.10:32400/music/:/transcode/universal/start.m3u8").build()
            override fun request(): Request = initial
            override fun proceed(request: Request): Response {
                capturedRequest = request
                return Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(ByteArray(0).toResponseBody(null))
                    .build()
            }
            override fun connection(): Connection? = null
            override fun call(): okhttp3.Call = throw UnsupportedOperationException()
            override fun connectTimeoutMillis(): Int = 1000
            override fun withConnectTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit): Interceptor.Chain = this
            override fun readTimeoutMillis(): Int = 1000
            override fun withReadTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit): Interceptor.Chain = this
            override fun writeTimeoutMillis(): Int = 1000
            override fun withWriteTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit): Interceptor.Chain = this
        }
        interceptor.intercept(fakeChain)
        assertNotNull(capturedRequest)
        assertNull(capturedRequest!!.header("Accept"))
        assertEquals("cid-99", capturedRequest!!.header("X-Plex-Client-Identifier"))
        assertEquals("tok-88", capturedRequest!!.header("X-Plex-Token"))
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
        val slot = AudioSpectrumBus.acquireWriteSlot()
        val frame = AudioSpectrumBus.slotAt(slot)
        frame.bands[0] = 0.77f
        frame.leftVu = 0.64f
        frame.bassEnergy = 0.81f
        frame.isLiveSignal = true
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

    // --- v3.2.0 Unit Tests ---

    @Test
    fun semVer_parsesAndOrdersTagsAndPrereleases() {
        val v310 = SemVer.parseOrNull("v3.1.0")!!
        val v320 = SemVer.parseOrNull("3.2.0")!!
        val v320Beta1 = SemVer.parseOrNull("v3.2.0-beta.1")!!
        val v320Beta2 = SemVer.parseOrNull("v3.2.0-beta.2")!!
        assertTrue(v320 > v310)
        assertTrue(v320 > v320Beta2)
        assertTrue(v320Beta2 > v320Beta1)
        assertEquals(0, v320.compareTo(SemVer(3, 2, 0)))
        assertNull(SemVer.parseOrNull("not-a-version"))
    }

    @Test
    fun gitHubUpdater_selectsPreferredApkAsset() {
        val assets = listOf(
            GitHubReleaseAsset("notes.txt", "https://example.com/notes.txt", 120),
            GitHubReleaseAsset("app-release-unsigned.apk", "https://example.com/u.apk", 20_000_000),
            GitHubReleaseAsset("app-debug.apk", "https://example.com/app-debug.apk", 28_000_000),
        )
        val picked = GitHubUpdateManager.selectApkAsset(assets)
        assertEquals("app-debug.apk", picked?.name)
    }

    @Test
    fun replayGainDsp_preampCosineBalanceAndGainMath() {
        // Balance center = unity (1.0, 1.0)
        val (cL, cR) = ReplayGainAudioProcessor.computeBalanceGains(0f)
        assertEquals(1.0f, cL, 0.0001f)
        assertEquals(1.0f, cR, 0.0001f)

        // Half left keeps L=1.0 and attenuates R by -3.01 dB (~0.7071)
        val (l50, r50) = ReplayGainAudioProcessor.computeBalanceGains(-0.5f)
        assertEquals(1.0f, l50, 0.0001f)
        assertEquals(0.7071f, r50, 0.002f)

        // Full right mutes left completely
        val (r100L, r100R) = ReplayGainAudioProcessor.computeBalanceGains(1.0f)
        assertEquals(0.0f, r100L, 0.0001f)
        assertEquals(1.0f, r100R, 0.0001f)

        // Positive preamp raises gain above unity even with peak=1.0 after peak cap
        val gWithPreamp = ReplayGainAudioProcessor.computeTargetGain(
            loudnessEnabled = true,
            gainDb = 0f,
            peak = 1.0f,
            preampDb = 6f,
        )
        assertTrue("Expected gain near +6dB (~1.96), got $gWithPreamp", gWithPreamp in 1.85f..2.05f)
    }

    @Test
    fun crossfadeAndAbLoop_computesFadeAndBoundaryLoop() {
        assertEquals(
            1.0f,
            PlaybackController.computeSweetFadeVolume(98_000L, 100_000L, CrossfadeOption.OFF, null, null),
            0.0001f,
        )
        val fixedMidFade = PlaybackController.computeSweetFadeVolume(98_000L, 100_000L, CrossfadeOption.SEC_4, null, null)
        assertTrue("Expected attenuated end fade, got $fixedMidFade", fixedMidFade in 0.2f..0.75f)

        assertFalse(PlaybackController.shouldTriggerAbLoop(30_000L, 20_000L, 40_000L, 1.0f))
        assertTrue(PlaybackController.shouldTriggerAbLoop(39_990L, 20_000L, 40_000L, 1.0f))
        assertFalse(PlaybackController.shouldTriggerAbLoop(25_000L, 30_000L, 20_000L, 1.0f))
    }

    @Test
    fun bookmarkAndExternalScrobblePolicies_enforced() {
        assertFalse(BookmarkPolicy.shouldAutoSave(60_000L, 240_000L))
        assertTrue(BookmarkPolicy.shouldAutoSave(300_000L, 1_200_000L))
        assertFalse(BookmarkPolicy.shouldAutoSave(1_190_000L, 1_200_000L))
        assertTrue(BookmarkPolicy.shouldAutoClear(1_160_000L, 1_200_000L))

        assertFalse(ExternalScrobblePolicy.isReached(20_000L, 25_000L)) // <30s track never scrobbled
        assertEquals(240_000L, ExternalScrobblePolicy.requiredPlayTimeMs(600_000L)) // capped at 4m
        assertTrue(ExternalScrobblePolicy.isReached(120_000L, 200_000L))
    }

    @Test
    fun lastFmSigner_matchesCanonicalMd5AndListenBrainzJson() {
        val params = mapOf(
            "method" to "track.scrobble",
            "sk" to "s1",
            "api_key" to "k1",
            "format" to "json",
            "callback" to "cb",
        )
        val sig = LastFmSigner.sign(params, "secret")
        val expectedRaw = "api_keyk1methodtrack.scrobblesks1secret"
        val expectedHex = MessageDigest.getInstance("MD5")
            .digest(expectedRaw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertEquals(expectedHex, sig)

        val lb = ListenBrainzClient(OkHttpClient())
        val payloadJson = lb.buildSubmitPayloadJson(
            "single",
            listOf(ScrobbleTrackPayload("Miles Davis", "So What", "Kind of Blue", 562, 1700000000L)),
        )
        assertTrue(payloadJson.contains("\"listen_type\":\"single\""))
        assertTrue(payloadJson.contains("\"artist_name\":\"Miles Davis\""))
        assertTrue(payloadJson.contains("\"listened_at\":1700000000"))
    }

    @Test
    fun syncEngine_computesNtpOffsetAndThreeZoneDrift() {
        val samples = listOf(
            ClockSample(rttMs = 40L, offsetMs = 500L), // outlier
            ClockSample(rttMs = 4L, offsetMs = 100L),
            ClockSample(rttMs = 6L, offsetMs = 104L),
            ClockSample(rttMs = 25L, offsetMs = 240L), // outlier
        )
        assertEquals(102L, MultiBoxSyncEngine.computeNtpClockOffset(samples))

        assertTrue(MultiBoxSyncEngine.computeDriftDecision(12.0, 50_000L, 1.0f, true) is DriftAction.Hold)
        val slew = MultiBoxSyncEngine.computeDriftDecision(100.0, 50_000L, 1.0f, true) as DriftAction.MicroSlew
        assertTrue(slew.speedFactor in 1.005f..1.025f)
        val seek = MultiBoxSyncEngine.computeDriftDecision(400.0, 50_000L, 1.0f, true) as DriftAction.HardSeek
        assertEquals(50_000L, seek.targetPosMs)
    }

    @Test
    fun lanProtocols_httpParserGdmXmlAndPartyPin() {
        val rawHttp = "POST /api/command?pin=4821&q=Miles%20Davis HTTP/1.1\r\nHost: localhost\r\nX-Party-Pin: 4821\r\nContent-Length: 17\r\n\r\n{\"action\":\"play\"}"
        val parsed = LightweightHttpServer.parseHttpRequest(ByteArrayInputStream(rawHttp.toByteArray(Charsets.UTF_8)), "192.168.1.50")!!
        assertEquals("POST", parsed.method)
        assertEquals("/api/command", parsed.path)
        assertEquals("Miles Davis", parsed.queryParams["q"])
        assertEquals("""{"action":"play"}""", parsed.body)

        assertTrue(WebRemoteRoutes.isHostAuthorized(partyMode = true, expectedPin = "4821", providedPin = "4821"))
        assertFalse(WebRemoteRoutes.isHostAuthorized(partyMode = true, expectedPin = "4821", providedPin = "0000"))

        val gdm = PlexGdmResponder.buildGdmPacket(
            "HTTP/1.0 200 OK",
            PlexGdmResponder.GdmConfig(companionEnabled = true, deviceName = "Living Room", clientId = "c1", httpPort = 32500),
        )
        assertTrue(gdm.contains("Protocol-Capabilities: timeline,playback,navigation,playqueues\r\n"))
        assertTrue(gdm.contains("Port: 32500\r\n"))

        val xml = PlexCompanionRoutes.buildResourcesXml("PleksAmp <TV>", "id&1", "14")
        assertTrue(xml.contains("title=\"PleksAmp &lt;TV&gt;\""))
        assertTrue(xml.contains("machineIdentifier=\"id&amp;1\""))
    }

    @Test
    fun discoveryEngines_sonicBridgeAndRoundRobinInterleave() {
        val a1 = PlexMetadata(ratingKey = "1", type = "track", title = "A1", distance = 0.1f)
        val bridge = PlexMetadata(ratingKey = "2", type = "track", title = "Bridge", distance = 0.2f)
        val b1 = PlexMetadata(ratingKey = "3", type = "track", title = "B1", distance = 0.3f)

        val picked = SonicAdventureEngine.bridgeNearestTracks(
            startNear = listOf(bridge.copy(distance = 0.15f), a1),
            endNear = listOf(bridge.copy(distance = 0.18f), b1),
            limit = 3,
        )
        assertEquals("2", picked.first().resolvedRatingKey) // intersection ranked first

        val stitched = SonicAdventureEngine.stitchLegs(
            waypoints = listOf(a1, b1),
            legs = listOf(listOf(bridge, a1)), // duplicate a1 must be removed
        )
        assertEquals(listOf("1", "2", "3"), stitched.map { it.resolvedRatingKey })

        val interleaved = ArtistMixBuilder.roundRobinInterleave(
            buckets = listOf(listOf(a1, bridge), listOf(b1)),
            maxTotal = 3,
        )
        assertEquals(listOf("1", "3", "2"), interleaved.map { it.resolvedRatingKey })
    }

    @Test
    fun replayStats_mergesAndDeduplicatesHistory() {
        val server = listOf(
            PlexMetadata(ratingKey = "10", type = "track", title = "Track Ten", grandparentTitle = "Artist A", parentTitle = "Album X", viewedAt = 1000L, duration = 200_000L),
        )
        val local = listOf(
            // Within 90s of server play -> deduplicated
            PlayHistoryEntity(ratingKey = "10", title = "Track Ten", artistName = "Artist A", albumTitle = "Album X", artistKey = "1", albumKey = "2", thumb = null, durationMs = 200_000L, playedAt = 1020_000L),
            // Distinct play -> retained
            PlayHistoryEntity(ratingKey = "11", title = "Track Eleven", artistName = "Artist B", albumTitle = "Album Y", artistKey = "3", albumKey = "4", thumb = null, durationMs = 180_000L, playedAt = 2000_000L),
        )
        val stats = ReplayStatsEngine.aggregate(ReplayTimeframe.ALL_TIME, server, local, emptyList(), emptyList(), emptyList())
        assertEquals(2, stats.totalPlays)
        assertEquals(2, stats.topArtists.size)
    }

    @Test
    fun voiceCommandParser_separatesPlayAndSearch() {
        assertEquals(VoiceAction.Play("Miles Davis"), VoiceCommandParser.parse("play Miles Davis"))
        assertEquals(VoiceAction.Play("Radiohead"), VoiceCommandParser.parse("Listen to Radiohead"))
        assertEquals(VoiceAction.Search("Kind of Blue"), VoiceCommandParser.parse("Kind of Blue"))
    }

    @Test
    fun qrMatrix_generatesValidSquareMatrix() {
        val qr = generateQrMatrix("http://192.168.1.42:32500/remote?pin=4821")
        assertTrue(qr.size in 21..45)
        assertEquals(qr.size * qr.size, qr.bits.size)
        // Top-left finder corner (0,0) must always be dark
        assertTrue(qr.bits[0])
    }

    @Test
    fun streamReconnectPolicy_pausesWhenIdleAndBoundsRetriesWhenPlaying() {
        assertEquals(
            ReconnectDecision.PauseAndWaitForResume,
            StreamReconnectPolicy.decide(wasPlayWhenReady = false, attemptsAlreadyMade = 0),
        )
        assertEquals(
            ReconnectDecision.PauseAndWaitForResume,
            StreamReconnectPolicy.decide(wasPlayWhenReady = false, attemptsAlreadyMade = 2),
        )
        assertEquals(
            ReconnectDecision.RetryAfter(backoffMs = 1_000L, attempt = 1, maxAttempts = 2),
            StreamReconnectPolicy.decide(wasPlayWhenReady = true, attemptsAlreadyMade = 0),
        )
        assertEquals(
            ReconnectDecision.RetryAfter(backoffMs = 2_500L, attempt = 2, maxAttempts = 2),
            StreamReconnectPolicy.decide(wasPlayWhenReady = true, attemptsAlreadyMade = 1),
        )
        assertEquals(
            ReconnectDecision.PauseAfterExhausted,
            StreamReconnectPolicy.decide(wasPlayWhenReady = true, attemptsAlreadyMade = 2),
        )
    }

    @Test
    fun gitHubUpdater_parsesLiveReleaseWithNullBodyAndName() {
        val raw = """
            {
              "tag_name": "v3.2.1",
              "name": null,
              "body": null,
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/gregdeichler/PleksAmp/releases/tag/v3.2.1",
              "assets": [
                {
                  "name": "app-debug.apk",
                  "size": 29819308,
                  "browser_download_url": "https://github.com/gregdeichler/PleksAmp/releases/download/v3.2.1/app-debug.apk"
                }
              ]
            }
        """.trimIndent()
        val parsed = GitHubUpdateManager.parseReleaseJson(raw)
        assertNotNull(parsed)
        assertEquals("v3.2.1", parsed!!.versionTag)
        assertEquals("v3.2.1", parsed.title)
        assertEquals("", parsed.releaseNotes)
        assertEquals("app-debug.apk", parsed.assetName)
        assertEquals(SemVer(3, 2, 1), parsed.version)
    }

    @Test
    fun audioProcessors_stayLiveInPcmWithBitExactBypassAndDeactivateInOffload() {
        val fmt = AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_16BIT)

        fun makeStereoTestBuffer(frames: Int = 256): ByteBuffer {
            val buf = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until frames) {
                val l = (sin(2.0 * PI * 1000.0 * i / 44100.0) * 14000.0).toInt().toShort()
                val r = (sin(2.0 * PI * 440.0 * i / 44100.0) * 8000.0).toInt().toShort()
                buf.putShort(l)
                buf.putShort(r)
            }
            buf.flip()
            return buf
        }

        fun drainBytes(proc: AudioProcessor): ByteArray {
            val out = proc.output
            val arr = ByteArray(out.remaining())
            out.get(arr)
            return arr
        }

        val eq = BiquadEqAudioProcessor()
        // In offload / Dolby mode -> deactivates completely
        eq.forceOffloadBypass = true
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, eq.configure(fmt))
        assertFalse(eq.isActive)

        // In PCM Pure Direct -> stays configured (isActive == true) with bit-exact copy
        eq.forceOffloadBypass = false
        eq.bypass = true
        assertEquals(fmt, eq.configure(fmt))
        assertTrue(eq.isActive)
        val input1 = makeStereoTestBuffer()
        val expected1 = ByteArray(input1.remaining()).also { input1.slice().get(it) }
        eq.queueInput(input1)
        assertArrayEquals(expected1, drainBytes(eq))

        // Mid-stream: turn Pure Direct OFF and boost 1 kHz +6 dB WITHOUT re-calling configure()
        eq.bypass = false
        eq.setBands(List(10) { if (it == 5) 6.0f else 0f })
        val input2 = makeStereoTestBuffer()
        val orig2 = ByteArray(input2.remaining()).also { input2.slice().get(it) }
        eq.queueInput(input2)
        assertFalse("EQ boost should take effect immediately without configure()", orig2.contentEquals(drainBytes(eq)))

        // Return to Pure Direct bypass -> smoothly ramps dry over ~15ms then restores bit-exact output & clears state
        eq.bypass = true
        // Feed >15ms (1024 frames @ 44.1 kHz ~= 23ms) to complete anti-click wet->dry crossfade ramp
        val rampIn = makeStereoTestBuffer(frames = 1024)
        eq.queueInput(rampIn)
        drainBytes(eq)
        val input3 = makeStereoTestBuffer()
        val expected3 = ByteArray(input3.remaining()).also { input3.slice().get(it) }
        eq.queueInput(input3)
        assertArrayEquals(expected3, drainBytes(eq))

        val rg = ReplayGainAudioProcessor()
        // In offload / Dolby mode -> deactivates completely
        rg.forceOffloadBypass = true
        rg.pureDirectBypass = true
        rg.setLoudnessEnabled(true)
        rg.visualizerCaptureEnabled = true
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, rg.configure(fmt))
        assertFalse(rg.isActive)

        // In PCM Pure Direct -> stays active, bit-exact when visualizer capture is OFF
        rg.forceOffloadBypass = false
        rg.pureDirectBypass = true
        rg.visualizerCaptureEnabled = false
        assertEquals(fmt, rg.configure(fmt))
        assertTrue(rg.isActive)
        val rgIn1 = makeStereoTestBuffer()
        val rgExp1 = ByteArray(rgIn1.remaining()).also { rgIn1.slice().get(it) }
        rg.queueInput(rgIn1)
        assertArrayEquals(rgExp1, drainBytes(rg))

        // Mid-stream: disable Pure Direct, enable Loudness + balance + mono WITHOUT re-calling configure()
        rg.pureDirectBypass = false
        rg.setLoudnessEnabled(true)
        rg.setTrackLoudness(-6.0f, 0.9f)
        rg.setBalance(-0.6f)
        rg.monoDownmix = true
        val rgIn2 = makeStereoTestBuffer(frames = 512)
        val rgOrig2 = ByteArray(rgIn2.remaining()).also { rgIn2.slice().get(it) }
        rg.queueInput(rgIn2)
        assertFalse("ReplayGain/Balance/Mono must take effect immediately without configure()", rgOrig2.contentEquals(drainBytes(rg)))
    }

    @Test
    fun buildDolbyBitstreamUrl_contains48kHzAc3ProfileAndSessionPerTrack() {
        val hlsUrl = PlexRepository.buildDolbyBitstreamUrl(
            serverBaseUrl = "http://192.168.1.10:32400/",
            serverToken = "tok-xyz",
            clientId = "amptv-123",
            trackRatingKey = "555",
            format = DolbyStreamFormat.HLS_TS,
        )
        assertTrue(hlsUrl.contains("/music/:/transcode/universal/start.m3u8?"))
        assertTrue(hlsUrl.contains("protocol=hls"))
        assertTrue(hlsUrl.contains("fastSeek=1"))
        assertTrue(hlsUrl.contains("hasMDE=1"))
        assertTrue(hlsUrl.contains("audioCodec=ac3"))
        assertTrue(hlsUrl.contains("musicBitrate=640"))
        assertTrue(hlsUrl.contains("audioBitrate=640"))
        assertTrue(hlsUrl.contains("audioSampleRate=48000"))
        assertTrue(hlsUrl.contains("X-Plex-Client-Profile-Extra="))
        assertTrue(hlsUrl.contains("X-Plex-Session-Identifier=amptv-123-555"))
        assertTrue(hlsUrl.contains("X-Plex-Token=tok-xyz"))

        val mkvUrl = PlexRepository.buildDolbyBitstreamUrl(
            serverBaseUrl = "http://192.168.1.10:32400/",
            serverToken = "tok-xyz",
            clientId = "amptv-123",
            trackRatingKey = "555",
            format = DolbyStreamFormat.HTTP_MKV,
            offsetSeconds = 45,
        )
        assertTrue(mkvUrl.contains("/music/:/transcode/universal/start.mkv?"))
        assertTrue(mkvUrl.contains("protocol=http"))
        assertTrue(mkvUrl.contains("offset=45"))
        assertTrue(mkvUrl.contains("audioCodec=ac3"))

        val rawAc3Url = PlexRepository.buildDolbyBitstreamUrl(
            serverBaseUrl = "http://192.168.1.10:32400/",
            serverToken = "tok-xyz",
            clientId = "amptv-123",
            trackRatingKey = "555",
            format = DolbyStreamFormat.HTTP_AC3,
        )
        assertTrue(rawAc3Url.contains("/music/:/transcode/universal/start.ac3?"))
        assertTrue(rawAc3Url.contains("audioSampleRate=48000"))
    }

    @Test
    fun silentAnalysisAudioSink_pacesPcmAndPublishesSpectrumWithOffset() {
        var masterPosUs = 5_000_000L
        var masterPlaying = false
        val sink = SilentAnalysisAudioSink(
            masterPositionUsProvider = { masterPosUs },
            masterPlayingProvider = { masterPlaying },
        )

        val pcm16 = Format.Builder()
            .setSampleRate(44100)
            .setChannelCount(2)
            .setPcmEncoding(C.ENCODING_PCM_16BIT)
            .build()
        val pcm24 = Format.Builder()
            .setSampleRate(96000)
            .setChannelCount(2)
            .setPcmEncoding(C.ENCODING_PCM_24BIT)
            .build()
        val pcm32 = Format.Builder()
            .setSampleRate(48000)
            .setChannelCount(2)
            .setPcmEncoding(C.ENCODING_PCM_32BIT)
            .build()
        val pcmFloat = Format.Builder()
            .setSampleRate(48000)
            .setChannelCount(2)
            .setPcmEncoding(C.ENCODING_PCM_FLOAT)
            .build()
        val ac3 = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_AC3)
            .setSampleRate(48000)
            .setChannelCount(2)
            .build()
        val flac = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_FLAC)
            .setSampleRate(44100)
            .setChannelCount(2)
            .build()

        assertTrue(sink.supportsFormat(pcm16))
        assertTrue(sink.supportsFormat(pcm24))
        assertTrue(sink.supportsFormat(pcm32))
        assertTrue(sink.supportsFormat(pcmFloat))
        assertFalse(sink.supportsFormat(ac3))
        assertFalse(sink.supportsFormat(flac))
        assertEquals(AudioOffloadSupport.DEFAULT_UNSUPPORTED, sink.getFormatOffloadSupport(pcm16))

        sink.configure(pcm16, 0, null)
        val streamOffsetUs = 1_000_000_000_000L
        sink.setOutputStreamOffsetUs(streamOffsetUs)

        fun makeSinePcmBuffer(): ByteBuffer {
            val frames = 512
            val buf = ByteBuffer.allocateDirect(frames * 2 * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until frames) {
                val sample = (sin(2.0 * PI * 1000.0 * i / 44100.0) * 20000.0).toInt().toShort()
                buf.putShort(sample)
                buf.putShort(sample)
            }
            buf.flip()
            return buf
        }

        // Paused -> refuses buffer
        sink.play()
        AudioSpectrumBus.reset()
        val pausedBuf = makeSinePcmBuffer()
        assertFalse(sink.handleBuffer(pausedBuf, streamOffsetUs + masterPosUs, 1))

        // Playing, but buffer is 350ms ahead (beyond 250ms lookahead window) -> refuses buffer
        masterPlaying = true
        val aheadBuf = makeSinePcmBuffer()
        assertFalse(sink.handleBuffer(aheadBuf, streamOffsetUs + masterPosUs + 350_000L, 1))

        // Buffer is 500ms behind -> consumes buffer without publishing stale FFT
        AudioSpectrumBus.reset()
        val behindBuf = makeSinePcmBuffer()
        assertTrue(sink.handleBuffer(behindBuf, streamOffsetUs + masterPosUs - 500_000L, 1))
        assertFalse(behindBuf.hasRemaining())
        assertEquals(0f, AudioSpectrumBus.read().energy, 0.0001f)

        // In-window -> processes buffer into timestamped queue and publishes non-zero VU & spectrum energy
        AudioSpectrumBus.clearTimedQueue()
        AudioSpectrumBus.offloadClockUsProvider = { masterPosUs }
        AudioSpectrumBus.offloadTimedMode = true
        try {
            val syncBuf = makeSinePcmBuffer()
            val syncBuf2 = makeSinePcmBuffer()
            assertTrue(sink.handleBuffer(syncBuf, streamOffsetUs + masterPosUs, 1))
            assertFalse(syncBuf.hasRemaining())
            sink.handleBuffer(syncBuf2, streamOffsetUs + masterPosUs + 11_609L, 1)
            val deadline = System.currentTimeMillis() + 600L
            val visual = com.amptv.plex.audio.AudioVisualFrame()
            while (visual.energy <= 0.01f && System.currentTimeMillis() < deadline) {
                AudioSpectrumBus.sampleInto(visual)
                if (visual.energy <= 0.01f) Thread.sleep(10L)
            }
            assertTrue("Expected leftVu > 0", visual.leftVu > 0.01f)
            assertTrue("Expected rightVu > 0", visual.rightVu > 0.01f)
            assertTrue("Expected energy > 0", visual.energy > 0.01f)
        } finally {
            AudioSpectrumBus.offloadTimedMode = false
            AudioSpectrumBus.offloadClockUsProvider = null
            AudioSpectrumBus.reset()
            sink.release()
        }
    }
}
