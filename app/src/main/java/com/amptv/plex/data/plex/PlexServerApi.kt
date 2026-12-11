package com.amptv.plex.data.plex

import okhttp3.ResponseBody
import retrofit2.http.GET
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
        @Path("tagType") tagType: String, // "mood", "style", "decade", "genre"
    ): PlexResponseWrapper

    @GET("library/sections/{sectionId}/all")
    suspend fun getLibraryItems(
        @Path("sectionId") sectionId: String,
        @Query("type") type: Int,
        @Query("sort") sort: String = "addedAt:desc",
        @Query("X-Plex-Container-Start") start: Int = 0,
        @Query("X-Plex-Container-Size") size: Int = 120,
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

    @GET("library/metadata/{ratingKey}")
    suspend fun getMetadata(
        @Path("ratingKey") ratingKey: String,
        @Query("includeRelated") includeRelated: Int = 1,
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

    @GET
    suspend fun getRawContainer(@Url relativeOrFullUrl: String): PlexResponseWrapper

    @GET
    suspend fun getRawText(@Url relativeOrFullUrl: String): ResponseBody

    @PUT(":/rate")
    suspend fun rate(
        @Query("key") ratingKey: String,
        @Query("identifier") identifier: String = "com.plexapp.plugins.library",
        @Query("rating") rating: Float,
    )

    @GET(":/timeline")
    suspend fun reportTimeline(
        @Query("ratingKey") ratingKey: String,
        @Query("key") key: String,
        @Query("state") state: String,
        @Query("time") timeMs: Long,
        @Query("duration") durationMs: Long,
    )
}
