package com.amptv.plex.lan

import android.os.Build
import com.amptv.plex.audio.PlaybackController
import com.amptv.plex.audio.PlaybackEventListener
import com.amptv.plex.data.repository.PlexRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class PlexCompanionRoutes(
    private val repository: PlexRepository,
    private val playbackController: PlaybackController,
    private val httpClient: OkHttpClient,
    private val deviceNameProvider: () -> String,
    private val companionEnabledProvider: () -> Boolean,
) : PlaybackEventListener {

    private data class TimelineSubscriber(
        val clientId: String,
        val host: String,
        val port: Int,
        val protocol: String,
        var commandId: String,
        var lastSeenMs: Long,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(2))
    private val pollWaiters = CopyOnWriteArrayList<CompletableDeferred<Unit>>()
    private val subscribers = ConcurrentHashMap<String, TimelineSubscriber>()
    private var pushJob: Job? = null

    fun start() {
        playbackController.addEventListener(this)
        pushJob?.cancel()
        pushJob = scope.launch {
            while (isActive) {
                if (subscribers.isNotEmpty() && companionEnabledProvider() && playbackController.state.value.isPlaying) {
                    pushTimelinesToSubscribers()
                }
                delay(1_000L)
            }
        }
    }

    fun stop() {
        playbackController.removeEventListener(this)
        pushJob?.cancel(); pushJob = null
        subscribers.clear()
        wakePollers()
        scope.cancel()
    }

    override fun onStateChanged() {
        wakePollers()
        if (subscribers.isNotEmpty() && companionEnabledProvider()) {
            scope.launch { pushTimelinesToSubscribers() }
        }
    }

    private fun wakePollers() {
        pollWaiters.forEach { d -> if (!d.isCompleted) d.complete(Unit) }
        pollWaiters.clear()
    }

    suspend fun handle(req: HttpRequestData): HttpResponseData {
        val clientId = repository.currentClientId().ifBlank { "pleksamp-tv" }
        val baseHeaders = mapOf("X-Plex-Client-Identifier" to clientId)

        if (req.path == "/resources") {
            val xml = buildResourcesXml(
                title = "PleksAmp (${deviceNameProvider()})",
                clientId = clientId,
                platformVersion = Build.VERSION.RELEASE ?: "14",
            )
            return HttpResponseData.xml(xml, baseHeaders)
        }

        if (!companionEnabledProvider()) {
            return HttpResponseData.xml("""<?xml version="1.0" encoding="utf-8"?><Response code="403" status="Plex Companion disabled in Settings"/>""", baseHeaders)
        }

        val cmdId = req.queryParams["commandID"] ?: "0"

        return when (req.path) {
            "/player/timeline/poll" -> {
                val wait = req.queryParams["wait"] == "1"
                if (wait) {
                    val signal = CompletableDeferred<Unit>()
                    pollWaiters.add(signal)
                    withTimeoutOrNull(20_000L) { signal.await() }
                    pollWaiters.remove(signal)
                }
                HttpResponseData.xml(buildCurrentTimelineXml(cmdId), baseHeaders)
            }
            "/player/timeline/subscribe" -> {
                val subClient = req.headers["x-plex-client-identifier"] ?: req.remoteHost
                val subPort = req.queryParams["port"]?.toIntOrNull() ?: 32400
                val proto = req.queryParams["protocol"] ?: "http"
                if (req.remoteHost.isNotBlank()) {
                    subscribers[subClient] = TimelineSubscriber(
                        clientId = subClient,
                        host = req.remoteHost,
                        port = subPort,
                        protocol = proto,
                        commandId = cmdId,
                        lastSeenMs = System.currentTimeMillis(),
                    )
                    scope.launch { pushTimelinesToSubscribers() }
                }
                HttpResponseData.xml(okResponseXml(), baseHeaders)
            }
            "/player/timeline/unsubscribe" -> {
                val subClient = req.headers["x-plex-client-identifier"] ?: req.remoteHost
                subscribers.remove(subClient)
                HttpResponseData.xml(okResponseXml(), baseHeaders)
            }
            "/player/playback/playMedia" -> {
                val key = req.queryParams["key"]
                val containerKey = req.queryParams["containerKey"]
                val offsetMs = req.queryParams["offset"]?.toLongOrNull() ?: 0L
                val (tracks, startIdx) = repository.resolvePlayMediaTracks(containerKey, key)
                if (tracks.isNotEmpty()) {
                    playbackController.playTracksAtOffset(tracks, startIndex = startIdx, positionMs = offsetMs, autoPlay = true)
                }
                HttpResponseData.xml(okResponseXml(), baseHeaders)
            }
            "/player/playback/play" -> {
                playbackController.setPlayPause(true)
                HttpResponseData.xml(okResponseXml(), baseHeaders)
            }
            "/player/playback/pause" -> {
                playbackController.setPlayPause(false)
                HttpResponseData.xml(okResponseXml(), baseHeaders)
            }
            "/player/playback/stop" -> {
                playbackController.stopPlayback()
                HttpResponseData.xml(okResponseXml(), baseHeaders)
            }
            "/player/playback/skipNext" -> {
                playbackController.skipNext()
                HttpResponseData.xml(okResponseXml(), baseHeaders)
            }
            "/player/playback/skipPrevious" -> {
                playbackController.skipPrevious()
                HttpResponseData.xml(okResponseXml(), baseHeaders)
            }
            "/player/playback/stepForward" -> {
                playbackController.seekBy(15_000L)
                HttpResponseData.xml(okResponseXml(), baseHeaders)
            }
            "/player/playback/stepBack" -> {
                playbackController.seekBy(-15_000L)
                HttpResponseData.xml(okResponseXml(), baseHeaders)
            }
            "/player/playback/seekTo" -> {
                val offset = req.queryParams["offset"]?.toLongOrNull() ?: 0L
                playbackController.seekTo(offset)
                HttpResponseData.xml(okResponseXml(), baseHeaders)
            }
            "/player/playback/skipTo" -> {
                val targetKey = req.queryParams["key"]?.substringAfterLast("/").orEmpty()
                if (targetKey.isNotBlank()) {
                    val idx = playbackController.state.value.queue.indexOfFirst { it.resolvedRatingKey == targetKey }
                    if (idx >= 0) playbackController.jumpToQueueIndex(idx)
                }
                HttpResponseData.xml(okResponseXml(), baseHeaders)
            }
            "/player/playback/setParameters" -> {
                req.queryParams["shuffle"]?.toIntOrNull()?.let { playbackController.setShuffleEnabled(it == 1) }
                req.queryParams["repeat"]?.toIntOrNull()?.let { playbackController.setRepeatModeValue(it) }
                HttpResponseData.xml(okResponseXml(), baseHeaders)
            }
            "/player/navigation/moveUp",
            "/player/navigation/moveDown",
            "/player/navigation/moveLeft",
            "/player/navigation/moveRight",
            "/player/navigation/select",
            "/player/navigation/back",
            "/player/navigation/home" -> {
                HttpResponseData.xml(okResponseXml(), baseHeaders)
            }
            else -> HttpResponseData.json(404, """{"error":"Unknown companion route"}""")
        }
    }

    private suspend fun pushTimelinesToSubscribers() {
        val now = System.currentTimeMillis()
        val expired = subscribers.entries.filter { now - it.value.lastSeenMs > 90_000L }.map { it.key }
        expired.forEach { subscribers.remove(it) }
        if (subscribers.isEmpty()) return

        val xml = buildCurrentTimelineXml(subscribers.values.first().commandId)
        val clientId = repository.currentClientId().ifBlank { "pleksamp-tv" }
        subscribers.values.forEach { sub ->
            val url = "${sub.protocol}://${sub.host}:${sub.port}/:/timeline"
            val req = Request.Builder()
                .url(url)
                .header("X-Plex-Client-Identifier", clientId)
                .post(xml.toRequestBody("text/xml; charset=utf-8".toMediaType()))
                .build()
            runCatching { httpClient.newCall(req).execute().close() }
        }
    }

    private suspend fun buildCurrentTimelineXml(commandId: String): String {
        val st = playbackController.state.value
        val pos = playbackController.currentPositionMs()
        val dur = st.durationMs
        val session = repository.sessionFlow.first()
        val track = st.currentTrack
        val serverUri = session.serverUrl.orEmpty()
        val parsedUri = runCatching { java.net.URI(serverUri) }.getOrNull()
        return buildTimelineXml(
            commandId = commandId,
            state = when {
                track == null -> "stopped"
                st.isBuffering -> "buffering"
                st.isPlaying -> "playing"
                else -> "paused"
            },
            timeMs = pos,
            durationMs = dur,
            shuffle = st.shuffleEnabled,
            repeatMode = st.repeatMode,
            key = track?.key,
            ratingKey = track?.resolvedRatingKey,
            machineIdentifier = session.machineIdentifier.orEmpty(),
            serverHost = parsedUri?.host ?: "",
            serverPort = parsedUri?.port?.takeIf { it > 0 } ?: 32400,
            serverProtocol = parsedUri?.scheme ?: "http",
        )
    }

    companion object {
        fun escapeXml(input: String): String = buildString(input.length) {
            input.forEach { ch ->
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&apos;")
                    else -> append(ch)
                }
            }
        }

        fun okResponseXml(): String = """<?xml version="1.0" encoding="utf-8"?><Response code="200" status="OK"/>"""

        fun buildResourcesXml(title: String, clientId: String, platformVersion: String): String =
            """<?xml version="1.0" encoding="utf-8"?>
<MediaContainer>
  <Player title="${escapeXml(title)}" protocol="plex" protocolVersion="1" protocolCapabilities="timeline,playback,navigation,playqueues" machineIdentifier="${escapeXml(clientId)}" product="PleksAmp" platform="Android TV" platformVersion="${escapeXml(platformVersion)}" deviceClass="stb"/>
</MediaContainer>"""

        fun buildTimelineXml(
            commandId: String,
            state: String,
            timeMs: Long,
            durationMs: Long,
            shuffle: Boolean,
            repeatMode: Int,
            key: String?,
            ratingKey: String?,
            machineIdentifier: String,
            serverHost: String,
            serverPort: Int,
            serverProtocol: String,
        ): String {
            val musicAttrs = buildString {
                append("""type="music" state="${escapeXml(state)}" time="$timeMs" duration="$durationMs"""")
                append(""" volume="100" shuffle="${if (shuffle) 1 else 0}" repeat="$repeatMode" mute="0"""")
                append(""" controllable="playPause,stop,shuffle,repeat,seekTo,skipPrevious,skipNext,stepBack,stepForward"""")
                if (!key.isNullOrBlank()) append(""" key="${escapeXml(key)}"""")
                if (!ratingKey.isNullOrBlank()) append(""" ratingKey="${escapeXml(ratingKey)}"""")
                if (machineIdentifier.isNotBlank()) append(""" machineIdentifier="${escapeXml(machineIdentifier)}"""")
                if (serverHost.isNotBlank()) append(""" address="${escapeXml(serverHost)}" port="$serverPort" protocol="${escapeXml(serverProtocol)}"""")
            }
            return """<?xml version="1.0" encoding="utf-8"?>
<MediaContainer commandID="${escapeXml(commandId)}">
  <Timeline $musicAttrs/>
  <Timeline type="video" state="stopped" time="0"/>
  <Timeline type="photo" state="stopped" time="0"/>
</MediaContainer>"""
        }
    }
}
