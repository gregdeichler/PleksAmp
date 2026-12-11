package com.amptv.plex.audio

import java.util.concurrent.atomic.AtomicReference

/**
 * Lock-free bridge carrying 24 real-time normalized audio visualizer bands (0f..1f)
 * from Media3's audio thread to Compose's UI thread with zero GC pressure.
 */
object AudioSpectrumBus {
    const val BAND_COUNT = 24
    private val latest = AtomicReference(FloatArray(BAND_COUNT))

    fun publish(bands: FloatArray) {
        latest.set(bands.copyOf())
    }

    fun read(): FloatArray = latest.get()

    fun reset() {
        latest.set(FloatArray(BAND_COUNT))
    }
}
