package com.amptv.plex.data.plex

import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface PlexTvApi {
    @POST("api/v2/pins")
    suspend fun createPin(
        @Query("strong") strong: Boolean = false,
    ): PlexPinResponse

    @GET("api/v2/pins/{id}")
    suspend fun checkPin(
        @Path("id") pinId: Long,
    ): PlexPinResponse

    @GET("api/v2/resources")
    suspend fun getResources(
        @Query("includeHttps") includeHttps: Int = 1,
        @Query("includeRelay") includeRelay: Int = 1,
        @Query("includeIPv6") includeIPv6: Int = 0,
    ): List<PlexResource>

    @GET("api/v2/home/users")
    suspend fun getHomeUsers(): PlexHomeUsersResponse

    @POST("api/v2/home/users/{uuid}/switch")
    suspend fun switchHomeUser(
        @Path("uuid") userUuid: String,
        @Query("pin") pin: String? = null,
    ): PlexSwitchUserResponse
}
