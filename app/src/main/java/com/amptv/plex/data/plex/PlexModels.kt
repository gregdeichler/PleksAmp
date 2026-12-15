package com.amptv.plex.data.plex

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class PlexPinResponse(
    val id: Long,
    val code: String,
    val authToken: String? = null,
    val expiresIn: Int? = null,
)

@Serializable
data class PlexHomeUsersResponse(
    val users: List<PlexHomeUser> = emptyList(),
)

@Serializable
data class PlexHomeUser(
    val id: Long = 0,
    val uuid: String = "",
    val title: String = "",
    val username: String? = null,
    val thumb: String? = null,
    val admin: Boolean = false,
    @SerialName("protected")
    val isProtected: Boolean = false,
)

@Serializable
data class PlexSwitchUserResponse(
    val id: Long = 0,
    val uuid: String = "",
    val title: String = "",
    val thumb: String? = null,
    val authToken: String? = null,
)

@Serializable
data class PlexResource(
    val name: String,
    val product: String = "",
    val provides: String = "",
    val clientIdentifier: String = "",
    val accessToken: String? = null,
    val owned: Boolean = false,
    val presence: Boolean = false,
    val connections: List<PlexConnection> = emptyList(),
)

@Serializable
data class PlexConnection(
    val protocol: String = "http",
    val address: String = "",
    val port: Int = 32400,
    val uri: String = "",
    val local: Boolean = false,
    val relay: Boolean = false,
)

@Serializable
data class PlexResponseWrapper(
    @SerialName("MediaContainer")
    val mediaContainer: PlexMediaContainer = PlexMediaContainer(),
)

@Serializable
data class PlexMediaContainer(
    val size: Int = 0,
    val totalSize: Int? = null,
    val title1: String? = null,
    val title2: String? = null,
    val machineIdentifier: String? = null,
    val playQueueID: Long? = null,
    @SerialName("Directory")
    val directories: List<PlexSection> = emptyList(),
    @SerialName("Hub")
    val hubs: List<PlexHub> = emptyList(),
    @SerialName("Metadata")
    val metadata: List<PlexMetadata> = emptyList(),
) {
    /**
     * Merges both Metadata and Directory elements so Plex folder views,
     * collections, hubs, and legacy server responses never drop entries.
     */
    val allItems: List<PlexMetadata>
        get() {
            if (directories.isEmpty()) return metadata
            val fromDirs = directories.map { dir ->
                PlexMetadata(
                    ratingKey = dir.ratingKey.ifBlank { dir.extractRatingKeyFromKey() },
                    key = dir.key,
                    type = dir.type.ifBlank { if (dir.key.contains("/folder")) "folder" else "" },
                    title = dir.title,
                    thumb = dir.thumb,
                    art = dir.art,
                    leafCount = dir.leafCount ?: dir.size,
                )
            }
            return if (metadata.isEmpty()) fromDirs else (fromDirs + metadata)
        }
}

@Serializable
data class PlexSection(
    val ratingKey: String = "",
    val key: String = "",
    val title: String = "",
    val type: String = "",
    val uuid: String? = null,
    val thumb: String? = null,
    val art: String? = null,
    val fastKey: String? = null,
    val size: Int? = null,
    val leafCount: Int? = null,
) {
    fun extractRatingKeyFromKey(): String {
        val match = Regex("""/library/metadata/(\d+)""").find(key)
        return match?.groupValues?.getOrNull(1).orEmpty()
    }
}

@Serializable
data class PlexHub(
    val hubIdentifier: String = "",
    val title: String = "",
    val type: String = "",
    val size: Int = 0,
    @SerialName("Metadata")
    val metadata: List<PlexMetadata> = emptyList(),
    @SerialName("Directory")
    val directories: List<PlexMetadata> = emptyList(),
) {
    val items: List<PlexMetadata>
        get() = metadata.ifEmpty { directories }
}

@Serializable
data class PlexTag(
    val tag: String = "",
)

@Serializable
data class PlexExtrasContainer(
    val size: Int = 0,
    @SerialName("Metadata")
    val metadata: List<PlexMetadata> = emptyList(),
)

@Serializable
data class PlexRelatedContainer(
    @SerialName("Hub")
    val hubs: List<PlexHub> = emptyList(),
)

