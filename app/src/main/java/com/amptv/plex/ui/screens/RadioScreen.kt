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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
    accentColor: Color = AmpColors.Amber,
    onPlayStation: (PlexMetadata) -> Unit,
    onPlayTagMix: (tagType: String, tagKey: String) -> Unit,
    onOpenSonicAdventure: () -> Unit = {},
    onOpenArtistMixBuilder: () -> Unit = {},
) {
    val sectionId = session.musicSectionId ?: return
    var stations by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var moods by remember { mutableStateOf<List<PlexSection>>(emptyList()) }
    var styles by remember { mutableStateOf<List<PlexSection>>(emptyList()) }
    var decades by remember { mutableStateOf<List<PlexSection>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var retryTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(sectionId, retryTick) {
        loading = true
        val bundle = runCatching { repository.getRadioBundle(sectionId, forceRefresh = retryTick > 0) }.getOrNull()
        if (bundle != null) {
            stations = bundle.stations
            moods = bundle.moods
            styles = bundle.styles
            decades = bundle.decades
        }
        loading = false
    }

    if (loading && stations.isEmpty() && moods.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = accentColor)
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 28.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(26.dp),
    ) {
        item(key = "radio_header") {
            Column(Modifier.padding(horizontal = 36.dp)) {
                Text(
                    text = "Stations & Sonic Discovery",
                    style = MaterialTheme.typography.displaySmall,
                    color = AmpColors.TextPrimary,
                )
                Text(
                    text = "Sonic Adventure, Custom Artist Mixes, Stations, Moods, Styles & Decades",
                    style = MaterialTheme.typography.bodyLarge,
                    color = AmpColors.TextSecondary,
                )
            }
        }

        item(key = "builders_row") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                DiscoveryBuilderCard(
                    title = "Sonic Adventure",
                    subtitle = "Connect 2–5 artists or tracks with acoustic bridges",
                    icon = Icons.Rounded.Route,
                    accentColor = accentColor,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenSonicAdventure,
                )
                DiscoveryBuilderCard(
                    title = "Artist Mix Builder",
                    subtitle = "Craft Balanced, Hits, Deep Cuts & Neighbor mixes",
                    icon = Icons.Rounded.Tune,
                    accentColor = Color(0xFF4CC9F0),
                    modifier = Modifier.weight(1f),
                    onClick = onOpenArtistMixBuilder,
                )
            }
        }

        if (!loading && stations.isEmpty() && moods.isEmpty() && styles.isEmpty() && decades.isEmpty()) {
            item(key = "radio_empty_stations") {
                Column(
                    modifier = Modifier.padding(horizontal = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "No Plex Radio stations or mood tags found for this library.",
                        style = MaterialTheme.typography.titleMedium,
                        color = AmpColors.TextSecondary,
                    )
                    AmpPillButton(
                        label = "Retry Stations",
                        icon = Icons.Rounded.Refresh,
                        accentColor = accentColor,
                        onClick = { retryTick++ },
                    )
                }
            }
        }

        if (stations.isNotEmpty()) {
            item(key = "stations_row") {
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
                        itemsIndexed(
                            items = stations,
                            key = { idx, station -> "st_${idx}_${station.key}_${station.title}" },
                        ) { _, station ->
                            AmpMediaCard(
                                title = station.title,
                                subtitle = station.summary ?: "Plex Radio",
                                imageUrl = repository.buildThumbUrl(station.bestThumb, 240),
                                cardWidth = 184.dp,
                                accentColor = accentColor,
                                onClick = { onPlayStation(station) },
                                onQuickPlay = { onPlayStation(station) },
                            )
                        }
                    }
                }
            }
        }

        if (moods.isNotEmpty()) {
            item(key = "moods_row") {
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
                        itemsIndexed(
                            items = moods,
                            key = { idx, mood -> "mood_${idx}_${mood.key}" },
                        ) { _, mood ->
                            AmpPillButton(
                                label = mood.title,
                                icon = Icons.Rounded.Mood,
                                accentColor = accentColor,
                                onClick = { onPlayTagMix("mood", mood.key) },
                            )
                        }
                    }
                }
            }
        }

        if (styles.isNotEmpty()) {
            item(key = "styles_row") {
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
                        itemsIndexed(
                            items = styles,
                            key = { idx, style -> "style_${idx}_${style.key}" },
                        ) { _, style ->
                            AmpPillButton(
                                label = style.title,
                                icon = Icons.Rounded.AutoAwesome,
                                accentColor = accentColor,
                                onClick = { onPlayTagMix("style", style.key) },
                            )
                        }
                    }
                }
            }
        }

        if (decades.isNotEmpty()) {
            item(key = "decades_row") {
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
                        itemsIndexed(
                            items = decades,
                            key = { idx, decade -> "decade_${idx}_${decade.key}" },
                        ) { _, decade ->
                            AmpPillButton(
                                label = if (decade.title.endsWith("s", ignoreCase = true)) decade.title else "${decade.title}s",
                                icon = Icons.Rounded.History,
                                accentColor = accentColor,
                                onClick = { onPlayTagMix("decade", decade.key) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoveryBuilderCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = if (focused) accentColor else accentColor.copy(alpha = 0.14f),
        border = BorderStroke(
            if (focused) 1.5.dp else 1.dp,
            if (focused) accentColor else accentColor.copy(alpha = 0.45f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (focused) Color(0xFF121008) else accentColor,
                modifier = Modifier.size(30.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = if (focused) Color(0xFF121008) else AmpColors.TextPrimary,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (focused) Color(0xFF282210) else AmpColors.TextSecondary,
                )
            }
        }
    }
}
