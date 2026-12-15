package com.amptv.plex.data.plex

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Url

interface PlexServerApi {
    @GET("library/sections")
    suspend fun getLibraries(): PlexResponseWrapper

    @GET("hubs/sections/{sectionId}")
    suspend fun getMusicHubs(
        @Path("sectionId") sectionId: String,
        @Query("count") count: Int = 18,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/stations")
    suspend fun getStations(
        @Path("sectionId") sectionId: String,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/folder")
    suspend fun getFolders(
        @Path("sectionId") sectionId: String,
        @Query("parent") parent: String? = null,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/collections")
    suspend fun getCollections(
        @Path("sectionId") sectionId: String,
    ): PlexResponseWrapper

    @GET("library/collections/{ratingKey}/children")
    suspend fun getCollectionItems(
        @Path("ratingKey") ratingKey: String,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/firstCharacter")
    suspend fun getFirstCharacters(
        @Path("sectionId") sectionId: String,
        @Query("type") type: Int,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/firstCharacter/{charKey}")
    suspend fun getLibraryItemsByFirstChar(
        @Path("sectionId") sectionId: String,
        @Path(value = "charKey", encoded = true) charKey: String,
        @Query("type") type: Int,
        @Query("sort") sort: String = "titleSort:asc",
        @Header("X-Plex-Container-Start") startHeader: Int = 0,
        @Header("X-Plex-Container-Size") sizeHeader: Int = 60,
        @Query("X-Plex-Container-Start") start: Int = 0,
        @Query("X-Plex-Container-Size") size: Int = 60,
        @Query("excludeElements") excludeElements: String = DEFAULT_BROWSE_EXCLUDE_ELEMENTS,
        @Query("excludeFields") excludeFields: String = DEFAULT_BROWSE_EXCLUDE_FIELDS,
    ): PlexResponseWrapper

    @GET("playlists")
    suspend fun getPlaylists(
        @Query("playlistType") playlistType: String = "audio",
    ): PlexResponseWrapper

    @GET("playlists/{ratingKey}/items")
    suspend fun getPlaylistItems(
        @Path("ratingKey") ratingKey: String,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/{tagType}")
    suspend fun getSectionTags(
        @Path("sectionId") sectionId: String,
        @Path("tagType") tagType: String,
        @Query("type") type: Int? = null,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/all")
    suspend fun getLibraryItems(
        @Path("sectionId") sectionId: String,
        @Query("type") type: Int,
        @Query("sort") sort: String = "addedAt:desc",
        @Header("X-Plex-Container-Start") startHeader: Int = 0,
        @Header("X-Plex-Container-Size") sizeHeader: Int = 60,
        @Query("X-Plex-Container-Start") start: Int = 0,
        @Query("X-Plex-Container-Size") size: Int = 60,
        @Query("excludeElements") excludeElements: String = DEFAULT_BROWSE_EXCLUDE_ELEMENTS,
        @Query("excludeFields") excludeFields: String = DEFAULT_BROWSE_EXCLUDE_FIELDS,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/all")
    suspend fun getArtistAlbumsByQuery(
        @Path("sectionId") sectionId: String,
        @Query("type") type: Int = 9,
        @Query("artist.id") artistId: String,
        @Query("sort") sort: String = "year:desc",
        @Query("X-Plex-Container-Size") size: Int = 120,
        @Query("excludeElements") excludeElements: String = DEFAULT_BROWSE_EXCLUDE_ELEMENTS,
        @Query("excludeFields") excludeFields: String = DEFAULT_BROWSE_EXCLUDE_FIELDS,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/all")
    suspend fun getTracksByMood(
        @Path("sectionId") sectionId: String,
        @Query("type") type: Int = 10,
        @Query("mood") moodKey: String,
        @Query("sort") sort: String = "random",
        @Query("X-Plex-Container-Size") size: Int = 40,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/all")
    suspend fun getTracksByStyle(
        @Path("sectionId") sectionId: String,
        @Query("type") type: Int = 10,
        @Query("style") styleKey: String,
        @Query("sort") sort: String = "random",
        @Query("X-Plex-Container-Size") size: Int = 40,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/all")
    suspend fun getTracksByDecade(
        @Path("sectionId") sectionId: String,
        @Query("type") type: Int = 10,
        @Query("decade") decadeKey: String,
        @Query("sort") sort: String = "random",
        @Query("X-Plex-Container-Size") size: Int = 40,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/all")
    suspend fun getTracksByGenre(
        @Path("sectionId") sectionId: String,
        @Query("type") type: Int = 10,
        @Query("genre") genre: String,
        @Query("sort") sort: String = "random",
        @Query("X-Plex-Container-Size") size: Int = 30,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/all")
    suspend fun getRandomTracks(
        @Path("sectionId") sectionId: String,
        @Query("type") type: Int = 10,
        @Query("sort") sort: String = "random",
        @Query("X-Plex-Container-Size") size: Int = 30,
    ): PlexResponseWrapper

    @GET("library/metadata/{ratingKey}")
    suspend fun getMetadata(
        @Path("ratingKey") ratingKey: String,
        @Query("includeRelated") includeRelated: Int = 1,
    ): PlexResponseWrapper

    @GET("library/metadata/{ratingKey}")
    suspend fun getMetadataRich(
        @Path("ratingKey") ratingKey: String,
        @Query("includeRelated") includeRelated: Int = 0,
        @Query("includeReviews") includeReviews: Int = 1,
        @Query("includeExtras") includeExtras: Int = 1,
    ): PlexResponseWrapper

    @GET("library/metadata/{ratingKey}")
    suspend fun getMetadataWithExtras(
        @Path("ratingKey") ratingKey: String,
        @Query("includeRelated") includeRelated: Int = 1,
        @Query("includeExtras") includeExtras: Int = 1,
        @Query("includeReviews") includeReviews: Int = 1,
    ): PlexResponseWrapper

    @GET("library/metadata/{ratingKey}/extras")
    suspend fun getExtras(
        @Path("ratingKey") ratingKey: String,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/computePath")
    suspend fun computeSonicPath(
        @Path("sectionId") sectionId: String,
        @Query("startID") startId: String,
        @Query("endID") endId: String,
        @Query("type") type: Int = 10,
        @Query("maxResults") maxResults: Int = 8,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/all")
    suspend fun getMultiArtistTracks(
        @Path("sectionId") sectionId: String,
        @Query("type") type: Int = 10,
        @Query("artist.id") artistIdsCsv: String,
        @Query("sort") sort: String = "random",
        @Query("X-Plex-Container-Size") size: Int = 80,
    ): PlexResponseWrapper

    @GET("status/sessions/history/all")
    suspend fun getPlaybackHistory(
        @Query("sort") sort: String = "viewedAt:desc",
        @Query("librarySectionID") sectionId: String? = null,
        @Query("accountID") accountId: Int? = null,
        @Query("viewedAt>") viewedAfterEpochSec: Long? = null,
        @Header("X-Plex-Container-Start") startHeader: Int = 0,
        @Header("X-Plex-Container-Size") sizeHeader: Int = 500,
        @Query("X-Plex-Container-Start") start: Int = 0,
        @Query("X-Plex-Container-Size") size: Int = 500,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/all")
    suspend fun getMostPlayedItems(
        @Path("sectionId") sectionId: String,
        @Query("type") type: Int,
        @Query("sort") sort: String = "viewCount:desc",
        @Query("viewCount>>") minViewCount: Int = 0,
        @Query("X-Plex-Container-Size") size: Int = 25,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/all")
    suspend fun getLibraryItemsByFilter(
        @Path("sectionId") sectionId: String,
        @Query("type") type: Int = 9,
        @Query("sort") sort: String = "year:desc",
        @Query("genre") genreKey: String? = null,
        @Query("studio") studioKey: String? = null,
        @Query("collection") collectionKey: String? = null,
        @Header("X-Plex-Container-Start") startHeader: Int = 0,
        @Header("X-Plex-Container-Size") sizeHeader: Int = 60,
        @Query("X-Plex-Container-Start") start: Int = 0,
        @Query("X-Plex-Container-Size") size: Int = 60,
        @Query("excludeElements") excludeElements: String = DEFAULT_BROWSE_EXCLUDE_ELEMENTS,
        @Query("excludeFields") excludeFields: String = DEFAULT_BROWSE_EXCLUDE_FIELDS,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/all")
    suspend fun getFilteredAlbums(
        @Path("sectionId") sectionId: String,
        @Query("type") type: Int = 9,
        @Query("sort") sort: String,
        @Query("viewCount") viewCount: Int? = null,
        @Query("year") year: Int? = null,
        @Query("studio") studio: String? = null,
        @Header("X-Plex-Container-Start") startHeader: Int = 0,
        @Header("X-Plex-Container-Size") sizeHeader: Int = 18,
        @Query("X-Plex-Container-Start") start: Int = 0,
        @Query("X-Plex-Container-Size") size: Int = 18,
        @Query("excludeElements") excludeElements: String = DEFAULT_BROWSE_EXCLUDE_ELEMENTS,
        @Query("excludeFields") excludeFields: String = DEFAULT_BROWSE_EXCLUDE_FIELDS,
    ): PlexResponseWrapper

    @GET("library/metadata/{ratingKey}/children")
    suspend fun getChildren(
        @Path("ratingKey") ratingKey: String,
    ): PlexResponseWrapper

    @GET("library/metadata/{ratingKey}/nearest")
    suspend fun getSonicallySimilar(
        @Path("ratingKey") ratingKey: String,
        @Query("limit") limit: Int = 25,
        @Query("maxDistance") maxDistance: Float = 0.25f,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/all")
    suspend fun getArtistTopTracks(
        @Path("sectionId") sectionId: String,
        @Query("type") type: Int = 10,
        @Query("artist.id") artistId: String,
        @Query("sort") sort: String = "ratingCount:desc",
        @Query("X-Plex-Container-Size") size: Int = 25,
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/all")
    suspend fun getArtistAllTracks(
        @Path("sectionId") sectionId: String,
        @Query("type") type: Int = 10,
        @Query("artist.id") artistId: String,
        @Query("sort") sort: String = "random",
        @Query("X-Plex-Container-Size") size: Int = 80,
    ): PlexResponseWrapper

    @GET("hubs/search")
    suspend fun search(
        @Query("query") query: String,
        @Query("sectionId") sectionId: String,
        @Query("limit") limit: Int = 12,
    ): PlexResponseWrapper

    @POST("playQueues")
    suspend fun createPlayQueue(
        @Query("type") type: String = "audio",
        @Query("uri") uri: String,
        @Query("shuffle") shuffle: Int = 0,
        @Query("repeat") repeat: Int = 0,
        @Query("continuous") continuous: Int = 1,
        @Query("includeRelated") includeRelated: Int = 1,
    ): PlexResponseWrapper

    @POST("playlists")
    suspend fun createPlaylist(
        @Query("type") type: String = "audio",
        @Query("smart") smart: Int = 0,
        @Query("title") title: String,
        @Query("uri") uri: String,
    ): PlexResponseWrapper

    @PUT("playlists/{ratingKey}/items")
    suspend fun addToPlaylist(
        @Path("ratingKey") playlistRatingKey: String,
        @Query("uri") uri: String,
    ): PlexResponseWrapper

    @PUT("playlists/{ratingKey}")
    suspend fun renamePlaylist(
        @Path("ratingKey") playlistRatingKey: String,
        @Query("title") newTitle: String,
        @Query("summary") summary: String? = null,
    ): Response<ResponseBody>

    @DELETE("playlists/{ratingKey}")
    suspend fun deletePlaylist(
        @Path("ratingKey") playlistRatingKey: String,
    ): Response<ResponseBody>

    @DELETE("playlists/{ratingKey}/items/{playlistItemId}")
    suspend fun removePlaylistItem(
        @Path("ratingKey") playlistRatingKey: String,
        @Path("playlistItemId") playlistItemId: Long,
    ): Response<ResponseBody>

    @PUT("playlists/{ratingKey}/items/{playlistItemId}/move")
    suspend fun movePlaylistItem(
        @Path("ratingKey") playlistRatingKey: String,
        @Path("playlistItemId") playlistItemId: Long,
        @Query("after") afterPlaylistItemId: Long? = null,
    ): Response<ResponseBody>

    @GET
    suspend fun getRawContainer(@Url relativeOrFullUrl: String): PlexResponseWrapper

    @GET
    suspend fun getRawText(@Url relativeOrFullUrl: String): ResponseBody

    @GET(":/rate")
    suspend fun rate(
        @Query("key") ratingKey: String,
        @Query("identifier") identifier: String = "com.plexapp.plugins.library",
        @Query("rating") rating: Float,
    )

    @PUT(":/rate")
    suspend fun ratePut(
        @Query("key") ratingKey: String,
        @Query("identifier") identifier: String = "com.plexapp.plugins.library",
        @Query("rating") rating: Float,
    )

    @GET(":/timeline")
    suspend fun reportTimeline(
        @Query("ratingKey") ratingKey: String,
        @Query("key") key: String,
        @Query("identifier") identifier: String = "com.plexapp.plugins.library",
        @Query("state") state: String,
        @Query("time") timeMs: Long,
        @Query("duration") durationMs: Long,
        @Query("playbackTime") playbackTimeMs: Long = timeMs,
        @Query("hasMDE") hasMde: Int = 1,
        @Header("X-Plex-Session-Identifier") sessionId: String,
    )

    @GET(":/scrobble")
    suspend fun scrobble(
        @Query("identifier") identifier: String = "com.plexapp.plugins.library",
        @Query("key") ratingKey: String,
    )

    companion object {
        const val DEFAULT_BROWSE_EXCLUDE_ELEMENTS = "Media,Part,Stream,Related,Guid,Country,Collection,Director,Writer,Role,Similar"
        const val DEFAULT_BROWSE_EXCLUDE_FIELDS = "summary,tagline,originallyAvailableAt,contentRating,studio"
    }
}
