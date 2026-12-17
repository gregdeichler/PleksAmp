package com.amptv.plex.data.plex

import android.os.Build
import okhttp3.Interceptor
import okhttp3.Response

object PlexHeaders {
    const val PRODUCT = "PleksAmp"
    const val VERSION = "3.2.6"
    const val PLATFORM = "Android TV"
    val DEVICE_NAME: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Google TV" }

    fun asMap(
        clientId: String,
        token: String? = null,
        includeJsonAccept: Boolean = true,
    ): Map<String, String> = buildMap {
        if (includeJsonAccept) {
            put("Accept", "application/json")
        }
        put("X-Plex-Product", PRODUCT)
        put("X-Plex-Version", VERSION)
        put("X-Plex-Client-Identifier", clientId)
        put("X-Plex-Platform", PLATFORM)
        put("X-Plex-Platform-Version", Build.VERSION.RELEASE ?: "12")
        put("X-Plex-Device", DEVICE_NAME)
        put("X-Plex-Device-Name", "$PRODUCT ($DEVICE_NAME)")
        if (!token.isNullOrBlank()) {
            put("X-Plex-Token", token)
        }
    }
}

class PlexHeaderInterceptor(
    private val clientIdProvider: () -> String,
    private val tokenProvider: () -> String?,
    private val includeJsonAccept: Boolean = true,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val builder = original.newBuilder()
        PlexHeaders.asMap(clientIdProvider(), tokenProvider(), includeJsonAccept).forEach { (key, value) ->
            if (original.header(key) == null) {
                builder.header(key, value)
            }
        }
        return chain.proceed(builder.build())
    }
}
