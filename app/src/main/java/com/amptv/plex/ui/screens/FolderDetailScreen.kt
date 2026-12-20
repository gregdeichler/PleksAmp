package com.amptv.plex.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.components.DeletePlaylistConfirmDialog
import com.amptv.plex.ui.components.RenamePlaylistDialog
import com.amptv.plex.ui.components.formatDurationMs
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.launch

enum class ContainerBrowseMode {
    FOLDER,
    PLAYLIST,
    COLLECTION,
}

@Composable
fun FolderDetailScreen(
    mode: ContainerBrowseMode,
    session: AmpSession,
    targetKey: String?,
    title: String,
    breadcrumbs: List<String>,
    thumbPath: String?,
    repository: PlexRepository,
    onBack: () -> Unit,
    onOpenSubfolder: (folderKey: String, folderTitle: String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onPlayTracks: (List<PlexMetadata>, Int, Boolean) -> Unit,
    onPlayNext: (List<PlexMetadata>, String?) -> Unit,
    onAddToQueue: (List<PlexMetadata>, String?) -> Unit,
    onToast: (String) -> Unit = {},
    onPlaylistDeleted: () -> Unit = onBack,
) {
    val scope = rememberCoroutineScope()
    val sectionId = session.musicSectionId ?: return

    var headerMeta by remember { mutableStateOf<PlexMetadata?>(null) }
    var displayTitle by remember(title) { mutableStateOf(title) }
    var entries by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var resolvingPlay by remember { mutableStateOf(false) }
    var retryTick by remember { mutableIntStateOf(0) }

    var isEditingPlaylist by remember { mutableStateOf(false) }
    var wasEditingPlaylist by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var wasShowingRename by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var wasShowingDelete by remember { mutableStateOf(false) }
    var armedPlaylistItemId by remember { mutableStateOf<Long?>(null) }
    var preArmSnapshot by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }

    val primaryPlayFocus = remember { FocusRequester() }
    val editBtnFocus = remember { FocusRequester() }
    val doneBtnFocus = remember { FocusRequester() }
    val renameBtnFocus = remember { FocusRequester() }
    val deleteBtnFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val removeRequesters = remember { mutableMapOf<Long, FocusRequester>() }

    LaunchedEffect(entries) {
        val live = entries.mapNotNullTo(hashSetOf()) { it.playlistItemID }
        removeRequesters.keys.retainAll(live)
    }
    LaunchedEffect(loading, errorMessage) {
        if (!loading) {
            withFrameNanos {}
            if (errorMessage != null) {
                runCatching { retryFocus.requestFocus() }
            } else {
                runCatching { primaryPlayFocus.requestFocus() }
            }
        }
    }
    LaunchedEffect(isEditingPlaylist) {
        if (wasEditingPlaylist != isEditingPlaylist) {
            withFrameNanos {}
            runCatching { if (isEditingPlaylist) doneBtnFocus.requestFocus() else editBtnFocus.requestFocus() }
        }
        wasEditingPlaylist = isEditingPlaylist
    }
    LaunchedEffect(showRenameDialog) {
        if (wasShowingRename && !showRenameDialog) {
            withFrameNanos {}
            runCatching { renameBtnFocus.requestFocus() }
        }
        wasShowingRename = showRenameDialog
    }
    LaunchedEffect(showDeleteDialog) {
        if (wasShowingDelete && !showDeleteDialog) {
            withFrameNanos {}
            runCatching { deleteBtnFocus.requestFocus() }
        }
        wasShowingDelete = showDeleteDialog
    }

    BackHandler(enabled = armedPlaylistItemId != null) {
        if (preArmSnapshot.isNotEmpty()) {
            entries = preArmSnapshot
        }
        armedPlaylistItemId = null
        preArmSnapshot = emptyList()
    }
    BackHandler(enabled = isEditingPlaylist && armedPlaylistItemId == null) {
        isEditingPlaylist = false
    }

    LaunchedEffect(mode, targetKey, retryTick) {
        loading = true
        errorMessage = null
        val result = runCatching {
            when (mode) {
                ContainerBrowseMode.FOLDER -> {
                    headerMeta = null
                    repository.getFolderContents(sectionId, targetKey)
                }
                ContainerBrowseMode.PLAYLIST -> {
                    val (meta, tracks) = repository.getPlaylistDetail(targetKey.orEmpty())
                    headerMeta = meta
                    if (meta != null && meta.title.isNotBlank()) displayTitle = meta.title
                    tracks
                }
                ContainerBrowseMode.COLLECTION -> {
                    val (meta, items) = repository.getCollectionItems(targetKey.orEmpty())
                    headerMeta = meta
                    items
                }
            }
        }
        result.onSuccess { list ->
            entries = list
        }.onFailure { err ->
            entries = emptyList()
            errorMessage = err.message ?: "Unable to read this folder from Plex"
        }
        loading = false
    }

    val directTracks = remember(entries) { entries.filter { it.isPlayableTrack } }
    val subContainers = remember(entries) { entries.filter { !it.isPlayableTrack } }
    val canEditPlaylist = mode == ContainerBrowseMode.PLAYLIST && !targetKey.isNullOrBlank()

    fun resolvePlayableTracks(onResolved: (List<PlexMetadata>) -> Unit) {
        if (directTracks.isNotEmpty()) {
            onResolved(directTracks)
            return
        }
        if (mode == ContainerBrowseMode.FOLDER && !targetKey.isNullOrBlank()) {
            scope.launch {
                resolvingPlay = true
                val found = runCatching {
                    repository.getFolderTracksRecursive(sectionId, targetKey)
                }.getOrDefault(emptyList())
                resolvingPlay = false
                if (found.isNotEmpty()) onResolved(found)
            }
        }
    }

    fun commitPlaylistItemMove(itemId: Long) {
        val playlistId = targetKey ?: return
        val newIdx = entries.indexOfFirst { it.playlistItemID == itemId }
        if (newIdx < 0) return
        val afterId = if (newIdx == 0) null else entries[newIdx - 1].playlistItemID
        armedPlaylistItemId = null
        preArmSnapshot = emptyList()
        scope.launch {
            val ok = repository.movePlaylistItem(playlistId, itemId, afterId)
            onToast(if (ok) "Playlist order updated" else "Couldn't save new order on Plex")
            if (!ok) retryTick++
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 36.dp, vertical = 22.dp),
    ) {
        // Row 1: Back + Artwork + Title/Breadcrumbs (never squeezed by action buttons)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AmpPillButton(
                label = "Back",
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                compact = true,
                onClick = onBack,
            )

            val artUrl = repository.buildThumbUrl(headerMeta?.bestThumb ?: thumbPath, 240)
            if (artUrl != null) {
                AsyncImage(
                    model = artUrl,
                    contentDescription = displayTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.headlineLarge,
                    color = AmpColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitleText = when {
                    isEditingPlaylist -> if (armedPlaylistItemId != null) {
                        "▲▼ Move track  •  OK Drop  •  Back Cancel"
                    } else {
                        "Edit Mode • Click a track to arm/move, or use Rename / Delete"
                    }
                    breadcrumbs.size > 1 -> breadcrumbs.joinToString(" / ")
                    mode == ContainerBrowseMode.PLAYLIST -> "${directTracks.size} tracks • Playlist"
                    mode == ContainerBrowseMode.COLLECTION -> "${entries.size} items • Collection"
                    else -> buildString {
                        if (subContainers.isNotEmpty()) append("${subContainers.size} folders")
                        if (subContainers.isNotEmpty() && directTracks.isNotEmpty()) append(" • ")
                        if (directTracks.isNotEmpty()) append("${directTracks.size} tracks")
                        if (isEmpty()) append("Folder")
                    }
                }
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isEditingPlaylist) AmpColors.Amber else AmpColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Row 2: Clean Action Toolbar (Play / Shuffle / Play Next / Add Queue / Playlist Edit controls)
        if (directTracks.isNotEmpty() || (mode == ContainerBrowseMode.FOLDER && !targetKey.isNullOrBlank()) || canEditPlaylist) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isEditingPlaylist) {
                    AmpPillButton(
                        label = "Done",
                        icon = Icons.Rounded.Check,
                        compact = true,
                        selected = true,
                        modifier = Modifier.focusRequester(doneBtnFocus),
                        onClick = {
                            armedPlaylistItemId = null
                            isEditingPlaylist = false
                        },
                    )
                    AmpPillButton(
                        label = "Rename",
                        icon = Icons.Rounded.Edit,
                        compact = true,
                        modifier = Modifier.focusRequester(renameBtnFocus),
                        onClick = { showRenameDialog = true },
                    )
                    AmpPillButton(
                        label = "Delete Playlist",
                        icon = Icons.Rounded.Delete,
                        compact = true,
                        accentColor = AmpColors.ErrorSoft,
                        modifier = Modifier.focusRequester(deleteBtnFocus),
                        onClick = { showDeleteDialog = true },
                    )
                } else {
                    if (directTracks.isNotEmpty() || (mode == ContainerBrowseMode.FOLDER && !targetKey.isNullOrBlank())) {
                        AmpPillButton(
                            label = if (resolvingPlay) "Loading…" else "Play All",
                            icon = Icons.Rounded.PlayArrow,
                            compact = true,
                            selected = true,
                            modifier = Modifier.focusRequester(primaryPlayFocus),
                            onClick = { resolvePlayableTracks { onPlayTracks(it, 0, false) } },
                        )
                        AmpPillButton(
                            label = "Shuffle",
                            icon = Icons.Rounded.Shuffle,
                            compact = true,
                            onClick = { resolvePlayableTracks { onPlayTracks(it, 0, true) } },
                        )
                        AmpPillButton(
                            label = "Play Next",
                            icon = Icons.Rounded.QueuePlayNext,
                            compact = true,
                            onClick = { resolvePlayableTracks { onPlayNext(it, displayTitle) } },
                        )
                        AmpPillButton(
                            label = "Add Queue",
                            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            compact = true,
                            onClick = { resolvePlayableTracks { onAddToQueue(it, displayTitle) } },
                        )
                    }
                    if (canEditPlaylist) {
                        AmpPillButton(
                            label = "Edit Playlist",
                            icon = Icons.Rounded.Edit,
                            compact = true,
                            modifier = Modifier.focusRequester(editBtnFocus),
                            onClick = { isEditingPlaylist = true },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        when {
            loading -> {
                Box(Modifier.fillMaxSize().focusable(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AmpColors.Amber)
                }
            }
            errorMessage != null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Couldn't read \"$displayTitle\"",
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
                                modifier = Modifier.focusRequester(retryFocus),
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
            }
            entries.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (mode == ContainerBrowseMode.PLAYLIST) "This playlist is empty" else "This folder is empty",
                            style = MaterialTheme.typography.headlineMedium,
                            color = AmpColors.TextPrimary,
                        )
                        Spacer(Modifier.height(14.dp))
                        AmpPillButton(
                            label = "Go Back",
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            selected = true,
                            onClick = onBack,
                        )
                    }
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(
                        items = entries,
                        key = { idx, item ->
                            if (canEditPlaylist && item.playlistItemID != null) {
                                "pl_item_${item.playlistItemID}"
                            } else {
                                "entry_${idx}_${item.resolvedRatingKey}_${item.key}_${item.title}"
                            }
                        },
                    ) { idx, item ->
                        if (item.isPlayableTrack) {
                            val trackIdx = directTracks.indexOfFirst {
                                it.resolvedRatingKey == item.resolvedRatingKey &&
                                    (it.playlistItemID == null || it.playlistItemID == item.playlistItemID)
                            }.coerceAtLeast(0)
                            val itemId = item.playlistItemID
                            if (isEditingPlaylist && canEditPlaylist) {
                                val armed = itemId != null && armedPlaylistItemId == itemId
                                val removeRequester = itemId?.let { removeRequesters.getOrPut(it) { FocusRequester() } }
                                EditablePlaylistTrackRow(
                                    position = idx + 1,
                                    track = item,
                                    armed = armed,
                                    canReorder = itemId != null,
                                    removeFocusRequester = removeRequester,
                                    onToggleArm = {
                                        if (itemId == null) return@EditablePlaylistTrackRow
                                        if (armed) {
                                            commitPlaylistItemMove(itemId)
                                        } else {
                                            preArmSnapshot = entries
                                            armedPlaylistItemId = itemId
                                        }
                                    },
                                    onMoveDelta = { delta ->
                                        if (itemId == null) return@EditablePlaylistTrackRow
                                        val cur = entries.indexOfFirst { it.playlistItemID == itemId }
                                        val target = (cur + delta).coerceIn(0, entries.lastIndex)
                                        if (cur in entries.indices && target != cur) {
                                            val mutable = entries.toMutableList()
                                            val moved = mutable.removeAt(cur)
                                            mutable.add(target, moved)
                                            entries = mutable
                                        }
                                    },
                                    onRemove = {
                                        val plId = targetKey ?: return@EditablePlaylistTrackRow
                                        if (itemId != null) {
                                            val prevList = entries
                                            val remaining = entries.filterNot { it.playlistItemID == itemId }
                                            // Two-phase pre-removal focus transfer
                                            if (remaining.isEmpty()) {
                                                runCatching { doneBtnFocus.requestFocus() }
                                            } else {
                                                val neighborIdx = if (idx < remaining.size) idx else remaining.lastIndex
                                                val neighborId = remaining[neighborIdx].playlistItemID
                                                if (neighborId != null) {
                                                    runCatching { removeRequesters[neighborId]?.requestFocus() }
                                                } else {
                                                    runCatching { doneBtnFocus.requestFocus() }
                                                }
                                            }
                                            entries = remaining
                                            scope.launch {
                                                val ok = repository.removePlaylistItem(plId, itemId)
                                                if (!ok) {
                                                    entries = prevList
                                                    onToast("Couldn't remove track from playlist")
                                                } else {
                                                    onToast("Removed \"${item.title}\"")
                                                }
                                            }
                                        }
                                    },
                                )
                            } else {
                                ContainerTrackRow(
                                    index = item.index ?: (trackIdx + 1),
                                    track = item,
                                    onPlay = { onPlayTracks(directTracks, trackIdx, false) },
                                    onPlayNext = { onPlayNext(listOf(item), null) },
                                    onAddToQueue = { onAddToQueue(listOf(item), null) },
                                )
                            }
                        } else {
                            ContainerFolderRow(
                                item = item,
                                thumbUrl = repository.buildThumbUrl(item.bestThumb, 160),
                                onClick = {
                                    when {
                                        item.type == "album" && item.resolvedRatingKey.isNotBlank() ->
                                            onOpenAlbum(item.resolvedRatingKey)
                                        item.type == "artist" && item.resolvedRatingKey.isNotBlank() ->
                                            onOpenArtist(item.resolvedRatingKey)
                                        item.key.isNotBlank() ->
                                            onOpenSubfolder(item.key, item.title.ifBlank { "Folder" })
                                        item.resolvedRatingKey.isNotBlank() ->
                                            onOpenAlbum(item.resolvedRatingKey)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showRenameDialog && targetKey != null) {
        RenamePlaylistDialog(
            currentTitle = displayTitle,
            accentColor = AmpColors.Amber,
            onDismiss = { showRenameDialog = false },
            onConfirmRename = { newTitle ->
                showRenameDialog = false
                scope.launch {
                    val ok = repository.renamePlaylist(targetKey, newTitle)
                    if (ok) {
                        displayTitle = newTitle
                        onToast("Renamed playlist to \"$newTitle\"")
                    } else {
                        onToast("Couldn't rename playlist on Plex")
                    }
                }
            },
        )
    }

    if (showDeleteDialog && targetKey != null) {
        DeletePlaylistConfirmDialog(
            playlistTitle = displayTitle,
            accentColor = AmpColors.Amber,
            onDismiss = { showDeleteDialog = false },
            onConfirmDelete = {
                showDeleteDialog = false
                scope.launch {
                    val ok = repository.deletePlaylist(targetKey)
                    if (ok) {
                        onToast("Deleted \"$displayTitle\"")
                        onPlaylistDeleted()
                    } else {
                        onToast("Couldn't delete playlist on Plex")
                    }
                }
            },
        )
    }
}

@Composable
private fun EditablePlaylistTrackRow(
    position: Int,
    track: PlexMetadata,
    armed: Boolean,
    canReorder: Boolean,
    removeFocusRequester: FocusRequester? = null,
    onToggleArm: () -> Unit,
    onMoveDelta: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .graphicsLayer {
                    scaleX = if (armed) 1.02f else 1f
                    scaleY = if (armed) 1.02f else 1f
                }
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && armed) {
                        when (ev.key) {
                            Key.DirectionUp -> {
                                onMoveDelta(-1)
                                true
                            }
                            Key.DirectionDown -> {
                                onMoveDelta(1)
                                true
                            }
                            Key.DirectionLeft, Key.DirectionRight -> true
                            else -> false
                        }
                    } else false
                }
                .clickable(enabled = canReorder, onClick = onToggleArm),
            shape = RoundedCornerShape(12.dp),
            color = when {
                armed -> AmpColors.Amber.copy(alpha = 0.24f)
                focused -> AmpColors.SurfaceElevated
                else -> AmpColors.Surface.copy(alpha = 0.65f)
            },
            border = BorderStroke(
                if (armed || focused) 1.5.dp else 1.dp,
                if (armed || focused) AmpColors.Amber else AmpColors.Divider,
            ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DragHandle,
                    contentDescription = "Reorder",
                    tint = if (armed || focused) AmpColors.Amber else AmpColors.TextMuted,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "#$position",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (armed) AmpColors.Amber else AmpColors.TextMuted,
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
                    val meta = listOfNotNull(track.grandparentTitle, track.parentTitle).joinToString(" • ")
                    if (meta.isNotBlank()) {
                        Text(
                            text = if (armed) "▲▼ Move • OK Drop" else meta,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (armed) AmpColors.Amber else AmpColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (!armed) {
            FolderQueueChip(
                icon = Icons.Rounded.Delete,
                label = "Remove",
                modifier = if (removeFocusRequester != null) Modifier.focusRequester(removeFocusRequester) else Modifier,
                onClick = onRemove,
            )
        }
    }
}

@Composable
private fun ContainerFolderRow(
    item: PlexMetadata,
    thumbUrl: String?,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val icon: ImageVector = when (item.type) {
        "artist" -> Icons.Rounded.Person
        "album" -> Icons.Rounded.Album
        else -> Icons.Rounded.Folder
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (focused) AmpColors.SurfaceElevated else AmpColors.Surface.copy(alpha = 0.72f),
        border = BorderStroke(if (focused) 1.5.dp else 1.dp, if (focused) AmpColors.Amber else AmpColors.Divider),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (thumbUrl != null) {
                AsyncImage(
                    model = thumbUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (focused) AmpColors.Amber else AmpColors.TextSecondary,
                    modifier = Modifier.size(32.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.title.ifBlank { "Untitled Folder" },
                    style = MaterialTheme.typography.titleMedium,
                    color = AmpColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = listOfNotNull(
                    item.parentTitle,
                    item.year?.toString(),
                    item.leafCount?.let { "$it items" },
                ).joinToString(" • ").ifBlank {
                    when (item.type) {
                        "artist" -> "Artist"
                        "album" -> "Album"
                        else -> "Folder"
                    }
                }
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AmpColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ContainerTrackRow(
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
                .clickable(onClick = onPlay),
            shape = RoundedCornerShape(12.dp),
            color = if (rowFocused) AmpColors.SurfaceElevated else Color.Transparent,
            border = if (rowFocused) BorderStroke(1.5.dp, AmpColors.Amber) else null,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = if (rowFocused) AmpColors.Amber else AmpColors.TextMuted,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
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
                    val meta = listOfNotNull(track.grandparentTitle, track.parentTitle).joinToString(" • ")
                    if (meta.isNotBlank()) {
                        Text(
                            text = meta,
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

        FolderQueueChip(icon = Icons.Rounded.QueuePlayNext, label = "Next", onClick = onPlayNext)
        FolderQueueChip(icon = Icons.AutoMirrored.Rounded.PlaylistAdd, label = "Queue", onClick = onAddToQueue)
    }
}

@Composable
private fun FolderQueueChip(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (focused) AmpColors.Amber else AmpColors.Surface,
        border = BorderStroke(1.dp, if (focused) AmpColors.Amber else AmpColors.Divider),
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
