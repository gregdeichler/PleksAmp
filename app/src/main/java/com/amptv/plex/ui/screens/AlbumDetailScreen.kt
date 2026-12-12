package com.amptv.plex.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.components.formatDurationMs
import com.amptv.plex.ui.theme.AmpColors

@Composable
fun AlbumDetailScreen(
    albumRatingKey: String,
    repository: PlexRepository,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onPlayTracks: (List<PlexMetadata>, Int, Boolean) -> Unit,
    onPlayNext: (List<PlexMetadata>, String?) -> Unit,
    onAddToQueue: (List<PlexMetadata>, String?) -> Unit,
) {
    var album by remember { mutableStateOf<PlexMetadata?>(null) }
    var tracks by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var similarAlbums by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(albumRatingKey, retryTick) {
        loading = true
        errorMessage = null
        similarAlbums = emptyList()
        val result = runCatching { repository.getAlbumWithTracks(albumRatingKey) }
        result.onSuccess { pair ->
            album = pair.first
            tracks = pair.second
            if (pair.first == null && pair.second.isEmpty()) {
                errorMessage = "No tracks found for this album"
            }
        }.onFailure { err ->
            errorMessage = err.message ?: "Unable to load album"
        }
        loading = false
    }

    // Load sonically similar albums asynchronously so tracks appear immediately
    LaunchedEffect(albumRatingKey, retryTick) {
        similarAlbums = runCatching {
            repository.getSonicallySimilarAlbums(albumRatingKey)
                .filter { it.type == "album" && it.resolvedRatingKey.isNotBlank() && it.resolvedRatingKey != albumRatingKey }
        }.getOrDefault(emptyList())
    }

    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = AmpColors.Amber)
        }
        return
    }

    if (errorMessage != null && tracks.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = album?.title ?: "Couldn't load album",
                    style = MaterialTheme.typography.headlineMedium,
                    color = AmpColors.TextPrimary,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = errorMessage ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AmpColors.TextSecondary,
                )
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AmpPillButton(
                        label = "Retry",
                        icon = Icons.Rounded.Refresh,
                        selected = true,
                        onClick = { retryTick++ },
                    )
                    AmpPillButton(
                        label = "Go Back",
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        onClick = onBack,
                    )
                }
            }
        }
        return
    }

    val hasMultipleDiscs = remember(tracks) {
        tracks.mapNotNull { it.parentIndex }.distinct().size > 1
    }
    val playButtonFocus = remember { FocusRequester() }
    LaunchedEffect(albumRatingKey, tracks.isNotEmpty()) {
        if (tracks.isNotEmpty()) {
            runCatching { playButtonFocus.requestFocus() }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 36.dp, vertical = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(36.dp),
    ) {
        Column(modifier = Modifier.width(292.dp)) {
            AmpPillButton(
                label = "Back",
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                onClick = onBack,
            )
            Spacer(Modifier.height(16.dp))
            AsyncImage(
                model = repository.buildThumbUrl(album?.bestThumb ?: tracks.firstOrNull()?.bestThumb, 480),
                contentDescription = album?.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(236.dp)
                    .clip(RoundedCornerShape(18.dp)),
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = album?.title ?: tracks.firstOrNull()?.parentTitle ?: "Album",
                style = MaterialTheme.typography.headlineMedium,
                color = AmpColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOfNotNull(album?.parentTitle ?: tracks.firstOrNull()?.grandparentTitle, album?.year?.toString())
                    .joinToString(" • "),
                style = MaterialTheme.typography.titleMedium,
                color = AmpColors.TextSecondary,
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AmpPillButton(
                    label = "Play",
                    icon = Icons.Rounded.PlayArrow,
                    selected = true,
                    modifier = Modifier.focusRequester(playButtonFocus),
                    onClick = { onPlayTracks(tracks, 0, false) },
                )
                AmpPillButton(
                    label = "Shuffle",
                    icon = Icons.Rounded.Shuffle,
                    onClick = { onPlayTracks(tracks, 0, true) },
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AmpPillButton(
                    label = "Play Next",
                    icon = Icons.Rounded.QueuePlayNext,
                    onClick = { onPlayNext(tracks, album?.title) },
                )
                AmpPillButton(
                    label = "Add Queue",
                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    onClick = { onAddToQueue(tracks, album?.title) },
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(
                items = tracks,
                key = { idx, t -> "trk_${idx}_${t.resolvedRatingKey}_${t.title}" },
            ) { index, track ->
                val disc = track.parentIndex ?: 1
                val prevDisc = if (index > 0) (tracks[index - 1].parentIndex ?: 1) else -1
                if (hasMultipleDiscs && disc != prevDisc) {
                    Text(
                        text = "DISC $disc",
                        style = MaterialTheme.typography.labelLarge,
                        color = AmpColors.Amber,
                        modifier = Modifier.padding(top = if (index == 0) 0.dp else 12.dp, bottom = 4.dp, start = 14.dp),
                    )
                }
                TrackRow(
                    index = track.index ?: (index + 1),
                    track = track,
                    onPlay = { onPlayTracks(tracks, index, false) },
                    onPlayNext = { onPlayNext(listOf(track), null) },
                    onAddToQueue = { onAddToQueue(listOf(track), null) },
                )
            }

            if (similarAlbums.isNotEmpty()) {
                item(key = "similar_albums_section") {
                    Spacer(Modifier.height(24.dp))
                    Text(
                        text = "Sonically Similar Albums",
                        style = MaterialTheme.typography.titleLarge,
                        color = AmpColors.TextPrimary,
                    )
                    Spacer(Modifier.height(12.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        itemsIndexed(
                            items = similarAlbums,
                            key = { idx, sim -> "sim_${idx}_${sim.resolvedRatingKey}" },
                        ) { _, sim ->
                            AmpMediaCard(
                                title = sim.title,
                                subtitle = sim.parentTitle ?: sim.year?.toString().orEmpty(),
                                imageUrl = repository.buildThumbUrl(sim.bestThumb, 320),
                                cardWidth = 148.dp,
                                onClick = { onOpenAlbum(sim.resolvedRatingKey) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackRow(
    index: Int,
    track: PlexMetadata,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
) {
    var rowFocused by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { rowFocused = it.isFocused }
                .clickable(onClick = onPlay)
                .focusable(),
            shape = RoundedCornerShape(12.dp),
            color = if (rowFocused) AmpColors.SurfaceElevated else Color.Transparent,
            border = if (rowFocused) BorderStroke(1.5.dp, AmpColors.Amber) else null,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = index.toString().padStart(2, '0'),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (rowFocused) AmpColors.Amber else AmpColors.TextMuted,
                    modifier = Modifier.width(34.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = AmpColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!track.grandparentTitle.isNullOrBlank()) {
                        Text(
                            text = track.grandparentTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = AmpColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    text = formatDurationMs(track.duration ?: 0L),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (rowFocused) AmpColors.TextPrimary else AmpColors.TextMuted,
                )
            }
        }

        CompactQueueChip(
            icon = Icons.Rounded.QueuePlayNext,
            label = "Next",
            onClick = onPlayNext,
        )
        CompactQueueChip(
            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
            label = "Queue",
            onClick = onAddToQueue,
        )
    }
}

@Composable
private fun CompactQueueChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .focusable(),
        shape = RoundedCornerShape(10.dp),
        color = if (focused) AmpColors.Amber else AmpColors.Surface,
        border = BorderStroke(1.dp, if (focused) AmpColors.FocusBorder else AmpColors.Divider),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (focused) Color(0xFF121008) else AmpColors.TextSecondary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (focused) Color(0xFF121008) else AmpColors.TextSecondary,
            )
        }
    }
}
