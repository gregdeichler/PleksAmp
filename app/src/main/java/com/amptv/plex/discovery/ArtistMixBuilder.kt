package com.amptv.plex.discovery

import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

enum class MixStyle(val label: String, val sortKey: String) {
    BALANCED("Balanced", "random"),
    TOP_HITS("Top Hits", "ratingCount:desc"),
    DEEP_CUTS("Deep Cuts", "viewCount:asc"),
    DISCOVERY("With Neighbors", "random"),
}

class ArtistMixBuilder(
    private val repository: PlexRepository,
) {
    suspend fun buildMix(
        sectionId: String,
        artists: List<PlexMetadata>,
        style: MixStyle = MixStyle.BALANCED,
        targetCount: Int = 50,
    ): List<PlexMetadata> = withContext(Dispatchers.IO) {
        val cleanArtists = artists.distinctBy { it.resolvedRatingKey }.take(10)
        if (sectionId.isBlank() || cleanArtists.isEmpty()) return@withContext emptyList()

        val perArtistBudget = (targetCount / cleanArtists.size).coerceIn(5, 25)

        val artistBuckets = coroutineScope {
            cleanArtists.chunked(4).flatMap { chunk ->
                chunk.map { artist ->
                    async {
                        val aKey = artist.resolvedRatingKey
                        val primary = when (style) {
                            MixStyle.TOP_HITS -> repository.getArtistTopTracks(sectionId, aKey)
                                .ifEmpty { repository.getArtistAllTracks(sectionId, aKey) }
                            MixStyle.DEEP_CUTS -> repository.getArtistAllTracks(sectionId, aKey)
                                .sortedBy { it.viewCount ?: 0 }
                            MixStyle.BALANCED, MixStyle.DISCOVERY -> repository.getArtistAllTracks(sectionId, aKey).shuffled()
                        }.take(perArtistBudget + 4)

                        if (style == MixStyle.DISCOVERY && primary.isNotEmpty()) {
                            val neighborTracks = repository.getSonicallySimilarTracks(primary.first().resolvedRatingKey)
                                .filter { it.grandparentRatingKey != aKey }
                                .take(4)
                            (primary + neighborTracks).distinctBy { it.resolvedRatingKey }
                        } else {
                            primary
                        }
                    }
                }.awaitAll()
            }
        }

        roundRobinInterleave(artistBuckets, targetCount)
    }

    companion object {
        fun roundRobinInterleave(buckets: List<List<PlexMetadata>>, maxTotal: Int): List<PlexMetadata> {
            if (buckets.isEmpty() || maxTotal <= 0) return emptyList()
            val out = mutableListOf<PlexMetadata>()
            val seen = HashSet<String>()
            val maxLen = buckets.maxOfOrNull { it.size } ?: 0
            for (round in 0 until maxLen) {
                for (bucket in buckets) {
                    val candidate = bucket.getOrNull(round) ?: continue
                    val key = candidate.resolvedRatingKey
                    if (key.isNotBlank() && seen.add(key)) {
                        out.add(candidate)
                        if (out.size >= maxTotal) return out
                    }
                }
            }
            return out
        }
    }
}
