package com.amptv.plex.data.repository

import com.amptv.plex.data.local.AmpDatabase
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.local.AuthStore
import com.amptv.plex.data.local.CachedMediaEntity
import com.amptv.plex.data.local.VisualizerMode
import com.amptv.plex.data.plex.LrcParser
import com.amptv.plex.data.plex.LyricLine
import com.amptv.plex.data.plex.PlexConnection
import com.amptv.plex.data.plex.PlexHeaderInterceptor
import com.amptv.plex.data.plex.PlexHomeUser
import com.amptv.plex.data.plex.PlexHub
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.plex.PlexPinResponse
import com.amptv.plex.data.plex.PlexResource
import com.amptv.plex.data.plex.PlexSection
import com.amptv.plex.data.plex.PlexServerApi
import com.amptv.plex.data.plex.PlexTvApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class ResolvedServer(
    val resource: PlexResource,
    val bestConnection: PlexConnection,
)

class PlexRepository(
    private val authStore: AuthStore,
    private val database: AmpDatabase,
    private val baseOkHttpClient: OkHttpClient,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Volatile
    private var cachedClientId: String = ""

    @Volatile
    private var cachedAccountToken: String? = null

    @Volatile
    private var cachedServerUrl: String? = null

    @Volatile
    private var cachedServerToken: String? = null

    @Volatile
    private var serverApi: PlexServerApi? = null

    val sessionFlow: Flow<AmpSession> = authStore.sessionFlow

    private val plexTvApi: PlexTvApi by lazy {
        val client = baseOkHttpClient.newBuilder()
            .addInterceptor(PlexHeaderInterceptor({ cachedClientId }, { cachedAccountToken }))
            .build()
        Retrofit.Builder()
            .baseUrl("https://plex.tv/")
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(PlexTvApi::class.java)
    }

    suspend fun initSession(): AmpSession {
        cachedClientId = authStore.ensureClientId()
        val session = authStore.sessionFlow.first()
        cachedAccountToken = session.authToken
        if (!session.serverUrl.isNullOrBlank() && !session.serverToken.isNullOrBlank()) {
            bindServer(session.serverUrl, session.serverToken)
        }
        return session
    }

    private fun bindServer(url: String, token: String): PlexServerApi {
        val normalized = url.trimEnd('/')
        if (cachedServerUrl == normalized && cachedServerToken == token && serverApi != null) {
            return serverApi!!
        }
        cachedServerUrl = normalized
        cachedServerToken = token
        val client = baseOkHttpClient.newBuilder()
            .addInterceptor(PlexHeaderInterceptor({ cachedClientId }, { token }))
            .build()
        val api = Retrofit.Builder()
            .baseUrl("$normalized/")
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(PlexServerApi::class.java)
        serverApi = api
        return api
    }

    private suspend fun requireServerApi(): PlexServerApi {
        serverApi?.let { return it }
        val session = initSession()
        val url = requireNotNull(session.serverUrl) { "No Plex server configured" }
        val token = requireNotNull(session.serverToken) { "No Plex server token configured" }
        return bindServer(url, token)
    }

    suspend fun requestAuthPin(): PlexPinResponse {
        if (cachedClientId.isBlank()) cachedClientId = authStore.ensureClientId()
        return plexTvApi.createPin(strong = false)
    }

    suspend fun pollAuthPin(pinId: Long): String? {
        val response = plexTvApi.checkPin(pinId)
        val token = response.authToken
        if (!token.isNullOrBlank()) {
            cachedAccountToken = token
            authStore.saveAuthToken(token)
        }
        return token
    }

    suspend fun getHomeUsers(): List<PlexHomeUser> {
        return runCatching { plexTvApi.getHomeUsers().users }.getOrDefault(emptyList())
    }

    suspend fun switchHomeUser(user: PlexHomeUser, pin: String? = null): Boolean {
        val switched = plexTvApi.switchHomeUser(user.uuid, pin?.takeIf { it.isNotBlank() })
        val newToken = switched.authToken ?: return false
        cachedAccountToken = newToken
        authStore.saveAuthToken(newToken, userName = switched.title, userThumb = switched.thumb)

        // Refresh server token for the switched Plex Home profile
        val currentSession = authStore.sessionFlow.first()
        val servers = discoverServers()
        val matching = servers.firstOrNull {
            it.resource.clientIdentifier == currentSession.machineIdentifier
        } ?: servers.firstOrNull()

        if (matching != null) {
            selectServer(matching)
            database.mediaCacheDao().clearAll()
        }
        return true
    }

    suspend fun discoverServers(): List<ResolvedServer> = withContext(Dispatchers.IO) {
        val resources = plexTvApi.getResources()
            .filter { it.provides.contains("server") && !it.accessToken.isNullOrBlank() }

        val probeClient = baseOkHttpClient.newBuilder()
            .connectTimeout(1500, TimeUnit.MILLISECONDS)
            .readTimeout(2000, TimeUnit.MILLISECONDS)
            .build()

        coroutineScope {
            resources.map { resource ->
                async {
                    val ordered = resource.connections.sortedWith(
                        compareByDescending<PlexConnection> { it.local && !it.relay }
                            .thenBy { it.relay }
                    )
                    val reachable = ordered.firstOrNull { conn ->
                        probeConnection(probeClient, conn.uri, resource.accessToken!!)
                    } ?: ordered.firstOrNull()
                    reachable?.let { ResolvedServer(resource, it) }
                }
            }.awaitAll().filterNotNull()
        }
    }

    private fun probeConnection(client: OkHttpClient, uri: String, token: String): Boolean {
        return try {
            val req = Request.Builder()
                .url("${uri.trimEnd('/')}/identity")
                .header("X-Plex-Token", token)
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun selectServer(resolved: ResolvedServer): List<PlexSection> {
        val token = resolved.resource.accessToken ?: cachedAccountToken ?: ""
        authStore.saveServerConnection(
            serverUrl = resolved.bestConnection.uri,
            serverToken = token,
            serverName = resolved.resource.name,
            machineIdentifier = resolved.resource.clientIdentifier,
            isLocal = resolved.bestConnection.local,
        )
        val api = bindServer(resolved.bestConnection.uri, token)
        return api.getLibraries().mediaContainer.directories.filter { it.type == "artist" }
    }

    suspend fun selectMusicLibrary(section: PlexSection) {
        authStore.saveMusicSection(section.key, section.title)
    }

    suspend fun getHomeHubs(sectionId: String): List<PlexHub> {
        val api = requireServerApi()
        val hubs = api.getMusicHubs(sectionId).mediaContainer.hubs
            .filter { it.items.isNotEmpty() }

        val recentlyAdded = hubs.firstOrNull { it.hubIdentifier.contains("recentlyadded", ignoreCase = true) }
        if (recentlyAdded != null) {
            cacheBucket("home_recent", recentlyAdded.items)
        }
        return hubs
    }

    suspend fun getCachedRecentAlbums(): List<PlexMetadata> {
        return database.mediaCacheDao().getBucket("home_recent").map { it.toMetadata() }
    }

    suspend fun getStations(sectionId: String): List<PlexMetadata> {
        val api = requireServerApi()
        val stations = api.getStations(sectionId).mediaContainer.metadata
        if (stations.isNotEmpty()) {
            cacheBucket("stations", stations)
        }
        return stations
    }

    suspend fun getPlaylists(): List<PlexMetadata> {
        val api = requireServerApi()
        return runCatching { api.getPlaylists().mediaContainer.metadata }.getOrDefault(emptyList())
    }

    suspend fun getPlaylistTracks(playlistRatingKey: String): List<PlexMetadata> {
        val api = requireServerApi()
        return runCatching { api.getPlaylistItems(playlistRatingKey).mediaContainer.metadata }
            .getOrDefault(emptyList())
    }

    suspend fun getSectionTags(sectionId: String, tagType: String): List<PlexSection> {
        val api = requireServerApi()
        return runCatching { api.getSectionTags(sectionId, tagType).mediaContainer.directories }
            .getOrDefault(emptyList())
    }

    suspend fun getTracksForTag(sectionId: String, tagType: String, tagKey: String): List<PlexMetadata> {
        val api = requireServerApi()
        return runCatching {
            when (tagType) {
                "mood" -> api.getTracksByMood(sectionId, moodKey = tagKey).mediaContainer.metadata
                "style" -> api.getTracksByStyle(sectionId, styleKey = tagKey).mediaContainer.metadata
                "decade" -> api.getTracksByDecade(sectionId, decadeKey = tagKey).mediaContainer.metadata
                else -> emptyList()
            }
        }.getOrDefault(emptyList())
    }

    suspend fun getAlbums(sectionId: String, sort: String = "addedAt:desc"): List<PlexMetadata> {
        val api = requireServerApi()
        val albums = api.getLibraryItems(sectionId, type = 9, sort = sort, size = 140)
            .mediaContainer.metadata
        if (sort == "addedAt:desc" && albums.isNotEmpty()) {
            cacheBucket("albums_recent", albums)
        }
        return albums
    }

    suspend fun getCachedAlbums(): List<PlexMetadata> {
        return database.mediaCacheDao().getBucket("albums_recent").map { it.toMetadata() }
    }

    suspend fun getArtists(sectionId: String, sort: String = "titleSort:asc"): List<PlexMetadata> {
        val api = requireServerApi()
        return api.getLibraryItems(sectionId, type = 8, sort = sort, size = 140)
            .mediaContainer.metadata
    }

    suspend fun getAlbumWithTracks(albumRatingKey: String): Pair<PlexMetadata?, List<PlexMetadata>> {
        val api = requireServerApi()
        val album = api.getMetadata(albumRatingKey).mediaContainer.metadata.firstOrNull()
        val tracks = api.getChildren(albumRatingKey).mediaContainer.metadata
        return album to tracks
    }

    suspend fun getSonicallySimilarAlbums(albumRatingKey: String): List<PlexMetadata> {
        val api = requireServerApi()
        return runCatching {
            api.getSonicallySimilar(albumRatingKey, limit = 12, maxDistance = 0.35f).mediaContainer.metadata
        }.getOrDefault(emptyList())
    }

    suspend fun getArtistAlbums(artistRatingKey: String): Pair<PlexMetadata?, List<PlexMetadata>> {
        val api = requireServerApi()
        val artist = api.getMetadata(artistRatingKey).mediaContainer.metadata.firstOrNull()
        val albums = api.getChildren(artistRatingKey).mediaContainer.metadata
        return artist to albums
    }

    suspend fun getArtistTopTracks(sectionId: String, artistRatingKey: String): List<PlexMetadata> {
        val api = requireServerApi()
        return runCatching {
            api.getArtistTopTracks(sectionId, artistId = artistRatingKey).mediaContainer.metadata
        }.getOrDefault(emptyList())
    }

    suspend fun getSonicallySimilarTracks(trackRatingKey: String): List<PlexMetadata> {
        val api = requireServerApi()
        return runCatching {
            api.getSonicallySimilar(trackRatingKey, limit = 25).mediaContainer.metadata
        }.getOrDefault(emptyList())
    }

    suspend fun startStationOrRadio(keyPath: String, machineId: String?): List<PlexMetadata> {
        val api = requireServerApi()
        return try {
            if (keyPath.contains("stations") || keyPath.contains("radio")) {
                val uri = if (!machineId.isNullOrBlank()) {
                    "server://$machineId/com.plexapp.plugins.library$keyPath"
                } else {
                    keyPath
                }
                api.createPlayQueue(uri = uri).mediaContainer.metadata
            } else {
                api.getRawContainer(keyPath.trimStart('/')).mediaContainer.metadata
            }
        } catch (_: Exception) {
            runCatching { api.getRawContainer(keyPath.trimStart('/')).mediaContainer.metadata }
                .getOrDefault(emptyList())
        }
    }

    suspend fun search(sectionId: String, query: String): List<PlexHub> {
        if (query.isBlank()) return emptyList()
        val api = requireServerApi()
        return api.search(query = query.trim(), sectionId = sectionId).mediaContainer.hubs
            .filter { it.items.isNotEmpty() && it.type in setOf("track", "album", "artist", "playlist") }
    }

    suspend fun loadLyrics(track: PlexMetadata): List<LyricLine> {
        val streamKey = track.lyricStream?.key ?: return emptyList()
        val api = requireServerApi()
        return runCatching {
            val raw = api.getRawText(streamKey.trimStart('/')).string()
            LrcParser.parse(raw)
        }.getOrDefault(emptyList())
    }

    suspend fun rateTrack(ratingKey: String, starsOutOf5: Int) {
        val api = requireServerApi()
        runCatching {
            val rating = if (starsOutOf5 <= 0) -1f else (starsOutOf5 * 2).toFloat()
            api.rate(ratingKey = ratingKey, rating = rating)
        }
    }

    suspend fun reportTimeline(
        ratingKey: String,
        key: String,
        state: String,
        timeMs: Long,
        durationMs: Long,
    ) {
        val api = serverApi ?: return
        runCatching {
            api.reportTimeline(
                ratingKey = ratingKey,
                key = key,
                state = state,
                timeMs = timeMs,
                durationMs = durationMs,
            )
        }
    }

    fun buildThumbUrl(path: String?, sizePx: Int = 420): String? {
        if (path.isNullOrBlank()) return null
        if (path.startsWith("http://") || path.startsWith("https://")) return path
        val base = cachedServerUrl ?: return null
        val token = cachedServerToken ?: return null
        val encoded = URLEncoder.encode(path, "UTF-8")
        return "$base/photo/:/transcode?width=$sizePx&height=$sizePx&minSize=1&upscale=1&url=$encoded&X-Plex-Token=$token"
    }

    fun buildStreamUrl(track: PlexMetadata): String? {
        val partKey = track.primaryPart?.key ?: return null
        val base = cachedServerUrl ?: return null
        val token = cachedServerToken ?: return null
        return "$base$partKey?X-Plex-Token=$token"
    }

    suspend fun setLoudnessLeveling(enabled: Boolean) = authStore.setLoudnessLeveling(enabled)
    suspend fun setSweetFades(enabled: Boolean) = authStore.setSweetFades(enabled)
    suspend fun setAmbientMode(enabled: Boolean) = authStore.setAmbientMode(enabled)
    suspend fun setVisualizerMode(mode: VisualizerMode) = authStore.setVisualizerMode(mode)

    suspend fun clearCache() {
        database.mediaCacheDao().clearAll()
    }

    suspend fun signOut() {
        database.mediaCacheDao().clearAll()
        serverApi = null
        cachedServerUrl = null
        cachedServerToken = null
        cachedAccountToken = null
        authStore.signOut()
    }

    private suspend fun cacheBucket(bucket: String, items: List<PlexMetadata>) {
        val now = System.currentTimeMillis()
        val entities = items.mapIndexed { idx, item ->
            CachedMediaEntity(
                cacheKey = "${bucket}_${item.ratingKey}",
                bucket = bucket,
                sortOrder = idx,
                ratingKey = item.ratingKey,
                type = item.type,
                title = item.title,
                subtitle = item.parentTitle ?: item.grandparentTitle ?: "",
                thumb = item.bestThumb,
                year = item.year,
                updatedAt = now,
            )
        }
        database.mediaCacheDao().clearBucket(bucket)
        database.mediaCacheDao().insertAll(entities)
    }

    private fun CachedMediaEntity.toMetadata(): PlexMetadata = PlexMetadata(
        ratingKey = ratingKey,
        type = type,
        title = title,
        parentTitle = subtitle.ifBlank { null },
        thumb = thumb,
        year = year,
    )
}
