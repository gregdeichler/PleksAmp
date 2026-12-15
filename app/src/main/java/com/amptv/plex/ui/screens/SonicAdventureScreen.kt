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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.amptv.plex.AmpTvApplication
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.discovery.MixStyle
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class MixBuilderMode(val title: String, val subtitle: String, val maxSeeds: Int) {
    SONIC_ADVENTURE("Sonic Adventure", "Pick 2–5 artists or tracks to weave a smooth acoustic path", 5),
    ARTIST_MIX("Artist Mix Builder", "Pick 2–10 artists to craft a balanced living-room mix", 10),
}

@Composable
fun SonicAdventureScreen(
    mode: MixBuilderMode,
    session: AmpSession,
    repository: PlexRepository,
    initialSeeds: List<PlexMetadata> = emptyList(),
    accentColor: Color = AmpColors.Amber,
    onBack: () -> Unit,
    onPlayTracks: (List<PlexMetadata>, Int, Boolean) -> Unit,
    onSaveMixAsPlaylist: (defaultTitle: String, tracks: List<PlexMetadata>) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as? AmpTvApplication
    val sectionId = session.musicSectionId ?: return
    val scope = rememberCoroutineScope()

    val seeds = remember { mutableStateListOf<PlexMetadata>().apply { addAll(initialSeeds.take(mode.maxSeeds)) } }
    var searchQuery by remember { mutableStateOf("") }
    var seedTypeArtists by remember { mutableStateOf(true) }
    var candidates by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var loadingGrid by remember { mutableStateOf(true) }
    var buildingMix by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    var mixStyle by remember { mutableStateOf(MixStyle.BALANCED) }
    var targetCount by remember { mutableIntStateOf(50) }

    val gridFirstFocus = remember { FocusRequester() }

    LaunchedEffect(sectionId, searchQuery, seedTypeArtists) {
        loadingGrid = true
        val trimmed = searchQuery.trim()
        if (trimmed.length >= 2) {
            delay(240L)
            val hubs = runCatching { repository.search(sectionId, trimmed) }.getOrDefault(emptyList())
            val wantType = if (seedTypeArtists || mode == MixBuilderMode.ARTIST_MIX) "artist" else "track"
            candidates = hubs.flatMap { it.items }
                .filter { it.type == wantType || (!seedTypeArtists && it.isPlayableTrack) }
                .distinctBy { it.resolvedRatingKey }
        } else {
            candidates = if (seedTypeArtists || mode == MixBuilderMode.ARTIST_MIX) {
                runCatching { repository.getMostPlayedItems(sectionId, type = 8, size = 36) }
                    .getOrDefault(emptyList())
                    .ifEmpty {
                        runCatching { repository.getArtistsPaged(sectionId, sort = "titleSort:asc", start = 0, size = 36).items }
                            .getOrDefault(emptyList())
                    }
            } else {
                runCatching { repository.getMostPlayedItems(sectionId, type = 10, size = 36).filter { it.isPlayableTrack } }
                    .getOrDefault(emptyList())
                    .ifEmpty {
                        runCatching { repository.getRandomTracks(sectionId, size = 36) }.getOrDefault(emptyList())
                    }
            }
        }
        loadingGrid = false
        if (candidates.isNotEmpty() && searchQuery.isEmpty()) {
            runCatching { gridFirstFocus.requestFocus() }
        }
    }

    fun generateAndRun(saveOnly: Boolean) {
        if (seeds.size < 2 || app == null) {
            statusMsg = "Select at least 2 seeds first"
            return
        }
        scope.launch {
            buildingMix = true
            statusMsg = null
            val tracks = if (mode == MixBuilderMode.SONIC_ADVENTURE) {
                val res = app.sonicAdventureEngine.buildAdventure(sectionId, seeds.toList(), tracksPerLeg = 6)
                res.tracks
            } else {
                app.artistMixBuilder.buildMix(sectionId, seeds.toList(), style = mixStyle, targetCount = targetCount)
            }
            buildingMix = false
            if (tracks.isEmpty()) {
                statusMsg = "Couldn't generate tracks from these seeds"
            } else if (saveOnly) {
                val title = seeds.take(3).joinToString(" × ") { it.title }
                onSaveMixAsPlaylist(title, tracks)
            } else {
                onPlayTracks(tracks, 0, false)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 20.dp),
    ) {
        // Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AmpPillButton(
                label = "Back",
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                compact = true,
                accentColor = accentColor,
                onClick = onBack,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = "${mode.title}  •  ${seeds.size} / ${mode.maxSeeds} selected",
                    style = MaterialTheme.typography.headlineLarge,
                    color = AmpColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = statusMsg ?: mode.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (statusMsg != null) AmpColors.ErrorSoft else AmpColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (seeds.size >= 2) {
                AmpPillButton(
                    label = if (buildingMix) "Building…" else if (mode == MixBuilderMode.SONIC_ADVENTURE) "Launch Adventure" else "Play Mix",
                    icon = Icons.Rounded.PlayArrow,
                    compact = true,
                    selected = true,
                    accentColor = accentColor,
                    onClick = { if (!buildingMix) generateAndRun(saveOnly = false) },
                )
                AmpPillButton(
                    label = "Save Playlist",
                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    compact = true,
                    accentColor = accentColor,
                    onClick = { if (!buildingMix) generateAndRun(saveOnly = true) },
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Selected Seeds Tray
        if (seeds.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                itemsIndexed(
                    items = seeds,
                    key = { _, item -> "seed_${item.resolvedRatingKey}" },
                ) { idx, seed ->
                    AmpPillButton(
                        label = "${idx + 1}. ${seed.title}",
                        icon = Icons.Rounded.Close,
                        compact = true,
                        selected = true,
                        accentColor = accentColor,
                        onClick = { seeds.removeAll { it.resolvedRatingKey == seed.resolvedRatingKey } },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // Filter & Mix Controls Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                singleLine = true,
                placeholder = { Text("Filter artists or tracks…", color = AmpColors.TextMuted) },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accentColor,
                    unfocusedBorderColor = AmpColors.Divider,
                    focusedTextColor = AmpColors.TextPrimary,
                    unfocusedTextColor = AmpColors.TextPrimary,
                    focusedContainerColor = AmpColors.Surface,
                    unfocusedContainerColor = AmpColors.Surface,
                ),
                modifier = Modifier.weight(1f),
            )
            if (mode == MixBuilderMode.SONIC_ADVENTURE) {
                AmpPillButton(
                    label = "Artists",
                    compact = true,
                    selected = seedTypeArtists,
                    accentColor = accentColor,
                    onClick = { seedTypeArtists = true },
                )
                AmpPillButton(
                    label = "Tracks",
                    compact = true,
                    selected = !seedTypeArtists,
                    accentColor = accentColor,
                    onClick = { seedTypeArtists = false },
                )
            } else {
                MixStyle.entries.forEach { st ->
                    AmpPillButton(
                        label = st.label,
                        compact = true,
                        selected = mixStyle == st,
                        accentColor = accentColor,
                        onClick = { mixStyle = st },
                    )
                }
                listOf(25, 50, 100).forEach { cnt ->
                    AmpPillButton(
                        label = "$cnt",
                        compact = true,
                        selected = targetCount == cnt,
                        accentColor = accentColor,
                        onClick = { targetCount = cnt },
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Zero-Keyboard-First Suggestion Grid
        if (loadingGrid) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = accentColor)
            }
        } else {
            LazyVerticalGrid(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                columns = GridCells.Adaptive(minSize = 160.dp),
                contentPadding = PaddingValues(bottom = 80.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(
                    items = candidates,
                    key = { idx, item -> "cand_${idx}_${item.resolvedRatingKey}" },
                ) { idx, item ->
                    val seedOrder = seeds.indexOfFirst { it.resolvedRatingKey == item.resolvedRatingKey }
                    val selected = seedOrder >= 0
                    var focused by remember { mutableStateOf(false) }

                    Surface(
                        modifier = Modifier
                            .then(if (idx == 0) Modifier.focusRequester(gridFirstFocus) else Modifier)
                            .onFocusChanged { focused = it.isFocused }
                            .clickable {
                                if (selected) {
                                    seeds.removeAll { it.resolvedRatingKey == item.resolvedRatingKey }
                                } else if (seeds.size < mode.maxSeeds) {
                                    seeds.add(item)
                                } else {
                                    statusMsg = "Max ${mode.maxSeeds} seeds selected — click a chip above to remove"
                                }
                            },
                        shape = RoundedCornerShape(14.dp),
                        color = when {
                            selected -> accentColor.copy(alpha = 0.22f)
                            focused -> AmpColors.SurfaceElevated
                            else -> AmpColors.Surface
                        },
                        border = BorderStroke(
                            if (focused || selected) 1.5.dp else 1.dp,
                            when {
                                focused -> accentColor
                                selected -> accentColor.copy(alpha = 0.7f)
                                else -> AmpColors.Divider
                            },
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            AsyncImage(
                                model = repository.buildThumbUrl(item.bestThumb, 120),
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(if (item.type == "artist") CircleShape else RoundedCornerShape(8.dp)),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = AmpColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.grandparentTitle ?: item.genreSummary.ifBlank { item.type.replaceFirstChar { it.uppercase() } },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmpColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Selected #${seedOrder + 1}",
                                    tint = accentColor,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
