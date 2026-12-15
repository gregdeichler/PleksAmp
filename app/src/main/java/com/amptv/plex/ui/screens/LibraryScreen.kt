package com.amptv.plex.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.theme.AmpColors

private enum class LibraryFilter(val label: String, val icon: ImageVector) {
    PLAYLISTS("Playlists", Icons.AutoMirrored.Rounded.QueueMusic),
    FOLDERS("Folders", Icons.Rounded.Folder),
    COLLECTIONS("Collections", Icons.Rounded.CollectionsBookmark),
}

@Composable
fun LibraryScreen(
    session: AmpSession,
    repository: PlexRepository,
    accentColor: Color = AmpColors.Amber,
    onOpenItem: (PlexMetadata) -> Unit,
    onQuickPlayContainer: (PlexMetadata) -> Unit,
) {
    val sectionId = session.musicSectionId ?: return
    var filter by remember { mutableStateOf(LibraryFilter.PLAYLISTS) }
    var items by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }

    val gridState = rememberLazyGridState()

    LaunchedEffect(sectionId, filter, retryTick) {
        loading = true
        errorMessage = null

        val result = runCatching {
            when (filter) {
                LibraryFilter.PLAYLISTS -> repository.getPlaylists()
                LibraryFilter.FOLDERS -> repository.getFolderContents(sectionId, null)
                LibraryFilter.COLLECTIONS -> repository.getCollections(sectionId)
            }
        }
        result.onSuccess { list ->
            items = list
            if (gridState.layoutInfo.visibleItemsInfo.isNotEmpty() &&
                (gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0)
            ) {
                runCatching { gridState.scrollToItem(0) }
            }
        }.onFailure { err ->
            items = emptyList()
            errorMessage = err.message?.take(140) ?: "Unknown error"
        }
        loading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 28.dp, start = 36.dp, end = 36.dp),
    ) {
        Text(
            text = if (items.isNotEmpty()) "${filter.label}  •  ${items.size}" else "Library",
            style = MaterialTheme.typography.displaySmall,
            color = AmpColors.TextPrimary,
        )
        Spacer(Modifier.height(14.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(
                items = LibraryFilter.entries,
                key = { _, option -> option.name },
            ) { _, option ->
                AmpPillButton(
                    label = option.label,
                    icon = option.icon,
                    selected = filter == option,
                    accentColor = accentColor,
                    onClick = {
                        if (filter != option) {
                            filter = option
                        }
                    },
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        when {
            loading && items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = accentColor)
                }
            }
            errorMessage != null && items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = errorMessage ?: "Failed to load",
                            style = MaterialTheme.typography.headlineMedium,
                            color = AmpColors.TextPrimary,
                        )
                        Spacer(Modifier.height(14.dp))
                        AmpPillButton(
                            label = "Retry",
                            icon = Icons.Rounded.Refresh,
                            selected = true,
                            accentColor = accentColor,
                            onClick = { retryTick++ },
                        )
                    }
                }
            }
            items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No ${filter.label.lowercase()} found",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextSecondary,
                    )
                }
            }
            else -> {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 168.dp),
                    contentPadding = PaddingValues(bottom = 96.dp, top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    itemsIndexed(
                        items = items,
                        key = { idx, item -> "${filter.name}_${idx}_${item.resolvedRatingKey}_${item.key}_${item.title}" },
                    ) { _, item ->
                        val sub = when {
                            item.type == "playlist" -> item.leafCount?.let { "$it tracks" } ?: "Playlist"
                            item.type == "collection" -> item.childCount?.let { "$it items" } ?: "Collection"
                            item.isFolderLike -> "Folder"
                            else -> item.parentTitle ?: item.year?.toString().orEmpty()
                        }
                        AmpMediaCard(
                            title = item.title.ifBlank { "Untitled" },
                            subtitle = sub,
                            imageUrl = repository.buildThumbUrl(item.bestThumb, 240),
                            circularImage = item.type == "artist",
                            accentColor = accentColor,
                            onClick = { onOpenItem(item) },
                            onQuickPlay = { onQuickPlayContainer(item) },
                        )
                    }
                }
            }
        }
    }
}
