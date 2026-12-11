package com.amptv.plex.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.plex.PlexHub
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.delay

@Composable
fun SearchScreen(
    session: AmpSession,
    repository: PlexRepository,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onPlayTrack: (PlexMetadata) -> Unit,
) {
    val sectionId = session.musicSectionId ?: return
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<PlexHub>>(emptyList()) }

    LaunchedEffect(query) {
        if (query.trim().length < 2) {
            results = emptyList()
            return@LaunchedEffect
        }
        delay(320L)
        results = runCatching { repository.search(sectionId, query) }.getOrDefault(emptyList())
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 32.dp),
    ) {
        Column(Modifier.padding(horizontal = 36.dp)) {
            Text(
                text = "Search",
                style = MaterialTheme.typography.displaySmall,
                color = AmpColors.TextPrimary,
            )
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Artists, albums, or tracks…", color = AmpColors.TextMuted) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AmpColors.Amber,
                    unfocusedBorderColor = AmpColors.Divider,
                    focusedTextColor = AmpColors.TextPrimary,
                    unfocusedTextColor = AmpColors.TextPrimary,
                    focusedContainerColor = AmpColors.Surface,
                    unfocusedContainerColor = AmpColors.Surface,
                ),
                modifier = Modifier.fillMaxWidth(0.6f),
            )
        }

        Spacer(Modifier.height(22.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            items(results, key = { it.hubIdentifier.ifBlank { it.title } }) { hub ->
                Column {
                    Text(
                        text = hub.title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 36.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        items(hub.items, key = { "${hub.type}_${it.ratingKey}" }) { item ->
                            AmpMediaCard(
                                title = item.title,
                                subtitle = item.grandparentTitle ?: item.parentTitle ?: "",
                                imageUrl = repository.buildThumbUrl(item.bestThumb, 340),
                                circularImage = item.type == "artist",
                                onClick = {
                                    when (item.type) {
                                        "album" -> onOpenAlbum(item.ratingKey)
                                        "artist" -> onOpenArtist(item.ratingKey)
                                        "track" -> onPlayTrack(item)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
