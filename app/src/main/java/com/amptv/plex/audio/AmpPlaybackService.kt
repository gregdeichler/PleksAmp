package com.amptv.plex.audio

import android.content.Context
import android.media.AudioAttributes as AndroidAudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioCapabilitiesReceiver
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.audio.DefaultAudioTrackProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.amptv.plex.AmpTvApplication
import com.amptv.plex.data.local.AudioOutputMode
import com.amptv.plex.data.local.CrossfadeOption
import com.amptv.plex.data.local.EqPreset
import com.amptv.plex.data.local.VisualizerMode
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class AmpPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private lateinit var player: ExoPlayer
    private lateinit var offloadVisualizerEngine: OffloadVisualizerEngine
    private var audioCapabilitiesReceiver: AudioCapabilitiesReceiver? = null
    private val eqProcessor = BiquadEqAudioProcessor()
    private val replayGainProcessor = ReplayGainAudioProcessor()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var loudnessSettingEnabled: Boolean = false

    @Volatile
    private var pureDirectSettingEnabled: Boolean = true

    @Volatile
    private var audioOutputMode: AudioOutputMode = AudioOutputMode.PCM_DIRECT

    @Volatile
    private var wantVisualizers: Boolean = false

    private data class AudioSettingsSnapshot(
        val loudnessLevelingEnabled: Boolean,
        val pureDirectEnabled: Boolean,
        val visualizerMode: VisualizerMode,
        val audioOutputMode: AudioOutputMode,
        val replayGainPreampDb: Float,
        val stereoBalance: Float,
        val monoDownmixEnabled: Boolean,
        val eqPreset: EqPreset,
        val activeEqBandsDb: List<Float>,
        val crossfadeOption: CrossfadeOption,
        val syncAvrOffsetMs: Int,
    )

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val app = application as AmpTvApplication

        val ffmpegReady = runCatching { FfmpegLibrary.isAvailable() }.getOrDefault(false)
        Log.i("PleksAmp", "Audio service init: FfmpegLibrary.isAvailable=$ffmpegReady")
        AudioSpectrumBus.publishTelemetry { it.copy(ffmpegAvailable = ffmpegReady) }

        val bufferSizeProvider = DefaultAudioTrackBufferSizeProvider.Builder()
            .setMinPcmBufferDurationUs(1_000_000)      // 1.0s min PCM buffer (4x default)
            .setMaxPcmBufferDurationUs(2_000_000)      // 2.0s max PCM buffer
            .setPcmBufferMultiplicationFactor(8)
            .setPassthroughBufferDurationUs(1_000_000) // 1.0s passthrough buffer
            .setAc3BufferMultiplicationFactor(4)
            .build()

        val audioTrackProvider = object : DefaultAudioTrackProvider() {
            override fun customizeAudioTrackBuilder(audioTrackBuilder: AudioTrack.Builder): AudioTrack.Builder {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioOutputMode == AudioOutputMode.PCM_DIRECT) {
                    audioTrackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_POWER_SAVING)
                }
                return audioTrackBuilder
            }
        }

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(eqProcessor, replayGainProcessor))
                    .setAudioTrackBufferSizeProvider(bufferSizeProvider)
                    .setAudioTrackProvider(audioTrackProvider)
                    // Keep 16-bit safe integer PCM output for 32-bit Broadcom / Google TV HAL compatibility
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setSpatializationBehavior(C.SPATIALIZATION_BEHAVIOR_NEVER)
            .build()

        val dataSourceFactory = OkHttpDataSource.Factory(app.streamOkHttpClient)
        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(dataSourceFactory)
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(6))

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                60_000,
                180_000,
                1_500,
                3_000,
            )
            .setBackBuffer(15_000, false)
            .setTargetBufferBytes(48 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        offloadVisualizerEngine = OffloadVisualizerEngine(
            context = this,
            baseStreamClient = app.streamOkHttpClient,
            mainPlayer = player,
            scope = serviceScope,
        )

        val capReceiver = AudioCapabilitiesReceiver(
            this,
            AudioCapabilitiesReceiver.Listener { caps -> updateAudioCapabilities(caps) },
            audioAttributes,
            null,
        )
        audioCapabilitiesReceiver = capReceiver
        updateAudioCapabilities(capReceiver.register())

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                AudioSpectrumBus.publishTelemetry { it.copy(decoderName = "", outputModeWarning = null) }
                applyReplayGainFor(mediaItem)
                offloadVisualizerEngine.onMainPlayerMediaChanged()
            }

            override fun onTracksChanged(tracks: Tracks) {
                applyReplayGainFor(player.currentMediaItem)
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                applyReplayGainFor(player.currentMediaItem)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                offloadVisualizerEngine.onMainPlayerStateChanged()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                offloadVisualizerEngine.onMainPlayerStateChanged()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
                    offloadVisualizerEngine.onMainPlayerSeek(newPosition.positionMs)
                }
            }
        })

        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioTrackInitialized(
                eventTime: AnalyticsListener.EventTime,
                audioTrackConfig: AudioSink.AudioTrackConfig,
            ) {
                val isBitstream = audioTrackConfig.encoding == C.ENCODING_AC3 ||
                    audioTrackConfig.encoding == C.ENCODING_E_AC3 ||
                    audioTrackConfig.encoding == C.ENCODING_E_AC3_JOC ||
                    audioTrackConfig.encoding == C.ENCODING_DTS ||
                    audioTrackConfig.encoding == C.ENCODING_DTS_HD ||
                    audioTrackConfig.encoding == C.ENCODING_DOLBY_TRUEHD
                val encLabel = when (audioTrackConfig.encoding) {
                    C.ENCODING_AC3 -> "Dolby Digital AC-3 Bitstream"
                    C.ENCODING_E_AC3, C.ENCODING_E_AC3_JOC -> "Dolby Digital+ E-AC-3 Bitstream"
                    C.ENCODING_DTS, C.ENCODING_DTS_HD -> "DTS Bitstream"
                    C.ENCODING_DOLBY_TRUEHD -> "Dolby TrueHD Bitstream"
                    C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> "PCM 24-bit"
                    C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> "PCM 32-bit"
                    C.ENCODING_PCM_FLOAT -> "PCM Float"
                    C.ENCODING_PCM_16BIT -> "PCM 16-bit"
                    else -> "Encoded Audio (${audioTrackConfig.encoding})"
                }
                val rateKhz = if (audioTrackConfig.sampleRate > 0) {
                    if (audioTrackConfig.sampleRate % 1000 == 0) "${audioTrackConfig.sampleRate / 1000}kHz"
                    else String.format("%.1fkHz", audioTrackConfig.sampleRate / 1000f)
                } else ""
                val baseLabel = if (audioTrackConfig.offload) "HW Offload • $encLabel" else encLabel
                val finalLabel = if (rateKhz.isNotBlank()) "$baseLabel • $rateKhz" else baseLabel
                val curMode = audioOutputMode
                val telemNow = AudioSpectrumBus.telemetry.value
                val warning = when {
                    curMode == AudioOutputMode.DOLBY_BITSTREAM && !isBitstream -> {
                        if (!telemNow.hdmiAc3Supported) {
                            "TV/Android Surround Sound isn't advertising Dolby Digital AC-3 — outputting PCM. Enable Dolby Digital in Android TV Display & Sound settings."
                        } else {
                            "Dolby AC-3 stream fell back to PCM."
                        }
                    }
                    curMode == AudioOutputMode.HW_OFFLOAD && !audioTrackConfig.offload -> {
                        "Current track codec cannot use Android TV Hardware Offload — outputting PCM (only compressed codecs like MP3/AAC offload on Android TV)."
                    }
                    else -> null
                }
                Log.i(
                    "PleksAmp",
                    "AudioTrack initialized: encoding=${audioTrackConfig.encoding}, offload=${audioTrackConfig.offload}, rate=${audioTrackConfig.sampleRate}, warning=$warning"
                )
                AudioSpectrumBus.publishTelemetry {
                    it.copy(
                        audioTrackOutputLabel = finalLabel,
                        audioTrackEncoding = audioTrackConfig.encoding,
                        audioTrackOffload = audioTrackConfig.offload,
                        audioTrackSampleRateHz = audioTrackConfig.sampleRate,
                        isActualBitstream = isBitstream,
                        isActualOffload = audioTrackConfig.offload,
                        decoderName = if (isBitstream) "Bitstream Passthrough" else it.decoderName,
                        outputModeWarning = warning,
                    )
                }
            }

            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                Log.i("PleksAmp", "Audio decoder initialized: $decoderName (${initializationDurationMs}ms)")
                AudioSpectrumBus.publishTelemetry { it.copy(decoderName = decoderName) }
            }

            override fun onAudioInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
            ) {
                val pcmLabel = when (format.pcmEncoding) {
                    C.ENCODING_PCM_24BIT -> "24-bit PCM"
                    C.ENCODING_PCM_32BIT -> "32-bit PCM"
                    C.ENCODING_PCM_FLOAT -> "Float32 PCM"
                    else -> "16-bit PCM"
                }
                Log.i(
                    "PleksAmp",
                    "Audio input format: mime=${format.sampleMimeType}, rate=${format.sampleRate}, ch=${format.channelCount}, pcm=$pcmLabel"
                )
                val hwDirect = if (Build.VERSION.SDK_INT >= 33) {
                    runCatching {
                        val enc = when (format.pcmEncoding) {
                            C.ENCODING_PCM_24BIT -> AudioFormat.ENCODING_PCM_24BIT_PACKED
                            C.ENCODING_PCM_32BIT -> AudioFormat.ENCODING_PCM_32BIT
                            else -> AudioFormat.ENCODING_PCM_16BIT
                        }
                        val chMask = if (format.channelCount == 1) {
                            AudioFormat.CHANNEL_OUT_MONO
                        } else {
                            AudioFormat.CHANNEL_OUT_STEREO
                        }
                        val fmt = AudioFormat.Builder()
                            .setEncoding(enc)
                            .setSampleRate(format.sampleRate.coerceAtLeast(44100))
                            .setChannelMask(chMask)
                            .build()
                        val attr = AndroidAudioAttributes.Builder()
                            .setUsage(AndroidAudioAttributes.USAGE_MEDIA)
                            .setContentType(AndroidAudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                        AudioManager.getDirectPlaybackSupport(fmt, attr) != AudioManager.DIRECT_PLAYBACK_NOT_SUPPORTED
                    }.getOrDefault(false)
                } else false
                AudioSpectrumBus.publishTelemetry {
                    it.copy(
                        mimeType = format.sampleMimeType.orEmpty(),
                        sampleRateHz = format.sampleRate.coerceAtLeast(0),
                        channelCount = format.channelCount.coerceAtLeast(0),
                        pcmEncodingLabel = pcmLabel,
                        hardwareDirectSupported = hwDirect,
                    )
                }
            }

            override fun onAudioUnderrun(
                eventTime: AnalyticsListener.EventTime,
                bufferSize: Int,
                bufferSizeMs: Long,
                elapsedSinceLastFeedMs: Long,
            ) {
                Log.w(
                    "PleksAmp",
                    "AudioTrack underrun: bufSize=$bufferSize (${bufferSizeMs}ms), elapsedSinceFeed=${elapsedSinceLastFeedMs}ms"
                )
                AudioSpectrumBus.publishTelemetry { it.copy(audioUnderrunCount = it.audioUnderrunCount + 1) }
            }

            override fun onAudioSinkError(
                eventTime: AnalyticsListener.EventTime,
                audioSinkError: Exception,
            ) {
                Log.w("PleksAmp", "AudioSink error: ${audioSinkError.message}", audioSinkError)
            }
        })

        serviceScope.launch {
            app.authStore.sessionFlow
                .map { session ->
                    AudioSettingsSnapshot(
                        loudnessLevelingEnabled = session.loudnessLevelingEnabled,
                        pureDirectEnabled = session.pureDirectEnabled,
                        visualizerMode = session.visualizerMode,
                        audioOutputMode = session.audioOutputMode,
                        replayGainPreampDb = session.replayGainPreampDb,
                        stereoBalance = session.stereoBalance,
                        monoDownmixEnabled = session.monoDownmixEnabled,
                        eqPreset = session.eqPreset,
                        activeEqBandsDb = session.activeEqBandsDb,
                        crossfadeOption = session.crossfadeOption,
                        syncAvrOffsetMs = session.syncAvrOffsetMs,
                    )
                }
                .distinctUntilChanged()
                .collect { s ->
                    loudnessSettingEnabled = s.loudnessLevelingEnabled
                    pureDirectSettingEnabled = s.pureDirectEnabled
                    wantVisualizers = s.visualizerMode.needsFullSpectrum
                    AudioSpectrumBus.avrSyncOffsetUs = s.syncAvrOffsetMs * 1_000L
                    val nonPcm = s.audioOutputMode != AudioOutputMode.PCM_DIRECT
                    val effectiveBypass = pureDirectSettingEnabled || nonPcm
                    applyOutputMode(s.audioOutputMode)
                    replayGainProcessor.setPreampDb(s.replayGainPreampDb)
                    replayGainProcessor.setBalance(s.stereoBalance)
                    replayGainProcessor.monoDownmix = s.monoDownmixEnabled
                    eqProcessor.lateNightDrc = s.eqPreset.lateNightDrc
                    eqProcessor.setBands(s.activeEqBandsDb)
                    if (effectiveBypass) {
                        val params = player.playbackParameters
                        if (kotlin.math.abs(params.speed - 1.0f) > 0.005f || kotlin.math.abs(params.pitch - 1.0f) > 0.005f) {
                            player.setPlaybackParameters(PlaybackParameters(1.0f, 1.0f))
                        }
                    }
                    AudioSpectrumBus.publishTelemetry {
                        it.copy(
                            pureDirectActive = effectiveBypass,
                            eqLabel = if (nonPcm) {
                                "Bypassed (${s.audioOutputMode.shortLabel})"
                            } else if (pureDirectSettingEnabled) {
                                "Bypassed (Pure Direct)"
                            } else {
                                s.eqPreset.label
                            },
                            preampDb = if (effectiveBypass) 0f else s.replayGainPreampDb,
                            stereoBalance = if (effectiveBypass) 0f else s.stereoBalance,
                            monoDownmix = if (effectiveBypass) false else s.monoDownmixEnabled,
                            crossfadeLabel = when {
                                nonPcm -> "Off (${s.audioOutputMode.shortLabel})"
                                pureDirectSettingEnabled -> "Off (Pure Direct)"
                                else -> s.crossfadeOption.label
                            },
                        )
                    }
                }
        }

        val sessionCallback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
            ): MediaSession.ConnectionResult {
                val base = super.onConnect(session, controller)
                val cmds = base.availableSessionCommands.buildUpon()
                    .add(SessionCommand(CMD_SYNC_OUTPUT_MODE, Bundle.EMPTY))
                    .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(cmds)
                    .setAvailablePlayerCommands(base.availablePlayerCommands)
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle,
            ): ListenableFuture<SessionResult> {
                if (customCommand.customAction == CMD_SYNC_OUTPUT_MODE) {
                    val modeName = args.getString(EXTRA_OUTPUT_MODE)
                    val mode = modeName?.let { runCatching { AudioOutputMode.valueOf(it) }.getOrNull() }
                    if (mode != null) {
                        applyOutputMode(mode)
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                return super.onCustomCommand(session, controller, customCommand, args)
            }
        }

        mediaSession = MediaSession.Builder(this, player)
            .setCallback(sessionCallback)
            .build()
    }

    private fun updateAudioCapabilities(capabilities: AudioCapabilities) {
        val ac3 = capabilities.supportsEncoding(C.ENCODING_AC3)
        val eac3 = capabilities.supportsEncoding(C.ENCODING_E_AC3) ||
            capabilities.supportsEncoding(C.ENCODING_E_AC3_JOC)
        val dts = capabilities.supportsEncoding(C.ENCODING_DTS) ||
            capabilities.supportsEncoding(C.ENCODING_DTS_HD)
        val maxCh = capabilities.maxChannelCount
        Log.i("PleksAmp", "HDMI AudioCapabilities: ac3=$ac3, eac3=$eac3, dts=$dts, maxCh=$maxCh")
        AudioSpectrumBus.publishTelemetry {
            it.copy(
                hdmiAc3Supported = ac3,
                hdmiEac3Supported = eac3,
                hdmiDtsSupported = dts,
                hdmiMaxChannels = maxCh,
            )
        }
    }

    private fun applyOutputMode(mode: AudioOutputMode) {
        audioOutputMode = mode
        val nonPcm = mode != AudioOutputMode.PCM_DIRECT
        val effectiveBypass = pureDirectSettingEnabled || nonPcm
        eqProcessor.forceOffloadBypass = nonPcm
        eqProcessor.bypass = effectiveBypass
        replayGainProcessor.forceOffloadBypass = nonPcm
        replayGainProcessor.pureDirectBypass = effectiveBypass
        replayGainProcessor.setLoudnessEnabled(loudnessSettingEnabled && !effectiveBypass)
        // Always allow non-destructive PCM tap in PCM_DIRECT so Living Backdrop, Turntable pilot lamp,
        // MiniEqualizerBars, and Daydream remain authentically live (bit-exact byte copy preserved!).
        replayGainProcessor.visualizerCaptureEnabled = !nonPcm
        offloadVisualizerEngine.setActive(nonPcm && wantVisualizers)

        // Enable Android AudioOffload ONLY in HW_OFFLOAD mode so DOLBY_BITSTREAM uses OUTPUT_MODE_PASSTHROUGH cleanly.
        val desiredOffload = if (mode == AudioOutputMode.HW_OFFLOAD) {
            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
        } else {
            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
        }
        if (player.trackSelectionParameters.audioOffloadPreferences.audioOffloadMode != desiredOffload) {
            val offloadPrefs = TrackSelectionParameters.AudioOffloadPreferences.Builder()
                .setAudioOffloadMode(desiredOffload)
                .setIsGaplessSupportRequired(false)
                .setIsSpeedChangeSupportRequired(false)
                .build()
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setAudioOffloadPreferences(offloadPrefs)
                .build()
        }
    }

    private fun applyReplayGainFor(mediaItem: MediaItem?) {
        val extras: Bundle? = mediaItem?.mediaMetadata?.extras
        val nonPcm = audioOutputMode != AudioOutputMode.PCM_DIRECT
        val effectiveBypass = pureDirectSettingEnabled || nonPcm
        val gainDb = if (extras?.containsKey(EXTRA_GAIN_DB) == true) extras.getFloat(EXTRA_GAIN_DB) else null
        val peak = if (extras?.containsKey(EXTRA_PEAK) == true) extras.getFloat(EXTRA_PEAK) else null
        replayGainProcessor.forceOffloadBypass = nonPcm
        replayGainProcessor.pureDirectBypass = effectiveBypass
        replayGainProcessor.setLoudnessEnabled(loudnessSettingEnabled && !effectiveBypass)
        replayGainProcessor.setTrackLoudness(gainDb, peak)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        serviceScope.cancel()
        runCatching { audioCapabilitiesReceiver?.unregister() }
        audioCapabilitiesReceiver = null
        if (::offloadVisualizerEngine.isInitialized) {
            offloadVisualizerEngine.release()
        }
        replayGainProcessor.releaseAnalyzer()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RATING_KEY = "rating_key"
        const val EXTRA_KEY = "plex_key"
        const val EXTRA_AUDIO_BADGE = "audio_badge"
        const val EXTRA_ALBUM_YEAR = "album_year"
        const val EXTRA_GAIN_DB = "gain_db"
        const val EXTRA_PEAK = "peak"
        const val EXTRA_LOUDNESS_ENABLED = "loudness_enabled"
        const val EXTRA_DIRECT_URI = "direct_uri"
        const val CMD_SYNC_OUTPUT_MODE = "com.amptv.plex.SYNC_OUTPUT_MODE"
        const val EXTRA_OUTPUT_MODE = "output_mode"
    }
}
