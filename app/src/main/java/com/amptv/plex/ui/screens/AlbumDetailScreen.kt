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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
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
    onPlayNext: (List<PlexMetadata>) -> Unit,
) {
    var album by remember { mutableStateOf<PlexMetadata?>(null) }
    var tracks by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var similarAlbums by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(albumRatingKey) {
        loading = true
        val pair = runCatching { repository.getAlbumWithTracks(albumRatingKey) }.getOrNull()
        if (pair != null) {
            album = pair.first
            tracks = pair.second
        }
        similarAlbums = repository.getSonicallySimilarAlbums(albumRatingKey)
            .filter { it.type == "album" && it.ratingKey != albumRatingKey }
        loading = false
    }

    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = AmpColors.Amber)
        }
        return
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 36.dp, vertical = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(36.dp),
    ) {
        Column(modifier = Modifier.width(280.dp)) {
            AmpPillButton(
                label = "Back",
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                onClick = onBack,
            )
            Spacer(Modifier.height(18.dp))
            AsyncImage(
                model = repository.buildThumbUrl(album?.bestThumb, 640),
                contentDescription = album?.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(250.dp)
                    .clip(RoundedCornerShape(18.dp)),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = album?.title ?: "Album",
                style = MaterialTheme.typography.headlineMedium,
                color = AmpColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOfNotNull(album?.parentTitle, album?.year?.toString()).joinToString(" • "),
                style = MaterialTheme.typography.titleMedium,
                color = AmpColors.TextSecondary,
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AmpPillButton(
                    label = "Play",
                    icon = Icons.Rounded.PlayArrow,
                    selected = true,
                    onClick = { onPlayTracks(tracks, 0, false) },
                )
                AmpPillButton(
                    label = "Shuffle",
                    icon = Icons.Rounded.Shuffle,
                    onClick = { onPlayTracks(tracks, 0, true) },
                )
            }
            Spacer(Modifier.height(10.dp))
            AmpPillButton(
                label = "Play Next",
                icon = Icons.Rounded.QueuePlayNext,
                onClick = { onPlayNext(tracks) },
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(tracks, key = { _, t -> t.ratingKey }) { index, track ->
                TrackRow(
                    index = track.index ?: (index + 1),
                    track = track,
                    onClick = { onPlayTracks(tracks, index, false) },
                )
            }

            if (similarAlbums.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(24.dp))
                    Text(
                        text = "Sonically Similar Albums",
                        style = MaterialTheme.typography.titleLarge,
                        color = AmpColors.TextPrimary,
                    )
                    Spacer(Modifier.height(12.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(similarAlbums, key = { "sim_${it.ratingKey}" }) { sim ->
                            AmpMediaCard(
                                title = sim.title,
                                subtitle = sim.parentTitle ?: sim.year?.toString().orEmpty(),
                                imageUrl = repository.buildThumbUrl(sim.bestThumb, 320),
                                cardWidth = 148.dp,
                                onClick = { onOpenAlbum(sim.ratingKey) },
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
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .focusable(),
        shape = RoundedCornerShape(12.dp),
        color = if (focused) AmpColors.SurfaceElevated else Color.Transparent,
        border = if (focused) BorderStroke(1.5.dp, AmpColors.Amber) else null,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = index.toString().padStart(2, '0'),
                style = MaterialTheme.typography.titleMedium,
                color = if (focused) AmpColors.Amber else AmpColors.TextMuted,
                modifier = Modifier.width(36.dp),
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
                color = if (focused) AmpColors.TextPrimary else AmpColors.TextMuted,
            )
        }
    }
}
