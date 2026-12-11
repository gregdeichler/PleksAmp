package com.amptv.plex.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.launch

private enum class LibraryFilter(val label: String, val icon: ImageVector) {
    ALBUMS_RECENT("Recent Albums", Icons.Rounded.Album),
    ALBUMS_AZ("Albums A–Z", Icons.Rounded.SortByAlpha),
    ARTISTS("Artists", Icons.Rounded.Person),
    FOLDERS("Folders", Icons.Rounded.Folder),
    PLAYLISTS("Playlists", Icons.Rounded.QueueMusic),
    COLLECTIONS("Collections", Icons.Rounded.CollectionsBookmark),
}

private const val PAGE_SIZE = 120

@Composable
fun LibraryScreen(
    session: AmpSession,
    repository: PlexRepository,
    onOpenItem: (PlexMetadata) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sectionId = session.musicSectionId ?: return
    var filter by remember { mutableStateOf(LibraryFilter.ALBUMS_RECENT) }
    var items by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var totalSize by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }
    var selectedLetter by remember { mutableStateOf<String?>(null) }

    val gridState = rememberLazyGridState()
    val isPagedFilter = filter == LibraryFilter.ALBUMS_RECENT ||
        filter == LibraryFilter.ALBUMS_AZ ||
        filter == LibraryFilter.ARTISTS

    LaunchedEffect(sectionId, filter, retryTick) {
        loading = true
        errorMessage = null
        selectedLetter = null
        gridState.scrollToItem(0)

        if (filter == LibraryFilter.ALBUMS_RECENT && items.isEmpty()) {
            items = runCatching { repository.getCachedAlbums() }.getOrDefault(emptyList())
        } else {
            items = emptyList()
        }

        val result = runCatching {
            when (filter) {
                LibraryFilter.ALBUMS_RECENT -> repository.getAlbumsPaged(sectionId, "addedAt:desc", 0, PAGE_SIZE)
                LibraryFilter.ALBUMS_AZ -> repository.getAlbumsPaged(sectionId, "titleSort:asc", 0, PAGE_SIZE)
                LibraryFilter.ARTISTS -> repository.getArtistsPaged(sectionId, "titleSort:asc", 0, PAGE_SIZE)
                LibraryFilter.FOLDERS -> {
                    val f = repository.getFolderContents(sectionId, null)
                    com.amptv.plex.data.repository.PagedMediaResult(f, f.size)
                }
                LibraryFilter.PLAYLISTS -> {
                    val p = repository.getPlaylists()
                    com.amptv.plex.data.repository.PagedMediaResult(p, p.size)
                }
                LibraryFilter.COLLECTIONS -> {
                    val c = repository.getCollections(sectionId)
                    com.amptv.plex.data.repository.PagedMediaResult(c, c.size)
                }
            }
        }
        result.onSuccess { page ->
            items = page.items
            totalSize = page.totalSize
        }.onFailure { err ->
            errorMessage = err.message ?: "Unable to load ${filter.label}"
        }
        loading = false
    }

    // Infinite scroll pagination for large libraries
    val shouldLoadMore by remember(items.size, totalSize, isPagedFilter, loading, loadingMore) {
        derivedStateOf {
            if (!isPagedFilter || loading || loadingMore || items.size >= totalSize) return@derivedStateOf false
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= (items.size - 18).coerceAtLeast(0)
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (!shouldLoadMore) return@LaunchedEffect
        loadingMore = true
        val start = items.size
        val nextPage = runCatching {
            when (filter) {
                LibraryFilter.ALBUMS_RECENT -> repository.getAlbumsPaged(sectionId, "addedAt:desc", start, PAGE_SIZE)
                LibraryFilter.ALBUMS_AZ -> repository.getAlbumsPaged(sectionId, "titleSort:asc", start, PAGE_SIZE)
                LibraryFilter.ARTISTS -> repository.getArtistsPaged(sectionId, "titleSort:asc", start, PAGE_SIZE)
                else -> null
            }
        }.getOrNull()
        if (nextPage != null && nextPage.items.isNotEmpty()) {
            items = items + nextPage.items
            totalSize = nextPage.totalSize
        } else {
            totalSize = items.size
        }
        loadingMore = false
    }

    val displayedItems = remember(items, selectedLetter) {
        val letter = selectedLetter
        if (letter == null) {
            items
        } else if (letter == "#") {
            items.filter { it.title.firstOrNull()?.isLetter() != true }
        } else {
            items.filter { it.title.startsWith(letter, ignoreCase = true) }
        }
    }

    val availableLetters = remember(items, filter) {
        if (filter != LibraryFilter.ALBUMS_AZ && filter != LibraryFilter.ARTISTS) {
            emptyList()
        } else {
            items.mapNotNull { item ->
                val ch = item.title.firstOrNull()?.uppercaseChar()
                when {
                    ch == null -> null
                    ch in 'A'..'Z' -> ch.toString()
                    else -> "#"
                }
            }.distinct().sortedWith(compareBy<String> { it == "#" }.thenBy { it })
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 28.dp, start = 36.dp, end = 36.dp),
    ) {
        Text(
            text = if (totalSize > 0) "Library  •  $totalSize ${filter.label}" else "Library",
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
                    onClick = { filter = option },
                )
            }
        }

        if (availableLetters.size > 1) {
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item(key = "letter_all") {
                    AmpPillButton(
                        label = "All",
                        selected = selectedLetter == null,
                        onClick = {
                            selectedLetter = null
                            scope.launch { gridState.scrollToItem(0) }
                        },
                    )
                }
                itemsIndexed(
                    items = availableLetters,
                    key = { _, letter -> "letter_$letter" },
                ) { _, letter ->
                    AmpPillButton(
                        label = letter,
                        selected = selectedLetter == letter,
                        onClick = {
                            selectedLetter = if (selectedLetter == letter) null else letter
                            scope.launch { gridState.scrollToItem(0) }
                        },
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        when {
            loading && items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AmpColors.Amber)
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
                            onClick = { retryTick++ },
                        )
                    }
                }
            }
            displayedItems.isEmpty() -> {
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
                    contentPadding = PaddingValues(bottom = 92.dp, top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    itemsIndexed(
                        items = displayedItems,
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
                            imageUrl = repository.buildThumbUrl(item.bestThumb, 360),
                            circularImage = item.type == "artist",
                            onClick = { onOpenItem(item) },
                        )
                    }

                    if (loadingMore) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "loading_more_footer") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(color = AmpColors.Amber)
                            }
                        }
                    }
                }
            }
        }
    }
}
