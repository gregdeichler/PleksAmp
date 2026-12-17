package com.amptv.plex.audio

import android.content.Context
import android.media.AudioAttributes as AndroidAudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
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
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.amptv.plex.AmpTvApplication
import com.amptv.plex.data.local.AudioOutputMode
import com.amptv.plex.data.local.VisualizerMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AmpPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private lateinit var player: ExoPlayer
    private lateinit var offloadVisualizerEngine: OffloadVisualizerEngine
    private val eqProcessor = BiquadEqAudioProcessor()
    private val replayGainProcessor = ReplayGainAudioProcessor()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var loudnessSettingEnabled: Boolean = true

    @Volatile
    private var pureDirectSettingEnabled: Boolean = false

    @Volatile
    private var audioOutputMode: AudioOutputMode = AudioOutputMode.PCM_DIRECT

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val app = application as AmpTvApplication

        val ffmpegReady = runCatching { FfmpegLibrary.isAvailable() }.getOrDefault(false)
        Log.i("PleksAmp", "Audio service init: FfmpegLibrary.isAvailable=$ffmpegReady")
        AudioSpectrumBus.publishTelemetry { it.copy(ffmpegAvailable = ffmpegReady) }

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(eqProcessor, replayGainProcessor))
                    // Keep 16/24-bit integer PCM output for 32-bit Broadcom / Google TV HAL compatibility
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

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                30_000,
                60_000,
                1_500,
                3_000,
            )
            .setTargetBufferBytes(24 * 1024 * 1024)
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
            mediaSourceFactory = mediaSourceFactory,
            mainPlayer = player,
            scope = serviceScope,
        )

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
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
                val finalLabel = if (audioTrackConfig.offload) "HW Offload • $encLabel" else encLabel
                Log.i(
                    "PleksAmp",
                    "AudioTrack initialized: encoding=${audioTrackConfig.encoding}, offload=${audioTrackConfig.offload}, rate=${audioTrackConfig.sampleRate}"
                )
                AudioSpectrumBus.publishTelemetry { it.copy(audioTrackOutputLabel = finalLabel) }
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
        })

        serviceScope.launch {
            app.authStore.sessionFlow.collect { session ->
                loudnessSettingEnabled = session.loudnessLevelingEnabled
                pureDirectSettingEnabled = session.pureDirectEnabled
                val outputModeChanged = audioOutputMode != session.audioOutputMode
                audioOutputMode = session.audioOutputMode
                val nonPcm = audioOutputMode != AudioOutputMode.PCM_DIRECT
                val effectiveBypass = pureDirectSettingEnabled || nonPcm
                val wantVisualizers = session.visualizerMode == VisualizerMode.VU_METERS ||
                    session.visualizerMode == VisualizerMode.SPECTRUM ||
                    session.visualizerMode == VisualizerMode.WAVEFORM
                val vizCapture = !nonPcm && wantVisualizers
                replayGainProcessor.enabled = loudnessSettingEnabled && !effectiveBypass
                replayGainProcessor.forceOffloadBypass = nonPcm
                replayGainProcessor.pureDirectBypass = effectiveBypass
                replayGainProcessor.visualizerCaptureEnabled = vizCapture
                replayGainProcessor.setPreampDb(session.replayGainPreampDb)
                replayGainProcessor.setBalance(session.stereoBalance)
                replayGainProcessor.monoDownmix = session.monoDownmixEnabled
                eqProcessor.bypass = effectiveBypass
                eqProcessor.lateNightDrc = session.eqPreset.lateNightDrc
                eqProcessor.setBands(session.activeEqBandsDb)
                offloadVisualizerEngine.setActive(nonPcm && wantVisualizers)
                if (effectiveBypass) {
                    if (!wantVisualizers) {
                        AudioSpectrumBus.reset()
                    }
                    val params = player.playbackParameters
                    if (kotlin.math.abs(params.speed - 1.0f) > 0.005f || kotlin.math.abs(params.pitch - 1.0f) > 0.005f) {
                        player.setPlaybackParameters(PlaybackParameters(1.0f, 1.0f))
                    }
                }
                if (outputModeChanged || player.trackSelectionParameters.audioOffloadPreferences.audioOffloadMode != (
                        if (nonPcm) TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
                        else TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
                        )
                ) {
                    val offloadPrefs = TrackSelectionParameters.AudioOffloadPreferences.Builder()
                        .setAudioOffloadMode(
                            if (nonPcm) TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
                            else TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
                        )
                        .setIsGaplessSupportRequired(false)
                        .setIsSpeedChangeSupportRequired(false)
                        .build()
                    player.trackSelectionParameters = player.trackSelectionParameters
                        .buildUpon()
                        .setAudioOffloadPreferences(offloadPrefs)
                        .build()
                }
                AudioSpectrumBus.publishTelemetry {
                    it.copy(
                        pureDirectActive = effectiveBypass,
                        eqLabel = if (nonPcm) {
                            "Bypassed (${audioOutputMode.shortLabel})"
                        } else if (pureDirectSettingEnabled) {
                            "Bypassed (Pure Direct)"
                        } else {
                            session.eqPreset.label
                        },
                        preampDb = if (effectiveBypass) 0f else session.replayGainPreampDb,
                        stereoBalance = if (effectiveBypass) 0f else session.stereoBalance,
                        monoDownmix = if (effectiveBypass) false else session.monoDownmixEnabled,
                        crossfadeLabel = if (effectiveBypass) "Off (Pure Direct)" else session.crossfadeOption.label,
                    )
                }
            }
        }

        mediaSession = MediaSession.Builder(this, player).build()
    }

    private fun applyReplayGainFor(mediaItem: MediaItem?) {
        val extras: Bundle? = mediaItem?.mediaMetadata?.extras
        val itemEnabled = extras?.getBoolean(EXTRA_LOUDNESS_ENABLED, loudnessSettingEnabled) ?: loudnessSettingEnabled
        val nonPcm = audioOutputMode != AudioOutputMode.PCM_DIRECT
        val effectiveBypass = pureDirectSettingEnabled || nonPcm
        val gainDb = if (extras?.containsKey(EXTRA_GAIN_DB) == true) extras.getFloat(EXTRA_GAIN_DB) else null
        val peak = if (extras?.containsKey(EXTRA_PEAK) == true) extras.getFloat(EXTRA_PEAK) else null
        replayGainProcessor.enabled = loudnessSettingEnabled && itemEnabled && !effectiveBypass
        replayGainProcessor.forceOffloadBypass = nonPcm
        replayGainProcessor.pureDirectBypass = effectiveBypass
        replayGainProcessor.setTrackLoudness(gainDb, peak)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        serviceScope.cancel()
        if (::offloadVisualizerEngine.isInitialized) {
            offloadVisualizerEngine.release()
        }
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
    }
}
