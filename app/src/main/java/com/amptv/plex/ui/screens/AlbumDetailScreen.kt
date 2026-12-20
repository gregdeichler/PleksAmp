package com.amptv.plex.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Star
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.amptv.plex.audio.DynamicPalette
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.components.MiniEqualizerBars
import com.amptv.plex.ui.components.formatDurationMs
import com.amptv.plex.ui.theme.AmpColors
import com.amptv.plex.ui.theme.PaletteCache

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AlbumDetailScreen(
    albumRatingKey: String,
    repository: PlexRepository,
    paletteCache: PaletteCache,
    currentPlayingTrackKey: String?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onPlayAlbum: (String) -> Unit,
    onShowAlbumMenu: (PlexMetadata) -> Unit,
    onPlayTracks: (List<PlexMetadata>, Int, Boolean) -> Unit,
    onPlayNext: (List<PlexMetadata>, String?) -> Unit,
    onAddToQueue: (List<PlexMetadata>, String?) -> Unit,
    onOpenTag: (tagType: String, tagKey: String, title: String) -> Unit = { _, _, _ -> },
) {
    var album by remember { mutableStateOf<PlexMetadata?>(null) }
    var tracks by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var moreByArtist by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var similarAlbums by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var palette by remember { mutableStateOf(DynamicPalette()) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(albumRatingKey, retryTick) {
        loading = true
        errorMessage = null
        similarAlbums = emptyList()
        moreByArtist = emptyList()

        val result = runCatching { repository.getAlbumWithTracks(albumRatingKey) }
        result.onSuccess { pair ->
            album = pair.first
            tracks = pair.second
            if (pair.first == null && pair.second.isEmpty()) {
                errorMessage = "No tracks found for this album"
            } else {
                val artUrl = repository.buildThumbUrl(pair.first?.bestThumb ?: pair.second.firstOrNull()?.bestThumb, 480)
                if (artUrl != null) {
                    palette = paletteCache.getOrExtract(artUrl)
                }
            }
        }.onFailure { err ->
            errorMessage = err.message ?: "Unable to load album"
        }
        loading = false
    }

    LaunchedEffect(albumRatingKey, album?.parentRatingKey, retryTick) {
        val artistKey = album?.parentRatingKey ?: tracks.firstOrNull()?.grandparentRatingKey
        if (!artistKey.isNullOrBlank()) {
            moreByArtist = runCatching {
                repository.getArtistAlbums(artistKey).second
                    .filter { it.resolvedRatingKey != albumRatingKey }
                    .sortedByDescending { it.year ?: 0 }
                    .take(12)
            }.getOrDefault(emptyList())
        }
    }

    LaunchedEffect(albumRatingKey, retryTick) {
        similarAlbums = runCatching {
            repository.getSonicallySimilarAlbums(albumRatingKey)
                .filter { it.type == "album" && it.resolvedRatingKey.isNotBlank() && it.resolvedRatingKey != albumRatingKey }
        }.getOrDefault(emptyList())
    }

    val accent by animateColorAsState(palette.accent, tween(600), label = "albumAccent")
    val primaryBg by animateColorAsState(palette.primary, tween(600), label = "albumPrimary")

    if (loading) {
        Box(Modifier.fillMaxSize().focusable(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = AmpColors.Amber)
        }
        return
    }

    if (errorMessage != null && tracks.isEmpty()) {
        val retryFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos {}
            runCatching { retryFocus.requestFocus() }
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = album?.title ?: "Couldn't load album",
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
        return
    }

    val hasMultipleDiscs = remember(tracks) {
        tracks.mapNotNull { it.parentIndex }.distinct().size > 1
    }
    val totalMinutes = remember(tracks) {
        (tracks.sumOf { it.duration ?: 0L } / 60_000L).coerceAtLeast(1L)
    }
    val artistName = album?.parentTitle ?: tracks.firstOrNull()?.grandparentTitle ?: "Unknown Artist"
    val artistKey = album?.parentRatingKey ?: tracks.firstOrNull()?.grandparentRatingKey
    val qualityBadge = tracks.firstOrNull()?.audioQualityLabel?.takeIf { it.isNotBlank() }

    val playButtonFocus = remember { FocusRequester() }
    val firstTrackFocus = remember { FocusRequester() }
    val gatefoldGroupRequester = remember { FocusRequester() }
    val tracklistGroupRequester = remember { FocusRequester() }
    LaunchedEffect(albumRatingKey, tracks.isNotEmpty()) {
        if (tracks.isNotEmpty()) {
            withFrameNanos {}
            runCatching { playButtonFocus.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(primaryBg.copy(alpha = 0.42f), AmpColors.Obsidian),
                )
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            // Compact 540dp-safe Gatefold Column (fits cleanly above docked MiniPlayerBar)
            Column(
                modifier = Modifier
                    .width(276.dp)
                    .verticalScroll(rememberScrollState())
                    .focusRequester(gatefoldGroupRequester)
                    .focusProperties {
                        right = tracklistGroupRequester
                    }
                    .focusRestorer { playButtonFocus },
            ) {
                AmpPillButton(
                    label = "Back",
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    compact = true,
                    accentColor = accent,
                    onClick = onBack,
                )
                Spacer(Modifier.height(10.dp))
                Surface(
                    modifier = Modifier.size(168.dp),
                    shape = RoundedCornerShape(16.dp),
                    shadowElevation = 20.dp,
                    border = BorderStroke(1.dp, Color(0x38FFFFFF)),
                ) {
                    AsyncImage(
                        model = repository.buildThumbUrl(album?.bestThumb ?: tracks.firstOrNull()?.bestThumb, 420),
                        contentDescription = album?.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = album?.title ?: tracks.firstOrNull()?.parentTitle ?: "Album",
                    style = MaterialTheme.typography.titleLarge,
                    color = AmpColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))

                if (!artistKey.isNullOrBlank()) {
                    var artistFocused by remember { mutableStateOf(false) }
                    Surface(
                        modifier = Modifier
                            .onFocusChanged { artistFocused = it.isFocused }
                            .clickable { onOpenArtist(artistKey) },
                        shape = RoundedCornerShape(999.dp),
                        color = if (artistFocused) accent else accent.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, if (artistFocused) accent else accent.copy(alpha = 0.45f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = "View Artist",
                                tint = if (artistFocused) Color(0xFF121008) else accent,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = artistName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (artistFocused) Color(0xFF121008) else accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else {
                    Text(
                        text = artistName,
                        style = MaterialTheme.typography.titleMedium,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.height(4.dp))
                Text(
                    text = listOfNotNull(
                        album?.year?.toString(),
                        "${tracks.size} tracks",
                        "$totalMinutes min",
                    ).joinToString(" • "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AmpColors.TextSecondary,
                )
                if (qualityBadge != null) {
                    Text(
                        text = qualityBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = AmpColors.TextMuted,
                    )
                }

                Spacer(Modifier.height(10.dp))
                val labelName = album?.studio?.takeIf { it.isNotBlank() }
                val primaryGenre = album?.genres?.firstOrNull()?.tag?.takeIf { it.isNotBlank() }
                if (labelName != null || primaryGenre != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (primaryGenre != null) {
                            AmpPillButton(
                                label = primaryGenre,
                                compact = true,
                                accentColor = accent,
                                onClick = { onOpenTag("genre", primaryGenre, primaryGenre) },
                            )
                        }
                        if (labelName != null) {
                            AmpPillButton(
                                label = labelName,
                                compact = true,
                                accentColor = accent,
                                onClick = { onOpenTag("label", labelName, labelName) },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AmpPillButton(
                        label = "Play",
                        icon = Icons.Rounded.PlayArrow,
                        compact = true,
                        selected = true,
                        accentColor = accent,
                        modifier = Modifier.focusRequester(playButtonFocus),
                        onClick = { onPlayTracks(tracks, 0, false) },
                    )
                    AmpPillButton(
                        label = "Shuffle",
                        icon = Icons.Rounded.Shuffle,
                        compact = true,
                        accentColor = accent,
                        onClick = { onPlayTracks(tracks, 0, true) },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AmpPillButton(
                        label = "Play Next",
                        icon = Icons.Rounded.QueuePlayNext,
                        compact = true,
                        accentColor = accent,
                        onClick = { onPlayNext(tracks, album?.title) },
                    )
                    AmpPillButton(
                        label = "Queue",
                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        compact = true,
                        accentColor = accent,
                        onClick = { onAddToQueue(tracks, album?.title) },
                    )
                }
            }

            // Right Tracklist + Discovery Column
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(tracklistGroupRequester)
                    .focusProperties {
                        left = gatefoldGroupRequester
                    }
                    .focusRestorer { firstTrackFocus },
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                itemsIndexed(
                    items = tracks,
                    key = { idx, t -> "trk_${idx}_${t.resolvedRatingKey}_${t.title}" },
                ) { index, track ->
                    val disc = track.parentIndex ?: 1
                    val prevDisc = if (index > 0) (tracks[index - 1].parentIndex ?: 1) else -1
                    if (hasMultipleDiscs && disc != prevDisc) {
                        Text(
                            text = "DISC $disc",
                            style = MaterialTheme.typography.labelLarge,
                            color = accent,
                            modifier = Modifier.padding(top = if (index == 0) 0.dp else 10.dp, bottom = 4.dp, start = 14.dp),
                        )
                    }
                    TrackRow(
                        index = track.index ?: (index + 1),
                        track = track,
                        isActive = currentPlayingTrackKey == track.resolvedRatingKey,
                        isPlaying = isPlaying,
                        accentColor = accent,
                        modifier = if (index == 0) Modifier.focusRequester(firstTrackFocus) else Modifier,
                        onPlay = { onPlayTracks(tracks, index, false) },
                        onPlayNext = { onPlayNext(listOf(track), null) },
                        onAddToQueue = { onAddToQueue(listOf(track), null) },
                    )
                }

                if (moreByArtist.isNotEmpty()) {
                    item(key = "more_by_artist_section") {
                        Spacer(Modifier.height(18.dp))
                        Text(
                            text = "More by $artistName",
                            style = MaterialTheme.typography.titleLarge,
                            color = AmpColors.TextPrimary,
                        )
                        Spacer(Modifier.height(10.dp))
                        val moreFirstFocus = remember { FocusRequester() }
                        LazyRow(
                            modifier = Modifier.focusRestorer { moreFirstFocus },
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            itemsIndexed(
                                items = moreByArtist,
                                key = { idx, other -> "more_${idx}_${other.resolvedRatingKey}" },
                            ) { idx, other ->
                                AmpMediaCard(
                                    title = other.title,
                                    subtitle = other.year?.toString().orEmpty(),
                                    imageUrl = repository.buildThumbUrl(other.bestThumb, 260),
                                    cardWidth = 144.dp,
                                    accentColor = accent,
                                    badgeText = other.year?.toString(),
                                    modifier = if (idx == 0) Modifier.focusRequester(moreFirstFocus) else Modifier,
                                    onClick = { onOpenAlbum(other.resolvedRatingKey) },
                                    onQuickPlay = { onPlayAlbum(other.resolvedRatingKey) },
                                    onContextMenu = { onShowAlbumMenu(other) },
                                )
                            }
                        }
                    }
                }

                if (similarAlbums.isNotEmpty()) {
                    item(key = "similar_albums_section") {
                        Spacer(Modifier.height(18.dp))
                        Text(
                            text = "Sonically Similar Albums",
                            style = MaterialTheme.typography.titleLarge,
                            color = AmpColors.TextPrimary,
                        )
                        Spacer(Modifier.height(10.dp))
                        val simFirstFocus = remember { FocusRequester() }
                        LazyRow(
                            modifier = Modifier.focusRestorer { simFirstFocus },
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            itemsIndexed(
                                items = similarAlbums,
                                key = { idx, sim -> "sim_${idx}_${sim.resolvedRatingKey}" },
                            ) { idx, sim ->
                                AmpMediaCard(
                                    title = sim.title,
                                    subtitle = sim.parentTitle ?: sim.year?.toString().orEmpty(),
                                    imageUrl = repository.buildThumbUrl(sim.bestThumb, 260),
                                    cardWidth = 144.dp,
                                    accentColor = accent,
                                    badgeText = sim.year?.toString(),
                                    modifier = if (idx == 0) Modifier.focusRequester(simFirstFocus) else Modifier,
                                    onClick = { onOpenAlbum(sim.resolvedRatingKey) },
                                    onQuickPlay = { onPlayAlbum(sim.resolvedRatingKey) },
                                    onContextMenu = { onShowAlbumMenu(sim) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackRow(
    index: Int,
    track: PlexMetadata,
    isActive: Boolean,
    isPlaying: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
) {
    var rowFocused by remember { mutableStateOf(false) }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { rowFocused = it.isFocused }
                .clickable(onClick = onPlay),
            shape = RoundedCornerShape(12.dp),
            color = when {
                rowFocused -> AmpColors.SurfaceElevated
                isActive -> accentColor.copy(alpha = 0.14f)
                else -> Color.Transparent
            },
            border = when {
                rowFocused -> BorderStroke(1.5.dp, accentColor)
                isActive -> BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
                else -> null
            },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.width(32.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (isActive && isPlaying) {
                        MiniEqualizerBars(
                            isPlaying = true,
                            color = accentColor,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Text(
                            text = index.toString().padStart(2, '0'),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isActive || rowFocused) accentColor else AmpColors.TextMuted,
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isActive) accentColor else AmpColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!track.grandparentTitle.isNullOrBlank()) {
                        Text(
                            text = track.grandparentTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = AmpColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (track.starRating > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(end = 10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = accentColor.copy(alpha = 0.85f),
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = track.starRating.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            color = accentColor.copy(alpha = 0.85f),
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

        CompactQueueChip(
            icon = Icons.Rounded.QueuePlayNext,
            label = "Next",
            accentColor = accentColor,
            onClick = onPlayNext,
        )
        CompactQueueChip(
            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
            label = "Queue",
            accentColor = accentColor,
            onClick = onAddToQueue,
        )
    }
}

@Composable
private fun CompactQueueChip(
    icon: ImageVector,
    label: String,
    accentColor: Color,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (focused) accentColor else AmpColors.Surface,
        border = BorderStroke(1.dp, if (focused) accentColor else AmpColors.Divider),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (focused) Color(0xFF121008) else AmpColors.TextSecondary,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (focused) Color(0xFF121008) else AmpColors.TextSecondary,
            )
        }
    }
}
