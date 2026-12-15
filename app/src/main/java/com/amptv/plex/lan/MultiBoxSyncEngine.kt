package com.amptv.plex.lan

import android.os.SystemClock
import android.util.Log
import com.amptv.plex.audio.PlaybackController
import com.amptv.plex.data.repository.PlexRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import kotlin.math.abs

enum class SyncRole {
    NONE,
    LEADER,
    FOLLOWER,
}

@Serializable
data class SyncClockReplyDto(
    val t2: Long,
    val t3: Long,
)

@Serializable
data class SyncStateDto(
    val groupId: String,
    val leaderName: String,
    val trackRatingKey: String,
    val queueRatingKeys: List<String>,
    val currentIndex: Int,
    val anchorPosMs: Long,
    val anchorLeaderClockMs: Long,
    val isPlaying: Boolean,
    val baseSpeed: Float,
)

@Serializable
data class HandoffPayloadDto(
    val queueRatingKeys: List<String>,
    val currentIndex: Int,
    val positionMs: Long,
    val isPlaying: Boolean,
    val playbackSpeed: Float = 1.0f,
)

data class ClockSample(
    val rttMs: Long,
    val offsetMs: Long,
)

sealed interface DriftAction {
    data object Hold : DriftAction
    data class MicroSlew(val speedFactor: Float) : DriftAction
    data class HardSeek(val targetPosMs: Long) : DriftAction
}

data class SyncStatusUi(
    val role: SyncRole = SyncRole.NONE,
    val groupId: String = "",
    val leaderName: String = "",
    val lastDriftMs: Long = 0L,
)

