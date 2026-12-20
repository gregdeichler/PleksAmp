package com.amptv.plex.audio

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Silent, zero-AudioTrack Media3 AudioSink for analyzing audio in Hardware Offload / Dolby
 * Bitstream modes without opening an Android AudioTrack, touching AudioFlinger, or emitting sound.
 *
 * Uses a 250ms lookahead window pushing decoded PCM + presentation timestamps into a dedicated
 * timed-mode [PcmAnalysisWorker], populating [AudioSpectrumBus]'s timestamped ring queue for
 * jitter-free 60 fps interpolation synchronized to the real speaker clock.
 */
@OptIn(UnstableApi::class)
class SilentAnalysisAudioSink(
    private val masterPositionUsProvider: () -> Long,
    private val masterPlayingProvider: () -> Boolean,
    private val analyzer: ReplayGainAudioProcessor = ReplayGainAudioProcessor(timedMode = true),
) : AudioSink {

    private var listener: AudioSink.Listener? = null
    private var playing: Boolean = false
    private var handledEndOfStream: Boolean = false
    private var hasProcessedBuffer: Boolean = false
    private var outputStreamOffsetUs: Long = 0L
    private var playbackParameters: PlaybackParameters = PlaybackParameters.DEFAULT
    private var skipSilenceEnabled: Boolean = false
    private var audioAttributes: AudioAttributes = AudioAttributes.DEFAULT
    private var configuredFormat: AudioProcessor.AudioFormat = AudioProcessor.AudioFormat.NOT_SET

    init {
        analyzer.enabled = false
        analyzer.pureDirectBypass = true
        analyzer.forceOffloadBypass = false
        analyzer.visualizerCaptureEnabled = true
    }

    override fun setListener(listener: AudioSink.Listener) {
        this.listener = listener
    }

    override fun supportsFormat(format: Format): Boolean =
        isSupportedLinearPcm(format.pcmEncoding) &&
            (format.sampleMimeType == null || format.sampleMimeType == MimeTypes.AUDIO_RAW)

    override fun getFormatSupport(format: Format): Int =
        if (supportsFormat(format)) AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
        else AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun getFormatOffloadSupport(format: Format): AudioOffloadSupport =
        AudioOffloadSupport.DEFAULT_UNSUPPORTED

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        if (!hasProcessedBuffer) return AudioSink.CURRENT_POSITION_NOT_SET
        return outputStreamOffsetUs + masterPositionUsProvider()
    }

    override fun configure(
        inputFormat: Format,
        specifiedBufferSize: Int,
        outputChannels: IntArray?,
    ) {
        val encoding = inputFormat.pcmEncoding
        if (!isSupportedLinearPcm(encoding)) {
            throw AudioSink.ConfigurationException("Unsupported PCM encoding: $encoding", inputFormat)
        }
        val audioFormat = AudioProcessor.AudioFormat(
            inputFormat.sampleRate.coerceAtLeast(8000),
            inputFormat.channelCount.coerceAtLeast(1),
            encoding,
        )
        configuredFormat = try {
            analyzer.configure(audioFormat)
        } catch (e: AudioProcessor.UnhandledAudioFormatException) {
            throw AudioSink.ConfigurationException(e, inputFormat)
        }
        analyzer.flush()
        handledEndOfStream = false
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        this.outputStreamOffsetUs = outputStreamOffsetUs
    }

    override fun play() {
        playing = true
    }

    override fun handleDiscontinuity() {
        listener?.onPositionDiscontinuity()
    }

    override fun handleBuffer(
        buffer: ByteBuffer,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int,
    ): Boolean {
        if (!buffer.hasRemaining()) return true
        if (!playing || !masterPlayingProvider()) return false

        val bufferMediaUs = presentationTimeUs - outputStreamOffsetUs
        val masterMediaUs = masterPositionUsProvider()

        // 250ms lookahead buffer feeds timestamped ring queue smoothly without tight 10ms polling
        if (bufferMediaUs > masterMediaUs + AHEAD_WINDOW_US) {
            return false
        }

        // Buffer fell behind after a seek/startup catch-up: discard without publishing stale FFT.
        if (bufferMediaUs < masterMediaUs - BEHIND_SKIP_US) {
            buffer.position(buffer.limit())
            hasProcessedBuffer = true
            return true
        }

        if (configuredFormat != AudioProcessor.AudioFormat.NOT_SET) {
            analyzer.setCapturePresentationTimeUs(bufferMediaUs.coerceAtLeast(0L))
            analyzer.queueInput(buffer)
            val out = analyzer.output
            if (out.hasRemaining()) {
                out.position(out.limit())
            }
        }
        if (buffer.hasRemaining()) {
            buffer.position(buffer.limit())
        }
        hasProcessedBuffer = true
        return true
    }

    override fun playToEndOfStream() {
        if (configuredFormat != AudioProcessor.AudioFormat.NOT_SET) {
            analyzer.queueEndOfStream()
            val out = analyzer.output
            if (out.hasRemaining()) {
                out.position(out.limit())
            }
        }
        handledEndOfStream = true
    }

    override fun isEnded(): Boolean = handledEndOfStream

    override fun hasPendingData(): Boolean = false

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        this.playbackParameters = playbackParameters
    }

    override fun getPlaybackParameters(): PlaybackParameters = playbackParameters

    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) {
        this.skipSilenceEnabled = skipSilenceEnabled
    }

    override fun getSkipSilenceEnabled(): Boolean = skipSilenceEnabled

    override fun setAudioAttributes(audioAttributes: AudioAttributes) {
        this.audioAttributes = audioAttributes
    }

    override fun getAudioAttributes(): AudioAttributes = audioAttributes

    override fun setAudioSessionId(audioSessionId: Int) = Unit

    override fun setAuxEffectInfo(auxEffectInfo: androidx.media3.common.AuxEffectInfo) = Unit

    override fun enableTunnelingV21() = Unit

    override fun disableTunneling() = Unit

    override fun setVolume(volume: Float) = Unit

    override fun pause() {
        playing = false
        AudioSpectrumBus.clearTimedQueue()
    }

    override fun flush() {
        handledEndOfStream = false
        hasProcessedBuffer = false
        analyzer.flush()
    }

    override fun reset() {
        playing = false
        handledEndOfStream = false
        hasProcessedBuffer = false
        outputStreamOffsetUs = 0L
        configuredFormat = AudioProcessor.AudioFormat.NOT_SET
        analyzer.reset()
    }

    override fun release() {
        reset()
        analyzer.releaseAnalyzer()
    }

    companion object {
        const val AHEAD_WINDOW_US = 250_000L
        const val BEHIND_SKIP_US = 300_000L

        fun isSupportedLinearPcm(encoding: Int): Boolean =
            encoding == C.ENCODING_PCM_16BIT ||
                encoding == C.ENCODING_PCM_24BIT ||
                encoding == C.ENCODING_PCM_32BIT ||
                encoding == C.ENCODING_PCM_FLOAT
    }
}

