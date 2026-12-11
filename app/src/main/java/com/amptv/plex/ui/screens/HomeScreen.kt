package com.amptv.plex.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import com.amptv.plex.data.plex.PlexHub
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.theme.AmpColors

@Composable
fun HomeScreen(
    session: AmpSession,
    repository: PlexRepository,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onPlayTrack: (PlexMetadata) -> Unit,
    onPlayStation: (PlexMetadata) -> Unit,
) {
    val sectionId = session.musicSectionId ?: return
    var hubs by remember { mutableStateOf<List<PlexHub>>(emptyList()) }
    var cachedRecent by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(sectionId) {
        cachedRecent = repository.getCachedRecentAlbums()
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

    if (loading && displayHubs.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = AmpColors.Amber)
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 32.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        item {
            Column(Modifier.padding(horizontal = 36.dp)) {
                Text(
                    text = session.musicSectionTitle ?: "Music",
                    style = MaterialTheme.typography.displaySmall,
                    color = AmpColors.TextPrimary,
                )
                Text(
                    text = "${session.serverName ?: "Plex"} • ${if (session.isLocalConnection) "Direct LAN" else "Remote"}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = AmpColors.TextSecondary,
                )
            }
        }

        items(displayHubs, key = { it.hubIdentifier.ifBlank { it.title } }) { hub ->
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
                    items(hub.items, key = { "${hub.hubIdentifier}_${it.ratingKey}_${it.title}" }) { item ->
                        AmpMediaCard(
                            title = item.title,
                            subtitle = item.parentTitle ?: item.grandparentTitle ?: item.year?.toString().orEmpty(),
                            imageUrl = repository.buildThumbUrl(item.bestThumb, 380),
                            circularImage = item.type == "artist",
                            onClick = {
                                when (item.type) {
                                    "album" -> onOpenAlbum(item.ratingKey)
                                    "artist" -> onOpenArtist(item.ratingKey)
                                    "track" -> onPlayTrack(item)
                                    else -> onPlayStation(item)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
