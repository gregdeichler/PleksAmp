package com.amptv.plex.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class AudioVisualFrame(
    val bands: FloatArray = FloatArray(AudioSpectrumBus.BAND_COUNT),
    val peaks: FloatArray = FloatArray(AudioSpectrumBus.BAND_COUNT),
    @Volatile var leftVu: Float = 0f,
    @Volatile var rightVu: Float = 0f,
    @Volatile var leftPeakHold: Float = 0f,
    @Volatile var rightPeakHold: Float = 0f,
    @Volatile var energy: Float = 0f,
    @Volatile var bassEnergy: Float = 0f,
) {
    fun clear() {
        bands.fill(0f)
        peaks.fill(0f)
        leftVu = 0f
        rightVu = 0f
        leftPeakHold = 0f
        rightPeakHold = 0f
        energy = 0f
        bassEnergy = 0f
    }
}

data class AudioTelemetry(
    val decoderName: String = "—",
    val mimeType: String = "",
    val sampleRateHz: Int = 0,
    val channelCount: Int = 0,
    val pcmEncodingLabel: String = "16-bit PCM",
    val ffmpegAvailable: Boolean = false,
    val pureDirectActive: Boolean = true,
    val hardwareDirectSupported: Boolean = false,
    val eqLabel: String = "Reference Flat",
    val preampDb: Float = 0f,
    val stereoBalance: Float = 0f,
    val monoDownmix: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val crossfadeLabel: String = "Off (Gapless)",
    val audioTrackOutputLabel: String = "",
    val audioTrackEncoding: Int = 0,
    val audioTrackOffload: Boolean = false,
    val audioTrackSampleRateHz: Int = 0,
    val isActualBitstream: Boolean = false,
    val isActualOffload: Boolean = false,
    val hdmiAc3Supported: Boolean = false,
    val hdmiEac3Supported: Boolean = false,
    val hdmiDtsSupported: Boolean = false,
    val hdmiMaxChannels: Int = 2,
    val outputModeWarning: String? = null,
)

/**
 * Lock-free triple-buffered bridge carrying 32 real-time frequency bands, falling peak-hold caps,
 * stereo Left/Right VU RMS & peak-hold levels, and bass energy from Media3's audio thread to Compose,
 * plus a StateFlow of live decoder/format telemetry from ExoPlayer AnalyticsListener.
 */
object AudioSpectrumBus {
    const val BAND_COUNT = 32

    private val writeLock = Any()
    private val slots = Array(3) { AudioVisualFrame() }
    private val publishedSlot = AtomicInteger(0)
    private var writeCursor = 1
    val frameVersion = AtomicLong(0L)

    private val _telemetry = MutableStateFlow(AudioTelemetry())
    val telemetry: StateFlow<AudioTelemetry> = _telemetry.asStateFlow()

    fun publishTelemetry(update: (AudioTelemetry) -> AudioTelemetry) {
        _telemetry.update(update)
    }

    fun beginWrite(): Pair<Int, AudioVisualFrame> = synchronized(writeLock) {
        val pub = publishedSlot.get()
        var idx = writeCursor
        if (idx == pub) {
            idx = (idx + 1) % 3
        }
        writeCursor = (idx + 1) % 3
        idx to slots[idx]
    }

    fun commitWrite(slotIndex: Int) {
        publishedSlot.set(slotIndex)
        frameVersion.incrementAndGet()
    }

    fun read(): AudioVisualFrame = slots[publishedSlot.get()]

    fun reset() = synchronized(writeLock) {
        val (idx, frame) = beginWrite()
        frame.clear()
        commitWrite(idx)
    }
}