private data class ClockAnchor(
    val posMs: Long = 0L,
    val elapsedMs: Long = 0L,
    val playing: Boolean = false,
)

/**
 * Coordinates a lightweight, silent shadow ExoPlayer whenever audio output bypasses the Android
 * PCM AudioProcessor chain (Hardware Offload or Dolby Digital AC-3 bitstream) and the user has
 * enabled a full-spectrum visualizer mode.
 *
 * Uses an isolated OkHttpClient / ConnectionPool so shadow analysis never contends with or
 * causes socket eviction on the main lossless playback stream.
 */
@OptIn(UnstableApi::class)
class OffloadVisualizerEngine(
    private val context: Context,
    baseStreamClient: OkHttpClient,
    private val mainPlayer: ExoPlayer,
    private val scope: CoroutineScope,
) {
    private val isolatedOkHttpClient: OkHttpClient = baseStreamClient.newBuilder()
        .connectionPool(ConnectionPool(2, 60, TimeUnit.SECONDS))
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 4
                maxRequestsPerHost = 2
            }
        )
        .build()

    private val shadowMediaSourceFactory = DefaultMediaSourceFactory(context)
        .setDataSourceFactory(OkHttpDataSource.Factory(isolatedOkHttpClient))

    private var shadowPlayer: ExoPlayer? = null
    private var syncJob: Job? = null
    private var active: Boolean = false
    private var loadedUri: String? = null
    private var wasMainPlaying: Boolean = false

    @Volatile
    private var clockAnchor: ClockAnchor = ClockAnchor()

    private fun currentMasterPositionUs(): Long {
        val anchor = clockAnchor
        val elapsedDeltaMs = if (anchor.playing && anchor.elapsedMs > 0L) {
            (SystemClock.elapsedRealtime() - anchor.elapsedMs).coerceIn(0L, 650L)
        } else {
            0L
        }
        return (anchor.posMs + elapsedDeltaMs).coerceAtLeast(0L) * 1_000L
    }

    private fun updateAnchor(posMs: Long, isPlaying: Boolean) {
        clockAnchor = ClockAnchor(
            posMs = posMs.coerceAtLeast(0L),
            elapsedMs = SystemClock.elapsedRealtime(),
            playing = isPlaying,
        )
    }

    fun setActive(enabled: Boolean) {
        if (active == enabled) return
        active = enabled
        if (!enabled) {
            AudioSpectrumBus.offloadTimedMode = false
            AudioSpectrumBus.offloadClockUsProvider = null
            AudioSpectrumBus.clearTimedQueue()
            syncJob?.cancel()
            syncJob = null
            clockAnchor = ClockAnchor()
            wasMainPlaying = false
            loadedUri = null
            shadowPlayer?.run {
                runCatching {
                    stop()
                    clearMediaItems()
                    release()
                }
            }
            shadowPlayer = null
            return
        }

        AudioSpectrumBus.offloadClockUsProvider = ::currentMasterPositionUs
        AudioSpectrumBus.offloadTimedMode = true
        ensureShadowPlayer()
        startSyncTicker()
        syncNow(forceSeek = true)
    }

    fun onMainPlayerMediaChanged() {
        if (!active) return
        AudioSpectrumBus.clearTimedQueue()
        syncNow(forceSeek = true)
    }

    fun onMainPlayerStateChanged() {
        if (!active) return
        syncNow(forceSeek = false)
    }

    fun onMainPlayerSeek(positionMs: Long) {
        if (!active) return
        AudioSpectrumBus.clearTimedQueue()
        updateAnchor(positionMs, mainPlayer.isPlaying)
        val shadow = shadowPlayer ?: return
        if (loadedUri != null) {
            shadow.seekTo(positionMs.coerceAtLeast(0L))
        }
    }

    private fun ensureShadowPlayer(): ExoPlayer {
        shadowPlayer?.let { return it }

        val sink = SilentAnalysisAudioSink(
            masterPositionUsProvider = ::currentMasterPositionUs,
            masterPlayingProvider = { clockAnchor.playing },
        )
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = sink
        }.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                4_000,
                12_000,
                500,
                1_000,
            )
            .setTargetBufferBytes(2 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val shadow = ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(shadowMediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(AudioAttributes.DEFAULT, false)
            .setHandleAudioBecomingNoisy(false)
            .setWakeMode(C.WAKE_MODE_NONE)
            .build()

        shadow.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Log.w("PleksAmp", "Silent visualizer analyzer error (non-fatal): ${error.errorCodeName}", error)
                AudioSpectrumBus.clearTimedQueue()
            }
        })

        shadowPlayer = shadow
        return shadow
    }

    private fun startSyncTicker() {
        syncJob?.cancel()
        syncJob = scope.launch {
            while (isActive && active) {
                syncNow(forceSeek = false)
                delay(250L)
            }
        }
    }

    private fun syncNow(forceSeek: Boolean) {
        if (!active) return
        val shadow = shadowPlayer ?: return
        val item = mainPlayer.currentMediaItem
        val posMs = mainPlayer.currentPosition.coerceAtLeast(0L)
        val isPlaying = mainPlayer.isPlaying
        updateAnchor(posMs, isPlaying)

        val directUri = item?.mediaMetadata?.extras?.getString(AmpPlaybackService.EXTRA_DIRECT_URI)
            ?.takeIf { it.isNotBlank() }
        val targetUri = directUri ?: item?.localConfiguration?.uri?.toString()

        if (targetUri.isNullOrBlank()) {
            if (loadedUri != null) {
                loadedUri = null
                shadow.playWhenReady = false
                shadow.stop()
                shadow.clearMediaItems()
                AudioSpectrumBus.reset()
            }
            wasMainPlaying = false
            return
        }

        if (targetUri != loadedUri) {
            loadedUri = targetUri
            AudioSpectrumBus.clearTimedQueue()
            shadow.setMediaItem(MediaItem.fromUri(targetUri), posMs)
            shadow.prepare()
        } else if (forceSeek || (isPlaying && shadow.playbackState == Player.STATE_READY && abs(shadow.currentPosition - posMs) > 1_500L)) {
            AudioSpectrumBus.clearTimedQueue()
            shadow.seekTo(posMs)
        }

        if (shadow.playWhenReady != isPlaying) {
            shadow.playWhenReady = isPlaying
        }
        // Only reset on playing -> paused/stopped edge transition (no 120ms reset spam)
        if (wasMainPlaying && !isPlaying) {
            AudioSpectrumBus.reset()
        }
        wasMainPlaying = isPlaying
    }

    fun release() {
        setActive(false)
        isolatedOkHttpClient.connectionPool.evictAll()
        isolatedOkHttpClient.dispatcher.executorService.shutdown()
    }
}
