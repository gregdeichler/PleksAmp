package com.amptv.plex.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.VideoLibrary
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.ArtistDetailBundle
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.components.MiniEqualizerBars
import com.amptv.plex.ui.components.formatDurationMs
import com.amptv.plex.ui.theme.AmpColors
import com.amptv.plex.ui.theme.PaletteCache
import kotlinx.coroutines.launch

private enum class DiscographySort(val label: String) {
    NEWEST("Newest"),
    OLDEST("Oldest"),
    AZ("A–Z"),
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ArtistDetailScreen(
    session: AmpSession,
    artistRatingKey: String,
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
    onPlayVideoExtras: (videos: List<PlexMetadata>, startIndex: Int, artistName: String) -> Unit = { _, _, _ -> },
) {
    val scope = rememberCoroutineScope()
    val sectionId = session.musicSectionId ?: return

    var bundle by remember { mutableStateOf<ArtistDetailBundle?>(null) }
    var sonicSimilarArtists by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var palette by remember { mutableStateOf(DynamicPalette()) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }
    var showAllTopTracks by remember { mutableStateOf(false) }
    var discographySort by remember { mutableStateOf(DiscographySort.NEWEST) }

    LaunchedEffect(artistRatingKey, retryTick) {
        loading = true
        errorMessage = null
        sonicSimilarArtists = emptyList()
        val result = runCatching { repository.getArtistDetailBundle(sectionId, artistRatingKey) }
        result.onSuccess { b ->
            bundle = b
            if (b.artist == null && b.albums.isEmpty() && b.topTracks.isEmpty()) {
                errorMessage = "No music found for this artist"
            } else {
                val artUrl = repository.buildThumbUrl(b.artist?.art ?: b.artist?.bestThumb, 480)
                if (artUrl != null) {
                    palette = paletteCache.getOrExtract(artUrl)
                }
            }
        }.onFailure { err ->
            errorMessage = err.message ?: "Unable to load artist"
        }
        loading = false
    }

    // Load sonic similar artists asynchronously only if related hubs were empty
    LaunchedEffect(artistRatingKey, bundle) {
        val current = bundle ?: return@LaunchedEffect
        if (current.similarArtists.isEmpty()) {
            sonicSimilarArtists = runCatching { repository.getSimilarArtistsSonic(artistRatingKey) }
                .getOrDefault(emptyList())
        }
    }

    val accent by animateColorAsState(palette.accent, tween(600), label = "artistAccent")
    val primaryGlow by animateColorAsState(palette.primary, tween(600), label = "artistGlow")

    if (loading) {
        Box(Modifier.fillMaxSize().focusable(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = AmpColors.Amber)
        }
        return
    }

    val data = bundle
    if (errorMessage != null || data == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = data?.artist?.title ?: "Couldn't load artist",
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

    val artist = data.artist
    val topTracks = data.topTracks
    val displayedTopTracks = remember(topTracks, showAllTopTracks) {
        topTracks.take(if (showAllTopTracks) 15 else 5)
    }
    val sortedAlbums = remember(data.albums, discographySort) {
        when (discographySort) {
            DiscographySort.NEWEST -> data.albums.sortedByDescending { it.year ?: 0 }
            DiscographySort.OLDEST -> data.albums.sortedBy { it.year ?: Int.MAX_VALUE }
            DiscographySort.AZ -> data.albums.sortedBy { it.title.lowercase() }
        }
    }
    val albumRows = remember(sortedAlbums) { sortedAlbums.chunked(4) }
    val similarList = remember(data.similarArtists, sonicSimilarArtists) {
        data.similarArtists.ifEmpty { sonicSimilarArtists }
    }

    val backButtonFocus = remember { FocusRequester() }
    val primaryFocus = remember { FocusRequester() }
    val selectedSortFocus = remember { FocusRequester() }
    LaunchedEffect(artistRatingKey, loading) {
        if (!loading) {
            withFrameNanos {}
            runCatching { primaryFocus.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(primaryGlow.copy(alpha = 0.35f), AmpColors.Obsidian, AmpColors.Obsidian)
                )
            ),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(key = "artist_hero") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(246.dp),
                ) {
                    val backdropUrl = repository.buildThumbUrl(artist?.art ?: artist?.bestThumb, 960)
                    if (backdropUrl != null) {
                        AsyncImage(
                            model = backdropUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color(0x9906070A),
                                        Color(0xCC06070A),
                                        AmpColors.Obsidian,
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 28.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        AmpPillButton(
                            label = "Back",
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            compact = true,
                            accentColor = accent,
                            modifier = Modifier
                                .focusRequester(backButtonFocus)
                                .focusProperties { down = primaryFocus },
                            onClick = onBack,
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            val portraitUrl = repository.buildThumbUrl(artist?.bestThumb, 280)
                            if (portraitUrl != null) {
                                Surface(
                                    modifier = Modifier.size(98.dp),
                                    shape = CircleShape,
                                    border = BorderStroke(2.dp, accent.copy(alpha = 0.8f)),
                                    shadowElevation = 18.dp,
                                ) {
                                    AsyncImage(
                                        model = portraitUrl,
                                        contentDescription = artist?.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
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
                                val metaLine = listOfNotNull(
                                    "${data.albums.size} ${if (data.albums.size == 1) "Album" else "Albums"}",
                                    artist?.genreSummary?.takeIf { it.isNotBlank() },
                                ).joinToString(" • ")
                                Text(
                                    text = metaLine,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!artist?.summary.isNullOrBlank()) {
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        text = artist?.summary.orEmpty(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = AmpColors.TextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AmpPillButton(
                                        label = "Play Top Tracks",
                                        icon = Icons.Rounded.PlayArrow,
                                        compact = true,
                                        selected = true,
                                        accentColor = accent,
                                        modifier = Modifier
                                            .focusRequester(primaryFocus)
                                            .focusProperties { up = backButtonFocus },
                                        onClick = {
                                            if (topTracks.isNotEmpty()) {
                                                onPlayTracks(topTracks, 0, false)
                                            } else {
                                                scope.launch {
                                                    val tracks = repository.getArtistAllTracks(sectionId, artistRatingKey)
                                                    if (tracks.isNotEmpty()) onPlayTracks(tracks, 0, false)
                                                }
                                            }
                                        },
                                    )
                                    AmpPillButton(
                                        label = "Shuffle Artist",
                                        icon = Icons.Rounded.Shuffle,
                                        compact = true,
                                        accentColor = accent,
                                        onClick = {
                                            scope.launch {
                                                val allTracks = repository.getArtistAllTracks(sectionId, artistRatingKey)
                                                    .ifEmpty { topTracks }
                                                if (allTracks.isNotEmpty()) onPlayTracks(allTracks, 0, true)
                                            }
                                        },
                                    )
                                    AmpPillButton(
                                        label = "Artist Radio",
                                        icon = Icons.Rounded.Radio,
                                        compact = true,
                                        accentColor = accent,
                                        onClick = {
                                            scope.launch {
                                                val seed = topTracks.firstOrNull()
                                                    ?: repository.getArtistAllTracks(sectionId, artistRatingKey).firstOrNull()
                                                if (seed != null) {
                                                    val radio = repository.getTrackRadioWithFallback(sectionId, seed)
                                                    val combined = (topTracks.take(5) + radio.tracks).distinctBy { it.resolvedRatingKey }
                                                    if (combined.isNotEmpty()) onPlayTracks(combined, 0, true)
                                                }
                                            }
                                        },
                                    )
                                    if (topTracks.isNotEmpty()) {
                                        AmpPillButton(
                                            label = "Play Next",
                                            icon = Icons.Rounded.QueuePlayNext,
                                            compact = true,
                                            accentColor = accent,
                                            onClick = { onPlayNext(topTracks.take(10), artist?.title) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (displayedTopTracks.isNotEmpty()) {
                item(key = "popular_tracks_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 28.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Popular Tracks",
                            style = MaterialTheme.typography.headlineMedium,
                            color = AmpColors.TextPrimary,
                        )
                        if (topTracks.size > 5) {
                            AmpPillButton(
                                label = if (showAllTopTracks) "Show More (${topTracks.size.coerceAtMost(15)})" else "Show Top 5",
                                compact = true,
                                accentColor = accent,
                                onClick = { showAllTopTracks = !showAllTopTracks },
                            )
                        }
                    }
                }

                itemsIndexed(
                    items = displayedTopTracks,
                    key = { idx, tr -> "top_trk_${idx}_${tr.resolvedRatingKey}" },
                ) { idx, track ->
                    Box(Modifier.padding(horizontal = 28.dp)) {
                        ArtistTrackRow(
                            index = idx + 1,
                            track = track,
                            thumbUrl = repository.buildThumbUrl(track.bestThumb, 120),
                            isActive = currentPlayingTrackKey == track.resolvedRatingKey,
                            isPlaying = isPlaying,
                            accentColor = accent,
                            onPlay = { onPlayTracks(topTracks, idx, false) },
                            onPlayNext = { onPlayNext(listOf(track), null) },
                            onAddToQueue = { onAddToQueue(listOf(track), null) },
                        )
                    }
                }
            }

            if (data.musicVideos.isNotEmpty()) {
                item(key = "artist_videos_section") {
                    Column {
                        Row(
                            modifier = Modifier.padding(horizontal = 28.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VideoLibrary,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "Music Videos & Concerts (${data.musicVideos.size})",
                                style = MaterialTheme.typography.headlineMedium,
                                color = AmpColors.TextPrimary,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        LazyRow(
                            modifier = Modifier.focusRestorer().focusGroup(),
                            contentPadding = PaddingValues(horizontal = 28.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            itemsIndexed(
                                items = data.musicVideos,
                                key = { idx, vid -> "vid_${idx}_${vid.resolvedRatingKey}" },
                            ) { idx, video ->
                                var focused by remember { mutableStateOf(false) }
                                Surface(
                                    modifier = Modifier
                                        .width(240.dp)
                                        .onFocusChanged { focused = it.isFocused }
                                        .clickable {
                                            onPlayVideoExtras(data.musicVideos, idx, artist?.title ?: "Artist")
                                        },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (focused) AmpColors.SurfaceElevated else AmpColors.Surface,
                                    border = BorderStroke(
                                        if (focused) 2.dp else 1.dp,
                                        if (focused) accent else AmpColors.Divider,
                                    ),
                                ) {
                                    Column {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(135.dp),
                                        ) {
                                            AsyncImage(
                                                model = repository.buildThumbUrl(video.bestThumb ?: video.art, 320),
                                                contentDescription = video.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)),
                                            )
                                            Surface(
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(8.dp),
                                                shape = RoundedCornerShape(6.dp),
                                                color = Color(0xCC06070A),
                                            ) {
                                                Text(
                                                    text = formatDurationMs(video.duration ?: 0L),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color.White,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                )
                                            }
                                        }
                                        Text(
                                            text = video.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (focused) accent else AmpColors.TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (sortedAlbums.isNotEmpty()) {
                item(key = "discography_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Discography (${sortedAlbums.size})",
                            style = MaterialTheme.typography.headlineMedium,
                            color = AmpColors.TextPrimary,
                        )
                        // Left-aligned sort bar so vertical D-pad hits it effortlessly from Popular Tracks or Album #1
                        Row(
                            modifier = Modifier.focusRestorer { selectedSortFocus }.focusGroup(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DiscographySort.entries.forEach { option ->
                                val isSel = discographySort == option
                                AmpPillButton(
                                    label = option.label,
                                    compact = true,
                                    selected = isSel,
                                    accentColor = accent,
                                    modifier = if (isSel) Modifier.focusRequester(selectedSortFocus) else Modifier,
                                    onClick = { discographySort = option },
                                )
                            }
                        }
                    }
                }

                itemsIndexed(
                    items = albumRows,
                    key = { rowIdx, row -> "disc_row_${discographySort.name}_${rowIdx}_${row.firstOrNull()?.resolvedRatingKey}" },
                ) { _, rowAlbums ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRestorer()
                            .focusGroup()
                            .padding(horizontal = 28.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        rowAlbums.forEach { album ->
                            AmpMediaCard(
                                title = album.title,
                                subtitle = listOfNotNull(
                                    album.year?.toString(),
                                    album.leafCount?.let { "$it tracks" },
                                ).joinToString(" • "),
                                imageUrl = repository.buildThumbUrl(album.bestThumb, 260),
                                cardWidth = 178.dp,
                                accentColor = accent,
                                badgeText = album.year?.toString(),
                                onClick = { onOpenAlbum(album.resolvedRatingKey) },
                                onQuickPlay = { onPlayAlbum(album.resolvedRatingKey) },
                                onContextMenu = { onShowAlbumMenu(album) },
                            )
                        }
                    }
                }
            }

            if (similarList.isNotEmpty()) {
                item(key = "similar_artists_section") {
                    Column {
                        Text(
                            text = "Fans Also Like",
                            style = MaterialTheme.typography.headlineMedium,
                            color = AmpColors.TextPrimary,
                            modifier = Modifier.padding(horizontal = 28.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        LazyRow(
                            modifier = Modifier.focusRestorer().focusGroup(),
                            contentPadding = PaddingValues(horizontal = 28.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            itemsIndexed(
                                items = similarList,
                                key = { idx, sim -> "sim_art_${idx}_${sim.resolvedRatingKey}" },
                            ) { _, sim ->
                                AmpMediaCard(
                                    title = sim.title,
                                    subtitle = sim.genreSummary.ifBlank { "Artist" },
                                    imageUrl = repository.buildThumbUrl(sim.bestThumb, 240),
                                    cardWidth = 148.dp,
                                    circularImage = true,
                                    accentColor = accent,
                                    onClick = { onOpenArtist(sim.resolvedRatingKey) },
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
private fun ArtistTrackRow(
    index: Int,
    track: PlexMetadata,
    thumbUrl: String?,
    isActive: Boolean,
    isPlaying: Boolean,
    accentColor: Color,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
) {
    var rowFocused by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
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
                else -> AmpColors.Surface.copy(alpha = 0.55f)
            },
            border = when {
                rowFocused -> BorderStroke(1.5.dp, accentColor)
                isActive -> BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
                else -> BorderStroke(1.dp, AmpColors.DividerSubtle)
            },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.width(28.dp),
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
                if (thumbUrl != null) {
                    AsyncImage(
                        model = thumbUrl,
                        contentDescription = track.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(6.dp)),
                    )
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isActive) accentColor else AmpColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!track.parentTitle.isNullOrBlank()) {
                        Text(
                            text = track.parentTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = AmpColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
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

        ArtistTrackChip(
            icon = Icons.Rounded.QueuePlayNext,
            label = "Next",
            accentColor = accentColor,
            onClick = onPlayNext,
        )
        ArtistTrackChip(
            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
            label = "Queue",
            accentColor = accentColor,
            onClick = onAddToQueue,
        )
    }
}

@Composable
private fun ArtistTrackChip(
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
