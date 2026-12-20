package com.amptv.plex.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.amptv.plex.BuildConfig
import com.amptv.plex.audio.DynamicPalette
import com.amptv.plex.audio.SavedSessionSummary
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.plex.PlexHub
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.tv.TvChannelPublisher
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.components.HomeSkeletonStage
import com.amptv.plex.ui.components.ampFocusHalo
import com.amptv.plex.ui.components.formatDurationMs
import com.amptv.plex.ui.theme.AmpColors
import com.amptv.plex.ui.theme.PaletteCache
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun HomeScreen(
    session: AmpSession,
    repository: PlexRepository,
    paletteCache: PaletteCache,
    savedSession: SavedSessionSummary? = null,
    hasActivePlayback: Boolean = false,
    updateReadyVersion: String? = null,
    onSwitchLibraryServer: () -> Unit = {},
    onOpenUpdates: () -> Unit = {},
    onResumeSession: () -> Unit = {},
    onOpenItem: (PlexMetadata) -> Unit,
    onPlayAlbum: (String, Boolean) -> Unit,
    onOpenArtist: (String) -> Unit,
    onQuickPlayItem: (PlexMetadata) -> Unit,
    onShowItemMenu: (PlexMetadata) -> Unit,
) {
    val context = LocalContext.current
    val sectionId = session.musicSectionId ?: return
    var hubs by remember { mutableStateOf<List<PlexHub>>(emptyList()) }
    var smartShelves by remember { mutableStateOf<List<PlexHub>>(emptyList()) }
    var cachedRecent by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var spotlightPalette by remember { mutableStateOf(DynamicPalette()) }
    var loading by remember { mutableStateOf(true) }
    var retryTick by remember { mutableIntStateOf(0) }
    val recentVersion by repository.recentlyPlayedVersion.collectAsState()

    LaunchedEffect(sectionId, retryTick, recentVersion) {
        loading = hubs.isEmpty()
        cachedRecent = runCatching { repository.getCachedRecentAlbums() }.getOrDefault(emptyList())
        coroutineScope {
            val hubsDeferred = async {
                runCatching {
                    repository.getHomeHubs(sectionId, forceRefresh = recentVersion > 0)
                }.getOrDefault(emptyList())
            }
            val smartDeferred = async {
                runCatching {
                    repository.getSmartShelves(sectionId, forceRefresh = recentVersion > 0)
                }.getOrDefault(emptyList())
            }
            val liveHubs = hubsDeferred.await()
            val liveShelves = smartDeferred.await()
            if (liveHubs.isNotEmpty()) {
                hubs = liveHubs
            }
            if (liveShelves.isNotEmpty()) {
                smartShelves = liveShelves
            }
            val channelItems = (liveHubs.take(3) + liveShelves).flatMap { it.items }
            if (channelItems.isNotEmpty()) {
                TvChannelPublisher.publishListenNextChannel(context, repository, channelItems)
            }
        }
        loading = false
    }

    val displayHubs = remember(hubs, smartShelves, cachedRecent) {
        val base = if (hubs.isNotEmpty()) {
            hubs
        } else if (cachedRecent.isNotEmpty()) {
            listOf(PlexHub(hubIdentifier = "cached", title = "Recently Added", metadata = cachedRecent))
        } else {
            emptyList()
        }
        if (smartShelves.isEmpty()) base
        else {
            val head = base.take(2)
            val tail = base.drop(2)
            head + smartShelves + tail
        }
    }

    val spotlightAlbum = remember(displayHubs) {
        displayHubs.flatMap { it.items }.firstOrNull { it.type == "album" && it.resolvedRatingKey.isNotBlank() }
    }

    LaunchedEffect(spotlightAlbum?.resolvedRatingKey) {
        val url = spotlightAlbum?.let { repository.buildThumbUrl(it.bestThumb, 360) }
        if (url != null) {
            spotlightPalette = paletteCache.getOrExtract(url)
        }
    }

    val accent by animateColorAsState(spotlightPalette.accent, tween(700), label = "homeAccent")
    val glowPrimary by animateColorAsState(spotlightPalette.primary, tween(700), label = "homeGlow")
    val retryFocus = remember { FocusRequester() }
    val headerFocus = remember { FocusRequester() }
    val resumeFocus = remember { FocusRequester() }
    val spotlightPlayFocus = remember { FocusRequester() }
    val hasResume = savedSession != null && !hasActivePlayback

    val homeStateKey = when {
        loading && displayHubs.isEmpty() -> "loading"
        !loading && displayHubs.isEmpty() -> "error"
        else -> "content"
    }

    LaunchedEffect(homeStateKey) {
        if (homeStateKey == "error") {
            withFrameNanos {}
            runCatching { retryFocus.requestFocus() }
        }
    }

    Crossfade(targetState = homeStateKey, animationSpec = tween(260), label = "homeCrossfade") { state ->
    when (state) {
    "loading" -> {
        HomeSkeletonStage(accentColor = accent)
    }
    "error" -> {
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
                    modifier = Modifier.focusRequester(retryFocus),
                    onClick = { retryTick++ },
                )
            }
        }
    }
    else -> {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(glowPrimary.copy(alpha = 0.28f), AmpColors.Obsidian, AmpColors.Obsidian)
                )
            ),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 26.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(26.dp),
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 36.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "PleksAmp",
                            style = MaterialTheme.typography.displaySmall,
                            color = AmpColors.TextPrimary,
                        )
                        AmpPillButton(
                            label = "${session.musicSectionTitle ?: "Music"} • ${session.serverName ?: "Plex"} • ${if (session.isLocalConnection) "LAN" else "Remote"} ▾",
                            icon = Icons.Rounded.LibraryMusic,
                            compact = true,
                            accentColor = accent,
                            modifier = Modifier
                                .focusRequester(headerFocus)
                                .focusProperties {
                                    if (hasResume) down = resumeFocus
                                    else if (spotlightAlbum != null) down = spotlightPlayFocus
                                },
                            onClick = onSwitchLibraryServer,
                        )
                    }
                    if (!updateReadyVersion.isNullOrBlank()) {
                        AmpPillButton(
                            label = "Update $updateReadyVersion Ready",
                            icon = Icons.Rounded.SystemUpdate,
                            compact = true,
                            selected = true,
                            accentColor = accent,
                            onClick = onOpenUpdates,
                        )
                    }
                }
            }

            if (hasResume && savedSession != null) {
                item(key = "resume_listening_${savedSession.trackTitle}") {
                    var resumeFocused by remember { mutableStateOf(false) }
                    // Entire full-width banner is a single focusable so vertical D-pad never skips it!
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 36.dp)
                            .focusRequester(resumeFocus)
                            .focusProperties {
                                up = headerFocus
                                if (spotlightAlbum != null) down = spotlightPlayFocus
                            }
                            .ampFocusHalo(focused = resumeFocused, accentColor = accent, cornerRadius = 18.dp)
                            .onFocusChanged { resumeFocused = it.isFocused }
                            .clickable(onClick = onResumeSession),
                        shape = RoundedCornerShape(18.dp),
                        color = if (resumeFocused) accent.copy(alpha = 0.16f) else AmpColors.SurfaceElevated,
                        border = if (resumeFocused) null else BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                        shadowElevation = 12.dp,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            AsyncImage(
                                model = savedSession.artworkUrl,
                                contentDescription = savedSession.trackTitle,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "RESUME LISTENING  •  ${savedSession.trackCount} TRACKS SAVED",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accent,
                                )
                                Text(
                                    text = savedSession.trackTitle,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = AmpColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = buildString {
                                        append(savedSession.artistName)
                                        if (savedSession.albumTitle.isNotBlank()) append(" • ${savedSession.albumTitle}")
                                        if (savedSession.positionMs > 0L) {
                                            append(" • ${formatDurationMs(savedSession.positionMs)} / ${formatDurationMs(savedSession.durationMs)}")
                                        }
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AmpColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (resumeFocused) accent else accent.copy(alpha = 0.22f),
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
                            ) {
                                Text(
                                    text = "Resume",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (resumeFocused) Color(0xFF121008) else accent,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (spotlightAlbum != null) {
                item(key = "spotlight_${spotlightAlbum.resolvedRatingKey}") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 36.dp)
                            .height(212.dp),
                        shape = RoundedCornerShape(22.dp),
                        color = AmpColors.Surface,
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                        shadowElevation = 18.dp,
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
                                            colors = listOf(Color(0xF207090E), Color(0xD407090E), Color(0x5507090E))
                                        )
                                    )
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(24.dp),
                            ) {
                                // Album art with subtle vinyl peek
                                Box(
                                    modifier = Modifier.size(width = 188.dp, height = 158.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Surface(
                                        modifier = Modifier
                                            .offset(x = 34.dp)
                                            .size(148.dp),
                                        shape = CircleShape,
                                        color = Color(0xFF0E1016),
                                        border = BorderStroke(1.dp, Color(0x33FFFFFF)),
                                    ) {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            Surface(
                                                modifier = Modifier.size(46.dp),
                                                shape = CircleShape,
                                                color = accent.copy(alpha = 0.78f),
                                            ) {}
                                        }
                                    }
                                    AsyncImage(
                                        model = repository.buildThumbUrl(spotlightAlbum.bestThumb, 420),
                                        contentDescription = spotlightAlbum.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(156.dp)
                                            .clip(RoundedCornerShape(14.dp)),
                                    )
                                }

                                Column(Modifier.weight(1f)) {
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
                                        color = accent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(16.dp))
                                    Row(
                                        modifier = Modifier.focusRestorer { spotlightPlayFocus },
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        AmpPillButton(
                                            label = "Play Album",
                                            icon = Icons.Rounded.PlayArrow,
                                            selected = true,
                                            accentColor = accent,
                                            modifier = Modifier
                                                .focusRequester(spotlightPlayFocus)
                                                .focusProperties {
                                                    up = if (hasResume) resumeFocus else headerFocus
                                                },
                                            onClick = { onPlayAlbum(spotlightAlbum.resolvedRatingKey, false) },
                                        )
                                        AmpPillButton(
                                            label = "Shuffle",
                                            icon = Icons.Rounded.Shuffle,
                                            accentColor = accent,
                                            onClick = { onPlayAlbum(spotlightAlbum.resolvedRatingKey, true) },
                                        )
                                        AmpPillButton(
                                            label = "Open Album",
                                            icon = Icons.Rounded.Album,
                                            accentColor = accent,
                                            onClick = { onOpenItem(spotlightAlbum) },
                                        )
                                        if (!spotlightAlbum.parentRatingKey.isNullOrBlank()) {
                                            AmpPillButton(
                                                label = "View Artist",
                                                icon = Icons.Rounded.Person,
                                                accentColor = accent,
                                                onClick = { onOpenArtist(spotlightAlbum.parentRatingKey) },
                                            )
                                        }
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
                    val firstCardFocus = remember { FocusRequester() }
                    LazyRow(
                        modifier = Modifier.focusRestorer { firstCardFocus },
                        contentPadding = PaddingValues(horizontal = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        itemsIndexed(
                            items = hub.items,
                            key = { itemIdx, item -> "h${hubIdx}_i${itemIdx}_${item.resolvedRatingKey}_${item.title}" },
                        ) { itemIdx, item ->
                            val supportsMenu = item.type in setOf("album", "artist", "track") || item.isPlayableTrack
                            AmpMediaCard(
                                title = item.title,
                                subtitle = item.parentTitle ?: item.grandparentTitle ?: item.year?.toString().orEmpty(),
                                imageUrl = repository.buildThumbUrl(item.bestThumb, 240),
                                circularImage = item.type == "artist",
                                accentColor = accent,
                                badgeText = if (item.type == "album") item.year?.toString() else null,
                                modifier = if (itemIdx == 0) Modifier.focusRequester(firstCardFocus) else Modifier,
                                onClick = { onOpenItem(item) },
                                onQuickPlay = if (supportsMenu) ({ onQuickPlayItem(item) }) else null,
                                onContextMenu = if (supportsMenu) ({ onShowItemMenu(item) }) else null,
                            )
                        }
                    }
                }
            }
        }
    }
    }
    }
    }
}
