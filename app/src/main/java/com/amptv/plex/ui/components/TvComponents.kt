package com.amptv.plex.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.ui.theme.AmpColors

enum class NavTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home),
    ARTISTS("Artists", Icons.Rounded.Person),
    ALBUMS("Albums", Icons.Rounded.Album),
    LIBRARY("Library", Icons.Rounded.LibraryMusic),
    RADIO("Radio", Icons.Rounded.Radio),
    SEARCH("Search", Icons.Rounded.Search),
    NOW_PLAYING("Playing", Icons.Rounded.GraphicEq),
    SETTINGS("Settings", Icons.Rounded.Settings),
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AmpNavRail(
    selectedTab: NavTab,
    hasActiveTrack: Boolean,
    isPlaying: Boolean,
    showUpdateDot: Boolean = false,
    accentColor: Color = AmpColors.Amber,
    navFocusRequester: FocusRequester = remember { FocusRequester() },
    contentFocusRequester: FocusRequester? = null,
    onSelectTab: (NavTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .width(80.dp)
            .fillMaxHeight()
            .background(
                Brush.horizontalGradient(
                    colors = listOf(Color(0xFF050608), Color(0xEB0A0C12))
                )
            ),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 10.dp, horizontal = 8.dp)
                .focusProperties {
                    exit = { dir ->
                        if (dir == FocusDirection.Right && contentFocusRequester != null) {
                            contentFocusRequester
                        } else {
                            FocusRequester.Default
                        }
                    }
                }
                .focusGroup(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = "PleksAmp",
                    tint = accentColor,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.height(4.dp))

            NavTab.entries.forEach { tab ->
                if (tab == NavTab.NOW_PLAYING && !hasActiveTrack) return@forEach
                val isSelected = tab == selectedTab
                var isFocused by remember { mutableStateOf(false) }
                val scale by animateFloatAsState(
                    targetValue = if (isFocused) 1.07f else 1f,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
                    label = "navScale",
                )
                val bgColor = when {
                    isFocused -> accentColor
                    isSelected -> AmpColors.SurfaceElevated
                    else -> Color.Transparent
                }
                val fgColor = when {
                    isFocused -> Color(0xFF100E08)
                    isSelected -> accentColor
                    tab == NavTab.NOW_PLAYING && isPlaying -> AmpColors.AmberSoft
                    else -> AmpColors.TextSecondary
                }

                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (isSelected && !isFocused) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(22.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(accentColor),
                        )
                    }
                    Surface(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .then(if (isSelected) Modifier.focusRequester(navFocusRequester) else Modifier)
                            .size(width = 58.dp, height = 44.dp)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                            .onFocusChanged { isFocused = it.isFocused }
                            .clickable { onSelectTab(tab) },
                        shape = RoundedCornerShape(12.dp),
                        color = bgColor,
                        border = null,
                        shadowElevation = if (isFocused) 10.dp else 0.dp,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            if (tab == NavTab.NOW_PLAYING && isPlaying && !isFocused) {
                                MiniEqualizerBars(
                                    isPlaying = true,
                                    color = fgColor,
                                    modifier = Modifier.size(18.dp),
                                )
                            } else {
                                Box {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = tab.label,
                                        tint = fgColor,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    if (tab == NavTab.SETTINGS && showUpdateDot) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(accentColor),
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(1.dp))
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = fgColor,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(AmpColors.DividerSubtle),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AmpMediaCard(
    title: String,
    subtitle: String,
    imageUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp = 166.dp,
    circularImage: Boolean = false,
    accentColor: Color = AmpColors.Amber,
    badgeText: String? = null,
    onQuickPlay: (() -> Unit)? = null,
    onContextMenu: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.06f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "cardScale",
    )
    val shape = if (circularImage) CircleShape else RoundedCornerShape(14.dp)

    val imageRequest = remember(imageUrl) {
        imageUrl?.let {
            ImageRequest.Builder(context)
                .data(it)
                .crossfade(180)
                .build()
        }
    }

    Column(
        modifier = modifier
            .width(cardWidth)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { isFocused = it.isFocused }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    when (ev.key) {
                        Key.MediaPlay, Key.MediaPlayPause -> {
                            if (onQuickPlay != null) {
                                onQuickPlay()
                                true
                            } else false
                        }
                        Key.Menu -> {
                            if (onContextMenu != null) {
                                onContextMenu()
                                true
                            } else false
                        }
                        else -> false
                    }
                } else false
            }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onContextMenu,
            ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            shape = shape,
            color = AmpColors.SurfaceElevated,
            border = if (isFocused) {
                BorderStroke(2.5.dp, accentColor)
            } else {
                BorderStroke(1.dp, AmpColors.DividerSubtle)
            },
            shadowElevation = if (isFocused) 14.dp else 2.dp,
        ) {
            Box(Modifier.fillMaxSize()) {
                if (imageRequest != null) {
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(shape),
                    )
                } else {
                    val initials = remember(title) {
                        title.trim()
                            .split(Regex("\\s+"))
                            .filter { it.isNotBlank() }
                            .take(2)
                            .joinToString("") { it.first().uppercaseChar().toString() }
                            .ifBlank { "♪" }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(Color(0xFF1F2638), Color(0xFF0E121B))
                                )
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = initials,
                            style = MaterialTheme.typography.headlineLarge,
                            color = accentColor.copy(alpha = 0.72f),
                        )
                    }
                }

                if (!badgeText.isNullOrBlank() && !circularImage) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xBA08090D),
                        border = BorderStroke(0.5.dp, AmpColors.Divider),
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = AmpColors.TextPrimary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }

                if (isFocused && onQuickPlay != null) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .size(30.dp),
                        shape = CircleShape,
                        color = accentColor,
                        shadowElevation = 6.dp,
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Quick Play",
                                tint = Color(0xFF100E08),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
            color = if (isFocused) AmpColors.TextPrimary else AmpColors.TextPrimary.copy(alpha = 0.92f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isFocused) accentColor else AmpColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun AmpPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean = false,
    compact: Boolean = false,
    accentColor: Color = AmpColors.Amber,
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 460f),
        label = "pillScale",
    )

    val bgColor = when {
        isFocused -> accentColor
        selected -> accentColor.copy(alpha = 0.22f)
        else -> AmpColors.SurfaceElevated
    }
    val contentColor = when {
        isFocused -> Color(0xFF121008)
        selected -> accentColor
        else -> AmpColors.TextPrimary
    }

    Surface(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
        border = if (isFocused) null else BorderStroke(1.dp, AmpColors.Divider),
        shadowElevation = if (isFocused) 8.dp else 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 11.dp else 14.dp,
                vertical = if (compact) 7.dp else 8.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(if (compact) 15.dp else 17.dp),
                )
            }
            Text(
                text = label,
                style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                color = contentColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
fun MiniEqualizerBars(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "miniEq")
    val p1 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse),
        label = "eq1",
    )
    val p2 by transition.animateFloat(
        initialValue = 0.90f,
        targetValue = 0.22f,
        animationSpec = infiniteRepeatable(tween(560, easing = LinearEasing), RepeatMode.Reverse),
        label = "eq2",
    )
    val p3 by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(tween(490, easing = LinearEasing), RepeatMode.Reverse),
        label = "eq3",
    )

    Canvas(modifier = modifier) {
        val barW = (size.width * 0.22f).coerceAtLeast(2f)
        val gap = (size.width - barW * 3f) / 2f
        val heights = if (isPlaying) floatArrayOf(p1, p2, p3) else floatArrayOf(0.32f, 0.55f, 0.28f)
        for (i in 0..2) {
            val h = (size.height * heights[i]).coerceAtLeast(3f)
            val x = i * (barW + gap)
            drawRoundRect(
                color = color,
                topLeft = Offset(x, size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}

@Composable
fun AmpAlphabetRibbon(
    letters: List<Pair<String, String>>,
    selectedCharKey: String?,
    accentColor: Color = AmpColors.Amber,
    onSelectAll: () -> Unit,
    onSelectLetter: (label: String, charKey: String) -> Unit,
) {
    if (letters.size <= 1) return
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(vertical = 2.dp),
    ) {
        item(key = "letter_all") {
            AmpPillButton(
                label = "All",
                compact = true,
                selected = selectedCharKey == null,
                accentColor = accentColor,
                onClick = onSelectAll,
            )
        }
        itemsIndexed(
            items = letters,
            key = { idx, pair -> "letter_${idx}_${pair.second}" },
        ) { _, (label, charKey) ->
            AmpPillButton(
                label = label,
                compact = true,
                selected = selectedCharKey == charKey,
                accentColor = accentColor,
                onClick = {
                    if (selectedCharKey == charKey) onSelectAll() else onSelectLetter(label, charKey)
                },
            )
        }
    }
}

sealed interface QuickActionTarget {
    data class Track(val track: PlexMetadata) : QuickActionTarget
    data class Album(val album: PlexMetadata) : QuickActionTarget
    data class Artist(val artist: PlexMetadata) : QuickActionTarget
}

@Composable
fun QuickActionDialog(
    target: QuickActionTarget,
    accentColor: Color,
    onDismiss: () -> Unit,
    onPlayTrackNow: (PlexMetadata) -> Unit,
    onPlayTrackNext: (PlexMetadata) -> Unit,
    onAddTrackToQueue: (PlexMetadata) -> Unit,
    onStartTrackRadio: (PlexMetadata) -> Unit,
    onPlayAlbum: (String, Boolean) -> Unit,
    onQueueAlbumNext: (String, String?) -> Unit,
    onAddAlbumToQueue: (String, String?) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onPlayArtistTop: (String) -> Unit,
    onShuffleArtist: (String) -> Unit,
    onStartArtistRadio: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onAddTrackToPlaylist: (PlexMetadata) -> Unit = {},
    onAddAlbumToPlaylist: (String, String?) -> Unit = { _, _ -> },
    onAddToSonicAdventure: (PlexMetadata) -> Unit = {},
    onStartArtistMix: (PlexMetadata) -> Unit = {},
) {
    val primaryFocus = remember { FocusRequester() }
    LaunchedEffect(target) {
        runCatching { primaryFocus.requestFocus() }
    }

    val title: String
    val subtitle: String
    when (target) {
        is QuickActionTarget.Track -> {
            title = target.track.title
            subtitle = listOfNotNull(target.track.grandparentTitle, target.track.parentTitle).joinToString(" • ")
        }
        is QuickActionTarget.Album -> {
            title = target.album.title
            subtitle = listOfNotNull(target.album.parentTitle, target.album.year?.toString()).joinToString(" • ")
        }
        is QuickActionTarget.Artist -> {
            title = target.artist.title
            subtitle = target.artist.genreSummary.ifBlank { "Artist" }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xC8040508)),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = AmpColors.SurfaceElevated,
                border = BorderStroke(1.5.dp, accentColor.copy(alpha = 0.72f)),
                shadowElevation = 28.dp,
            ) {
                Column(
                    modifier = Modifier.padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = AmpColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(22.dp))

                    when (target) {
                        is QuickActionTarget.Track -> {
                            val track = target.track
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                AmpPillButton(
                                    label = "Play Now",
                                    icon = Icons.Rounded.PlayArrow,
                                    selected = true,
                                    accentColor = accentColor,
                                    modifier = Modifier.focusRequester(primaryFocus),
                                    onClick = { onDismiss(); onPlayTrackNow(track) },
                                )
                                AmpPillButton(
                                    label = "Play Next",
                                    icon = Icons.Rounded.QueuePlayNext,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onPlayTrackNext(track) },
                                )
                                AmpPillButton(
                                    label = "Add to Queue",
                                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onAddTrackToQueue(track) },
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                AmpPillButton(
                                    label = "Track Radio",
                                    icon = Icons.Rounded.Radio,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onStartTrackRadio(track) },
                                )
                                AmpPillButton(
                                    label = "Add Playlist",
                                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onAddTrackToPlaylist(track) },
                                )
                                AmpPillButton(
                                    label = "Sonic Path",
                                    icon = Icons.Rounded.Radio,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onAddToSonicAdventure(track) },
                                )
                                if (!track.parentRatingKey.isNullOrBlank()) {
                                    AmpPillButton(
                                        label = "View Album",
                                        icon = Icons.Rounded.Album,
                                        accentColor = accentColor,
                                        onClick = { onDismiss(); onOpenAlbum(track.parentRatingKey) },
                                    )
                                }
                                if (!track.grandparentRatingKey.isNullOrBlank()) {
                                    AmpPillButton(
                                        label = "View Artist",
                                        icon = Icons.Rounded.Person,
                                        accentColor = accentColor,
                                        onClick = { onDismiss(); onOpenArtist(track.grandparentRatingKey) },
                                    )
                                }
                                AmpPillButton(
                                    label = "Cancel",
                                    icon = Icons.Rounded.Close,
                                    accentColor = accentColor,
                                    onClick = onDismiss,
                                )
                            }
                        }

                        is QuickActionTarget.Album -> {
                            val album = target.album
                            val key = album.resolvedRatingKey
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                AmpPillButton(
                                    label = "Play Album",
                                    icon = Icons.Rounded.PlayArrow,
                                    selected = true,
                                    accentColor = accentColor,
                                    modifier = Modifier.focusRequester(primaryFocus),
                                    onClick = { onDismiss(); onPlayAlbum(key, false) },
                                )
                                AmpPillButton(
                                    label = "Shuffle Album",
                                    icon = Icons.Rounded.Shuffle,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onPlayAlbum(key, true) },
                                )
                                AmpPillButton(
                                    label = "Play Next",
                                    icon = Icons.Rounded.QueuePlayNext,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onQueueAlbumNext(key, album.title) },
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                AmpPillButton(
                                    label = "Add to Queue",
                                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onAddAlbumToQueue(key, album.title) },
                                )
                                AmpPillButton(
                                    label = "Add Playlist",
                                    icon = Icons.Rounded.Album,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onAddAlbumToPlaylist(key, album.title) },
                                )
                                AmpPillButton(
                                    label = "View Album",
                                    icon = Icons.Rounded.Album,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onOpenAlbum(key) },
                                )
                                if (!album.parentRatingKey.isNullOrBlank()) {
                                    AmpPillButton(
                                        label = "View Artist",
                                        icon = Icons.Rounded.Person,
                                        accentColor = accentColor,
                                        onClick = { onDismiss(); onOpenArtist(album.parentRatingKey) },
                                    )
                                }
                                AmpPillButton(
                                    label = "Cancel",
                                    icon = Icons.Rounded.Close,
                                    accentColor = accentColor,
                                    onClick = onDismiss,
                                )
                            }
                        }

                        is QuickActionTarget.Artist -> {
                            val artist = target.artist
                            val key = artist.resolvedRatingKey
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                AmpPillButton(
                                    label = "Play Top Tracks",
                                    icon = Icons.Rounded.PlayArrow,
                                    selected = true,
                                    accentColor = accentColor,
                                    modifier = Modifier.focusRequester(primaryFocus),
                                    onClick = { onDismiss(); onPlayArtistTop(key) },
                                )
                                AmpPillButton(
                                    label = "Shuffle Artist",
                                    icon = Icons.Rounded.Shuffle,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onShuffleArtist(key) },
                                )
                                AmpPillButton(
                                    label = "Artist Radio",
                                    icon = Icons.Rounded.Radio,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onStartArtistRadio(key) },
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                AmpPillButton(
                                    label = "Sonic Path",
                                    icon = Icons.Rounded.Radio,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onAddToSonicAdventure(artist) },
                                )
                                AmpPillButton(
                                    label = "Artist Mix",
                                    icon = Icons.Rounded.Shuffle,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onStartArtistMix(artist) },
                                )
                                AmpPillButton(
                                    label = "View Artist",
                                    icon = Icons.Rounded.Person,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onOpenArtist(key) },
                                )
                                AmpPillButton(
                                    label = "Cancel",
                                    icon = Icons.Rounded.Close,
                                    accentColor = accentColor,
                                    onClick = onDismiss,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}