class MultiBoxSyncEngine(
    private val repository: PlexRepository,
    private val playbackController: PlaybackController,
    private val httpClient: OkHttpClient,
    private val deviceNameProvider: () -> String,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(2))
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _syncStatus = MutableStateFlow(SyncStatusUi())
    val syncStatus: StateFlow<SyncStatusUi> = _syncStatus.asStateFlow()

    private var followerJob: Job? = null
    private var leaderPeer: DiscoveredPeer? = null
    private var ewmaErrorMs: Double = 0.0
    private var clockOffsetMs: Long = 0L
    private var lastClockCalibrationMs: Long = 0L
    private var cachedLeaderQueueKeys: List<String> = emptyList()

    fun becomeLeader(): String {
        leaveSyncGroup()
        val groupId = "grp-${UUID.randomUUID().toString().take(8)}"
        _syncStatus.value = SyncStatusUi(
            role = SyncRole.LEADER,
            groupId = groupId,
            leaderName = deviceNameProvider(),
        )
        playbackController.showToast("Whole-Home Sync Leader ready")
        return groupId
    }

    fun joinSyncGroup(peer: DiscoveredPeer) {
        leaveSyncGroup()
        leaderPeer = peer
        ewmaErrorMs = 0.0
        lastClockCalibrationMs = 0L
        cachedLeaderQueueKeys = emptyList()
        val grp = peer.syncGroupId.ifBlank { "grp-${peer.clientId.take(6)}" }
        _syncStatus.value = SyncStatusUi(
            role = SyncRole.FOLLOWER,
            groupId = grp,
            leaderName = peer.name,
        )
        playbackController.showToast("Syncing with ${peer.name}…")
        followerJob = scope.launch { runFollowerLoop(peer) }
    }

    fun leaveSyncGroup() {
        followerJob?.cancel()
        followerJob = null
        leaderPeer = null
        ewmaErrorMs = 0.0
        cachedLeaderQueueKeys = emptyList()
        scope.launch(Dispatchers.Main.immediate) {
            playbackController.setSyncSpeedOverride(null)
        }
        _syncStatus.value = SyncStatusUi()
    }

    fun stop() {
        leaveSyncGroup()
        scope.cancel()
    }

    suspend fun handoffToPeer(peer: DiscoveredPeer): Boolean = withContext(Dispatchers.IO) {
        val st = playbackController.state.value
        val keys = st.queue.map { it.resolvedRatingKey }.filter { it.isNotBlank() }
        if (keys.isEmpty()) return@withContext false
        val pos = withContext(Dispatchers.Main.immediate) { playbackController.currentPositionMs() }
        val payload = HandoffPayloadDto(
            queueRatingKeys = keys,
            currentIndex = st.currentIndex.coerceIn(0, keys.lastIndex),
            positionMs = pos,
            isPlaying = st.isPlaying,
            playbackSpeed = st.playbackSpeed,
        )
        val url = "http://${peer.ipAddress}:${peer.port}/api/handoff/receive"
        val req = Request.Builder()
            .url(url)
            .post(json.encodeToString(payload).toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val ok = runCatching {
            httpClient.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
        if (ok) {
            withContext(Dispatchers.Main.immediate) {
                playbackController.setPlayPause(false)
                playbackController.showToast("Handed off playback to ${peer.name}")
            }
        }
        ok
    }

    suspend fun handleHttp(req: HttpRequestData): HttpResponseData {
        return when (req.path) {
            "/api/sync/clock" -> {
                val t2 = SystemClock.elapsedRealtime()
                val t3 = SystemClock.elapsedRealtime()
                HttpResponseData.json(200, json.encodeToString(SyncClockReplyDto(t2 = t2, t3 = t3)))
            }
            "/api/sync/state" -> {
                val st = playbackController.state.value
                val pos = withContext(Dispatchers.Main.immediate) { playbackController.currentPositionMs() }
                val clockNow = SystemClock.elapsedRealtime()
                val dto = SyncStateDto(
                    groupId = _syncStatus.value.groupId.ifBlank { "default" },
                    leaderName = deviceNameProvider(),
                    trackRatingKey = st.currentTrack?.resolvedRatingKey.orEmpty(),
                    queueRatingKeys = st.queue.map { it.resolvedRatingKey }.filter { it.isNotBlank() },
                    currentIndex = st.currentIndex,
                    anchorPosMs = pos,
                    anchorLeaderClockMs = clockNow,
                    isPlaying = st.isPlaying,
                    baseSpeed = st.playbackSpeed,
                )
                HttpResponseData.json(200, json.encodeToString(dto))
            }
            "/api/handoff/receive" -> {
                val payload = runCatching { json.decodeFromString<HandoffPayloadDto>(req.body) }.getOrNull()
                    ?: return HttpResponseData.json(400, """{"error":"Invalid handoff payload"}""")
                val tracks = repository.getMetadataByRatingKeys(payload.queueRatingKeys)
                if (tracks.isEmpty()) {
                    return HttpResponseData.json(404, """{"error":"Tracks unavailable on this box"}""")
                }
                withContext(Dispatchers.Main.immediate) {
                    playbackController.playTracksAtOffset(
                        tracks = tracks,
                        startIndex = payload.currentIndex.coerceIn(0, tracks.lastIndex),
                        positionMs = payload.positionMs,
                        autoPlay = payload.isPlaying,
                    )
                    playbackController.showToast("Received handoff playback")
                }
                HttpResponseData.json(200, """{"ok":true}""")
            }
            else -> HttpResponseData.json(404, """{"error":"Not found"}""")
        }
    }

    private suspend fun runFollowerLoop(peer: DiscoveredPeer) {
        while (scope.isActive) {
            val nowMs = SystemClock.elapsedRealtime()
            if (nowMs - lastClockCalibrationMs > 15_000L || lastClockCalibrationMs == 0L) {
                clockOffsetMs = calibrateClockWithPeer(peer)
                lastClockCalibrationMs = SystemClock.elapsedRealtime()
            }

            val remoteState = fetchLeaderState(peer)
            if (remoteState == null) {
                delay(1_000L)
                continue
            }

            val session = repository.sessionFlow.first()
            val avrOffset = session.syncAvrOffsetMs.toLong()
            val localState = playbackController.state.value
            val localTrackKey = localState.currentTrack?.resolvedRatingKey.orEmpty()

            if (remoteState.queueRatingKeys.isNotEmpty() &&
                (remoteState.queueRatingKeys != cachedLeaderQueueKeys || localTrackKey != remoteState.trackRatingKey)
            ) {
                val tracks = repository.getMetadataByRatingKeys(remoteState.queueRatingKeys)
                if (tracks.isNotEmpty()) {
                    cachedLeaderQueueKeys = remoteState.queueRatingKeys
                    val localNowClock = SystemClock.elapsedRealtime()
                    val elapsedSinceAnchor = ((localNowClock + clockOffsetMs) - remoteState.anchorLeaderClockMs).coerceAtLeast(0L)
                    val targetPos = (remoteState.anchorPosMs + (elapsedSinceAnchor * remoteState.baseSpeed).toLong() + avrOffset)
                        .coerceAtLeast(0L)
                    withContext(Dispatchers.Main.immediate) {
                        playbackController.playTracksAtOffset(
                            tracks = tracks,
                            startIndex = remoteState.currentIndex.coerceIn(0, tracks.lastIndex),
                            positionMs = targetPos,
                            autoPlay = remoteState.isPlaying,
                        )
                    }
                    delay(600L)
                    continue
                }
            }

            withContext(Dispatchers.Main.immediate) {
                if (remoteState.isPlaying != playbackController.state.value.isPlaying) {
                    playbackController.setPlayPause(remoteState.isPlaying)
                }
                if (remoteState.isPlaying) {
                    val localNowClock = SystemClock.elapsedRealtime()
                    val elapsed = ((localNowClock + clockOffsetMs) - remoteState.anchorLeaderClockMs).coerceAtLeast(0L)
                    val targetPos = (remoteState.anchorPosMs + (elapsed * remoteState.baseSpeed).toLong() + avrOffset)
                        .coerceAtLeast(0L)
                    val currentPos = playbackController.currentPositionMs()
                    val rawError = (targetPos - currentPos).toDouble()
                    ewmaErrorMs = 0.7 * ewmaErrorMs + 0.3 * rawError
                    _syncStatus.value = _syncStatus.value.copy(lastDriftMs = ewmaErrorMs.toLong())

                    when (val decision = computeDriftDecision(ewmaErrorMs, targetPos, remoteState.baseSpeed, true)) {
                        is DriftAction.Hold -> playbackController.setSyncSpeedOverride(null)
                        is DriftAction.MicroSlew -> playbackController.setSyncSpeedOverride(decision.speedFactor)
                        is DriftAction.HardSeek -> {
                            playbackController.setSyncSpeedOverride(null)
                            playbackController.seekTo(decision.targetPosMs + 40L)
                            ewmaErrorMs = 0.0
                        }
                    }
                } else {
                    playbackController.setSyncSpeedOverride(null)
                }
            }
            delay(500L)
        }
    }

    private fun calibrateClockWithPeer(peer: DiscoveredPeer): Long {
        val samples = mutableListOf<ClockSample>()
        repeat(8) {
            val t1 = SystemClock.elapsedRealtime()
            val req = Request.Builder().url("http://${peer.ipAddress}:${peer.port}/api/sync/clock").get().build()
            runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    val t4 = SystemClock.elapsedRealtime()
                    val body = resp.body?.string().orEmpty()
                    val dto = json.decodeFromString<SyncClockReplyDto>(body)
                    val rtt = ((t4 - t1) - (dto.t3 - dto.t2)).coerceAtLeast(0L)
                    val offset = ((dto.t2 - t1) + (dto.t3 - t4)) / 2L
                    samples.add(ClockSample(rttMs = rtt, offsetMs = offset))
                }
            }.onFailure { err ->
                Log.w("PleksAmp", "Sync clock probe failed: ${err.message}")
            }
            if (it < 7) Thread.sleep(80L)
        }
        return computeNtpClockOffset(samples)
    }

    private fun fetchLeaderState(peer: DiscoveredPeer): SyncStateDto? {
        val req = Request.Builder().url("http://${peer.ipAddress}:${peer.port}/api/sync/state").get().build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                json.decodeFromString<SyncStateDto>(resp.body?.string().orEmpty())
            }
        }.getOrNull()
    }

    companion object {
        const val DEADBAND_MS = 18.0
        const val HARD_SEEK_MS = 250.0

        fun computeNtpClockOffset(samples: List<ClockSample>): Long {
            if (samples.isEmpty()) return 0L
            val keep = (samples.size / 2).coerceAtLeast(1)
            val best = samples.sortedBy { it.rttMs }.take(keep)
            return best.map { it.offsetMs }.sum() / best.size
        }

        fun computeDriftDecision(
            ewmaErrorMs: Double,
            targetPosMs: Long,
            baseSpeed: Float,
            isPlaying: Boolean,
        ): DriftAction {
            if (!isPlaying) return DriftAction.Hold
            val absErr = abs(ewmaErrorMs)
            return when {
                absErr <= DEADBAND_MS -> DriftAction.Hold
                absErr <= HARD_SEEK_MS -> {
                    val delta = (ewmaErrorMs * 0.0004).toFloat().coerceIn(-0.025f, 0.025f)
                    DriftAction.MicroSlew((baseSpeed * (1.0f + delta)).coerceIn(0.95f, 1.05f))
                }
                else -> DriftAction.HardSeek(targetPosMs.coerceAtLeast(0L))
            }
        }
    }
}
