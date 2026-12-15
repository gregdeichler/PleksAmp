package com.amptv.plex.data.repository

import android.util.Log
import com.amptv.plex.data.plex.LrcParser
import com.amptv.plex.data.plex.LyricLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

@Serializable
private data class LrcLibResponse(
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null,
)

/**
 * Fallback lyrics fetcher backed by LRCLIB (free public synced & plain lyrics API)
 * when the Plex Media Server track has no embedded or sidecar lyric stream.
 */
class LyricsService(baseClient: OkHttpClient) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client = baseClient.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    suspend fun fetchFromLrcLib(
        trackTitle: String,
        artistName: String?,
        albumName: String?,
        durationMs: Long?,
    ): List<LyricLine> = withContext(Dispatchers.IO) {
        if (trackTitle.isBlank() || artistName.isNullOrBlank()) return@withContext emptyList()
        runCatching {
            val titleEnc = URLEncoder.encode(trackTitle.trim(), "UTF-8")
            val artistEnc = URLEncoder.encode(artistName.trim(), "UTF-8")
            val url = buildString {
                append("https://lrclib.net/api/get?track_name=").append(titleEnc)
                append("&artist_name=").append(artistEnc)
                if (!albumName.isNullOrBlank()) {
                    append("&album_name=").append(URLEncoder.encode(albumName.trim(), "UTF-8"))
                }
                if (durationMs != null && durationMs > 0L) {
                    append("&duration=").append((durationMs / 1000L).coerceAtLeast(1L))
                }
            }
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "PleksAmp/3.0.0 (Android TV)")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@withContext emptyList()
                val parsed = json.decodeFromString(LrcLibResponse.serializer(), body)
                val synced = parsed.syncedLyrics?.takeIf { it.isNotBlank() }?.let { LrcParser.parse(it) }
                if (!synced.isNullOrEmpty()) return@withContext synced
                val plain = parsed.plainLyrics?.takeIf { it.isNotBlank() }?.let { LrcParser.parseOrPlain(it) }
                plain ?: emptyList()
            }
        }.onFailure { err ->
            Log.d("PleksAmp", "LRCLIB lookup skipped: ${err.message}")
        }.getOrDefault(emptyList())
    }
}
