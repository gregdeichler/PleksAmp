package com.amptv.plex.ui.screens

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.theme.AmpColors

@Composable
fun TagBrowseScreen(
    session: AmpSession,
    repository: PlexRepository,
    tagType: String, // "genre" | "label"
    tagKey: String,
    title: String,
    accentColor: Color = AmpColors.Amber,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onQuickPlayAlbum: (String) -> Unit,
    onShowAlbumMenu: (PlexMetadata) -> Unit,
) {
    val sectionId = session.musicSectionId ?: return
    var items by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var totalSize by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }
    val backFocus = remember { FocusRequester() }
    val firstAlbumFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }

    LaunchedEffect(sectionId, tagType, tagKey, retryTick) {
        loading = true
        errorMsg = null
        val res = runCatching {
            repository.getAlbumsByTagPaged(
                sectionId = sectionId,
                tagType = tagType,
                tagKey = tagKey,
                size = 80,
            )
        }
        res.onSuccess { paged ->
            items = paged.items
            totalSize = paged.totalSize
        }.onFailure { err ->
            errorMsg = err.message ?: "Failed to load albums"
        }
        loading = false
        kotlinx.coroutines.delay(50L)
        when {
            items.isNotEmpty() -> runCatching { firstAlbumFocus.requestFocus() }
            errorMsg != null -> runCatching { retryFocus.requestFocus() }
            else -> runCatching { backFocus.requestFocus() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 36.dp, vertical = 24.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AmpPillButton(
                label = "Back",
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                compact = true,
                accentColor = accentColor,
                modifier = Modifier.focusRequester(backFocus),
                onClick = onBack,
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineLarge,
                    color = AmpColors.TextPrimary,
                )
                val kindLabel = if (tagType.equals("label", ignoreCase = true) || tagType.equals("studio", ignoreCase = true)) {
                    "Record Label"
                } else {
                    "Genre"
                }
                Text(
                    text = "$kindLabel • ${if (totalSize > 0) "$totalSize albums" else "${items.size} albums"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = accentColor,
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        when {
            loading && items.isEmpty() -> {
                Box(Modifier.fillMaxSize().focusable(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = accentColor)
                }
            }
            errorMsg != null && items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(errorMsg ?: "", style = MaterialTheme.typography.titleLarge, color = AmpColors.TextPrimary)
                        Spacer(Modifier.height(12.dp))
                        AmpPillButton(
                            label = "Retry",
                            icon = Icons.Rounded.Refresh,
                            selected = true,
                            accentColor = accentColor,
                            modifier = Modifier.focusRequester(retryFocus),
                            onClick = { retryTick++ },
                        )
                    }
                }
            }
            items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No albums found for \"$title\"",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextSecondary,
                    )
                }
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 168.dp),
                    contentPadding = PaddingValues(bottom = 96.dp, top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    itemsIndexed(
                        items = items,
                        key = { idx, album -> "tag_${tagType}_${idx}_${album.resolvedRatingKey}" },
                    ) { idx, album ->
                        AmpMediaCard(
                            title = album.title,
                            subtitle = listOfNotNull(album.parentTitle, album.year?.toString()).joinToString(" • "),
                            imageUrl = repository.buildThumbUrl(album.bestThumb, 240),
                            badgeText = album.year?.toString(),
                            accentColor = accentColor,
                            modifier = if (idx == 0) Modifier.focusRequester(firstAlbumFocus) else Modifier,
                            onClick = { onOpenAlbum(album.resolvedRatingKey) },
                            onQuickPlay = { onQuickPlayAlbum(album.resolvedRatingKey) },
                            onContextMenu = { onShowAlbumMenu(album) },
                        )
                    }
                }
            }
        }
    }
}
