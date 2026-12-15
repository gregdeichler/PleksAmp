package com.amptv.plex.discovery

import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

data class SonicAdventureResult(
    val tracks: List<PlexMetadata>,
    val sourceLabel: String,
    val waypointCount: Int,
)

class SonicAdventureEngine(
    private val repository: PlexRepository,
) {
    /**
     * Builds a smooth sonic journey connecting 2..5 seed tracks or artists.
     * Tier 1: Native Plex /computePath
     * Tier 2: Dual /nearest acoustic midpoint intersection
     * Tier 3: Genre/style/artist bridge fallback (works even without Plex Pass Sonic Analysis)
     */
    suspend fun buildAdventure(
        sectionId: String,
        seeds: List<PlexMetadata>,
        tracksPerLeg: Int = 6,
    ): SonicAdventureResult = withContext(Dispatchers.IO) {
        val limitedSeeds = seeds.take(5)
        if (limitedSeeds.size < 2 || sectionId.isBlank()) {
            return@withContext SonicAdventureResult(emptyList(), "Need at least 2 seeds", 0)
        }

        // Resolve any artist seed into its flagship playable track
        val waypoints = coroutineScope {
            limitedSeeds.map { seed ->
                async {
                    if (seed.isPlayableTrack && seed.resolvedRatingKey.isNotBlank()) {
                        repository.hydrateTrackIfNeeded(seed)
                    } else {
                        val key = seed.resolvedRatingKey
                        val top = repository.getArtistTopTracks(sectionId, key).firstOrNull()
                            ?: repository.getArtistAllTracks(sectionId, key).firstOrNull()
                        top?.let { repository.hydrateTrackIfNeeded(it) }
                    }
                }
            }.awaitAll().filterNotNull()
        }

        if (waypoints.size < 2) {
            return@withContext SonicAdventureResult(emptyList(), "Could not resolve seed tracks", 0)
        }

        var usedComputePath = false
        var usedNearestBridge = false

        val legs = coroutineScope {
            (0 until waypoints.lastIndex).map { legIdx ->
                async {
                    val startTrack = waypoints[legIdx]
                    val endTrack = waypoints[legIdx + 1]
                    val startKey = startTrack.resolvedRatingKey
                    val endKey = endTrack.resolvedRatingKey

                    // Tier 1: Plex /computePath
                    val nativePath = repository.computeSonicPath(sectionId, startKey, endKey, maxResults = tracksPerLeg)
                        .filter { it.resolvedRatingKey != startKey && it.resolvedRatingKey != endKey }
                    if (nativePath.isNotEmpty()) {
                        usedComputePath = true
                        return@async nativePath.take(tracksPerLeg)
                    }

                    // Tier 2: Bidirectional /nearest acoustic midpoint intersection
                    val startNearDef = async { repository.getSonicallySimilarTracks(startKey) }
                    val endNearDef = async { repository.getSonicallySimilarTracks(endKey) }
                    val startNear = startNearDef.await().filter { it.resolvedRatingKey != startKey && it.resolvedRatingKey != endKey }
                    val endNear = endNearDef.await().filter { it.resolvedRatingKey != startKey && it.resolvedRatingKey != endKey }
                    if (startNear.isNotEmpty() || endNear.isNotEmpty()) {
                        usedNearestBridge = true
                        return@async bridgeNearestTracks(startNear, endNear, tracksPerLeg)
                    }

                    // Tier 3: Non-Plex-Pass artist + shared genre/style bridge
                    val bridgePool = mutableListOf<PlexMetadata>()
                    val sharedGenre = startTrack.genres.map { it.tag.trim() }
                        .intersect(endTrack.genres.map { it.tag.trim() }.toSet())
                        .firstOrNull()
                        ?: startTrack.genres.firstOrNull()?.tag
                        ?: endTrack.genres.firstOrNull()?.tag
                    if (!sharedGenre.isNullOrBlank()) {
                        bridgePool.addAll(repository.getTracksByGenre(sectionId, sharedGenre, size = 16))
                    }
                    startTrack.grandparentRatingKey?.takeIf { it.isNotBlank() }?.let { a1 ->
                        bridgePool.addAll(repository.getArtistAllTracks(sectionId, a1).take(6))
                    }
                    endTrack.grandparentRatingKey?.takeIf { it.isNotBlank() }?.let { a2 ->
                        bridgePool.addAll(repository.getArtistAllTracks(sectionId, a2).take(6))
                    }
                    if (bridgePool.size < tracksPerLeg) {
                        bridgePool.addAll(repository.getRandomTracks(sectionId, size = 12))
                    }
                    bridgePool
                        .filter { it.resolvedRatingKey != startKey && it.resolvedRatingKey != endKey }
                        .distinctBy { it.resolvedRatingKey }
                        .take(tracksPerLeg)
                }
            }.awaitAll()
        }

        val stitched = stitchLegs(waypoints, legs)
        val label = when {
            usedComputePath -> "Plex Sonic Path"
            usedNearestBridge -> "Sonic Bridge"
            else -> "Acoustic Mix Journey"
        }
        SonicAdventureResult(tracks = stitched, sourceLabel = label, waypointCount = waypoints.size)
    }

    companion object {
        fun bridgeNearestTracks(
            startNear: List<PlexMetadata>,
            endNear: List<PlexMetadata>,
            limit: Int,
        ): List<PlexMetadata> {
            val endMap = endNear.associateBy { it.resolvedRatingKey }
            val intersections = startNear.mapNotNull { t ->
                val endMatch = endMap[t.resolvedRatingKey] ?: return@mapNotNull null
                val dStart = t.distance ?: 0.25f
                val dEnd = endMatch.distance ?: 0.25f
                t to (dStart - dEnd)
            }.sortedBy { it.second }.map { it.first }

            val half = (limit / 2).coerceAtLeast(1)
            val combined = intersections +
                startNear.sortedBy { it.distance ?: 0.25f }.take(half) +
                endNear.sortedByDescending { it.distance ?: 0.25f }.take(half)
            return combined.distinctBy { it.resolvedRatingKey }.take(limit)
        }

        fun stitchLegs(waypoints: List<PlexMetadata>, legs: List<List<PlexMetadata>>): List<PlexMetadata> {
            val out = mutableListOf<PlexMetadata>()
            val seen = HashSet<String>()
            fun push(t: PlexMetadata) {
                val key = t.resolvedRatingKey
                if (key.isNotBlank() && seen.add(key)) {
                    out.add(t)
                }
            }
            for (i in waypoints.indices) {
                push(waypoints[i])
                if (i < legs.size) {
                    legs[i].forEach { push(it) }
                }
            }
            return out
        }
    }
}
