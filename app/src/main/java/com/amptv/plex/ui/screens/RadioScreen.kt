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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mood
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
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.plex.PlexSection
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.theme.AmpColors

@Composable
fun RadioScreen(
    session: AmpSession,
    repository: PlexRepository,
    onPlayStation: (PlexMetadata) -> Unit,
    onPlayTagMix: (tagType: String, tagKey: String) -> Unit,
) {
    val sectionId = session.musicSectionId ?: return
    var stations by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var moods by remember { mutableStateOf<List<PlexSection>>(emptyList()) }
    var styles by remember { mutableStateOf<List<PlexSection>>(emptyList()) }
    var decades by remember { mutableStateOf<List<PlexSection>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(sectionId) {
        loading = true
        stations = runCatching { repository.getStations(sectionId) }.getOrDefault(emptyList())
        moods = repository.getSectionTags(sectionId, "mood").take(24)
        styles = repository.getSectionTags(sectionId, "style").take(24)
        decades = repository.getSectionTags(sectionId, "decade").take(16)
        loading = false
    }

    if (loading && stations.isEmpty() && moods.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = AmpColors.Amber)
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 32.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        item {
            Column(Modifier.padding(horizontal = 36.dp)) {
                Text(
                    text = "Stations & Sonic Discovery",
                    style = MaterialTheme.typography.displaySmall,
                    color = AmpColors.TextPrimary,
                )
                Text(
                    text = "Library Radio, Time Travel, Moods, Styles & Decades",
                    style = MaterialTheme.typography.bodyLarge,
                    color = AmpColors.TextSecondary,
                )
            }
        }

        if (stations.isNotEmpty()) {
            item {
                Column {
                    Text(
                        text = "Plex Stations",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 36.dp),
                    )
                    Spacer(Modifier.height(14.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        items(stations, key = { it.key.ifBlank { it.title } }) { station ->
                            AmpMediaCard(
                                title = station.title,
                                subtitle = station.summary ?: "Plex Radio",
                                imageUrl = repository.buildThumbUrl(station.bestThumb, 400),
                                cardWidth = 184.dp,
                                onClick = { onPlayStation(station) },
                            )
                        }
                    }
                }
            }
        }

        if (moods.isNotEmpty()) {
            item {
                Column {
                    Text(
                        text = "Mood Radio",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 36.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(moods, key = { "mood_${it.key}" }) { mood ->
                            AmpPillButton(
                                label = mood.title,
                                icon = Icons.Rounded.Mood,
                                onClick = { onPlayTagMix("mood", mood.key) },
                            )
                        }
                    }
                }
            }
        }

        if (styles.isNotEmpty()) {
            item {
                Column {
                    Text(
                        text = "Style Radio",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 36.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(styles, key = { "style_${it.key}" }) { style ->
                            AmpPillButton(
                                label = style.title,
                                icon = Icons.Rounded.AutoAwesome,
                                onClick = { onPlayTagMix("style", style.key) },
                            )
                        }
                    }
                }
            }
        }

        if (decades.isNotEmpty()) {
            item {
                Column {
                    Text(
                        text = "Decades",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 36.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(decades, key = { "decade_${it.key}" }) { decade ->
                            AmpPillButton(
                                label = "${decade.title}s",
                                icon = Icons.Rounded.History,
                                onClick = { onPlayTagMix("decade", decade.key) },
                            )
                        }
                    }
                }
            }
        }
    }
}
