package com.amptv.plex.data.repository

import android.util.Log
import android.util.LruCache
import com.amptv.plex.data.local.AmpDatabase
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.local.AudioOutputMode
import com.amptv.plex.data.local.AuthStore
import com.amptv.plex.data.local.CachedMediaEntity
import com.amptv.plex.data.local.CrossfadeOption
import com.amptv.plex.data.local.DjMode
import com.amptv.plex.data.local.EqPreset
import com.amptv.plex.data.local.PendingScrobbleDao
import com.amptv.plex.data.local.PlayHistoryEntity
import com.amptv.plex.data.local.SavedQueueEntity
import com.amptv.plex.data.local.TrackBookmarkEntity
import com.amptv.plex.data.local.VisualizerMode
import com.amptv.plex.data.plex.PlexMedia
import com.amptv.plex.data.plex.PlexPart
import com.amptv.plex.data.plex.PlexStream
import com.amptv.plex.data.plex.LrcParser
import com.amptv.plex.data.plex.LyricLine
import com.amptv.plex.data.plex.PlexConnection
import com.amptv.plex.data.plex.PlexHeaderInterceptor
import com.amptv.plex.data.plex.PlexHeaders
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ResolvedServer(
    val resource: PlexResource,
    val bestConnection: PlexConnection,
)

data class ServerWithLibraries(
    val server: ResolvedServer,
    val libraries: List<PlexSection>,
)

data class PagedMediaResult(
    val items: List<PlexMetadata>,
    val totalSize: Int,
)

enum class DolbyStreamFormat(
    val extension: String,
    val protocol: String,
    val container: String,
) {
    HLS_TS("m3u8", "hls", "mpegts"),
    HTTP_MKV("mkv", "http", "mkv"),
    HTTP_AC3("ac3", "http", "ac3"),
}

data class LibraryTabSnapshot(
    val items: List<PlexMetadata>,
    val totalSize: Int,
    val sortKey: String,
    val selectedCharKey: String?,
    val selectedCharLabel: String?,
    val firstVisibleIndex: Int = 0,
    val firstVisibleOffset: Int = 0,
    val timestampMs: Long = System.currentTimeMillis(),
)

data class ArtistDetailBundle(
    val artist: PlexMetadata?,
    val albums: List<PlexMetadata>,
    val topTracks: List<PlexMetadata>,
    val similarArtists: List<PlexMetadata>,
    val musicVideos: List<PlexMetadata> = emptyList(),
)

data class SavedSessionData(
    val tracks: List<PlexMetadata>,
    val index: Int,
    val positionMs: Long,
    val djMode: DjMode,
)

data class LinerNotesBundle(
    val album: PlexMetadata?,
    val artist: PlexMetadata?,
    val moreFromLabel: List<PlexMetadata>,
    val moreFromYear: List<PlexMetadata>,
)

data class RadioBundle(
    val stations: List<PlexMetadata>,
    val moods: List<PlexSection>,
    val styles: List<PlexSection>,
    val decades: List<PlexSection>,
)

