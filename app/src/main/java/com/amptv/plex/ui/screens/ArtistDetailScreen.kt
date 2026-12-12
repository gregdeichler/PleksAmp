package com.amptv.plex.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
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
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(artistRatingKey, retryTick) {
        loading = true
        errorMessage = null
        val result = runCatching { repository.getArtistAlbums(artistRatingKey) }
        result.onSuccess { pair ->
            artist = pair.first
            albums = pair.second
            if (pair.first == null && pair.second.isEmpty()) {
                errorMessage = "No albums found for this artist"
            }
        }.onFailure { err ->
            errorMessage = err.message ?: "Unable to load artist"
        }
        loading = false
    }

    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = AmpColors.Amber)
        }
        return
    }

    if (errorMessage != null && albums.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = artist?.title ?: "Couldn't load artist",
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
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 28.dp, start = 36.dp, end = 36.dp),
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

            val portraitUrl = repository.buildThumbUrl(artist?.bestThumb, 200)
            if (portraitUrl != null) {
                Surface(
                    shape = CircleShape,
                    border = BorderStroke(1.5.dp, AmpColors.Amber.copy(alpha = 0.6f)),
                ) {
                    AsyncImage(
                        model = portraitUrl,
                        contentDescription = artist?.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(58.dp),
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = artist?.title ?: "Artist",
                    style = MaterialTheme.typography.headlineLarge,
                    color = AmpColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${albums.size} ${if (albums.size == 1) "album" else "albums"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AmpColors.TextSecondary,
                )
            }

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
                            onPlayTracks((top.take(5) + similar).distinctBy { it.resolvedRatingKey }, 0, true)
                        }
                    }
                },
            )
        }
        Spacer(Modifier.height(20.dp))

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 172.dp),
            contentPadding = PaddingValues(bottom = 92.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            itemsIndexed(
                items = albums,
                key = { idx, album -> "art_alb_${idx}_${album.resolvedRatingKey}_${album.title}" },
            ) { _, album ->
                AmpMediaCard(
                    title = album.title,
                    subtitle = album.year?.toString().orEmpty(),
                    imageUrl = repository.buildThumbUrl(album.bestThumb, 220),
                    onClick = { onOpenAlbum(album.resolvedRatingKey) },
                )
            }
        }
    }
}
