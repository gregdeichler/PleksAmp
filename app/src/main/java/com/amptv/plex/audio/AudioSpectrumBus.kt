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
    val waveLeft: FloatArray = FloatArray(AudioSpectrumBus.WAVE_POINTS),
    val waveRight: FloatArray = FloatArray(AudioSpectrumBus.WAVE_POINTS),
    @Volatile var leftVu: Float = 0f,
    @Volatile var rightVu: Float = 0f,
    @Volatile var leftPeakHold: Float = 0f,
    @Volatile var rightPeakHold: Float = 0f,
    @Volatile var leftClip: Boolean = false,
    @Volatile var rightClip: Boolean = false,
    @Volatile var stereoCorrelation: Float = 1f,
    @Volatile var stereoWidth: Float = 0f,
    @Volatile var subBassEnergy: Float = 0f,
    @Volatile var bassEnergy: Float = 0f,
    @Volatile var midEnergy: Float = 0f,
    @Volatile var trebleEnergy: Float = 0f,
    @Volatile var energy: Float = 0f,
    @Volatile var beatPulse: Float = 0f,
    @Volatile var beatCounter: Int = 0,
    @Volatile var presentationTimeUs: Long = 0L,
    @Volatile var isLiveSignal: Boolean = false,
) {
    fun clear() {
        bands.fill(0f)
        peaks.fill(0f)
        waveLeft.fill(0f)
        waveRight.fill(0f)
        leftVu = 0f
        rightVu = 0f
        leftPeakHold = 0f
        rightPeakHold = 0f
        leftClip = false
        rightClip = false
        stereoCorrelation = 1f
        stereoWidth = 0f
        subBassEnergy = 0f
        bassEnergy = 0f
        midEnergy = 0f
        trebleEnergy = 0f
        energy = 0f
        beatPulse = 0f
        presentationTimeUs = 0L
        isLiveSignal = false
    }

    fun copyFrom(src: AudioVisualFrame) {
        System.arraycopy(src.bands, 0, bands, 0, bands.size)
        System.arraycopy(src.peaks, 0, peaks, 0, peaks.size)
        System.arraycopy(src.waveLeft, 0, waveLeft, 0, waveLeft.size)
        System.arraycopy(src.waveRight, 0, waveRight, 0, waveRight.size)
        leftVu = src.leftVu
        rightVu = src.rightVu
        leftPeakHold = src.leftPeakHold
        rightPeakHold = src.rightPeakHold
        leftClip = src.leftClip
        rightClip = src.rightClip
        stereoCorrelation = src.stereoCorrelation
        stereoWidth = src.stereoWidth
        subBassEnergy = src.subBassEnergy
        bassEnergy = src.bassEnergy
        midEnergy = src.midEnergy
        trebleEnergy = src.trebleEnergy
        energy = src.energy
        beatPulse = src.beatPulse
        beatCounter = src.beatCounter
        presentationTimeUs = src.presentationTimeUs
        isLiveSignal = src.isLiveSignal
    }

    fun lerpFrom(a: AudioVisualFrame, b: AudioVisualFrame, t: Float) {
        val u = t.coerceIn(0f, 1f)
        val inv = 1f - u
        for (i in bands.indices) {
            bands[i] = a.bands[i] * inv + b.bands[i] * u
            peaks[i] = a.peaks[i] * inv + b.peaks[i] * u
        }
        // Snap waveform to nearest frame to prevent phase-cancellation artifacts
        val waveSrc = if (u < 0.5f) a else b
        System.arraycopy(waveSrc.waveLeft, 0, waveLeft, 0, waveLeft.size)
        System.arraycopy(waveSrc.waveRight, 0, waveRight, 0, waveRight.size)
        leftVu = a.leftVu * inv + b.leftVu * u
        rightVu = a.rightVu * inv + b.rightVu * u
        leftPeakHold = a.leftPeakHold * inv + b.leftPeakHold * u
        rightPeakHold = a.rightPeakHold * inv + b.rightPeakHold * u
        leftClip = a.leftClip || b.leftClip
        rightClip = a.rightClip || b.rightClip
        stereoCorrelation = a.stereoCorrelation * inv + b.stereoCorrelation * u
        stereoWidth = a.stereoWidth * inv + b.stereoWidth * u
        subBassEnergy = a.subBassEnergy * inv + b.subBassEnergy * u
        bassEnergy = a.bassEnergy * inv + b.bassEnergy * u
        midEnergy = a.midEnergy * inv + b.midEnergy * u
        trebleEnergy = a.trebleEnergy * inv + b.trebleEnergy * u
        energy = a.energy * inv + b.energy * u
        beatPulse = a.beatPulse * inv + b.beatPulse * u
        beatCounter = b.beatCounter
        presentationTimeUs = a.presentationTimeUs + ((b.presentationTimeUs - a.presentationTimeUs) * u).toLong()
        isLiveSignal = a.isLiveSignal || b.isLiveSignal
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
    val audioUnderrunCount: Int = 0,
)

/**
 * Lock-free, zero-allocation bridge carrying 64 perceptual FFT bands, gravity peak-hold caps,
 * 128-point dual-channel zero-crossing waveforms, IEC VU ballistics, clip latches, stereo
 * correlation/width, and beat/onset telemetry from [PcmAnalysisWorker] to Compose & Daydream.
 *
 * Supports both live triple-buffered PCM mode and a 64-slot timestamped ring queue for
 * jitter-free 60 fps interpolation during Hardware Offload / Dolby Bitstream playback.
 */
object AudioSpectrumBus {
    const val BAND_COUNT = 64
    const val WAVE_POINTS = 128

    // Lock-free triple-buffered live PCM slots + immutable zero slot for race-free reset()
    private const val ZERO_SLOT_IDX = 3
    private val slots = Array(4) { AudioVisualFrame() }
    private val publishedSlot = AtomicInteger(ZERO_SLOT_IDX)
    private var writeCursor = 0
    val frameVersion = AtomicLong(0L)

    // Offload / Dolby timestamped 64-slot SPSC ring queue (~740ms lookahead @ ~86Hz hops)
    private const val QUEUE_CAP = 64
    private const val QUEUE_MASK = QUEUE_CAP - 1
    private val timedQueue = Array(QUEUE_CAP) { AudioVisualFrame() }
    private val queueHead = AtomicLong(0L)
    private val queueTail = AtomicLong(0L)
    private val readScratch = AudioVisualFrame()

    @Volatile
    var offloadTimedMode: Boolean = false

    @Volatile
    var offloadClockUsProvider: (() -> Long)? = null

    @Volatile
    var avrSyncOffsetUs: Long = 0L

    private val _telemetry = MutableStateFlow(AudioTelemetry())
    val telemetry: StateFlow<AudioTelemetry> = _telemetry.asStateFlow()

    fun publishTelemetry(update: (AudioTelemetry) -> AudioTelemetry) {
        _telemetry.update(update)
    }

    /** Zero-allocation slot acquisition for the single live DSP writer thread. */
    fun acquireWriteSlot(): Int {
        val pub = publishedSlot.get()
        var idx = writeCursor
        if (idx == pub || idx >= 3) {
            idx = (idx + 1) % 3
            if (idx == pub) idx = (idx + 1) % 3
        }
        writeCursor = (idx + 1) % 3
        return idx
    }

    fun slotAt(index: Int): AudioVisualFrame = slots[index]

    fun commitWrite(slotIndex: Int) {
        publishedSlot.set(slotIndex)
        frameVersion.incrementAndGet()
    }

    /** Push a timestamped analyzed hop from OffloadVisualizerEngine (zero-alloc SPSC). */
    fun acquireTimedWriteSlot(): AudioVisualFrame {
        val tail = queueTail.get()
        val head = queueHead.get()
        if (tail - head >= QUEUE_CAP - 1L) {
            queueHead.lazySet(head + 1L)
        }
        return timedQueue[(tail and QUEUE_MASK.toLong()).toInt()]
    }

    fun commitTimedWrite() {
        queueTail.incrementAndGet()
        frameVersion.incrementAndGet()
    }

    fun clearTimedQueue() {
        queueHead.set(0L)
        queueTail.set(0L)
    }

    /**
     * Zero-allocation read into caller's scratch frame. Transparently interpolates between
     * bracketing timestamped frames when [offloadTimedMode] is active.
     */
    fun sampleInto(out: AudioVisualFrame): Boolean {
        if (!offloadTimedMode) {
            val slot = slots[publishedSlot.get()]
            out.copyFrom(slot)
            return slot.isLiveSignal
        }
        val clockFn = offloadClockUsProvider ?: run {
            out.clear()
            return false
        }
        val targetUs = clockFn() - avrSyncOffsetUs
        var head = queueHead.get()
        val tail = queueTail.get()
        if (head >= tail) {
            out.clear()
            return false
        }
        while (head + 1L < tail) {
            val nextPts = timedQueue[((head + 1L) and QUEUE_MASK.toLong()).toInt()].presentationTimeUs
            if (nextPts <= targetUs) head++ else break
        }
        queueHead.lazySet(head)

        val a = timedQueue[(head and QUEUE_MASK.toLong()).toInt()]
        if (head + 1L >= tail || targetUs <= a.presentationTimeUs) {
            out.copyFrom(a)
            return a.isLiveSignal
        }
        val b = timedQueue[((head + 1L) and QUEUE_MASK.toLong()).toInt()]
        val span = (b.presentationTimeUs - a.presentationTimeUs).coerceAtLeast(1L)
        val t = ((targetUs - a.presentationTimeUs).toFloat() / span.toFloat()).coerceIn(0f, 1f)
        out.lerpFrom(a, b, t)
        return out.isLiveSignal
    }

    /**
     * Direct read convenience returning either the latest triple-buffered PCM frame or the
     * preallocated interpolated scratch frame in offload mode (zero heap allocation).
     */
    fun read(): AudioVisualFrame {
        if (!offloadTimedMode) {
            return slots[publishedSlot.get()]
        }
        sampleInto(readScratch)
        return readScratch
    }

    /** Lock-free, race-free reset publishing the permanently zeroed slot. */
    fun reset() {
        publishedSlot.set(ZERO_SLOT_IDX)
        clearTimedQueue()
        frameVersion.incrementAndGet()
    }
}
