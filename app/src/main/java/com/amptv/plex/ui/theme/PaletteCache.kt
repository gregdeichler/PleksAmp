package com.amptv.plex.ui.theme

import android.content.Context
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.amptv.plex.audio.DynamicPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * In-memory LRU palette cache backed by Coil 3 + AndroidX Palette.
 * Ensures vibrant accents always remain readable over obsidian surfaces and
 * avoids re-decoding bitmaps when revisiting albums or tracks.
 */
class PaletteCache(
    private val context: Context,
    private val imageLoader: ImageLoader,
) {
    private val cache = LruCache<String, DynamicPalette>(48)

    fun getCached(artUrl: String?): DynamicPalette? {
        if (artUrl.isNullOrBlank()) return null
        return synchronized(cache) { cache.get(artUrl) }
    }

    suspend fun getOrExtract(artUrl: String?): DynamicPalette {
        if (artUrl.isNullOrBlank()) return DynamicPalette()
        getCached(artUrl)?.let { return it }

        return withContext(Dispatchers.IO) {
            getCached(artUrl)?.let { return@withContext it }

            val request = ImageRequest.Builder(context)
                .data(artUrl)
                .allowHardware(false)
                .size(200)
                .build()
            val bitmap = runCatching { imageLoader.execute(request).image?.toBitmap() }.getOrNull()
                ?: return@withContext DynamicPalette()

            val p = Palette.from(bitmap).generate()
            val rawPrimary = p.getDarkVibrantColor(p.getDarkMutedColor(0xFF1F2638.toInt()))
            val rawSecondary = p.getDarkMutedColor(0xFF0E121B.toInt())
            val rawAccent = p.getVibrantColor(p.getLightVibrantColor(0xFFF2AD24.toInt()))
            val rawGlow = p.getMutedColor(p.getVibrantColor(0xFF3E2D12.toInt()))

            val palette = DynamicPalette(
                primary = Color(clampDarkSurface(rawPrimary, maxL = 0.28f)),
                secondary = Color(clampDarkSurface(rawSecondary, maxL = 0.16f)),
                accent = Color(ensureReadableAccent(rawAccent)),
                glow = Color(clampDarkSurface(rawGlow, maxL = 0.34f)),
            )
            synchronized(cache) {
                cache.put(artUrl, palette)
            }
            palette
        }
    }

    fun clear() {
        synchronized(cache) { cache.evictAll() }
    }

    private fun clampDarkSurface(argb: Int, maxL: Float): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(argb, hsl)
        hsl[2] = hsl[2].coerceIn(0.08f, maxL)
        return ColorUtils.HSLToColor(hsl)
    }

    private fun ensureReadableAccent(argb: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(argb, hsl)
        if (hsl[1] < 0.35f) hsl[1] = 0.45f
        hsl[2] = hsl[2].coerceIn(0.56f, 0.78f)
        return ColorUtils.HSLToColor(hsl)
    }
}