data class TrackRadioResult(
    val tracks: List<PlexMetadata>,
    val sourceLabel: String,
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

    private val lyricsService = LyricsService(baseOkHttpClient)

    @Volatile
    private var cachedClientId: String = ""

    @Volatile
    private var cachedAccountToken: String? = null

    @Volatile
    private var cachedServerUrl: String? = null

    @Volatile
    private var cachedServerToken: String? = null

    @Volatile
    private var cachedSectionId: String? = null

    @Volatile
    private var serverApi: PlexServerApi? = null

    private val albumDetailCache = LruCache<String, Pair<PlexMetadata?, List<PlexMetadata>>>(60)
    private val artistDetailCache = LruCache<String, ArtistDetailBundle>(50)
    private val firstCharCache = ConcurrentHashMap<String, List<PlexSection>>()
    private val homeHubsCache = ConcurrentHashMap<String, Pair<Long, List<PlexHub>>>()
    private val smartShelvesCache = ConcurrentHashMap<String, Pair<Long, List<PlexHub>>>()
    private val radioBundleCache = ConcurrentHashMap<String, Pair<Long, RadioBundle>>()
    private val browseTabSnapshots = ConcurrentHashMap<String, LibraryTabSnapshot>()

    private val _recentlyPlayedVersion = MutableStateFlow(0)
    val recentlyPlayedVersion: StateFlow<Int> = _recentlyPlayedVersion.asStateFlow()

    private val _libraryContextVersion = MutableStateFlow(0)
    val libraryContextVersion: StateFlow<Int> = _libraryContextVersion.asStateFlow()

    val sessionFlow: Flow<AmpSession> = authStore.sessionFlow

    fun pendingScrobbleDao(): PendingScrobbleDao = database.pendingScrobbleDao()
    fun currentClientId(): String = cachedClientId
    fun currentServerUrl(): String? = cachedServerUrl
    fun currentServerToken(): String? = cachedServerToken
    fun currentSectionId(): String? = cachedSectionId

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
        cachedSectionId = session.musicSectionId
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

    fun getBrowseSnapshot(tabKey: String): LibraryTabSnapshot? = browseTabSnapshots[tabKey]

    fun saveBrowseSnapshot(tabKey: String, snapshot: LibraryTabSnapshot) {
        browseTabSnapshots[tabKey] = snapshot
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
            clearMemoryCaches()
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
                    val probed = ordered.map { conn ->
                        async { conn to probeConnection(probeClient, conn.uri, resource.accessToken!!) }
                    }.awaitAll()
                    val best = probed.firstOrNull { it.second }?.first ?: ordered.firstOrNull()
                    best?.let { ResolvedServer(resource, it) }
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
        clearMemoryCaches()
        val api = bindServer(resolved.bestConnection.uri, token)
        return api.getLibraries().mediaContainer.directories.filter { it.type == "artist" }
    }

    suspend fun selectMusicLibrary(section: PlexSection) {
        cachedSectionId = section.key
        clearMemoryCaches()
        database.mediaCacheDao().clearAll()
        authStore.saveMusicSection(section.key, section.title)
        _libraryContextVersion.value += 1
    }

    suspend fun getMusicLibraries(): List<PlexSection> = withContext(Dispatchers.IO) {
        runCatching {
            requireServerApi().getLibraries().mediaContainer.directories.filter { it.type == "artist" }
        }.getOrDefault(emptyList())
    }

    suspend fun discoverServersWithMusicLibraries(): List<ServerWithLibraries> = withContext(Dispatchers.IO) {
        val servers = discoverServers()
        val client = baseOkHttpClient.newBuilder()
            .connectTimeout(2500, TimeUnit.MILLISECONDS)
            .readTimeout(3500, TimeUnit.MILLISECONDS)
            .build()
        coroutineScope {
            servers.map { srv ->
                async {
                    val libs = runCatching {
                        val token = srv.resource.accessToken ?: cachedAccountToken ?: ""
                        val api = Retrofit.Builder()
                            .baseUrl("${srv.bestConnection.uri.trimEnd('/')}/")
                            .client(
                                client.newBuilder()
                                    .addInterceptor(PlexHeaderInterceptor({ cachedClientId }, { token }))
                                    .build()
                            )
                            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                            .build()
                            .create(PlexServerApi::class.java)
                        api.getLibraries().mediaContainer.directories.filter { it.type == "artist" }
                    }.getOrDefault(emptyList())
                    if (libs.isNotEmpty()) ServerWithLibraries(srv, libs) else null
                }
            }.awaitAll().filterNotNull()
        }
    }

    suspend fun switchServerAndLibrary(server: ResolvedServer, section: PlexSection) {
        val token = server.resource.accessToken ?: cachedAccountToken ?: ""
        authStore.saveServerConnection(
            serverUrl = server.bestConnection.uri,
            serverToken = token,
            serverName = server.resource.name,
            machineIdentifier = server.resource.clientIdentifier,
            isLocal = server.bestConnection.local,
        )
        bindServer(server.bestConnection.uri, token)
        cachedSectionId = section.key
        clearMemoryCaches()
        database.mediaCacheDao().clearAll()
        authStore.saveMusicSection(section.key, section.title)
        _libraryContextVersion.value += 1
    }

    suspend fun getHomeHubs(sectionId: String, forceRefresh: Boolean = false): List<PlexHub> {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            homeHubsCache[sectionId]?.let { (ts, cached) ->
                if (now - ts < CACHE_TTL_MS && cached.isNotEmpty()) return cached
            }
        }
        val api = requireServerApi()
        val hubs = api.getMusicHubs(sectionId).mediaContainer.hubs
            .filter { it.items.isNotEmpty() }

        if (hubs.isNotEmpty()) {
            homeHubsCache[sectionId] = now to hubs
        }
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

    suspend fun getRadioBundle(sectionId: String, forceRefresh: Boolean = false): RadioBundle = coroutineScope {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            radioBundleCache[sectionId]?.let { (ts, cached) ->
                if (now - ts < CACHE_TTL_MS) return@coroutineScope cached
            }
        }
        val stationsDef = async(Dispatchers.IO) { runCatching { getStations(sectionId) }.getOrDefault(emptyList()) }
        val moodsDef = async(Dispatchers.IO) { runCatching { getSectionTags(sectionId, "mood").take(24) }.getOrDefault(emptyList()) }
        val stylesDef = async(Dispatchers.IO) { runCatching { getSectionTags(sectionId, "style").take(24) }.getOrDefault(emptyList()) }
        val decadesDef = async(Dispatchers.IO) { runCatching { getSectionTags(sectionId, "decade").take(16) }.getOrDefault(emptyList()) }
        val bundle = RadioBundle(
            stations = stationsDef.await(),
            moods = moodsDef.await(),
            styles = stylesDef.await(),
            decades = decadesDef.await(),
        )
        if (bundle.stations.isNotEmpty() || bundle.moods.isNotEmpty()) {
            radioBundleCache[sectionId] = now to bundle
        }
        bundle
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

    suspend fun getPlaylistDetail(playlistRatingKey: String): Pair<PlexMetadata?, List<PlexMetadata>> = coroutineScope {
        val api = requireServerApi()
        val metaDef = async(Dispatchers.IO) { runCatching { api.getMetadata(playlistRatingKey).mediaContainer.metadata.firstOrNull() }.getOrNull() }
        val tracksDef = async(Dispatchers.IO) {
            runCatching {
                api.getPlaylistItems(playlistRatingKey).mediaContainer.metadata.filter { it.isPlayableTrack }
            }.getOrDefault(emptyList())
        }
        metaDef.await() to tracksDef.await()
    }

    suspend fun getCollections(sectionId: String): List<PlexMetadata> {
        val api = requireServerApi()
        return runCatching { api.getCollections(sectionId).mediaContainer.allItems }
            .getOrDefault(emptyList())
    }

    suspend fun getCollectionItems(collectionRatingKey: String): Pair<PlexMetadata?, List<PlexMetadata>> = coroutineScope {
        val api = requireServerApi()
        val metaDef = async(Dispatchers.IO) { runCatching { api.getMetadata(collectionRatingKey).mediaContainer.metadata.firstOrNull() }.getOrNull() }
        val itemsDef = async(Dispatchers.IO) {
            val primary = runCatching { api.getCollectionItems(collectionRatingKey).mediaContainer.allItems }.getOrNull()
            if (!primary.isNullOrEmpty()) {
                primary
            } else {
                runCatching { api.getChildren(collectionRatingKey).mediaContainer.allItems }.getOrDefault(emptyList())
            }
        }
        metaDef.await() to itemsDef.await()
    }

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

    suspend fun getGenres(sectionId: String): List<PlexSection> = withContext(Dispatchers.IO) {
        val api = requireServerApi()
        runCatching { api.getSectionTags(sectionId, "genre", type = 9).mediaContainer.directories }
            .getOrDefault(emptyList())
            .filter { it.title.isNotBlank() }
    }

    suspend fun getRecordLabels(sectionId: String): List<PlexSection> = withContext(Dispatchers.IO) {
        val api = requireServerApi()
        runCatching { api.getSectionTags(sectionId, "studio", type = 9).mediaContainer.directories }
            .getOrDefault(emptyList())
            .filter { it.title.isNotBlank() }
    }

    suspend fun getAlbumsByTagPaged(
        sectionId: String,
        tagType: String,
        tagKey: String,
        sort: String = "year:desc",
        start: Int = 0,
        size: Int = 60,
    ): PagedMediaResult = withContext(Dispatchers.IO) {
        val api = requireServerApi()
        val normalized = tagKey.trim()
        val resp = when (tagType.lowercase()) {
            "genre" -> api.getLibraryItemsByFilter(
                sectionId = sectionId,
                type = 9,
                sort = sort,
                genreKey = normalized,
                startHeader = start,
                sizeHeader = size,
                start = start,
                size = size,
            )
            "label", "studio" -> api.getLibraryItemsByFilter(
                sectionId = sectionId,
                type = 9,
                sort = sort,
                studioKey = normalized,
                startHeader = start,
                sizeHeader = size,
                start = start,
                size = size,
            )
            "collection" -> api.getLibraryItemsByFilter(
                sectionId = sectionId,
                type = 9,
                sort = sort,
                collectionKey = normalized,
                startHeader = start,
                sizeHeader = size,
                start = start,
                size = size,
            )
            else -> api.getLibraryItems(
                sectionId = sectionId,
                type = 9,
                sort = sort,
                startHeader = start,
                sizeHeader = size,
                start = start,
                size = size,
            )
        }.mediaContainer
        PagedMediaResult(
            items = resp.allItems,
            totalSize = resp.totalSize ?: (start + resp.allItems.size),
        )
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
        size: Int = 60,
        charKey: String? = null,
    ): PagedMediaResult = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        val api = requireServerApi()
        val safeCharKey = if (charKey == "#") "%23" else charKey
        val container = try {
            if (!safeCharKey.isNullOrBlank()) {
                api.getLibraryItemsByFirstChar(
                    sectionId = sectionId,
                    charKey = safeCharKey,
                    type = 9,
                    sort = sort,
                    startHeader = start,
                    sizeHeader = size,
                    start = start,
                    size = size,
                ).mediaContainer
            } else {
                api.getLibraryItems(
                    sectionId = sectionId,
                    type = 9,
                    sort = sort,
                    startHeader = start,
                    sizeHeader = size,
                    start = start,
                    size = size,
                ).mediaContainer
            }
        } catch (e: Exception) {
            Log.e("PleksAmp", "getAlbumsPaged failed (section=$sectionId, sort=$sort, char=$charKey, start=$start): ${e.message}", e)
            throw e
        }
        val albums = container.allItems
        val dt = System.currentTimeMillis() - t0
        Log.i("PleksAmp", "getAlbumsPaged(sort=$sort, char=$charKey, start=$start) -> ${albums.size}/${container.totalSize} in ${dt}ms")
        if (charKey == null && sort == "addedAt:desc" && start == 0 && albums.isNotEmpty()) {
            runCatching { cacheBucket("albums_recent", albums) }
        }
        PagedMediaResult(
            items = albums,
            totalSize = container.totalSize ?: (start + albums.size),
        )
    }

    suspend fun getCachedAlbums(): List<PlexMetadata> {
        return database.mediaCacheDao().getBucket("albums_recent").map { it.toMetadata() }
    }

    suspend fun getArtistsPaged(
        sectionId: String,
        sort: String = "titleSort:asc",
        start: Int = 0,
        size: Int = 60,
        charKey: String? = null,
    ): PagedMediaResult = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        val api = requireServerApi()
        val safeCharKey = if (charKey == "#") "%23" else charKey
        val container = try {
            if (!safeCharKey.isNullOrBlank()) {
                api.getLibraryItemsByFirstChar(
                    sectionId = sectionId,
                    charKey = safeCharKey,
                    type = 8,
                    sort = sort,
                    startHeader = start,
                    sizeHeader = size,
                    start = start,
                    size = size,
                ).mediaContainer
            } else {
                api.getLibraryItems(
                    sectionId = sectionId,
                    type = 8,
                    sort = sort,
                    startHeader = start,
                    sizeHeader = size,
                    start = start,
                    size = size,
                ).mediaContainer
            }
        } catch (e: Exception) {
            Log.e("PleksAmp", "getArtistsPaged failed (section=$sectionId, sort=$sort, char=$charKey, start=$start): ${e.message}", e)
            throw e
        }
        val artists = container.allItems
        val dt = System.currentTimeMillis() - t0
        Log.i("PleksAmp", "getArtistsPaged(sort=$sort, char=$charKey, start=$start) -> ${artists.size}/${container.totalSize} in ${dt}ms")
        if (charKey == null && sort == "titleSort:asc" && start == 0 && artists.isNotEmpty()) {
            runCatching { cacheBucket("artists_az", artists) }
        }
        PagedMediaResult(
            items = artists,
            totalSize = container.totalSize ?: (start + artists.size),
        )
    }

    suspend fun getCachedArtists(): List<PlexMetadata> {
        return database.mediaCacheDao().getBucket("artists_az").map { it.toMetadata() }
    }

    suspend fun getFirstCharacters(sectionId: String, type: Int): List<PlexSection> {
        val key = "${sectionId}_$type"
        firstCharCache[key]?.let { return it }
        val api = requireServerApi()
        val result = runCatching { api.getFirstCharacters(sectionId, type).mediaContainer.directories }
            .getOrDefault(emptyList())
        if (result.isNotEmpty()) {
            firstCharCache[key] = result
        }
        return result
    }

    suspend fun getAlbumWithTracks(
        albumRatingKey: String,
        forceRefresh: Boolean = false,
    ): Pair<PlexMetadata?, List<PlexMetadata>> = coroutineScope {
        val cleanKey = albumRatingKey.trim()
        if (cleanKey.isBlank()) return@coroutineScope null to emptyList()

        if (!forceRefresh) {
            synchronized(albumDetailCache) { albumDetailCache.get(cleanKey) }?.let { return@coroutineScope it }
        }

        val api = requireServerApi()
        val albumDef = async(Dispatchers.IO) {
            runCatching { api.getMetadata(cleanKey, includeRelated = 0).mediaContainer.metadata.firstOrNull() }.getOrNull()
        }
        val childrenDef = async(Dispatchers.IO) {
            runCatching { api.getChildren(cleanKey).mediaContainer.allItems }.getOrDefault(emptyList())
        }

        val album = albumDef.await()
        val rawChildren = childrenDef.await()
        val tracks = rawChildren
            .filter { it.isPlayableTrack }
            .sortedWith(
                compareBy<PlexMetadata> { it.parentIndex ?: 1 }
                    .thenBy { it.index ?: Int.MAX_VALUE }
            )

        val result = album to tracks
        if (album != null || tracks.isNotEmpty()) {
            synchronized(albumDetailCache) { albumDetailCache.put(cleanKey, result) }
        }
        result
    }

    suspend fun getSonicallySimilarAlbums(albumRatingKey: String): List<PlexMetadata> {
        if (albumRatingKey.isBlank()) return emptyList()
        val api = requireServerApi()
        return runCatching {
            api.getSonicallySimilar(albumRatingKey, limit = 12, maxDistance = 0.35f).mediaContainer.metadata
        }.getOrDefault(emptyList())
    }

    suspend fun getArtistAlbums(artistRatingKey: String): Pair<PlexMetadata?, List<PlexMetadata>> {
        return getArtistAlbumsMerged(cachedSectionId, artistRatingKey)
    }

    suspend fun getArtistAlbumsMerged(
        sectionId: String?,
        artistRatingKey: String,
    ): Pair<PlexMetadata?, List<PlexMetadata>> = coroutineScope {
        val cleanKey = artistRatingKey.trim()
        if (cleanKey.isBlank()) return@coroutineScope null to emptyList()
        val api = requireServerApi()

        val artistDef = async(Dispatchers.IO) {
            runCatching { api.getMetadata(cleanKey, includeRelated = 0).mediaContainer.metadata.firstOrNull() }.getOrNull()
        }
        val childrenDef = async(Dispatchers.IO) {
            runCatching { api.getChildren(cleanKey).mediaContainer.allItems }.getOrDefault(emptyList())
        }
        val queryDef = async(Dispatchers.IO) {
            if (!sectionId.isNullOrBlank()) {
                runCatching {
                    api.getArtistAlbumsByQuery(sectionId, artistId = cleanKey).mediaContainer.allItems
                }.getOrDefault(emptyList())
            } else emptyList()
        }

        val artist = artistDef.await()
        val childAlbums = childrenDef.await().filter { child ->
            !child.key.endsWith("/allLeaves") && child.resolvedRatingKey.isNotBlank()
        }
        val queryAlbums = queryDef.await().filter { child ->
            !child.key.endsWith("/allLeaves") && child.resolvedRatingKey.isNotBlank()
        }
        val merged = (childAlbums + queryAlbums).distinctBy { it.resolvedRatingKey }
        artist to merged
    }

    suspend fun getArtistDetailBundle(
        sectionId: String,
        artistRatingKey: String,
        forceRefresh: Boolean = false,
    ): ArtistDetailBundle = coroutineScope {
        val cleanKey = artistRatingKey.trim()
        if (cleanKey.isBlank()) {
            return@coroutineScope ArtistDetailBundle(null, emptyList(), emptyList(), emptyList())
        }
        val cacheKey = "${sectionId}_$cleanKey"
        if (!forceRefresh) {
            synchronized(artistDetailCache) { artistDetailCache.get(cacheKey) }?.let { return@coroutineScope it }
        }

        val api = requireServerApi()
        val artistDef = async(Dispatchers.IO) {
            runCatching {
                api.getMetadataWithExtras(cleanKey, includeRelated = 1, includeExtras = 1)
                    .mediaContainer.metadata.firstOrNull()
            }.getOrNull()
                ?: runCatching { api.getMetadata(cleanKey, includeRelated = 1).mediaContainer.metadata.firstOrNull() }.getOrNull()
        }
        val childrenDef = async(Dispatchers.IO) {
            runCatching { api.getChildren(cleanKey).mediaContainer.allItems }.getOrDefault(emptyList())
        }
        val queryAlbumsDef = async(Dispatchers.IO) {
            runCatching { api.getArtistAlbumsByQuery(sectionId, artistId = cleanKey).mediaContainer.allItems }.getOrDefault(emptyList())
        }
        val topTracksDef = async(Dispatchers.IO) {
            runCatching {
                api.getArtistTopTracks(sectionId, artistId = cleanKey).mediaContainer.metadata
                    .filter { it.isPlayableTrack }
            }.getOrDefault(emptyList())
        }
        val extrasFallbackDef = async(Dispatchers.IO) {
            runCatching {
                api.getExtras(cleanKey).mediaContainer.metadata.filter { it.isPlayableVideo }
            }.getOrDefault(emptyList())
        }

        val artist = artistDef.await()
        val childAlbums = childrenDef.await().filter { !it.key.endsWith("/allLeaves") && it.resolvedRatingKey.isNotBlank() }
        val queryAlbums = queryAlbumsDef.await().filter { !it.key.endsWith("/allLeaves") && it.resolvedRatingKey.isNotBlank() }
        val albums = (childAlbums + queryAlbums).distinctBy { it.resolvedRatingKey }
        val topTracks = topTracksDef.await()

        val inlineVideos = artist?.extras?.metadata?.filter { it.isPlayableVideo }.orEmpty()
        val musicVideos = (inlineVideos.ifEmpty { extrasFallbackDef.await() })
            .distinctBy { it.resolvedRatingKey }

        val relatedArtists = artist?.related?.hubs
            ?.flatMap { it.items }
            ?.filter { it.type == "artist" && it.resolvedRatingKey.isNotBlank() && it.resolvedRatingKey != cleanKey }
            ?.distinctBy { it.resolvedRatingKey }
            ?.take(12)
            .orEmpty()

        val bundle = ArtistDetailBundle(
            artist = artist,
            albums = albums,
            topTracks = topTracks,
            similarArtists = relatedArtists,
            musicVideos = musicVideos,
        )
        if (artist != null || albums.isNotEmpty()) {
            synchronized(artistDetailCache) { artistDetailCache.put(cacheKey, bundle) }
        }
        bundle
    }

    suspend fun getSimilarArtistsSonic(artistRatingKey: String): List<PlexMetadata> {
        if (artistRatingKey.isBlank()) return emptyList()
        val api = requireServerApi()
        return runCatching {
            api.getSonicallySimilar(artistRatingKey, limit = 12, maxDistance = 0.5f).mediaContainer.metadata
                .filter { it.type == "artist" && it.resolvedRatingKey.isNotBlank() && it.resolvedRatingKey != artistRatingKey }
        }.getOrDefault(emptyList())
    }

    suspend fun getArtistTopTracks(sectionId: String, artistRatingKey: String): List<PlexMetadata> {
        if (artistRatingKey.isBlank()) return emptyList()
        val api = requireServerApi()
        return runCatching {
            api.getArtistTopTracks(sectionId, artistId = artistRatingKey).mediaContainer.metadata
                .filter { it.isPlayableTrack }
        }.getOrDefault(emptyList())
    }

    suspend fun getArtistAllTracks(sectionId: String, artistRatingKey: String): List<PlexMetadata> {
        if (artistRatingKey.isBlank()) return emptyList()
        val api = requireServerApi()
        return runCatching {
            api.getArtistAllTracks(sectionId, artistId = artistRatingKey).mediaContainer.metadata
                .filter { it.isPlayableTrack }
        }.getOrDefault(emptyList())
    }

    suspend fun getTrackExtras(ratingKey: String): List<PlexMetadata> = withContext(Dispatchers.IO) {
        if (ratingKey.isBlank()) return@withContext emptyList()
        val api = requireServerApi()
        val inline = runCatching {
            api.getMetadataWithExtras(ratingKey, includeRelated = 0, includeExtras = 1, includeReviews = 0)
                .mediaContainer.metadata.firstOrNull()?.extras?.metadata?.filter { it.isPlayableVideo }.orEmpty()
        }.getOrDefault(emptyList())
        if (inline.isNotEmpty()) return@withContext inline
        runCatching {
            api.getExtras(ratingKey).mediaContainer.metadata.filter { it.isPlayableVideo }
        }.getOrDefault(emptyList())
    }

    suspend fun computeSonicPath(
        sectionId: String,
        startTrackKey: String,
        endTrackKey: String,
        maxResults: Int = 6,
    ): List<PlexMetadata> = withContext(Dispatchers.IO) {
        if (sectionId.isBlank() || startTrackKey.isBlank() || endTrackKey.isBlank()) return@withContext emptyList()
        val api = runCatching { requireServerApi() }.getOrNull() ?: return@withContext emptyList()
        runCatching {
            api.computeSonicPath(sectionId, startTrackKey, endTrackKey, maxResults = maxResults)
                .mediaContainer.metadata.filter { it.isPlayableTrack }
        }.getOrDefault(emptyList())
    }

    suspend fun getMultiArtistTracks(
        sectionId: String,
        artistIds: List<String>,
        sort: String = "random",
        size: Int = 80,
    ): List<PlexMetadata> = withContext(Dispatchers.IO) {
        if (sectionId.isBlank() || artistIds.isEmpty()) return@withContext emptyList()
        val api = requireServerApi()
        runCatching {
            api.getMultiArtistTracks(
                sectionId = sectionId,
                artistIdsCsv = artistIds.joinToString(","),
                sort = sort,
                size = size,
            ).mediaContainer.metadata.filter { it.isPlayableTrack }
        }.getOrDefault(emptyList())
    }

    suspend fun getTracksByGenre(sectionId: String, genreTag: String, size: Int = 30): List<PlexMetadata> = withContext(Dispatchers.IO) {
        if (sectionId.isBlank() || genreTag.isBlank()) return@withContext emptyList()
        val api = requireServerApi()
        runCatching {
            api.getTracksByGenre(sectionId, genre = genreTag, size = size).mediaContainer.metadata
                .filter { it.isPlayableTrack }
        }.getOrDefault(emptyList())
    }

    suspend fun getRandomTracks(sectionId: String, size: Int = 30): List<PlexMetadata> = withContext(Dispatchers.IO) {
        if (sectionId.isBlank()) return@withContext emptyList()
        val api = requireServerApi()
        runCatching {
            api.getRandomTracks(sectionId, size = size).mediaContainer.metadata.filter { it.isPlayableTrack }
        }.getOrDefault(emptyList())
    }

    suspend fun getServerPlaybackHistory(
        sectionId: String? = null,
        viewedAfterEpochSec: Long? = null,
        size: Int = 500,
    ): List<PlexMetadata>? = withContext(Dispatchers.IO) {
        val api = runCatching { requireServerApi() }.getOrNull() ?: return@withContext null
        runCatching {
            api.getPlaybackHistory(
                sectionId = sectionId,
                viewedAfterEpochSec = viewedAfterEpochSec,
                startHeader = 0,
                sizeHeader = size,
                start = 0,
                size = size,
            ).mediaContainer.metadata
        }.getOrNull()
    }

    suspend fun getMostPlayedItems(sectionId: String, type: Int, size: Int = 25): List<PlexMetadata> = withContext(Dispatchers.IO) {
        if (sectionId.isBlank()) return@withContext emptyList()
        val api = requireServerApi()
        runCatching {
            api.getMostPlayedItems(sectionId, type = type, size = size).mediaContainer.metadata
        }.getOrDefault(emptyList())
    }

    suspend fun getMetadataByRatingKeys(keys: List<String>): List<PlexMetadata> = withContext(Dispatchers.IO) {
        val clean = keys.map { it.trim() }.filter { it.isNotBlank() }
        if (clean.isEmpty()) return@withContext emptyList()
        val api = runCatching { requireServerApi() }.getOrNull() ?: return@withContext emptyList()
        coroutineScope {
            clean.chunked(6).flatMap { chunk ->
                chunk.map { key ->
                    async {
                        runCatching {
                            api.getMetadata(key, includeRelated = 0).mediaContainer.metadata.firstOrNull()
                        }.getOrNull()
                    }
                }.awaitAll().filterNotNull()
            }
        }
    }

    suspend fun resolvePlayMediaTracks(containerKey: String?, key: String?): Pair<List<PlexMetadata>, Int> = withContext(Dispatchers.IO) {
        val api = runCatching { requireServerApi() }.getOrNull() ?: return@withContext emptyList<PlexMetadata>() to 0
        val cleanKey = key?.substringAfterLast("/")?.trim().orEmpty()
        val targetPath = containerKey?.takeIf { it.isNotBlank() }?.trimStart('/')
            ?: key?.takeIf { it.isNotBlank() }?.trimStart('/')
            ?: return@withContext emptyList<PlexMetadata>() to 0
        val tracks = runCatching {
            api.getRawContainer(targetPath).mediaContainer.metadata.filter { it.isPlayableTrack }
        }.getOrDefault(emptyList()).ifEmpty {
            if (cleanKey.isNotBlank()) {
                runCatching {
                    api.getMetadata(cleanKey, includeRelated = 0).mediaContainer.metadata.filter { it.isPlayableTrack }
                }.getOrDefault(emptyList())
            } else emptyList()
        }
        val startIdx = if (cleanKey.isNotBlank()) {
            tracks.indexOfFirst { it.resolvedRatingKey == cleanKey || it.key.endsWith("/$cleanKey") }.coerceAtLeast(0)
        } else 0
        tracks to startIdx
    }

    fun buildVideoDirectUrl(extra: PlexMetadata): String? {
        val partKey = extra.primaryPart?.key ?: return null
        val base = cachedServerUrl ?: return null
        val token = cachedServerToken ?: return null
        return "$base$partKey?X-Plex-Token=$token"
    }

    fun buildVideoHlsUrl(extra: PlexMetadata): String? {
        val key = extra.resolvedRatingKey.takeIf { it.isNotBlank() } ?: return null
        val base = cachedServerUrl ?: return null
        val token = cachedServerToken ?: return null
        val pathEnc = URLEncoder.encode("/library/metadata/$key", "UTF-8")
        val sidEnc = URLEncoder.encode(cachedClientId.ifBlank { "pleksamp-tv" }, "UTF-8")
        val tokEnc = URLEncoder.encode(token, "UTF-8")
        return "$base/video/:/transcode/universal/start.m3u8?path=$pathEnc&mediaIndex=0&partIndex=0&protocol=hls&directPlay=0&directStream=1&videoQuality=100&maxVideoBitrate=20000&X-Plex-Session-Identifier=$sidEnc&X-Plex-Token=$tokEnc"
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
     * 3-Tier Track Radio that ALWAYS returns playable tracks even without Plex Pass Sonic Analysis:
     * 1) Plex Sonic /nearest
     * 2) Same Artist + matching Genre/Style tracks
     * 3) Shuffled library mix
     */
    suspend fun getTrackRadioWithFallback(sectionId: String?, track: PlexMetadata): TrackRadioResult {
        val sonic = getSonicallySimilarTracks(track.ratingKey)
        if (sonic.isNotEmpty()) {
            return TrackRadioResult(sonic, "Sonic Radio")
        }
        if (sectionId.isNullOrBlank()) return TrackRadioResult(emptyList(), "None")

        val api = requireServerApi()
        val hydrated = hydrateTrackIfNeeded(track)
        val collected = mutableListOf<PlexMetadata>()

        val artistId = hydrated.grandparentRatingKey
        if (!artistId.isNullOrBlank()) {
            val artistTracks = getArtistAllTracks(sectionId, artistId)
                .filter { it.resolvedRatingKey != track.resolvedRatingKey }
                .take(10)
            collected.addAll(artistTracks)
        }

        val genreTag = hydrated.genres.firstOrNull()?.tag
        if (!genreTag.isNullOrBlank()) {
            val genreTracks = runCatching {
                api.getTracksByGenre(sectionId, genre = genreTag).mediaContainer.metadata
                    .filter { it.isPlayableTrack && it.resolvedRatingKey != track.resolvedRatingKey }
            }.getOrDefault(emptyList())
            collected.addAll(genreTracks)
        }

        val deduped = collected.distinctBy { it.resolvedRatingKey }
        if (deduped.size >= 5) {
            return TrackRadioResult(deduped.shuffled().take(25), "Artist & Genre Mix")
        }

        val randomMix = runCatching {
            api.getRandomTracks(sectionId).mediaContainer.metadata
                .filter { it.isPlayableTrack && it.resolvedRatingKey != track.resolvedRatingKey }
        }.getOrDefault(emptyList())
        val combined = (deduped + randomMix).distinctBy { it.resolvedRatingKey }.take(25)
        return TrackRadioResult(combined, "Library Mix")
    }

    /**
     * 3-Tier Guest DJ pick (works for Stretch, Freeze, and Twofer even without Plex Pass).
     */
    suspend fun getDjPicksWithFallback(
        sectionId: String,
        mode: DjMode,
        track: PlexMetadata,
        existingKeys: Set<String>,
    ): List<PlexMetadata> {
        if (mode == DjMode.OFF) return emptyList()
        val api = requireServerApi()
        return when (mode) {
            DjMode.STRETCH -> {
                val sonic = getSonicallySimilarTracks(track.ratingKey).filter { it.resolvedRatingKey !in existingKeys }
                if (sonic.isNotEmpty()) return sonic.take(1)
                val random = runCatching {
                    api.getRandomTracks(sectionId, size = 12).mediaContainer.metadata
                        .filter { it.isPlayableTrack && it.resolvedRatingKey !in existingKeys }
                }.getOrDefault(emptyList())
                random.take(1)
            }
            DjMode.FREEZE -> {
                val sonic = getSonicallySimilarTracks(track.ratingKey).filter { it.resolvedRatingKey !in existingKeys }
                if (sonic.isNotEmpty()) return sonic.take(4)
                val fallback = getTrackRadioWithFallback(sectionId, track).tracks
                    .filter { it.resolvedRatingKey !in existingKeys }
                fallback.take(4)
            }
            DjMode.TWOFER -> {
                val artistId = track.grandparentRatingKey
                if (!artistId.isNullOrBlank()) {
                    val artistTracks = getArtistTopTracks(sectionId, artistId)
                        .ifEmpty { getArtistAllTracks(sectionId, artistId) }
                        .filter { it.resolvedRatingKey !in existingKeys }
                    if (artistTracks.isNotEmpty()) return artistTracks.shuffled().take(1)
                }
                emptyList()
            }
            DjMode.OFF -> emptyList()
        }
    }

    suspend fun hydrateTrackIfNeeded(track: PlexMetadata): PlexMetadata {
        if (track.primaryPart != null) return track
        val key = track.resolvedRatingKey
        if (key.isBlank()) return track
        val api = runCatching { requireServerApi() }.getOrNull() ?: return track
        return runCatching {
            api.getMetadata(key, includeRelated = 0).mediaContainer.metadata.firstOrNull() ?: track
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
        val hydrated = if (track.lyricStream == null) hydrateTrackIfNeeded(track) else track
        val streamKey = hydrated.lyricStream?.key
        if (!streamKey.isNullOrBlank()) {
            val api = requireServerApi()
            val plexLyrics = runCatching {
                val raw = api.getRawText(streamKey.trimStart('/')).string()
                LrcParser.parseOrPlain(raw)
            }.getOrDefault(emptyList())
            if (plexLyrics.isNotEmpty()) return plexLyrics
        }
        // Fallback to LRCLIB synced/plain lyrics
        return lyricsService.fetchFromLrcLib(
            trackTitle = hydrated.title,
            artistName = hydrated.grandparentTitle,
            albumName = hydrated.parentTitle,
            durationMs = hydrated.duration,
        )
    }

    suspend fun rateTrack(ratingKey: String, starsOutOf5: Int): Boolean {
        if (ratingKey.isBlank()) return false
        val api = requireServerApi()
        val rating = if (starsOutOf5 <= 0) -1f else (starsOutOf5 * 2).toFloat()
        val okGet = runCatching {
            api.rate(ratingKey = ratingKey, rating = rating)
        }.isSuccess
        val ok = if (okGet) true else runCatching {
            api.ratePut(ratingKey = ratingKey, rating = rating)
        }.isSuccess
        if (ok) smartShelvesCache.clear()
        return ok
    }

    suspend fun getSmartShelves(sectionId: String, forceRefresh: Boolean = false): List<PlexHub> = coroutineScope {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            smartShelvesCache[sectionId]?.let { (ts, cached) ->
                if (now - ts < CACHE_TTL_MS && cached.isNotEmpty()) return@coroutineScope cached
            }
        }
        val api = requireServerApi()
        val fiveStarDeferred = async {
            runCatching {
                api.getFilteredAlbums(sectionId, sort = "userRating:desc", sizeHeader = 24, size = 24)
                    .mediaContainer.metadata
                    .filter { (it.userRating ?: 0f) >= 8f }
                    .take(16)
            }.getOrDefault(emptyList())
        }
        val unplayedDeferred = async {
            runCatching {
                api.getFilteredAlbums(sectionId, sort = "random", viewCount = 0, sizeHeader = 16, size = 16)
                    .mediaContainer.metadata
                    .take(16)
            }.getOrDefault(emptyList())
        }
        val heavyDeferred = async {
            runCatching {
                api.getFilteredAlbums(sectionId, sort = "viewCount:desc", sizeHeader = 20, size = 20)
                    .mediaContainer.metadata
                    .filter { (it.viewCount ?: 0) > 0 }
                    .take(16)
            }.getOrDefault(emptyList())
        }

        val shelves = buildList {
            val fiveStar = fiveStarDeferred.await()
            if (fiveStar.isNotEmpty()) {
                add(PlexHub(hubIdentifier = "smart.5star", title = "5-Star Vault", type = "album", metadata = fiveStar))
            }
            val unplayed = unplayedDeferred.await()
            if (unplayed.isNotEmpty()) {
                add(PlexHub(hubIdentifier = "smart.unplayed", title = "Unplayed Gems", type = "album", metadata = unplayed))
            }
            val heavy = heavyDeferred.await()
            if (heavy.isNotEmpty()) {
                add(PlexHub(hubIdentifier = "smart.heavy", title = "Heavy Rotation", type = "album", metadata = heavy))
            }
        }
        if (shelves.isNotEmpty()) {
            smartShelvesCache[sectionId] = now to shelves
        }
        shelves
    }

    suspend fun getLinerNotes(sectionId: String?, track: PlexMetadata): LinerNotesBundle = coroutineScope {
        val api = requireServerApi()
        val albumKey = track.parentRatingKey.orEmpty()
        val artistKey = track.grandparentRatingKey.orEmpty()

        val albumDeferred = async {
            if (albumKey.isBlank()) null
            else runCatching { api.getMetadataRich(albumKey).mediaContainer.metadata.firstOrNull() }.getOrNull()
        }
        val artistDeferred = async {
            if (artistKey.isBlank()) null
            else runCatching { api.getMetadataRich(artistKey).mediaContainer.metadata.firstOrNull() }.getOrNull()
        }

        val album = albumDeferred.await()
        val artist = artistDeferred.await()
        val year = album?.year ?: track.year
        val studio = album?.studio?.takeIf { it.isNotBlank() }

        val labelDeferred = async {
            if (sectionId.isNullOrBlank() || studio == null) emptyList()
            else runCatching {
                api.getFilteredAlbums(sectionId, sort = "year:desc", studio = studio, sizeHeader = 12, size = 12)
                    .mediaContainer.metadata
                    .filter { it.resolvedRatingKey != albumKey }
                    .take(10)
            }.getOrDefault(emptyList())
        }
        val yearDeferred = async {
            if (sectionId.isNullOrBlank() || year == null) emptyList()
            else runCatching {
                api.getFilteredAlbums(sectionId, sort = "addedAt:desc", year = year, sizeHeader = 12, size = 12)
                    .mediaContainer.metadata
                    .filter { it.resolvedRatingKey != albumKey }
                    .take(10)
            }.getOrDefault(emptyList())
        }

        LinerNotesBundle(
            album = album,
            artist = artist,
            moreFromLabel = labelDeferred.await(),
            moreFromYear = yearDeferred.await(),
        )
    }

    private suspend fun buildServerLibraryUri(ratingKeys: List<String>): String? {
        val clean = ratingKeys.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return null
        val machineId = authStore.sessionFlow.first().machineIdentifier?.takeIf { it.isNotBlank() }
            ?: runCatching { requireServerApi().getLibraries().mediaContainer.machineIdentifier }.getOrNull()
            ?: return null
        return "server://$machineId/com.plexapp.plugins.library/library/metadata/${clean.joinToString(",")}"
    }

    suspend fun createPlaylistFromTracks(title: String, tracks: List<PlexMetadata>): PlexMetadata? = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim().ifBlank { "PleksAmp Mix" }
        val keys = tracks.map { it.resolvedRatingKey }.filter { it.isNotBlank() }
        val uri = buildServerLibraryUri(keys) ?: return@withContext null
        runCatching {
            requireServerApi().createPlaylist(title = cleanTitle, uri = uri).mediaContainer.metadata.firstOrNull()
        }.onSuccess {
            Log.i("PleksAmp", "Created playlist '$cleanTitle' with ${keys.size} tracks")
        }.onFailure { err ->
            Log.w("PleksAmp", "createPlaylist failed: ${err.message}")
        }.getOrNull()
    }

    suspend fun addTracksToPlaylist(playlistRatingKey: String, tracks: List<PlexMetadata>): Boolean = withContext(Dispatchers.IO) {
        if (playlistRatingKey.isBlank()) return@withContext false
        val keys = tracks.map { it.resolvedRatingKey }.filter { it.isNotBlank() }
        val uri = buildServerLibraryUri(keys) ?: return@withContext false
        runCatching {
            requireServerApi().addToPlaylist(playlistRatingKey = playlistRatingKey, uri = uri)
        }.onSuccess {
            Log.i("PleksAmp", "Added ${keys.size} tracks to playlist $playlistRatingKey")
        }.onFailure { err ->
            Log.w("PleksAmp", "addToPlaylist failed: ${err.message}")
        }.isSuccess
    }

    suspend fun renamePlaylist(playlistRatingKey: String, newTitle: String): Boolean = withContext(Dispatchers.IO) {
        val cleanTitle = newTitle.trim()
        if (playlistRatingKey.isBlank() || cleanTitle.isBlank()) return@withContext false
        runCatching {
            requireServerApi().renamePlaylist(playlistRatingKey, cleanTitle).isSuccessful
        }.getOrDefault(false)
    }

    suspend fun deletePlaylist(playlistRatingKey: String): Boolean = withContext(Dispatchers.IO) {
        if (playlistRatingKey.isBlank()) return@withContext false
        runCatching {
            requireServerApi().deletePlaylist(playlistRatingKey).isSuccessful
        }.getOrDefault(false)
    }

    suspend fun removePlaylistItem(playlistRatingKey: String, playlistItemId: Long): Boolean = withContext(Dispatchers.IO) {
        if (playlistRatingKey.isBlank() || playlistItemId <= 0L) return@withContext false
        runCatching {
            requireServerApi().removePlaylistItem(playlistRatingKey, playlistItemId).isSuccessful
        }.getOrDefault(false)
    }

    suspend fun movePlaylistItem(
        playlistRatingKey: String,
        playlistItemId: Long,
        afterPlaylistItemId: Long?,
    ): Boolean = withContext(Dispatchers.IO) {
        if (playlistRatingKey.isBlank() || playlistItemId <= 0L) return@withContext false
        runCatching {
            requireServerApi().movePlaylistItem(playlistRatingKey, playlistItemId, afterPlaylistItemId).isSuccessful
        }.getOrDefault(false)
    }

    suspend fun saveQueueSnapshot(tracks: List<PlexMetadata>, index: Int, positionMs: Long, djMode: DjMode) {
        withContext(Dispatchers.IO) {
            runCatching {
                val entities = tracks.mapIndexed { idx, t ->
                    val s = t.audioStream
                    val m = t.media.firstOrNull()
                    SavedQueueEntity(
                        positionIndex = idx,
                        ratingKey = t.resolvedRatingKey,
                        key = t.key,
                        title = t.title,
                        parentTitle = t.parentTitle,
                        grandparentTitle = t.grandparentTitle,
                        parentRatingKey = t.parentRatingKey,
                        grandparentRatingKey = t.grandparentRatingKey,
                        thumb = t.bestThumb,
                        duration = t.duration,
                        year = t.year,
                        partKey = t.primaryPart?.key,
                        audioCodec = s?.codec ?: m?.audioCodec,
                        bitrate = m?.bitrate,
                        channels = s?.channels ?: m?.audioChannels,
                        samplingRate = s?.samplingRate,
                        bitDepth = s?.bitDepth,
                        gain = s?.gain,
                        peak = s?.peak,
                        loudness = s?.loudness,
                        lra = s?.lra,
                        startRamp = s?.startRamp,
                        endRamp = s?.endRamp,
                    )
                }
                database.savedQueueDao().replaceAll(entities)
                if (entities.isNotEmpty()) {
                    authStore.savePlaybackCursor(index, positionMs, djMode)
                } else {
                    authStore.clearPlaybackCursor()
                }
            }
        }
    }

    suspend fun savePlaybackCursor(index: Int, positionMs: Long, djMode: DjMode) {
        runCatching { authStore.savePlaybackCursor(index, positionMs, djMode) }
    }

    suspend fun loadSavedSession(): SavedSessionData? = withContext(Dispatchers.IO) {
        runCatching {
            val entities = database.savedQueueDao().getAll()
            if (entities.isEmpty()) return@withContext null
            val cursor = authStore.readPlaybackCursor()
            val tracks = entities.map { e ->
                val streams = if (!e.audioCodec.isNullOrBlank() || !e.gain.isNullOrBlank()) {
                    listOf(
                        PlexStream(
                            streamType = 2,
                            codec = e.audioCodec,
                            channels = e.channels,
                            samplingRate = e.samplingRate,
                            bitDepth = e.bitDepth,
                            gain = e.gain,
                            peak = e.peak,
                            loudness = e.loudness,
                            lra = e.lra,
                            startRamp = e.startRamp,
                            endRamp = e.endRamp,
                        )
                    )
                } else emptyList()
                val parts = if (!e.partKey.isNullOrBlank()) {
                    listOf(PlexPart(key = e.partKey, duration = e.duration, streams = streams))
                } else emptyList()
                val media = if (parts.isNotEmpty() || e.bitrate != null) {
                    listOf(PlexMedia(duration = e.duration, bitrate = e.bitrate, audioChannels = e.channels, audioCodec = e.audioCodec, parts = parts))
                } else emptyList()
                PlexMetadata(
                    ratingKey = e.ratingKey,
                    key = e.key,
                    type = "track",
                    title = e.title,
                    parentTitle = e.parentTitle,
                    grandparentTitle = e.grandparentTitle,
                    parentRatingKey = e.parentRatingKey,
                    grandparentRatingKey = e.grandparentRatingKey,
                    thumb = e.thumb,
                    duration = e.duration,
                    year = e.year,
                    media = media,
                )
            }
            SavedSessionData(
                tracks = tracks,
                index = cursor.queueIndex.coerceIn(0, tracks.lastIndex),
                positionMs = cursor.positionMs.coerceAtLeast(0L),
                djMode = cursor.djMode,
            )
        }.getOrNull()
    }

    fun invalidateRecentlyPlayedCaches() {
        homeHubsCache.clear()
        smartShelvesCache.clear()
        val staleKeys = browseTabSnapshots.entries
            .filter { it.value.sortKey == "RECENTLY_PLAYED" || it.value.sortKey == "MOST_PLAYED" }
            .map { it.key }
        staleKeys.forEach { browseTabSnapshots.remove(it) }
        _recentlyPlayedVersion.value += 1
    }

    suspend fun scrobbleTrack(ratingKey: String): Boolean = withContext(Dispatchers.IO) {
        if (ratingKey.isBlank()) return@withContext false
        val ok = runCatching {
            requireServerApi().scrobble(ratingKey = ratingKey)
        }.onSuccess {
            Log.i("PleksAmp", "Scrobbled track ratingKey=$ratingKey")
            invalidateRecentlyPlayedCaches()
        }.onFailure { err ->
            Log.w("PleksAmp", "scrobble failed (ratingKey=$ratingKey): ${err.message}")
        }.isSuccess
        ok
    }

    suspend fun reportTimeline(
        ratingKey: String,
        key: String,
        state: String,
        timeMs: Long,
        durationMs: Long,
        sessionId: String,
    ) {
        val api = serverApi ?: return
        runCatching {
            api.reportTimeline(
                ratingKey = ratingKey,
                key = key,
                state = state,
                timeMs = timeMs,
                durationMs = durationMs,
                playbackTimeMs = timeMs,
                sessionId = sessionId,
            )
        }.onFailure { err ->
            Log.w("PleksAmp", "reportTimeline failed (ratingKey=$ratingKey, state=$state): ${err.message}")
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

    fun buildLosslessTranscodeUrl(track: PlexMetadata, offsetSeconds: Int = 0): String? {
        val ratingKey = track.resolvedRatingKey.takeIf { it.isNotBlank() } ?: return null
        val base = cachedServerUrl ?: return null
        val token = cachedServerToken ?: return null
        return buildLosslessTranscodeUrl(base, token, cachedClientId, ratingKey, offsetSeconds)
    }

    fun buildDolbyBitstreamUrl(
        track: PlexMetadata,
        format: DolbyStreamFormat = DolbyStreamFormat.HLS_TS,
        offsetSeconds: Int = 0,
        codec: String = "ac3",
        bitrateKbps: Int = 640,
    ): String? {
        val ratingKey = track.resolvedRatingKey.takeIf { it.isNotBlank() } ?: return null
        val base = cachedServerUrl ?: return null
        val token = cachedServerToken ?: return null
        return buildDolbyBitstreamUrl(base, token, cachedClientId, ratingKey, format, offsetSeconds, codec, bitrateKbps)
    }

    suspend fun getTrackBookmark(ratingKey: String): TrackBookmarkEntity? = withContext(Dispatchers.IO) {
        if (ratingKey.isBlank()) null else runCatching { database.trackBookmarkDao().getBookmark(ratingKey) }.getOrNull()
    }

    suspend fun getRecentBookmarks(limit: Int = 10): List<TrackBookmarkEntity> = withContext(Dispatchers.IO) {
        runCatching { database.trackBookmarkDao().getRecentBookmarks(limit) }.getOrDefault(emptyList())
    }

    suspend fun saveTrackBookmark(track: PlexMetadata, positionMs: Long, durationMs: Long) {
        val key = track.resolvedRatingKey
        if (key.isBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                database.trackBookmarkDao().upsert(
                    TrackBookmarkEntity(
                        ratingKey = key,
                        title = track.title,
                        artist = track.grandparentTitle ?: track.parentTitle ?: "Unknown Artist",
                        thumb = track.bestThumb,
                        positionMs = positionMs.coerceAtLeast(0L),
                        durationMs = durationMs.coerceAtLeast(0L),
                        updatedAt = System.currentTimeMillis(),
                    )
                )
            }
        }
    }

    suspend fun deleteTrackBookmark(ratingKey: String) {
        if (ratingKey.isBlank()) return
        withContext(Dispatchers.IO) {
            runCatching { database.trackBookmarkDao().delete(ratingKey) }
        }
    }

    suspend fun recordLocalPlayHistory(track: PlexMetadata, playedAtMs: Long = System.currentTimeMillis()) {
        val key = track.resolvedRatingKey
        if (key.isBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                database.playHistoryDao().insert(
                    PlayHistoryEntity(
                        ratingKey = key,
                        title = track.title,
                        artistName = track.grandparentTitle ?: "Unknown Artist",
                        albumTitle = track.parentTitle ?: "",
                        artistKey = track.grandparentRatingKey,
                        albumKey = track.parentRatingKey,
                        thumb = track.bestThumb,
                        durationMs = track.duration ?: 0L,
                        playedAt = playedAtMs,
                    )
                )
                database.playHistoryDao().pruneOld(2000)
            }
        }
    }

    suspend fun getLocalPlayHistorySince(sinceMs: Long): List<PlayHistoryEntity> = withContext(Dispatchers.IO) {
        runCatching {
            if (sinceMs <= 0L) database.playHistoryDao().getAll(1500)
            else database.playHistoryDao().getSince(sinceMs)
        }.getOrDefault(emptyList())
    }

    suspend fun setLoudnessLeveling(enabled: Boolean) = authStore.setLoudnessLeveling(enabled)
    suspend fun setSweetFades(enabled: Boolean) = authStore.setSweetFades(enabled)
    suspend fun setCrossfadeOption(option: CrossfadeOption) = authStore.setCrossfadeOption(option)
    suspend fun setReplayGainPreampDb(db: Float) = authStore.setReplayGainPreampDb(db)
    suspend fun setStereoBalance(balance: Float) = authStore.setStereoBalance(balance)
    suspend fun setMonoDownmix(enabled: Boolean) = authStore.setMonoDownmix(enabled)
    suspend fun setPlaybackSpeed(speed: Float) = authStore.setPlaybackSpeed(speed)
    suspend fun setAmbientMode(enabled: Boolean) = authStore.setAmbientMode(enabled)
    suspend fun setCinemaTimeout(option: com.amptv.plex.data.local.CinemaTimeoutOption) = authStore.setCinemaTimeout(option)
    suspend fun setCinemaLyricsEnabled(enabled: Boolean) = authStore.setCinemaLyricsEnabled(enabled)
    suspend fun setVisualizerMode(mode: VisualizerMode) = authStore.setVisualizerMode(mode)
    suspend fun setVuMeterTheme(theme: com.amptv.plex.data.local.VuMeterTheme) = authStore.setVuMeterTheme(theme)
    suspend fun setPureDirect(enabled: Boolean) = authStore.setPureDirect(enabled)

    suspend fun setAudioOutputMode(mode: AudioOutputMode) = authStore.setAudioOutputMode(mode)
    suspend fun setEqPreset(preset: EqPreset) = authStore.setEqPreset(preset)
    suspend fun setCustomEqBands(bandsDb: List<Float>) = authStore.setCustomEqBands(bandsDb)
    suspend fun setLanServerEnabled(enabled: Boolean) = authStore.setLanServerEnabled(enabled)
    suspend fun setPlexCompanionEnabled(enabled: Boolean) = authStore.setPlexCompanionEnabled(enabled)
    suspend fun setPartyJukeboxEnabled(enabled: Boolean) = authStore.setPartyJukeboxEnabled(enabled)
    suspend fun rotatePartyPin(): String = authStore.rotatePartyPin()
    suspend fun setLanDeviceName(name: String) = authStore.setLanDeviceName(name)
    suspend fun setSyncAvrOffsetMs(offsetMs: Int) = authStore.setSyncAvrOffsetMs(offsetMs)
    suspend fun saveListenBrainzConfig(enabled: Boolean, token: String, username: String = "") =
        authStore.saveListenBrainzConfig(enabled, token, username)
    suspend fun saveLastFmConfig(
        enabled: Boolean,
        apiKey: String = "",
        apiSecret: String = "",
        sessionKey: String = "",
        username: String = "",
    ) = authStore.saveLastFmConfig(enabled, apiKey, apiSecret, sessionKey, username)
    suspend fun clearLastFmSession() = authStore.clearLastFmSession()
    suspend fun clearListenBrainzSession() = authStore.clearListenBrainzSession()
    suspend fun setLastUpdateCheckMs(ms: Long) = authStore.setLastUpdateCheckMs(ms)
    suspend fun setDismissedUpdateVersion(version: String) = authStore.setDismissedUpdateVersion(version)
    suspend fun setUpdateCheckOnLaunch(enabled: Boolean) = authStore.setUpdateCheckOnLaunch(enabled)

    fun clearMemoryCaches() {
        synchronized(albumDetailCache) { albumDetailCache.evictAll() }
        synchronized(artistDetailCache) { artistDetailCache.evictAll() }
        firstCharCache.clear()
        homeHubsCache.clear()
        smartShelvesCache.clear()
        radioBundleCache.clear()
        browseTabSnapshots.clear()
    }

    suspend fun clearCache() {
        clearMemoryCaches()
        database.mediaCacheDao().clearAll()
        database.savedQueueDao().clear()
        authStore.clearPlaybackCursor()
    }

    suspend fun signOut() {
        clearMemoryCaches()
        database.mediaCacheDao().clearAll()
        database.savedQueueDao().clear()
        serverApi = null
        cachedServerUrl = null
        cachedServerToken = null
        cachedAccountToken = null
        cachedSectionId = null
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

    companion object {
        private const val CACHE_TTL_MS = 120_000L

        fun buildLosslessTranscodeUrl(
            serverBaseUrl: String,
            serverToken: String,
            clientId: String,
            trackRatingKey: String,
            offsetSeconds: Int = 0,
        ): String {
            val base = serverBaseUrl.trimEnd('/')
            val cleanCid = clientId.ifBlank { "pleksamp-tv" }
            val pathEnc = URLEncoder.encode("/library/metadata/$trackRatingKey", "UTF-8")
            val cidEnc = URLEncoder.encode(cleanCid, "UTF-8")
            val sidEnc = URLEncoder.encode("$cleanCid-$trackRatingKey", "UTF-8")
            val prodEnc = URLEncoder.encode(PlexHeaders.PRODUCT, "UTF-8")
            val platEnc = URLEncoder.encode(PlexHeaders.PLATFORM, "UTF-8")
            val devEnc = URLEncoder.encode(PlexHeaders.DEVICE_NAME, "UTF-8")
            val profileExtraEnc = URLEncoder.encode(
                "add-transcode-target(type=musicProfile&context=streaming&protocol=http&container=flac&audioCodec=flac)",
                "UTF-8",
            )
            val tokEnc = URLEncoder.encode(serverToken, "UTF-8")
            val offsetPart = if (offsetSeconds > 0) "&offset=$offsetSeconds" else ""
            return "$base/music/:/transcode/universal/start.flac?path=$pathEnc&mediaIndex=0&partIndex=0&protocol=http&hasMDE=1&directPlay=0&directStream=0&audioCodec=flac$offsetPart&session=$sidEnc&X-Plex-Session-Identifier=$sidEnc&X-Plex-Client-Identifier=$cidEnc&X-Plex-Product=$prodEnc&X-Plex-Platform=$platEnc&X-Plex-Device=$devEnc&X-Plex-Client-Profile-Extra=$profileExtraEnc&X-Plex-Token=$tokEnc"
        }

        fun buildDolbyBitstreamUrl(
            serverBaseUrl: String,
            serverToken: String,
            clientId: String,
            trackRatingKey: String,
            format: DolbyStreamFormat = DolbyStreamFormat.HLS_TS,
            offsetSeconds: Int = 0,
            codec: String = "ac3",
            bitrateKbps: Int = 640,
        ): String {
            val base = serverBaseUrl.trimEnd('/')
            val cleanCid = clientId.ifBlank { "pleksamp-tv" }
            val safeCodec = if (codec.equals("eac3", ignoreCase = true)) "eac3" else "ac3"
            val pathEnc = URLEncoder.encode("/library/metadata/$trackRatingKey", "UTF-8")
            val cidEnc = URLEncoder.encode(cleanCid, "UTF-8")
            val sidEnc = URLEncoder.encode("$cleanCid-$trackRatingKey", "UTF-8")
            val prodEnc = URLEncoder.encode(PlexHeaders.PRODUCT, "UTF-8")
            val platEnc = URLEncoder.encode(PlexHeaders.PLATFORM, "UTF-8")
            val devEnc = URLEncoder.encode(PlexHeaders.DEVICE_NAME, "UTF-8")
            val profileExtra = "add-transcode-target(type=musicProfile&context=streaming&protocol=${format.protocol}&container=${format.container}&audioCodec=$safeCodec)" +
                "+add-limitation(scope=musicCodec&scopeName=$safeCodec&type=lowerBound&name=audio.samplingRate&value=48000)" +
                "+add-limitation(scope=musicCodec&scopeName=$safeCodec&type=upperBound&name=audio.samplingRate&value=48000)"
            val profileExtraEnc = URLEncoder.encode(profileExtra, "UTF-8")
            val tokEnc = URLEncoder.encode(serverToken, "UTF-8")
            val seekPart = when {
                format == DolbyStreamFormat.HLS_TS -> "&fastSeek=1"
                offsetSeconds > 0 -> "&offset=$offsetSeconds"
                else -> ""
            }
            return "$base/music/:/transcode/universal/start.${format.extension}?path=$pathEnc&mediaIndex=0&partIndex=0&protocol=${format.protocol}&hasMDE=1&directPlay=0&directStream=0&audioCodec=$safeCodec&musicBitrate=$bitrateKbps&audioBitrate=$bitrateKbps&audioSampleRate=48000&maxAudioChannels=6$seekPart&session=$sidEnc&X-Plex-Session-Identifier=$sidEnc&X-Plex-Client-Identifier=$cidEnc&X-Plex-Product=$prodEnc&X-Plex-Platform=$platEnc&X-Plex-Device=$devEnc&X-Plex-Client-Profile-Extra=$profileExtraEnc&X-Plex-Token=$tokEnc"
        }
    }
}
