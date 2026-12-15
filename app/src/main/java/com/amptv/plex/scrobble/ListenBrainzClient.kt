package com.amptv.plex.scrobble

import com.amptv.plex.BuildConfig
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class ListenBrainzValidateResp(
    val valid: Boolean = false,
    @SerialName("user_name")
    val userName: String? = null,
)

@Serializable
data class ListenBrainzAdditionalInfo(
    @SerialName("media_player")
    val mediaPlayer: String = "PleksAmp",
    @SerialName("media_player_version")
    val mediaPlayerVersion: String = BuildConfig.VERSION_NAME,
    @SerialName("submission_client")
    val submissionClient: String = "PleksAmp",
    @SerialName("submission_client_version")
    val submissionClientVersion: String = BuildConfig.VERSION_NAME,
    @SerialName("duration_ms")
    val durationMs: Long? = null,
)

@Serializable
data class ListenBrainzTrackMeta(
    @SerialName("artist_name")
    val artistName: String,
    @SerialName("track_name")
    val trackName: String,
    @SerialName("release_name")
    val releaseName: String? = null,
    @SerialName("additional_info")
    val additionalInfo: ListenBrainzAdditionalInfo = ListenBrainzAdditionalInfo(),
)

@Serializable
data class ListenBrainzPayloadItem(
    @SerialName("listened_at")
    val listenedAt: Long? = null,
    @SerialName("track_metadata")
    val trackMetadata: ListenBrainzTrackMeta,
)

@Serializable
data class ListenBrainzSubmitBody(
    @SerialName("listen_type")
    val listenType: String,
    val payload: List<ListenBrainzPayloadItem>,
)

class ListenBrainzClient(private val httpClient: OkHttpClient) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun validateToken(token: String): Result<String> = runCatching {
        val clean = token.trim()
        if (clean.isBlank()) error("Token is empty")
        val req = Request.Builder()
            .url("${BASE_URL}1/validate-token")
            .header("Authorization", "Token $clean")
            .header("User-Agent", "PleksAmp/${BuildConfig.VERSION_NAME}")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("ListenBrainz HTTP ${resp.code}")
            val parsed = json.decodeFromString<ListenBrainzValidateResp>(raw)
            if (!parsed.valid) error("Invalid ListenBrainz user token")
            parsed.userName?.takeIf { it.isNotBlank() } ?: "ListenBrainz User"
        }
    }

    fun buildSubmitPayloadJson(
        listenType: String,
        items: List<ScrobbleTrackPayload>,
    ): String {
        val payload = items.map { item ->
            ListenBrainzPayloadItem(
                listenedAt = if (listenType == "playing_now") null else item.timestampSec,
                trackMetadata = ListenBrainzTrackMeta(
                    artistName = item.artist,
                    trackName = item.track,
                    releaseName = item.album?.takeIf { it.isNotBlank() },
                    additionalInfo = ListenBrainzAdditionalInfo(
                        durationMs = item.durationSec?.takeIf { it > 0 }?.let { it * 1000L },
                    ),
                ),
            )
        }
        return json.encodeToString(ListenBrainzSubmitBody(listenType = listenType, payload = payload))
    }

    fun submitPlayingNow(token: String, item: ScrobbleTrackPayload): Result<Unit> =
        submitRaw(token, "playing_now", listOf(item))

    fun submitSingle(token: String, item: ScrobbleTrackPayload): Result<Unit> =
        submitRaw(token, "single", listOf(item))

    fun submitBatch(token: String, items: List<ScrobbleTrackPayload>): Result<Unit> {
        if (items.isEmpty()) return Result.success(Unit)
        return submitRaw(token, "import", items.take(50))
    }

    private fun submitRaw(
        token: String,
        listenType: String,
        items: List<ScrobbleTrackPayload>,
    ): Result<Unit> = runCatching {
        val bodyJson = buildSubmitPayloadJson(listenType, items)
        val req = Request.Builder()
            .url("${BASE_URL}1/submit-listens")
            .header("Authorization", "Token ${token.trim()}")
            .header("User-Agent", "PleksAmp/${BuildConfig.VERSION_NAME}")
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                error("ListenBrainz HTTP ${resp.code}")
            }
        }
    }

    companion object {
        const val BASE_URL = "https://api.listenbrainz.org/"
    }
}
