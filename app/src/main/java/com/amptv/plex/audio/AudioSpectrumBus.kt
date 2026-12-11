package com.amptv.plex.audio

import java.util.concurrent.atomic.AtomicReference

data class AudioVisualFrame(
    val bands: FloatArray = FloatArray(AudioSpectrumBus.BAND_COUNT),
    val peaks: FloatArray = FloatArray(AudioSpectrumBus.BAND_COUNT),
    val leftVu: Float = 0f,
    val rightVu: Float = 0f,
    val energy: Float = 0f,
)

/**
 * Lock-free bridge carrying 32 real-time frequency bands, falling peak-hold caps,
 * and true stereo Left/Right VU RMS levels from Media3's audio thread to Compose.
 */
object AudioSpectrumBus {
    const val BAND_COUNT = 32
    private val latest = AtomicReference(AudioVisualFrame())

    fun publish(frame: AudioVisualFrame) {
        latest.set(frame)
    }

    fun read(): AudioVisualFrame = latest.get()

    fun reset() {
        latest.set(AudioVisualFrame())
    }
}