@Serializable
data class PlexMetadata(
    val ratingKey: String = "",
    val key: String = "",
    val type: String = "",
    val subtype: String? = null,
    val title: String = "",
    val parentTitle: String? = null,
    val grandparentTitle: String? = null,
    val parentRatingKey: String? = null,
    val grandparentRatingKey: String? = null,
    val summary: String? = null,
    val index: Int? = null,
    val parentIndex: Int? = null,
    val year: Int? = null,
    val originallyAvailableAt: String? = null,
    val studio: String? = null,
    val duration: Long? = null,
    val leafCount: Int? = null,
    val childCount: Int? = null,
    val thumb: String? = null,
    val composite: String? = null,
    val parentThumb: String? = null,
    val grandparentThumb: String? = null,
    val art: String? = null,
    val userRating: Float? = null,
    val viewCount: Int? = null,
    val addedAt: Long? = null,
    val playlistItemID: Long? = null,
    val viewOffset: Long? = null,
    val viewedAt: Long? = null,
    val accountID: Int? = null,
    val librarySectionID: String? = null,
    val distance: Float? = null,
    val extraType: Int? = null,
    @SerialName("Genre")
    val genres: List<PlexTag> = emptyList(),
    @SerialName("Style")
    val styles: List<PlexTag> = emptyList(),
    @SerialName("Related")
    val related: PlexRelatedContainer? = null,
    @SerialName("Extras")
    val extras: PlexExtrasContainer? = null,
    @SerialName("Media")
    val media: List<PlexMedia> = emptyList(),
) {
    val bestThumb: String?
        get() = thumb ?: composite ?: parentThumb ?: grandparentThumb

    val primaryPart: PlexPart?
        get() = media.firstOrNull()?.parts?.firstOrNull()

    val audioStream: PlexStream?
        get() = primaryPart?.streams?.firstOrNull { it.streamType == 2 }

    val lyricStream: PlexStream?
        get() = primaryPart?.streams?.firstOrNull { it.streamType == 4 }

    val starRating: Int
        get() = ((userRating ?: 0f) / 2f).toInt().coerceIn(0, 5)

    val isPlayableTrack: Boolean
        get() = (type == "track" || primaryPart != null) && !isPlayableVideo

    val isPlayableVideo: Boolean
        get() = type == "clip" || type == "movie" || media.firstOrNull()?.videoCodec != null

    val isFolderLike: Boolean
        get() = !isPlayableTrack && (
            type.isBlank() ||
                type == "folder" ||
                type == "directory" ||
                key.contains("/folder")
            )

    val resolvedRatingKey: String
        get() {
            if (ratingKey.isNotBlank()) return ratingKey
            val match = Regex("""/library/(?:metadata|collections)/(\d+)""").find(key)
            return match?.groupValues?.getOrNull(1).orEmpty()
        }

    val genreSummary: String
        get() {
            val tags = (genres + styles).map { it.tag.trim() }.filter { it.isNotBlank() }.distinct()
            return tags.take(2).joinToString(" • ")
        }

    val channelLabel: String
        get() {
            val ch = audioStream?.channels ?: media.firstOrNull()?.audioChannels ?: return ""
            return when (ch) {
                1 -> "Mono"
                2 -> "Stereo"
                6 -> "5.1"
                8 -> "7.1"
                else -> "${ch}ch"
            }
        }

    val audioQualityLabel: String
        get() {
            val m = media.firstOrNull()
            val s = audioStream
            val codec = (s?.codec ?: m?.audioCodec ?: "").uppercase().ifBlank { "AUDIO" }
            val parts = mutableListOf(codec)
            val bitDepth = s?.bitDepth
            val sampleRate = s?.samplingRate
            if (bitDepth != null && sampleRate != null) {
                val khz = if (sampleRate % 1000 == 0) {
                    "${sampleRate / 1000}kHz"
                } else {
                    String.format("%.1fkHz", sampleRate / 1000f)
                }
                parts.add("${bitDepth}-bit / $khz")
            } else if (m?.bitrate != null) {
                parts.add("${m.bitrate} kbps")
            }
            return parts.joinToString(" • ")
        }
}

@Serializable
data class PlexMedia(
    val id: Long = 0,
    val duration: Long? = null,
    val bitrate: Int? = null,
    val audioChannels: Int? = null,
    val audioCodec: String? = null,
    val container: String? = null,
    val videoResolution: String? = null,
    val videoCodec: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    @SerialName("Part")
    val parts: List<PlexPart> = emptyList(),
)

@Serializable
data class PlexPart(
    val id: Long = 0,
    val key: String = "",
    val duration: Long? = null,
    val size: Long? = null,
    val container: String? = null,
    @SerialName("Stream")
    val streams: List<PlexStream> = emptyList(),
)

@Serializable
data class PlexStream(
    val id: Long = 0,
    val streamType: Int = 0,
    val codec: String? = null,
    val channels: Int? = null,
    val samplingRate: Int? = null,
    val bitDepth: Int? = null,
    val gain: String? = null,
    val peak: String? = null,
    val loudness: String? = null,
    val lra: String? = null,
    val startRamp: String? = null,
    val endRamp: String? = null,
    val key: String? = null,
    val format: String? = null,
    val timed: String? = null,
)

data class LyricLine(
    val timeMs: Long,
    val text: String,
) {
    val isTimed: Boolean get() = timeMs >= 0L
}

object LrcParser {
    private val lineRegex = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?](.*)""")

    fun parse(raw: String): List<LyricLine> {
        val result = mutableListOf<LyricLine>()
        raw.lineSequence().forEach { line ->
            val match = lineRegex.matchEntire(line.trim()) ?: return@forEach
            val minutes = match.groupValues[1].toLongOrNull() ?: return@forEach
            val seconds = match.groupValues[2].toLongOrNull() ?: return@forEach
            val fractionStr = match.groupValues[3]
            val millis = when (fractionStr.length) {
                0 -> 0L
                1 -> (fractionStr.toLongOrNull() ?: 0L) * 100L
                2 -> (fractionStr.toLongOrNull() ?: 0L) * 10L
                else -> fractionStr.take(3).toLongOrNull() ?: 0L
            }
            val text = match.groupValues[4].trim()
            if (text.isNotEmpty()) {
                result.add(LyricLine(timeMs = (minutes * 60 + seconds) * 1000L + millis, text = text))
            }
        }
        return result.sortedBy { it.timeMs }
    }

    fun parseOrPlain(raw: String): List<LyricLine> {
        val timed = parse(raw)
        if (timed.isNotEmpty()) return timed
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("[") }
            .map { LyricLine(timeMs = -1L, text = it) }
            .toList()
    }
}
