package com.amptv.plex.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.theme.AmpColors

private enum class LibraryFilter(val label: String) {
    ALBUMS_RECENT("Recent Albums"),
    ALBUMS_AZ("Albums A–Z"),
    ARTISTS("Artists"),
    PLAYLISTS("Playlists"),
}

@Composable
fun LibraryScreen(
    session: AmpSession,
    repository: PlexRepository,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onPlayPlaylist: (PlexMetadata) -> Unit,
) {
    val sectionId = session.musicSectionId ?: return
    var filter by remember { mutableStateOf(LibraryFilter.ALBUMS_RECENT) }
    var items by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(sectionId, filter) {
        loading = true
        if (filter == LibraryFilter.ALBUMS_RECENT && items.isEmpty()) {
            items = repository.getCachedAlbums()
        }
        val fetched = runCatching {
            when (filter) {
                LibraryFilter.ALBUMS_RECENT -> repository.getAlbums(sectionId, "addedAt:desc")
                LibraryFilter.ALBUMS_AZ -> repository.getAlbums(sectionId, "titleSort:asc")
                LibraryFilter.ARTISTS -> repository.getArtists(sectionId, "titleSort:asc")
                LibraryFilter.PLAYLISTS -> repository.getPlaylists()
            }
        }.getOrDefault(emptyList())
        items = fetched
        loading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 32.dp, start = 36.dp, end = 36.dp),
    ) {
        Text(
            text = "Library",
            style = MaterialTheme.typography.displaySmall,
            color = AmpColors.TextPrimary,
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LibraryFilter.entries.forEach { option ->
                AmpPillButton(
                    label = option.label,
                    selected = filter == option,
                    onClick = { filter = option },
                )
            }
        }
        Spacer(Modifier.height(22.dp))

        if (loading && items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AmpColors.Amber)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 168.dp),
                contentPadding = PaddingValues(bottom = 84.dp, top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                items(items, key = { "${filter.name}_${it.ratingKey}" }) { item ->
                    val sub = when (item.type) {
                        "playlist" -> item.leafCount?.let { "$it tracks" } ?: "Playlist"
                        else -> item.parentTitle ?: item.year?.toString().orEmpty()
                    }
                    AmpMediaCard(
                        title = item.title,
                        subtitle = sub,
                        imageUrl = repository.buildThumbUrl(item.bestThumb, 360),
                        circularImage = item.type == "artist",
                        onClick = {
                            when (item.type) {
                                "artist" -> onOpenArtist(item.ratingKey)
                                "playlist" -> onPlayPlaylist(item)
                                else -> onOpenAlbum(item.ratingKey)
                            }
                        },
                    )
                }
            }
        }
    }
}
