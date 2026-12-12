package com.amptv.plex.data.repository

import android.util.Log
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

data class PagedMediaResult(
    val items: List<PlexMetadata>,
    val totalSize: Int,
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
        val stations = api.getStations(sectionId).mediaContainer.allItems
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
        return runCatching {
            api.getPlaylistItems(playlistRatingKey).mediaContainer.metadata
                .filter { it.isPlayableTrack }
        }.getOrDefault(emptyList())
    }

    suspend fun getPlaylistDetail(playlistRatingKey: String): Pair<PlexMetadata?, List<PlexMetadata>> {
        val api = requireServerApi()
        val meta = runCatching { api.getMetadata(playlistRatingKey).mediaContainer.metadata.firstOrNull() }.getOrNull()
        val tracks = runCatching {
            api.getPlaylistItems(playlistRatingKey).mediaContainer.metadata
                .filter { it.isPlayableTrack }
        }.getOrDefault(emptyList())
        return meta to tracks
    }

    suspend fun getCollections(sectionId: String): List<PlexMetadata> {
        val api = requireServerApi()
        return runCatching { api.getCollections(sectionId).mediaContainer.allItems }
            .getOrDefault(emptyList())
    }

    suspend fun getCollectionItems(collectionRatingKey: String): Pair<PlexMetadata?, List<PlexMetadata>> {
        val api = requireServerApi()
        val meta = runCatching { api.getMetadata(collectionRatingKey).mediaContainer.metadata.firstOrNull() }.getOrNull()
        val primary = runCatching { api.getCollectionItems(collectionRatingKey).mediaContainer.allItems }.getOrNull()
        val items = if (!primary.isNullOrEmpty()) {
            primary
        } else {
            runCatching { api.getChildren(collectionRatingKey).mediaContainer.allItems }.getOrDefault(emptyList())
        }
        return meta to items
    }

    /**
     * Reads any Plex folder cleanly — whether root (/library/sections/{id}/folder),
     * a nested subfolder (/library/sections/{id}/folder?parent=123), or a raw key path.
     * Merges both Metadata and Directory containers so no subfolder or file is ever dropped.
     */
    suspend fun getFolderContents(sectionId: String, folderKeyOrParent: String? = null): List<PlexMetadata> {
        val api = requireServerApi()
        val container = when {
            folderKeyOrParent.isNullOrBlank() -> api.getFolders(sectionId).mediaContainer
            folderKeyOrParent.startsWith("/") || folderKeyOrParent.startsWith("http") -> {
                val relative = folderKeyOrParent.trimStart('/')
                api.getRawContainer(relative).mediaContainer
            }
            else -> api.getFolders(sectionId, parent = folderKeyOrParent).mediaContainer
        }
        val items = container.allItems
            .filterNot { it.key.endsWith("/allLeaves") }

        val folders = items.filter { !it.isPlayableTrack }.sortedBy { it.title.lowercase() }
        val tracks = items.filter { it.isPlayableTrack }.sortedWith(
            compareBy<PlexMetadata> { it.parentIndex ?: 1 }
                .thenBy { it.index ?: Int.MAX_VALUE }
                .thenBy { it.title.lowercase() }
        )
        return folders + tracks
    }

    /**
     * Collects playable tracks inside a folder (recursing up to maxDepth levels for nested album folders)
     * so "Play Folder" / "Shuffle Folder" always works even on artist or parent folders.
     */
    suspend fun getFolderTracksRecursive(
        sectionId: String,
        folderKeyOrParent: String,
        maxDepth: Int = 3,
        maxTracks: Int = 250,
    ): List<PlexMetadata> {
        val collected = mutableListOf<PlexMetadata>()
        suspend fun walk(key: String, depth: Int) {
            if (collected.size >= maxTracks) return
            val entries = runCatching { getFolderContents(sectionId, key) }.getOrDefault(emptyList())
            val directTracks = entries.filter { it.isPlayableTrack }
            collected.addAll(directTracks.take(maxTracks - collected.size))
            if (depth <= 0 || collected.size >= maxTracks) return
            val subFolders = entries.filter { !it.isPlayableTrack && it.key.isNotBlank() }
            for (sub in subFolders) {
                if (collected.size >= maxTracks) break
                walk(sub.key, depth - 1)
            }
        }
        walk(folderKeyOrParent, maxDepth)
        return collected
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

    suspend fun getAlbumsPaged(
        sectionId: String,
        sort: String = "addedAt:desc",
        start: Int = 0,
        size: Int = 120,
    ): PagedMediaResult = withContext(Dispatchers.IO) {
        val api = requireServerApi()
        val container = try {
            api.getLibraryItems(sectionId, type = 9, sort = sort, start = start, size = size).mediaContainer
        } catch (e: Exception) {
            Log.e("PleksAmp", "getAlbumsPaged failed (section=$sectionId, sort=$sort, start=$start): ${e.message}", e)
            throw e
        }
        val albums = container.allItems
        if (sort == "addedAt:desc" && start == 0 && albums.isNotEmpty()) {
            runCatching { cacheBucket("albums_recent", albums) }
        }
        PagedMediaResult(
            items = albums,
            totalSize = container.totalSize ?: (start + albums.size),
        )
    }

    suspend fun getAlbums(sectionId: String, sort: String = "addedAt:desc"): List<PlexMetadata> {
        return getAlbumsPaged(sectionId, sort = sort, start = 0, size = 140).items
    }

    suspend fun getCachedAlbums(): List<PlexMetadata> {
        return database.mediaCacheDao().getBucket("albums_recent").map { it.toMetadata() }
    }

    suspend fun getArtistsPaged(
        sectionId: String,
        sort: String = "titleSort:asc",
        start: Int = 0,
        size: Int = 120,
    ): PagedMediaResult = withContext(Dispatchers.IO) {
        val api = requireServerApi()
        val container = try {
            api.getLibraryItems(sectionId, type = 8, sort = sort, start = start, size = size).mediaContainer
        } catch (e: Exception) {
            Log.e("PleksAmp", "getArtistsPaged failed (section=$sectionId, sort=$sort, start=$start): ${e.message}", e)
            throw e
        }
        val artists = container.allItems
        PagedMediaResult(
            items = artists,
            totalSize = container.totalSize ?: (start + artists.size),
        )
    }

    suspend fun getArtists(sectionId: String, sort: String = "titleSort:asc"): List<PlexMetadata> {
        return getArtistsPaged(sectionId, sort = sort, start = 0, size = 140).items
    }

    suspend fun getFirstCharacters(sectionId: String, type: Int): List<PlexSection> {
        val api = requireServerApi()
        return runCatching { api.getFirstCharacters(sectionId, type).mediaContainer.directories }
            .getOrDefault(emptyList())
    }

    suspend fun getAlbumWithTracks(albumRatingKey: String): Pair<PlexMetadata?, List<PlexMetadata>> {
        val api = requireServerApi()
        val cleanKey = albumRatingKey.trim()
        if (cleanKey.isBlank()) return null to emptyList()

        val album = runCatching {
            api.getMetadata(cleanKey).mediaContainer.metadata.firstOrNull()
        }.getOrNull()

        val rawChildren = runCatching {
            api.getChildren(cleanKey).mediaContainer.allItems
        }.getOrDefault(emptyList())

        val tracks = rawChildren
            .filter { it.isPlayableTrack }
            .sortedWith(
                compareBy<PlexMetadata> { it.parentIndex ?: 1 }
                    .thenBy { it.index ?: Int.MAX_VALUE }
            )

        return album to tracks
    }

    suspend fun getSonicallySimilarAlbums(albumRatingKey: String): List<PlexMetadata> {
        if (albumRatingKey.isBlank()) return emptyList()
        val api = requireServerApi()
        return runCatching {
            api.getSonicallySimilar(albumRatingKey, limit = 12, maxDistance = 0.35f).mediaContainer.metadata
        }.getOrDefault(emptyList())
    }

    suspend fun getArtistAlbums(artistRatingKey: String): Pair<PlexMetadata?, List<PlexMetadata>> {
        val api = requireServerApi()
        val cleanKey = artistRatingKey.trim()
        if (cleanKey.isBlank()) return null to emptyList()

        val artist = runCatching {
            api.getMetadata(cleanKey).mediaContainer.metadata.firstOrNull()
        }.getOrNull()

        val rawChildren = runCatching {
            api.getChildren(cleanKey).mediaContainer.allItems
        }.getOrDefault(emptyList())

        // Filter out synthetic Plex "All Tracks" directory entries that lack a real album ratingKey
        val albums = rawChildren.filter { child ->
            !child.key.endsWith("/allLeaves") && child.resolvedRatingKey.isNotBlank()
        }

        return artist to albums
    }

    suspend fun getArtistTopTracks(sectionId: String, artistRatingKey: String): List<PlexMetadata> {
        if (artistRatingKey.isBlank()) return emptyList()
        val api = requireServerApi()
        return runCatching {
            api.getArtistTopTracks(sectionId, artistId = artistRatingKey).mediaContainer.metadata
                .filter { it.isPlayableTrack }
        }.getOrDefault(emptyList())
    }

    suspend fun getSonicallySimilarTracks(trackRatingKey: String): List<PlexMetadata> {
        if (trackRatingKey.isBlank()) return emptyList()
        val api = requireServerApi()
        return runCatching {
            api.getSonicallySimilar(trackRatingKey, limit = 25).mediaContainer.metadata
                .filter { it.isPlayableTrack }
        }.getOrDefault(emptyList())
    }

    /**
     * Some Plex endpoints (Hubs, Search, Folders) omit the nested Media/Part stream URL.
     * Hydrating on-demand ensures every clicked track actually streams cleanly.
     */
    suspend fun hydrateTrackIfNeeded(track: PlexMetadata): PlexMetadata {
        if (track.primaryPart != null) return track
        val key = track.resolvedRatingKey
        if (key.isBlank()) return track
        val api = runCatching { requireServerApi() }.getOrNull() ?: return track
        return runCatching {
            api.getMetadata(key).mediaContainer.metadata.firstOrNull() ?: track
        }.getOrDefault(track)
    }

    suspend fun startStationOrRadio(keyPath: String, machineId: String?): List<PlexMetadata> {
        if (keyPath.isBlank()) return emptyList()
        val api = requireServerApi()
        return try {
            if (keyPath.contains("stations") || keyPath.contains("radio")) {
                val uri = if (!machineId.isNullOrBlank()) {
                    "server://$machineId/com.plexapp.plugins.library$keyPath"
                } else {
                    keyPath
                }
                api.createPlayQueue(uri = uri).mediaContainer.metadata.filter { it.isPlayableTrack }
            } else {
                api.getRawContainer(keyPath.trimStart('/')).mediaContainer.metadata.filter { it.isPlayableTrack }
            }
        } catch (_: Exception) {
            runCatching {
                api.getRawContainer(keyPath.trimStart('/')).mediaContainer.metadata.filter { it.isPlayableTrack }
            }.getOrDefault(emptyList())
        }
    }

    suspend fun search(sectionId: String, query: String): List<PlexHub> {
        if (query.isBlank()) return emptyList()
        val api = requireServerApi()
        return api.search(query = query.trim(), sectionId = sectionId).mediaContainer.hubs
            .filter { it.items.isNotEmpty() && it.type in setOf("track", "album", "artist", "playlist", "collection") }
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
        if (ratingKey.isBlank()) return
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
                cacheKey = "${bucket}_${idx}_${item.resolvedRatingKey}",
                bucket = bucket,
                sortOrder = idx,
                ratingKey = item.resolvedRatingKey,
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
