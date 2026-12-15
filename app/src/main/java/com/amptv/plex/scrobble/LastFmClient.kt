package com.amptv.plex.scrobble

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest

@Serializable
data class LastFmTokenResp(
    val token: String? = null,
    val error: Int? = null,
    val message: String? = null,
)

@Serializable
data class LastFmSessionInfo(
    val name: String = "",
    val key: String = "",
)

@Serializable
data class LastFmSessionResp(
    val session: LastFmSessionInfo? = null,
    val error: Int? = null,
    val message: String? = null,
)

@Serializable
data class LastFmErrorResp(
    val error: Int? = null,
    val message: String? = null,
)

data class ScrobbleTrackPayload(
    val artist: String,
    val track: String,
    val album: String? = null,
    val durationSec: Int? = null,
    val timestampSec: Long,
)

sealed interface LastFmSubmitResult {
    data object Ok : LastFmSubmitResult
    data object InvalidSession : LastFmSubmitResult
    data class TransientError(val message: String) : LastFmSubmitResult
}

object LastFmSigner {
    fun sign(params: Map<String, String>, apiSecret: String): String {
        val canonical = buildString {
            params.entries
                .filter { it.key != "format" && it.key != "callback" }
                .sortedBy { it.key }
                .forEach { (k, v) -> append(k).append(v) }
            append(apiSecret)
        }
        val digest = MessageDigest.getInstance("MD5").digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

class LastFmClient(private val httpClient: OkHttpClient) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun getAuthToken(apiKey: String, apiSecret: String): Result<String> = runCatching {
        val params = mapOf(
            "method" to "auth.getToken",
            "api_key" to apiKey,
        )
        val sig = LastFmSigner.sign(params, apiSecret)
        val url = BASE_URL.toHttpUrl().newBuilder()
            .addQueryParameter("method", "auth.getToken")
            .addQueryParameter("api_key", apiKey)
            .addQueryParameter("api_sig", sig)
            .addQueryParameter("format", "json")
            .build()
        val req = Request.Builder().url(url).get().build()
        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val parsed = json.decodeFromString<LastFmTokenResp>(raw)
            parsed.token?.takeIf { it.isNotBlank() }
                ?: error(parsed.message ?: "Last.fm auth.getToken failed (error=${parsed.error})")
        }
    }

    fun buildAuthorizeUrl(apiKey: String, token: String): String =
        "https://www.last.fm/api/auth/?api_key=$apiKey&token=$token"

    fun getSession(apiKey: String, apiSecret: String, token: String): Result<LastFmSessionInfo> = runCatching {
        val params = mapOf(
            "method" to "auth.getSession",
            "api_key" to apiKey,
            "token" to token,
        )
        val sig = LastFmSigner.sign(params, apiSecret)
        val url = BASE_URL.toHttpUrl().newBuilder()
            .addQueryParameter("method", "auth.getSession")
            .addQueryParameter("api_key", apiKey)
            .addQueryParameter("token", token)
            .addQueryParameter("api_sig", sig)
            .addQueryParameter("format", "json")
            .build()
        val req = Request.Builder().url(url).get().build()
        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val parsed = json.decodeFromString<LastFmSessionResp>(raw)
            parsed.session?.takeIf { it.key.isNotBlank() }
                ?: error(parsed.message ?: "Authorization pending (error=${parsed.error})")
        }
    }

    fun getMobileSession(
        apiKey: String,
        apiSecret: String,
        username: String,
        password: String,
    ): Result<LastFmSessionInfo> = runCatching {
        val params = mapOf(
            "method" to "auth.getMobileSession",
            "username" to username,
            "password" to password,
            "api_key" to apiKey,
        )
        val sig = LastFmSigner.sign(params, apiSecret)
        val form = FormBody.Builder()
            .add("method", "auth.getMobileSession")
            .add("username", username)
            .add("password", password)
            .add("api_key", apiKey)
            .add("api_sig", sig)
            .add("format", "json")
            .build()
        val req = Request.Builder().url(BASE_URL).post(form).build()
        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val parsed = json.decodeFromString<LastFmSessionResp>(raw)
            parsed.session?.takeIf { it.key.isNotBlank() }
                ?: error(parsed.message ?: "Last.fm mobile auth failed (error=${parsed.error})")
        }
    }

    fun updateNowPlaying(
        apiKey: String,
        apiSecret: String,
        sessionKey: String,
        artist: String,
        track: String,
        album: String?,
        durationSec: Int?,
    ): LastFmSubmitResult {
        val params = linkedMapOf(
            "method" to "track.updateNowPlaying",
            "api_key" to apiKey,
            "sk" to sessionKey,
            "artist" to artist,
            "track" to track,
        )
        if (!album.isNullOrBlank()) params["album"] = album
        if (durationSec != null && durationSec > 0) params["duration"] = durationSec.toString()
        return executeSignedPost(params, apiSecret)
    }

    fun scrobbleBatch(
        apiKey: String,
        apiSecret: String,
        sessionKey: String,
        items: List<ScrobbleTrackPayload>,
    ): LastFmSubmitResult {
        if (items.isEmpty()) return LastFmSubmitResult.Ok
        val params = linkedMapOf(
            "method" to "track.scrobble",
            "api_key" to apiKey,
            "sk" to sessionKey,
        )
        items.take(50).forEachIndexed { idx, item ->
            params["artist[$idx]"] = item.artist
            params["track[$idx]"] = item.track
            params["timestamp[$idx]"] = item.timestampSec.toString()
            if (!item.album.isNullOrBlank()) params["album[$idx]"] = item.album
            if (item.durationSec != null && item.durationSec > 0) params["duration[$idx]"] = item.durationSec.toString()
        }
        return executeSignedPost(params, apiSecret)
    }

    private fun executeSignedPost(params: Map<String, String>, apiSecret: String): LastFmSubmitResult {
        return runCatching {
            val sig = LastFmSigner.sign(params, apiSecret)
            val formBuilder = FormBody.Builder()
            params.forEach { (k, v) -> formBuilder.add(k, v) }
            formBuilder.add("api_sig", sig)
            formBuilder.add("format", "json")
            val req = Request.Builder().url(BASE_URL).post(formBuilder.build()).build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val err = runCatching { json.decodeFromString<LastFmErrorResp>(raw) }.getOrNull()
                when {
                    err?.error == 9 -> LastFmSubmitResult.InvalidSession
                    err?.error != null -> LastFmSubmitResult.TransientError("Last.fm error ${err.error}: ${err.message}")
                    !resp.isSuccessful -> LastFmSubmitResult.TransientError("Last.fm HTTP ${resp.code}")
                    else -> LastFmSubmitResult.Ok
                }
            }
        }.getOrElse { ex ->
            LastFmSubmitResult.TransientError(ex.message ?: "Network error")
        }
    }

    companion object {
        const val BASE_URL = "https://ws.audioscrobbler.com/2.0/"
    }
}
