package com.amptv.plex.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.plex.PlexHub
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.theme.AmpColors

@Composable
fun HomeScreen(
    session: AmpSession,
    repository: PlexRepository,
    onOpenItem: (PlexMetadata) -> Unit,
    onPlayAlbum: (String) -> Unit,
) {
    val sectionId = session.musicSectionId ?: return
    var hubs by remember { mutableStateOf<List<PlexHub>>(emptyList()) }
    var cachedRecent by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var retryTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(sectionId, retryTick) {
        loading = true
        cachedRecent = runCatching { repository.getCachedRecentAlbums() }.getOrDefault(emptyList())
        val liveHubs = runCatching { repository.getHomeHubs(sectionId) }.getOrDefault(emptyList())
        if (liveHubs.isNotEmpty()) {
            hubs = liveHubs
        }
        loading = false
    }

    val displayHubs = remember(hubs, cachedRecent) {
        if (hubs.isNotEmpty()) {
            hubs
        } else if (cachedRecent.isNotEmpty()) {
            listOf(PlexHub(hubIdentifier = "cached", title = "Recently Added", metadata = cachedRecent))
        } else {
            emptyList()
        }
    }

    val spotlightAlbum = remember(displayHubs) {
        displayHubs.flatMap { it.items }.firstOrNull { it.type == "album" && it.resolvedRatingKey.isNotBlank() }
    }

    if (loading && displayHubs.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = AmpColors.Amber)
        }
        return
    }

    if (!loading && displayHubs.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Couldn't reach your Plex library",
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
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 28.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(26.dp),
    ) {
        item(key = "header") {
            Column(Modifier.padding(horizontal = 36.dp)) {
                Text(
                    text = "PleksAmp",
                    style = MaterialTheme.typography.displaySmall,
                    color = AmpColors.TextPrimary,
                )
                Text(
                    text = "${session.musicSectionTitle ?: "Music"} • ${session.serverName ?: "Plex"} • ${if (session.isLocalConnection) "Direct LAN" else "Remote"} • v1.3.1",
                    style = MaterialTheme.typography.bodyLarge,
                    color = AmpColors.TextSecondary,
                )
            }
        }

        if (spotlightAlbum != null) {
            item(key = "spotlight_${spotlightAlbum.resolvedRatingKey}") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 36.dp)
                        .height(196.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = AmpColors.Surface,
                    border = BorderStroke(1.dp, AmpColors.Divider),
                ) {
                    Box(Modifier.fillMaxSize()) {
                        AsyncImage(
                            model = repository.buildThumbUrl(spotlightAlbum.art ?: spotlightAlbum.bestThumb, 960),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(Color(0xF0090B10), Color(0xCC090B10), Color(0x44090B10))
                                    )
                                )
                        )
                        Row(
                            modifier = Modifier.fillMaxSize().padding(22.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(22.dp),
                        ) {
                            AsyncImage(
                                model = repository.buildThumbUrl(spotlightAlbum.bestThumb, 420),
                                contentDescription = spotlightAlbum.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(148.dp)
                                    .clip(RoundedCornerShape(14.dp)),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "SPOTLIGHT",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AmpColors.Amber,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = spotlightAlbum.title,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = AmpColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = listOfNotNull(spotlightAlbum.parentTitle, spotlightAlbum.year?.toString()).joinToString(" • "),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = AmpColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(14.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    AmpPillButton(
                                        label = "Play Album",
                                        icon = Icons.Rounded.PlayArrow,
                                        selected = true,
                                        onClick = { onPlayAlbum(spotlightAlbum.resolvedRatingKey) },
                                    )
                                    AmpPillButton(
                                        label = "Open Details",
                                        icon = Icons.Rounded.Album,
                                        onClick = { onOpenItem(spotlightAlbum) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        itemsIndexed(
            items = displayHubs,
            key = { hubIdx, hub -> "hub_${hubIdx}_${hub.hubIdentifier}_${hub.title}" },
        ) { hubIdx, hub ->
            Column {
                Text(
                    text = hub.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = AmpColors.TextPrimary,
                    modifier = Modifier.padding(horizontal = 36.dp),
                )
                Spacer(Modifier.height(14.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 36.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    itemsIndexed(
                        items = hub.items,
                        key = { itemIdx, item -> "h${hubIdx}_i${itemIdx}_${item.resolvedRatingKey}_${item.title}" },
                    ) { _, item ->
                        AmpMediaCard(
                            title = item.title,
                            subtitle = item.parentTitle ?: item.grandparentTitle ?: item.year?.toString().orEmpty(),
                            imageUrl = repository.buildThumbUrl(item.bestThumb, 220),
                            circularImage = item.type == "artist",
                            onClick = { onOpenItem(item) },
                        )
                    }
                }
            }
        }
    }
}
