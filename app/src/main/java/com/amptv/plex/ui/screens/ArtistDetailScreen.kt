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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.launch

@Composable
fun ArtistDetailScreen(
    session: AmpSession,
    artistRatingKey: String,
    repository: PlexRepository,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onPlayTracks: (List<PlexMetadata>, Int, Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sectionId = session.musicSectionId ?: return
    var artist by remember { mutableStateOf<PlexMetadata?>(null) }
    var albums by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(artistRatingKey) {
        loading = true
        val pair = runCatching { repository.getArtistAlbums(artistRatingKey) }.getOrNull()
        if (pair != null) {
            artist = pair.first
            albums = pair.second
        }
        loading = false
    }

    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = AmpColors.Amber)
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 32.dp, start = 36.dp, end = 36.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AmpPillButton(
                label = "Back",
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                onClick = onBack,
            )
            Text(
                text = artist?.title ?: "Artist",
                style = MaterialTheme.typography.displaySmall,
                color = AmpColors.TextPrimary,
            )
            AmpPillButton(
                label = "Top Tracks",
                icon = Icons.Rounded.PlayArrow,
                selected = true,
                onClick = {
                    scope.launch {
                        val top = repository.getArtistTopTracks(sectionId, artistRatingKey)
                        if (top.isNotEmpty()) onPlayTracks(top, 0, false)
                    }
                },
            )
            AmpPillButton(
                label = "Artist Radio",
                icon = Icons.Rounded.Radio,
                onClick = {
                    scope.launch {
                        val top = repository.getArtistTopTracks(sectionId, artistRatingKey)
                        val seed = top.firstOrNull()
                        if (seed != null) {
                            val similar = repository.getSonicallySimilarTracks(seed.ratingKey)
                            onPlayTracks((top.take(5) + similar).distinctBy { it.ratingKey }, 0, true)
                        }
                    }
                },
            )
        }
        Spacer(Modifier.height(22.dp))

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 172.dp),
            contentPadding = PaddingValues(bottom = 84.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            items(albums, key = { it.ratingKey }) { album ->
                AmpMediaCard(
                    title = album.title,
                    subtitle = album.year?.toString().orEmpty(),
                    imageUrl = repository.buildThumbUrl(album.bestThumb, 380),
                    onClick = { onOpenAlbum(album.ratingKey) },
                )
            }
        }
    }
}
