package com.amptv.plex.discovery

import com.amptv.plex.data.local.PlayHistoryEntity
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

enum class ReplayTimeframe(val label: String, val windowMs: Long) {
    DAYS_7("7 Days", 7L * 24L * 3600L * 1000L),
    DAYS_30("30 Days", 30L * 24L * 3600L * 1000L),
    ALL_TIME("All Time", 0L),
}

data class RankedStatItem(
    val title: String,
    val subtitle: String,
    val ratingKey: String?,
    val thumb: String?,
    val playCount: Int,
    val sourceItem: PlexMetadata? = null,
)

data class ReplayStatsBundle(
    val timeframe: ReplayTimeframe,
    val totalPlays: Int,
    val estimatedMinutes: Long,
    val topArtistName: String,
    val topArtists: List<RankedStatItem>,
    val topAlbums: List<RankedStatItem>,
    val topTracks: List<PlexMetadata>,
    val recentHistory: List<PlexMetadata>,
    val sourceNote: String,
)

class ReplayStatsEngine(
    private val repository: PlexRepository,
) {
    suspend fun loadStats(
        sectionId: String,
        timeframe: ReplayTimeframe,
    ): ReplayStatsBundle = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val sinceMs = if (timeframe.windowMs > 0L) (nowMs - timeframe.windowMs) else 0L
        val sinceEpochSec = if (sinceMs > 0L) sinceMs / 1000L else null

        coroutineScope {
            val serverHistoryDef = async {
                repository.getServerPlaybackHistory(
                    sectionId = sectionId.ifBlank { null },
                    viewedAfterEpochSec = sinceEpochSec,
                    size = 500,
                )
            }
            val localHistoryDef = async { repository.getLocalPlayHistorySince(sinceMs) }
            val topArtistsDef = async { repository.getMostPlayedItems(sectionId, type = 8, size = 16) }
            val topAlbumsDef = async { repository.getMostPlayedItems(sectionId, type = 9, size = 16) }
            val topTracksDef = async { repository.getMostPlayedItems(sectionId, type = 10, size = 20) }

            val serverHist = serverHistoryDef.await().orEmpty().filter { it.type == "track" || it.title.isNotBlank() }
            val localHist = localHistoryDef.await()
            val mostArtists = topArtistsDef.await()
            val mostAlbums = topAlbumsDef.await()
            val mostTracks = topTracksDef.await().filter { it.isPlayableTrack }

            aggregate(
                timeframe = timeframe,
                serverHistory = serverHist,
                localHistory = localHist,
                fallbackTopArtists = mostArtists,
                fallbackTopAlbums = mostAlbums,
                fallbackTopTracks = mostTracks,
            )
        }
    }

    companion object {
        fun aggregate(
            timeframe: ReplayTimeframe,
            serverHistory: List<PlexMetadata>,
            localHistory: List<PlayHistoryEntity>,
            fallbackTopArtists: List<PlexMetadata>,
            fallbackTopAlbums: List<PlexMetadata>,
            fallbackTopTracks: List<PlexMetadata>,
        ): ReplayStatsBundle {
            // Merge server history + local Room scrobble history, deduplicating near-identical timestamps within 90s
            val serverEntries = serverHistory.map { m ->
                HistoryPoint(
                    ratingKey = m.resolvedRatingKey,
                    title = m.title,
                    artistName = m.grandparentTitle ?: "Unknown Artist",
                    albumTitle = m.parentTitle ?: "",
                    artistKey = m.grandparentRatingKey,
                    albumKey = m.parentRatingKey,
                    thumb = m.bestThumb,
                    durationMs = m.duration ?: 210_000L,
                    playedAtMs = (m.viewedAt ?: 0L) * 1000L,
                    rawMeta = m,
                )
            }
            val merged = serverEntries.toMutableList()
            for (loc in localHistory) {
                val dup = merged.any { existing ->
                    existing.ratingKey == loc.ratingKey &&
                        kotlin.math.abs(existing.playedAtMs - loc.playedAt) < 90_000L
                }
                if (!dup) {
                    merged.add(
                        HistoryPoint(
                            ratingKey = loc.ratingKey,
                            title = loc.title,
                            artistName = loc.artistName,
                            albumTitle = loc.albumTitle,
                            artistKey = loc.artistKey,
                            albumKey = loc.albumKey,
                            thumb = loc.thumb,
                            durationMs = if (loc.durationMs > 0L) loc.durationMs else 210_000L,
                            playedAtMs = loc.playedAt,
                            rawMeta = PlexMetadata(
                                ratingKey = loc.ratingKey,
                                key = "/library/metadata/${loc.ratingKey}",
                                type = "track",
                                title = loc.title,
                                grandparentTitle = loc.artistName,
                                parentTitle = loc.albumTitle,
                                grandparentRatingKey = loc.artistKey,
                                parentRatingKey = loc.albumKey,
                                thumb = loc.thumb,
                                duration = loc.durationMs,
                            ),
                        )
                    )
                }
            }
            val sortedHistory = merged.sortedByDescending { it.playedAtMs }

            val usingHistory = sortedHistory.isNotEmpty()
            val artistStats = if (usingHistory) {
                sortedHistory.groupBy { it.artistName.ifBlank { "Unknown Artist" } }
                    .map { (artist, plays) ->
                        val first = plays.first()
                        RankedStatItem(
                            title = artist,
                            subtitle = "${plays.size} plays",
                            ratingKey = first.artistKey,
                            thumb = first.thumb,
                            playCount = plays.size,
                        )
                    }
                    .sortedByDescending { it.playCount }
                    .take(12)
            } else {
                fallbackTopArtists.map { a ->
                    RankedStatItem(
                        title = a.title,
                        subtitle = "${a.viewCount ?: 0} library plays",
                        ratingKey = a.resolvedRatingKey,
                        thumb = a.bestThumb,
                        playCount = a.viewCount ?: 0,
                        sourceItem = a,
                    )
                }
            }

            val albumStats = if (usingHistory) {
                sortedHistory.filter { it.albumTitle.isNotBlank() }
                    .groupBy { "${it.albumTitle}::${it.artistName}" }
                    .map { (_, plays) ->
                        val first = plays.first()
                        RankedStatItem(
                            title = first.albumTitle,
                            subtitle = "${first.artistName} • ${plays.size} plays",
                            ratingKey = first.albumKey,
                            thumb = first.thumb,
                            playCount = plays.size,
                        )
                    }
                    .sortedByDescending { it.playCount }
                    .take(12)
            } else {
                fallbackTopAlbums.map { alb ->
                    RankedStatItem(
                        title = alb.title,
                        subtitle = "${alb.parentTitle ?: "Album"} • ${alb.viewCount ?: 0} plays",
                        ratingKey = alb.resolvedRatingKey,
                        thumb = alb.bestThumb,
                        playCount = alb.viewCount ?: 0,
                        sourceItem = alb,
                    )
                }
            }

            val topTracks = if (fallbackTopTracks.isNotEmpty() && (!usingHistory || timeframe == ReplayTimeframe.ALL_TIME)) {
                fallbackTopTracks.take(16)
            } else if (usingHistory) {
                sortedHistory.groupBy { it.ratingKey.ifBlank { it.title } }
                    .values
                    .sortedByDescending { it.size }
                    .map { it.first().rawMeta }
                    .take(16)
            } else {
                emptyList()
            }

            val totalPlays = if (usingHistory) sortedHistory.size else fallbackTopTracks.sumOf { it.viewCount ?: 0 }
            val estMinutes = if (usingHistory) {
                sortedHistory.sumOf { it.durationMs.coerceAtLeast(60_000L) } / 60_000L
            } else {
                fallbackTopTracks.sumOf { ((it.duration ?: 210_000L) * (it.viewCount ?: 1).toLong()) } / 60_000L
            }

            val sourceNote = when {
                serverHistory.isNotEmpty() && localHistory.isNotEmpty() -> "Plex History + Box Activity"
                serverHistory.isNotEmpty() -> "Plex Server History"
                localHistory.isNotEmpty() -> "PleksAmp Box History + Top Plays"
                else -> "Plex Play Counts"
            }

            return ReplayStatsBundle(
                timeframe = timeframe,
                totalPlays = totalPlays,
                estimatedMinutes = estMinutes,
                topArtistName = artistStats.firstOrNull()?.title ?: "—",
                topArtists = artistStats,
                topAlbums = albumStats,
                topTracks = topTracks,
                recentHistory = sortedHistory.take(24).map { it.rawMeta },
                sourceNote = sourceNote,
            )
        }

        private data class HistoryPoint(
            val ratingKey: String,
            val title: String,
            val artistName: String,
            val albumTitle: String,
            val artistKey: String?,
            val albumKey: String?,
            val thumb: String?,
            val durationMs: Long,
            val playedAtMs: Long,
            val rawMeta: PlexMetadata,
        )
    }
}
