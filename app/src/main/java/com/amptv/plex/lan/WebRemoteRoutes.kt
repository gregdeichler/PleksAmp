package com.amptv.plex.lan

import android.content.Context
import com.amptv.plex.R
import com.amptv.plex.audio.PlaybackController
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.scrobble.ScrobbleManager
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

@Serializable
data class WebQueueItemDto(
    val index: Int,
    val title: String,
    val artist: String,
)

@Serializable
data class WebStateDto(
    val boxName: String,
    val trackTitle: String,
    val artistName: String,
    val albumTitle: String,
    val audioBadge: String,
    val artUrl: String?,
    val positionMs: Long,
    val durationMs: Long,
    val isPlaying: Boolean,
    val shuffle: Boolean,
    val currentIndex: Int,
    val partyMode: Boolean,
    val hostAuthorized: Boolean,
    val queue: List<WebQueueItemDto>,
)

@Serializable
data class WebCommandDto(
    val action: String,
    val positionMs: Long? = null,
    val index: Int? = null,
    val toIndex: Int? = null,
    val ratingKey: String? = null,
    val type: String? = null,
)

@Serializable
data class WebSearchItemDto(
    val ratingKey: String,
    val type: String,
    val title: String,
    val subtitle: String,
)

@Serializable
data class WebSearchRespDto(
    val items: List<WebSearchItemDto>,
)

@Serializable
data class WebScrobbleSetupDto(
    val provider: String,
    val token: String = "",
    val apiKey: String = "",
    val apiSecret: String = "",
    val username: String = "",
    val password: String = "",
)

