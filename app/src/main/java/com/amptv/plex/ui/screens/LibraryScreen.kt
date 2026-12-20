package com.amptv.plex.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.plex.PlexSection
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.theme.AmpColors

private enum class LibraryFilter(val label: String, val icon: ImageVector) {
    PLAYLISTS("Playlists", Icons.AutoMirrored.Rounded.QueueMusic),
    GENRES("Genres", Icons.Rounded.MusicNote),
    COLLECTIONS("Collections", Icons.Rounded.CollectionsBookmark),
    LABELS("Labels", Icons.Rounded.LocalOffer),
    FOLDERS("Folders", Icons.Rounded.Folder),
    REPLAY("Replay", Icons.Rounded.AutoGraph),
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LibraryScreen(
    session: AmpSession,
    repository: PlexRepository,
    accentColor: Color = AmpColors.Amber,
    onOpenItem: (PlexMetadata) -> Unit,
    onQuickPlayContainer: (PlexMetadata) -> Unit,
    onOpenTag: (tagType: String, tagKey: String, title: String) -> Unit = { _, _, _ -> },
    onOpenArtist: (String) -> Unit = {},
    onOpenAlbum: (String) -> Unit = {},
    onPlayTracks: (List<PlexMetadata>, Int, Boolean) -> Unit = { _, _, _ -> },
) {
    val sectionId = session.musicSectionId ?: return
    var filter by remember { mutableStateOf(LibraryFilter.PLAYLISTS) }
    var items by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var tagItems by remember { mutableStateOf<List<PlexSection>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }

    val gridState = rememberLazyGridState()

    LaunchedEffect(sectionId, filter, retryTick) {
        if (filter == LibraryFilter.REPLAY) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        errorMessage = null

        val result = runCatching {
            when (filter) {
                LibraryFilter.PLAYLISTS -> {
                    tagItems = emptyList()
                    repository.getPlaylists()
                }
                LibraryFilter.FOLDERS -> {
                    tagItems = emptyList()
                    repository.getFolderContents(sectionId, null)
                }
                LibraryFilter.COLLECTIONS -> {
                    tagItems = emptyList()
                    repository.getCollections(sectionId)
                }
                LibraryFilter.GENRES -> {
                    tagItems = repository.getGenres(sectionId)
                    emptyList()
                }
                LibraryFilter.LABELS -> {
                    tagItems = repository.getRecordLabels(sectionId)
                    emptyList()
                }
                LibraryFilter.REPLAY -> emptyList()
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
            tagItems = emptyList()
            errorMessage = err.message?.take(140) ?: "Unknown error"
        }
        loading = false
    }

    val activeCount = when (filter) {
        LibraryFilter.GENRES, LibraryFilter.LABELS -> tagItems.size
        LibraryFilter.REPLAY -> 0
        else -> items.size
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 26.dp, start = 36.dp, end = 36.dp),
    ) {
        Text(
            text = if (activeCount > 0) "${filter.label}  •  $activeCount" else filter.label,
            style = MaterialTheme.typography.displaySmall,
            color = AmpColors.TextPrimary,
        )
        Spacer(Modifier.height(12.dp))
        val selectedFilterFocus = remember { FocusRequester() }
        val firstGridItemFocus = remember { FocusRequester() }
        LazyRow(
            modifier = Modifier.focusRestorer { selectedFilterFocus },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(
                items = LibraryFilter.entries,
                key = { _, option -> option.name },
            ) { _, option ->
                val isSel = filter == option
                AmpPillButton(
                    label = option.label,
                    icon = option.icon,
                    compact = true,
                    selected = isSel,
                    accentColor = accentColor,
                    modifier = if (isSel) Modifier.focusRequester(selectedFilterFocus) else Modifier,
                    onClick = {
                        if (filter != option) {
                            filter = option
                        }
                    },
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        if (filter == LibraryFilter.REPLAY) {
            ReplayStatsSection(
                session = session,
                repository = repository,
                accentColor = accentColor,
                onOpenArtist = onOpenArtist,
                onOpenAlbum = onOpenAlbum,
                onPlayTracks = onPlayTracks,
            )
            return@Column
        }

        val isTagFilter = filter == LibraryFilter.GENRES || filter == LibraryFilter.LABELS
        val emptyNow = if (isTagFilter) tagItems.isEmpty() else items.isEmpty()

        when {
            loading && emptyNow -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = accentColor)
                }
            }
            errorMessage != null && emptyNow -> {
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
            emptyNow -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No ${filter.label.lowercase()} found",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextSecondary,
                    )
                }
            }
            isTagFilter -> {
                val tagType = if (filter == LibraryFilter.GENRES) "genre" else "label"
                LazyVerticalGrid(
                    state = gridState,
                    modifier = Modifier.focusRestorer { firstGridItemFocus },
                    columns = GridCells.Adaptive(minSize = 186.dp),
                    contentPadding = PaddingValues(bottom = 96.dp, top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    itemsIndexed(
                        items = tagItems,
                        key = { idx, tag -> "tag_${filter.name}_${idx}_${tag.key}_${tag.title}" },
                    ) { idx, tag ->
                        var focused by remember { mutableStateOf(false) }
                        val tintPalette = TAG_CARD_TINTS[idx % TAG_CARD_TINTS.size]
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { focused = it.isFocused }
                                .clickable {
                                    onOpenTag(tagType, tag.key.ifBlank { tag.title }, tag.title)
                                },
                            shape = RoundedCornerShape(16.dp),
                            color = if (focused) accentColor else tintPalette.copy(alpha = 0.24f),
                            border = BorderStroke(
                                if (focused) 1.5.dp else 1.dp,
                                if (focused) accentColor else tintPalette.copy(alpha = 0.55f),
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = if (tagType == "genre") Icons.Rounded.MusicNote else Icons.Rounded.Album,
                                    contentDescription = null,
                                    tint = if (focused) Color(0xFF121008) else tintPalette,
                                    modifier = Modifier.size(22.dp),
                                )
                                Text(
                                    text = tag.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (focused) Color(0xFF121008) else AmpColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
            else -> {
                LazyVerticalGrid(
                    state = gridState,
                    modifier = Modifier.focusRestorer { firstGridItemFocus },
                    columns = GridCells.Adaptive(minSize = 168.dp),
                    contentPadding = PaddingValues(bottom = 96.dp, top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    itemsIndexed(
                        items = items,
                        key = { idx, item -> "${filter.name}_${idx}_${item.resolvedRatingKey}_${item.key}_${item.title}" },
                    ) { idx, item ->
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
                            cardWidth = null,
                            circularImage = item.type == "artist",
                            accentColor = accentColor,
                            modifier = if (idx == 0) Modifier.focusRequester(firstGridItemFocus) else Modifier,
                            onClick = { onOpenItem(item) },
                            onQuickPlay = { onQuickPlayContainer(item) },
                        )
                    }
                }
            }
        }
    }
}

private val TAG_CARD_TINTS = listOf(
    Color(0xFFF2AD24),
    Color(0xFF4CC9F0),
    Color(0xFF7AE582),
    Color(0xFFF77F00),
    Color(0xFFB5838D),
    Color(0xFF9B5DE5),
)
