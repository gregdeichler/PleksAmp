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
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material.icons.rounded.Star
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.LibraryTabSnapshot
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpAlphabetRibbon
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.theme.AmpColors

private enum class AlbumSort(
    val label: String,
    val plexSort: String,
    val icon: ImageVector,
    val supportsAlphabet: Boolean = false,
) {
    RECENTLY_ADDED("Recently Added", "addedAt:desc", Icons.Rounded.Schedule),
    RECENTLY_PLAYED("Recently Played", "lastViewedAt:desc", Icons.Rounded.History),
    AZ("A–Z", "titleSort:asc", Icons.Rounded.SortByAlpha, supportsAlphabet = true),
    BY_ARTIST("By Artist", "artist.titleSort:asc", Icons.Rounded.Person),
    RELEASE_YEAR("Year", "year:desc", Icons.Rounded.CalendarMonth),
    TOP_RATED("Top Rated", "userRating:desc", Icons.Rounded.Star),
}

private const val ALBUMS_PAGE_SIZE = 60

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AlbumsScreen(
    session: AmpSession,
    repository: PlexRepository,
    accentColor: Color = AmpColors.Amber,
    onOpenAlbum: (String) -> Unit,
    onQuickPlayAlbum: (String) -> Unit,
    onShowAlbumMenu: (PlexMetadata) -> Unit,
) {
    val sectionId = session.musicSectionId ?: return
    val tabCacheKey = "albums_$sectionId"
    val initialSnapshot = remember(tabCacheKey) { repository.getBrowseSnapshot(tabCacheKey) }

    var sort by remember {
        mutableStateOf(
            initialSnapshot?.sortKey?.let { key -> AlbumSort.entries.firstOrNull { it.name == key } }
                ?: AlbumSort.RECENTLY_ADDED
        )
    }
    var items by remember { mutableStateOf(initialSnapshot?.items.orEmpty()) }
    var totalSize by remember { mutableIntStateOf(initialSnapshot?.totalSize ?: 0) }
    var loading by remember { mutableStateOf(initialSnapshot == null || initialSnapshot.items.isEmpty()) }
    var loadingMore by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }
    var selectedCharKey by remember { mutableStateOf(initialSnapshot?.selectedCharKey) }
    var selectedCharLabel by remember { mutableStateOf(initialSnapshot?.selectedCharLabel) }
    var letterJumps by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = initialSnapshot?.firstVisibleIndex ?: 0,
        initialFirstVisibleItemScrollOffset = initialSnapshot?.firstVisibleOffset ?: 0,
    )

    LaunchedEffect(sectionId, sort) {
        letterJumps = if (sort.supportsAlphabet) {
            val dirs = runCatching { repository.getFirstCharacters(sectionId, 9) }.getOrDefault(emptyList())
            dirs.mapNotNull { dir ->
                val count = dir.size ?: 0
                val lbl = dir.title.ifBlank { dir.key }
                val cKey = dir.key.ifBlank { lbl }
                if (lbl.isBlank() || count <= 0) null else lbl to cKey
            }
        } else {
            emptyList()
        }
    }

    LaunchedEffect(sectionId, sort, selectedCharKey, retryTick) {
        val snap = repository.getBrowseSnapshot(tabCacheKey)
        val matchesSnap = retryTick == 0 &&
            snap != null &&
            snap.sortKey == sort.name &&
            snap.selectedCharKey == selectedCharKey &&
            snap.items.isNotEmpty()
        if (matchesSnap) {
            items = snap!!.items
            totalSize = snap.totalSize
            loading = false
            return@LaunchedEffect
        }

        loading = true
        errorMessage = null

        if (sort == AlbumSort.RECENTLY_ADDED && selectedCharKey == null && items.isEmpty()) {
            val cached = runCatching { repository.getCachedAlbums() }.getOrDefault(emptyList())
            if (cached.isNotEmpty()) items = cached
        }

        val result = runCatching {
            repository.getAlbumsPaged(
                sectionId = sectionId,
                sort = sort.plexSort,
                start = 0,
                size = ALBUMS_PAGE_SIZE,
                charKey = selectedCharKey,
            )
        }
        result.onSuccess { page ->
            items = page.items
            totalSize = page.totalSize
            if (gridState.layoutInfo.visibleItemsInfo.isNotEmpty() &&
                (gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0)
            ) {
                runCatching { gridState.scrollToItem(0) }
            }
            repository.saveBrowseSnapshot(
                tabCacheKey,
                LibraryTabSnapshot(
                    items = page.items,
                    totalSize = page.totalSize,
                    sortKey = sort.name,
                    selectedCharKey = selectedCharKey,
                    selectedCharLabel = selectedCharLabel,
                ),
            )
        }.onFailure { err ->
            errorMessage = err.message?.take(120) ?: "Unable to load albums"
        }
        loading = false
    }

    // Persist scroll position across tab switches
    LaunchedEffect(gridState.firstVisibleItemIndex, items.size) {
        if (items.isNotEmpty()) {
            repository.saveBrowseSnapshot(
                tabCacheKey,
                LibraryTabSnapshot(
                    items = items,
                    totalSize = totalSize,
                    sortKey = sort.name,
                    selectedCharKey = selectedCharKey,
                    selectedCharLabel = selectedCharLabel,
                    firstVisibleIndex = gridState.firstVisibleItemIndex,
                    firstVisibleOffset = gridState.firstVisibleItemScrollOffset,
                ),
            )
        }
    }

    val shouldLoadMore by remember(items.size, totalSize, loading, loadingMore) {
        derivedStateOf {
            if (loading || loadingMore) return@derivedStateOf false
            if (items.size >= totalSize) return@derivedStateOf false
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= (items.size - 16).coerceAtLeast(0)
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (!shouldLoadMore) return@LaunchedEffect
        loadingMore = true
        val start = items.size
        val nextPage = runCatching {
            repository.getAlbumsPaged(
                sectionId = sectionId,
                sort = sort.plexSort,
                start = start,
                size = ALBUMS_PAGE_SIZE,
                charKey = selectedCharKey,
            )
        }.getOrNull()
        if (nextPage != null && nextPage.items.isNotEmpty()) {
            val combined = (items + nextPage.items).distinctBy { "${it.resolvedRatingKey}_${it.title}" }
            items = combined
            totalSize = nextPage.totalSize
        } else {
            totalSize = items.size
        }
        loadingMore = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 18.dp, start = 28.dp, end = 28.dp),
    ) {
        Text(
            text = buildString {
                append("Albums")
                if (selectedCharLabel != null) append(" ($selectedCharLabel)")
                if (totalSize > 0) append("  •  $totalSize")
            },
            style = MaterialTheme.typography.headlineLarge,
            color = AmpColors.TextPrimary,
        )
        Spacer(Modifier.height(10.dp))

        val selectedSortFocus = remember { FocusRequester() }
        val firstGridItemFocus = remember { FocusRequester() }
        LazyRow(
            modifier = Modifier.focusRestorer { selectedSortFocus },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(
                items = AlbumSort.entries,
                key = { _, option -> option.name },
            ) { _, option ->
                val isSel = sort == option
                AmpPillButton(
                    label = option.label,
                    icon = option.icon,
                    compact = true,
                    selected = isSel,
                    accentColor = accentColor,
                    modifier = if (isSel) Modifier.focusRequester(selectedSortFocus) else Modifier,
                    onClick = {
                        if (sort != option) {
                            sort = option
                            selectedCharKey = null
                            selectedCharLabel = null
                        }
                    },
                )
            }
        }

        if (letterJumps.size > 1) {
            Spacer(Modifier.height(8.dp))
            AmpAlphabetRibbon(
                letters = letterJumps,
                selectedCharKey = selectedCharKey,
                accentColor = accentColor,
                onSelectAll = {
                    selectedCharKey = null
                    selectedCharLabel = null
                },
                onSelectLetter = { label, charKey ->
                    selectedCharLabel = label
                    selectedCharKey = charKey
                },
            )
        }

        Spacer(Modifier.height(12.dp))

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
                            text = errorMessage ?: "Failed to load albums",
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
                        text = "No albums found in this library",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextSecondary,
                    )
                }
            }
            else -> {
                LazyVerticalGrid(
                    state = gridState,
                    modifier = Modifier.focusRestorer { firstGridItemFocus },
                    columns = GridCells.Adaptive(minSize = 156.dp),
                    contentPadding = PaddingValues(bottom = 24.dp, top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    itemsIndexed(
                        items = items,
                        key = { idx, album -> "alb_${sort.name}_${selectedCharKey}_${idx}_${album.resolvedRatingKey}_${album.title}" },
                    ) { idx, album ->
                        AmpMediaCard(
                            title = album.title.ifBlank { "Untitled Album" },
                            subtitle = album.parentTitle ?: album.year?.toString().orEmpty(),
                            imageUrl = repository.buildThumbUrl(album.bestThumb, 260),
                            cardWidth = null,
                            accentColor = accentColor,
                            badgeText = album.year?.toString(),
                            modifier = if (idx == 0) Modifier.focusRequester(firstGridItemFocus) else Modifier,
                            onClick = { onOpenAlbum(album.resolvedRatingKey) },
                            onQuickPlay = { onQuickPlayAlbum(album.resolvedRatingKey) },
                            onContextMenu = { onShowAlbumMenu(album) },
                        )
                    }

                    if (loadingMore) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "albums_loading_more") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(color = accentColor)
                            }
                        }
                    }
                }
            }
        }
    }
}