class WebRemoteRoutes(
    private val context: Context,
    private val repository: PlexRepository,
    private val playbackController: PlaybackController,
    private val scrobbleManager: ScrobbleManager,
    private val imageHttpClient: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val cachedHtml: String by lazy {
        context.resources.openRawResource(R.raw.web_remote).bufferedReader().use { it.readText() }
    }

    suspend fun handle(req: HttpRequestData): HttpResponseData {
        val session = repository.sessionFlow.first()
        val providedPin = req.headers["x-party-pin"] ?: req.queryParams["pin"] ?: ""
        val hostOk = isHostAuthorized(
            partyMode = session.partyJukeboxEnabled,
            expectedPin = session.partyPin,
            providedPin = providedPin,
        )

        return when (req.path) {
            "/", "/remote" -> HttpResponseData.html(cachedHtml)
            "/api/state" -> {
                val st = playbackController.state.value
                val pos = playbackController.currentPositionMs()
                val cur = st.currentTrack
                val artProxy = cur?.bestThumb?.takeIf { it.isNotBlank() }?.let { path ->
                    "/api/art?path=${URLEncoder.encode(path, "UTF-8")}"
                }
                val dto = WebStateDto(
                    boxName = session.lanDeviceName,
                    trackTitle = cur?.title ?: "Nothing Playing",
                    artistName = cur?.grandparentTitle ?: "",
                    albumTitle = cur?.parentTitle ?: "",
                    audioBadge = st.audioBadge,
                    artUrl = artProxy,
                    positionMs = pos,
                    durationMs = st.durationMs,
                    isPlaying = st.isPlaying,
                    shuffle = st.shuffleEnabled,
                    currentIndex = st.currentIndex,
                    partyMode = session.partyJukeboxEnabled,
                    hostAuthorized = hostOk,
                    queue = st.queue.take(50).mapIndexed { idx, t ->
                        WebQueueItemDto(
                            index = idx,
                            title = t.title,
                            artist = t.grandparentTitle ?: t.parentTitle ?: "",
                        )
                    },
                )
                HttpResponseData.json(200, json.encodeToString(dto))
            }
            "/api/art" -> {
                val thumbPath = req.queryParams["path"]
                val upstreamUrl = repository.buildThumbUrl(thumbPath, 420)
                    ?: return HttpResponseData.json(404, """{"error":"Artwork unavailable"}""")
                val imgReq = Request.Builder().url(upstreamUrl).get().build()
                runCatching {
                    imageHttpClient.newCall(imgReq).execute().use { resp ->
                        val bytes = resp.body?.bytes() ?: return@use HttpResponseData.json(404, """{"error":"Empty art"}""")
                        val cType = resp.header("Content-Type") ?: "image/jpeg"
                        HttpResponseData(statusCode = 200, statusText = "OK", contentType = cType, bodyBytes = bytes)
                    }
                }.getOrElse {
                    HttpResponseData.json(502, """{"error":"Artwork fetch failed"}""")
                }
            }
            "/api/search" -> {
                val q = req.queryParams["q"].orEmpty().trim()
                val sectionId = session.musicSectionId.orEmpty()
                if (q.isBlank() || sectionId.isBlank()) {
                    return HttpResponseData.json(200, json.encodeToString(WebSearchRespDto(emptyList())))
                }
                val hubs = runCatching { repository.search(sectionId, q) }.getOrDefault(emptyList())
                val items = hubs.flatMap { it.items }
                    .filter { it.type in setOf("track", "album", "artist", "playlist") }
                    .take(24)
                    .map { item ->
                        WebSearchItemDto(
                            ratingKey = item.resolvedRatingKey,
                            type = item.type,
                            title = item.title,
                            subtitle = listOfNotNull(
                                item.type.replaceFirstChar { c -> c.uppercase() },
                                item.grandparentTitle ?: item.parentTitle,
                            ).joinToString(" • "),
                        )
                    }
                HttpResponseData.json(200, json.encodeToString(WebSearchRespDto(items)))
            }
            "/api/command" -> {
                val cmd = runCatching { json.decodeFromString<WebCommandDto>(req.body) }.getOrNull()
                    ?: return HttpResponseData.json(400, """{"error":"Invalid JSON command"}""")
                if (!hostOk && cmd.action !in GUEST_ALLOWED_ACTIONS) {
                    return HttpResponseData.json(403, """{"error":"Host PIN required in Party Jukebox mode"}""")
                }
                executeCommand(cmd, session.musicSectionId)
            }
            "/api/setup/scrobble" -> {
                if (!hostOk) {
                    return HttpResponseData.json(403, """{"error":"Host PIN required"}""")
                }
                val body = runCatching { json.decodeFromString<WebScrobbleSetupDto>(req.body) }.getOrNull()
                    ?: return HttpResponseData.json(400, """{"error":"Invalid setup payload"}""")
                handleScrobbleSetup(body)
            }
            else -> HttpResponseData.json(404, """{"error":"Not found"}""")
        }
    }

    private suspend fun executeCommand(cmd: WebCommandDto, sectionId: String?): HttpResponseData {
        when (cmd.action) {
            "play" -> playbackController.setPlayPause(true)
            "pause" -> playbackController.setPlayPause(false)
            "toggle" -> playbackController.togglePlayPause()
            "next" -> playbackController.skipNext()
            "prev" -> playbackController.skipPrevious()
            "shuffle" -> playbackController.toggleShuffle()
            "seek" -> cmd.positionMs?.let { playbackController.seekTo(it) }
            "jump" -> cmd.index?.let { playbackController.jumpToQueueIndex(it) }
            "remove" -> cmd.index?.let { playbackController.removeFromQueue(it) }
            "move" -> {
                val from = cmd.index ?: -1
                val to = cmd.toIndex ?: -1
                playbackController.moveQueueItem(from, to)
            }
            "vote" -> {
                val idx = cmd.index ?: -1
                val curIdx = playbackController.state.value.currentIndex
                if (idx > curIdx + 1) {
                    playbackController.moveQueueItemUp(idx)
                }
            }
            "play_key", "queue_end_key", "queue_next_key" -> {
                val key = cmd.ratingKey.orEmpty()
                if (key.isBlank()) return HttpResponseData.json(400, """{"error":"Missing ratingKey"}""")
                val tracks = resolveTracksForRemote(key, cmd.type.orEmpty(), sectionId)
                if (tracks.isEmpty()) return HttpResponseData.json(404, """{"error":"No playable tracks found"}""")
                when (cmd.action) {
                    "play_key" -> playbackController.playTracks(tracks)
                    "queue_next_key" -> playbackController.playNext(tracks)
                    else -> playbackController.addToEndOfQueue(tracks)
                }
            }
            else -> return HttpResponseData.json(400, """{"error":"Unsupported action: ${cmd.action}"}""")
        }
        return HttpResponseData.json(200, """{"ok":true}""")
    }

    private suspend fun resolveTracksForRemote(ratingKey: String, type: String, sectionId: String?): List<com.amptv.plex.data.plex.PlexMetadata> {
        return when (type.lowercase()) {
            "album" -> repository.getAlbumWithTracks(ratingKey).second
            "artist" -> if (!sectionId.isNullOrBlank()) repository.getArtistTopTracks(sectionId, ratingKey) else emptyList()
            "playlist" -> repository.getPlaylistTracks(ratingKey)
            else -> repository.getMetadataByRatingKeys(listOf(ratingKey))
        }
    }

    private suspend fun handleScrobbleSetup(dto: WebScrobbleSetupDto): HttpResponseData {
        return when (dto.provider.lowercase()) {
            "listenbrainz" -> {
                val res = scrobbleManager.connectListenBrainzToken(dto.token)
                res.fold(
                    onSuccess = { user -> HttpResponseData.json(200, """{"message":"Connected ListenBrainz as $user"}""") },
                    onFailure = { err -> HttpResponseData.json(400, """{"error":"${err.message ?: "Validation failed"}"}""") },
                )
            }
            "lastfm" -> {
                val res = scrobbleManager.connectLastFmMobile(dto.apiKey, dto.apiSecret, dto.username, dto.password)
                res.fold(
                    onSuccess = { user -> HttpResponseData.json(200, """{"message":"Connected Last.fm as $user"}""") },
                    onFailure = { err -> HttpResponseData.json(400, """{"error":"${err.message ?: "Last.fm auth failed"}"}""") },
                )
            }
            else -> HttpResponseData.json(400, """{"error":"Unknown provider"}""")
        }
    }

    companion object {
        val GUEST_ALLOWED_ACTIONS = setOf("queue_end_key", "vote")

        fun isHostAuthorized(partyMode: Boolean, expectedPin: String, providedPin: String): Boolean {
            if (!partyMode) return true
            if (expectedPin.isBlank()) return true
            return providedPin.trim() == expectedPin.trim()
        }
    }
}
