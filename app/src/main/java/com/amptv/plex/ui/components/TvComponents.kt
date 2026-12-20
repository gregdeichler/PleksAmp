package com.amptv.plex.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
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
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.amptv.plex.audio.AudioSpectrumBus
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.delay
import kotlin.math.exp
import kotlin.math.sin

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

/**
 * 3-tier luminous accent focus bloom + crisp rim + top-edge glass bevel.
 * Zero BlurMaskFilter, zero harsh white frames, zero layout shift.
 */
fun Modifier.ampFocusHalo(
    focused: Boolean,
    accentColor: Color,
    cornerRadius: Dp = 14.dp,
    circular: Boolean = false,
): Modifier = composed {
    val focusProgress by animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
        label = "focusHalo",
    )
    drawWithCache {
        val rPx = if (circular) size.minDimension / 2f else cornerRadius.toPx()
        val cr = CornerRadius(rPx, rPx)
        val rimHighlight = Brush.verticalGradient(
            colors = listOf(Color(0x48FFFFFF), Color.Transparent),
            startY = 0f,
            endY = size.height * 0.45f,
        )
        val spreads = floatArrayOf(7.dp.toPx(), 3.8.dp.toPx(), 1.6.dp.toPx())
        val alphas = floatArrayOf(0.11f, 0.22f, 0.80f)
        val rimStroke = Stroke(width = 1.8.dp.toPx())
        val bevelStroke = Stroke(width = 1.dp.toPx())
        onDrawWithContent {
            if (focusProgress > 0.01f) {
                for (i in 0..2) {
                    val pad = spreads[i] * focusProgress
                    drawRoundRect(
                        color = accentColor.copy(alpha = alphas[i] * focusProgress),
                        topLeft = Offset(-pad, -pad),
                        size = Size(size.width + pad * 2f, size.height + pad * 2f),
                        cornerRadius = CornerRadius(rPx + pad, rPx + pad),
                        style = if (i == 2) rimStroke else Fill,
                    )
                }
            }
            drawContent()
            if (focusProgress > 0.01f) {
                drawRoundRect(
                    brush = rimHighlight,
                    cornerRadius = cr,
                    alpha = focusProgress,
                    style = bevelStroke,
                )
            }
        }
    }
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
    contentEntryFocusRequester: FocusRequester? = null,
    canAcceptFocus: Boolean = true,
    onExitRight: () -> Boolean = { false },
    onSelectTab: (NavTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val effectiveSelectedTab = if (selectedTab == NavTab.NOW_PLAYING && !hasActiveTrack) {
        NavTab.HOME
    } else {
        selectedTab
    }
    val tabRequesters = remember { NavTab.entries.associateWith { FocusRequester() } }
    val pulseTick = remember { mutableLongStateOf(0L) }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        while (true) {
            withFrameNanos { pulseTick.longValue++ }
        }
    }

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
                .focusRequester(navFocusRequester)
                .focusProperties {
                    canFocus = false
                    enter = {
                        if (!canAcceptFocus) FocusRequester.Cancel
                        else tabRequesters[effectiveSelectedTab] ?: FocusRequester.Default
                    }
                    exit = { dir ->
                        when (dir) {
                            FocusDirection.Left -> FocusRequester.Cancel
                            FocusDirection.Right -> contentEntryFocusRequester ?: run {
                                onExitRight()
                                FocusRequester.Cancel
                            }
                            else -> FocusRequester.Default
                        }
                    }
                }
                .focusGroup()
                .padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Subtle bass-reactive brand badge
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .drawWithCache {
                        onDrawBehind {
                            pulseTick.longValue
                            val bass = if (isPlaying) AudioSpectrumBus.read().bassEnergy else 0f
                            drawRect(accentColor.copy(alpha = (0.14f + bass * 0.16f).coerceAtMost(0.32f)))
                        }
                    },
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
                val tabRequester = tabRequesters.getValue(tab)
                var isFocused by remember { mutableStateOf(false) }
                val scale by animateFloatAsState(
                    targetValue = if (isFocused) 1.07f else 1f,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
                    label = "navScale",
                )
                val pillHeight by animateDpAsState(
                    targetValue = if (isSelected && !isFocused) 24.dp else 0.dp,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 380f),
                    label = "navPillH",
                )
                val bgColor by animateColorAsState(
                    targetValue = when {
                        isFocused -> accentColor
                        isSelected -> AmpColors.SurfaceElevated
                        else -> Color.Transparent
                    },
                    animationSpec = tween(150),
                    label = "navBg",
                )
                val fgColor by animateColorAsState(
                    targetValue = when {
                        isFocused -> Color(0xFF100E08)
                        isSelected -> accentColor
                        tab == NavTab.NOW_PLAYING && isPlaying -> AmpColors.AmberSoft
                        else -> AmpColors.TextSecondary
                    },
                    animationSpec = tween(150),
                    label = "navFg",
                )

                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (pillHeight > 1.dp) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(pillHeight)
                                .clip(RoundedCornerShape(99.dp))
                                .background(accentColor),
                        )
                    }
                    Surface(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .focusRequester(tabRequester)
                            .focusProperties { left = FocusRequester.Cancel }
                            .size(width = 58.dp, height = 44.dp)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                            .ampFocusHalo(focused = isFocused, accentColor = accentColor, cornerRadius = 12.dp)
                            .onFocusChanged { isFocused = it.isFocused }
                            .clickable { onSelectTab(tab) },
                        shape = RoundedCornerShape(12.dp),
                        color = bgColor,
                        border = null,
                        shadowElevation = 0.dp,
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
    cardWidth: Dp? = 166.dp,
    circularImage: Boolean = false,
    accentColor: Color = AmpColors.Amber,
    badgeText: String? = null,
    isCurrentlyPlaying: Boolean = false,
    onQuickPlay: (() -> Unit)? = null,
    onContextMenu: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.055f else 1f,
        animationSpec = spring(dampingRatio = 0.74f, stiffness = 420f),
        label = "cardScale",
    )
    val fabProgress by animateFloatAsState(
        targetValue = if (isFocused && onQuickPlay != null) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 440f),
        label = "fabProg",
    )
    val sheenProgress = remember { androidx.compose.animation.core.Animatable(1.5f) }
    LaunchedEffect(isFocused) {
        if (isFocused) {
            sheenProgress.snapTo(-0.4f)
            sheenProgress.animateTo(1.4f, tween(durationMillis = 380, easing = FastOutSlowInEasing))
        }
    }

    val shape = if (circularImage) CircleShape else RoundedCornerShape(14.dp)
    val cornerRadius = if (circularImage) 999.dp else 14.dp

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
            .then(if (cardWidth != null) Modifier.width(cardWidth) else Modifier.fillMaxWidth())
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
                .aspectRatio(1f)
                .ampFocusHalo(
                    focused = isFocused,
                    accentColor = accentColor,
                    cornerRadius = cornerRadius,
                    circular = circularImage,
                ),
            shape = shape,
            color = AmpColors.SurfaceElevated,
            border = if (isFocused) null else BorderStroke(1.dp, if (isCurrentlyPlaying) accentColor.copy(alpha = 0.55f) else AmpColors.DividerSubtle),
            shadowElevation = 2.dp,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        onDrawWithContent {
                            drawContent()
                            val sp = sheenProgress.value
                            if (sp > -0.35f && sp < 1.35f) {
                                val x = sp * size.width
                                drawRect(
                                    brush = Brush.linearGradient(
                                        colors = listOf(Color.Transparent, Color(0x26FFFFFF), Color.Transparent),
                                        start = Offset(x - size.width * 0.25f, 0f),
                                        end = Offset(x + size.width * 0.25f, size.height),
                                    ),
                                )
                            }
                        }
                    },
            ) {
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

                if (isCurrentlyPlaying && !circularImage) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xCC06070A))
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    ) {
                        MiniEqualizerBars(
                            isPlaying = true,
                            color = accentColor,
                            modifier = Modifier.size(14.dp, 12.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(accentColor),
                    )
                }

                if (onQuickPlay != null) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .size(30.dp)
                            .graphicsLayer {
                                scaleX = fabProgress
                                scaleY = fabProgress
                                alpha = fabProgress.coerceIn(0f, 1f)
                            },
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
                color = if (isFocused || isCurrentlyPlaying) accentColor else AmpColors.TextSecondary,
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

    val bgColor by animateColorAsState(
        targetValue = when {
            isFocused -> accentColor
            selected -> accentColor.copy(alpha = 0.22f)
            else -> AmpColors.SurfaceElevated
        },
        animationSpec = tween(150),
        label = "pillBg",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            isFocused -> Color(0xFF121008)
            selected -> accentColor
            else -> AmpColors.TextPrimary
        },
        animationSpec = tween(150),
        label = "pillFg",
    )

    Surface(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .ampFocusHalo(focused = isFocused, accentColor = accentColor, cornerRadius = 999.dp)
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
        border = if (isFocused) null else BorderStroke(1.dp, if (selected) accentColor.copy(alpha = 0.45f) else AmpColors.Divider),
        shadowElevation = 0.dp,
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

/**
 * Real-FFT 4-bar micro-equalizer (zero allocations in draw loop).
 * Reads live grouped bands from [AudioSpectrumBus] when active, smoothly blending to a gentle
 * harmonic curve during Offload/Bitstream or silent passages so the indicator never freezes.
 */
@Composable
fun MiniEqualizerBars(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val barLevels = remember { FloatArray(4) { i -> floatArrayOf(0.24f, 0.42f, 0.30f, 0.20f)[i] } }
    val restLevels = remember { floatArrayOf(0.24f, 0.42f, 0.30f, 0.20f) }
    val tick = remember { mutableLongStateOf(0L) }
    val elapsedRef = remember { FloatArray(1) }

    LaunchedEffect(isPlaying) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (lastNs == 0L) 0.016f else ((now - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = now
                elapsedRef[0] += dt
                val t = elapsedRef[0]
                val frame = if (isPlaying) AudioSpectrumBus.read() else null
                val hasLive = frame != null && frame.isLiveSignal && frame.energy > 0.004f
                val attK = 1f - exp(-22f * dt)
                val relK = 1f - exp(-9f * dt)
                for (i in 0..3) {
                    val target = when {
                        !isPlaying -> restLevels[i]
                        hasLive -> {
                            val b0 = when (i) {
                                0 -> (frame!!.bands[2] + frame.bands[4] + frame.bands[6]) / 3f
                                1 -> (frame!!.bands[12] + frame.bands[16] + frame.bands[20]) / 3f
                                2 -> (frame!!.bands[26] + frame.bands[30] + frame.bands[34]) / 3f
                                else -> (frame!!.bands[42] + frame.bands[48] + frame.bands[54]) / 3f
                            }
                            (0.16f + b0 * 0.84f).coerceIn(0.14f, 1.0f)
                        }
                        else -> (0.35f + 0.38f * sin(t * (3.2f + i * 0.8f) + i * 1.1f)).coerceIn(0.18f, 0.90f)
                    }
                    val cur = barLevels[i]
                    barLevels[i] = cur + (target - cur) * (if (target > cur) attK else relK)
                }
                tick.longValue++
            }
            if (!isPlaying) {
                var settled = true
                for (i in 0..3) {
                    if (kotlin.math.abs(barLevels[i] - restLevels[i]) > 0.01f) settled = false
                }
                if (settled) break
            }
        }
    }

    val capColor = remember(color) { lerp(color, Color.White, 0.35f) }
    Canvas(modifier = modifier) {
        tick.longValue
        val gap = (size.width * 0.10f).coerceAtLeast(1.5f)
        val barW = ((size.width - gap * 3f) / 4f).coerceAtLeast(1.5f)
        val cr = CornerRadius(barW * 0.5f, barW * 0.5f)
        for (i in 0..3) {
            val h = (size.height * barLevels[i]).coerceAtLeast(2.5f)
            val x = i * (barW + gap)
            val topY = size.height - h
            drawRoundRect(
                color = color,
                topLeft = Offset(x, topY),
                size = Size(barW, h),
                cornerRadius = cr,
            )
            drawRoundRect(
                color = capColor,
                topLeft = Offset(x, topY),
                size = Size(barW, minOf(2.2f, h)),
                cornerRadius = cr,
            )
        }
    }
}

/**
 * TV-safe click-to-edit text field: behaves as a smooth focusable pill during D-pad traversal
 * (never popping the IME or trapping the cursor), and enters live editing strictly on OK/Enter.
 * Pressing Back exits edit mode without dismissing parent dialogs.
 */
@Composable
fun AmpTvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    label: String? = null,
    isPassword: Boolean = false,
    imeAction: ImeAction = ImeAction.Done,
    outerFocusRequester: FocusRequester = remember { FocusRequester() },
    onImeSubmit: () -> Unit = {},
) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val innerFocusRequester = remember { FocusRequester() }
    var isEditing by remember { mutableStateOf(false) }
    var outerFocused by remember { mutableStateOf(false) }

    LaunchedEffect(isEditing) {
        if (isEditing) {
            withFrameNanos {}
            runCatching { innerFocusRequester.requestFocus() }
            keyboard?.show()
        } else {
            keyboard?.hide()
        }
    }

    if (!isEditing) {
        Surface(
            modifier = modifier
                .focusRequester(outerFocusRequester)
                .ampFocusHalo(focused = outerFocused, accentColor = accentColor, cornerRadius = 14.dp)
                .onFocusChanged { outerFocused = it.isFocused }
                .clickable { isEditing = true },
            shape = RoundedCornerShape(14.dp),
            color = AmpColors.Surface,
            border = if (outerFocused) null else BorderStroke(1.dp, AmpColors.Divider),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val display = when {
                    value.isEmpty() -> placeholder
                    isPassword -> "•".repeat(value.length)
                    else -> value
                }
                Text(
                    text = if (label != null && value.isNotEmpty()) "$label: $display" else display,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (value.isEmpty()) AmpColors.TextMuted else AmpColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (outerFocused) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "OK to type",
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor,
                    )
                }
            }
        }
    } else {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            label = label?.let { { Text(it) } },
            placeholder = { Text(placeholder, color = AmpColors.TextMuted) },
            visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(imeAction = imeAction),
            keyboardActions = KeyboardActions(
                onDone = { isEditing = false; onImeSubmit() },
                onSearch = { isEditing = false; onImeSubmit() },
                onNext = { isEditing = false; onImeSubmit() },
            ),
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accentColor,
                unfocusedBorderColor = AmpColors.Divider,
                focusedTextColor = AmpColors.TextPrimary,
                unfocusedTextColor = AmpColors.TextPrimary,
                focusedContainerColor = AmpColors.Surface,
                unfocusedContainerColor = AmpColors.Surface,
                focusedLabelColor = accentColor,
                unfocusedLabelColor = AmpColors.TextSecondary,
            ),
            modifier = modifier
                .focusRequester(innerFocusRequester)
                .onFocusChanged { if (!it.hasFocus) isEditing = false }
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.Back, Key.Escape -> {
                            isEditing = false
                            runCatching { outerFocusRequester.requestFocus() }
                            true
                        }
                        Key.DirectionDown -> {
                            isEditing = false
                            focusManager.moveFocus(FocusDirection.Down)
                            true
                        }
                        Key.DirectionUp -> {
                            isEditing = false
                            focusManager.moveFocus(FocusDirection.Up)
                            true
                        }
                        else -> false
                    }
                },
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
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
        modifier = Modifier.focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(vertical = 2.dp),
    ) {
        item(key = "letter_all") {
            val sel = selectedCharKey == null
            AmpPillButton(
                label = "All",
                compact = true,
                selected = sel,
                accentColor = accentColor,
                onClick = onSelectAll,
            )
        }
        itemsIndexed(
            items = letters,
            key = { idx, pair -> "letter_${idx}_${pair.second}" },
        ) { _, (label, charKey) ->
            val sel = selectedCharKey == charKey
            AmpPillButton(
                label = label,
                compact = true,
                selected = sel,
                accentColor = accentColor,
                onClick = {
                    if (sel) onSelectAll() else onSelectLetter(label, charKey)
                },
            )
        }
    }
}

/** Shared GPU diagonal shimmer brush for skeleton loading placeholders. */
@Composable
fun rememberAmpShimmerBrush(accentColor: Color = AmpColors.Amber): Brush {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val shift by transition.animateFloat(
        initialValue = -0.4f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerShift",
    )
    return Brush.linearGradient(
        colors = listOf(
            Color(0xFF121620),
            Color(0xFF1F2636),
            accentColor.copy(alpha = 0.09f),
            Color(0xFF121620),
        ),
        start = Offset(shift * 600f - 200f, 0f),
        end = Offset(shift * 600f + 220f, 260f),
    )
}

@Composable
fun HomeSkeletonStage(accentColor: Color = AmpColors.Amber) {
    val brush = rememberAmpShimmerBrush(accentColor)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 36.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        // Header skeleton
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(180.dp, 34.dp).clip(RoundedCornerShape(10.dp)).background(brush))
            Box(Modifier.size(160.dp, 30.dp).clip(RoundedCornerShape(999.dp)).background(brush))
        }
        // Spotlight hero skeleton
        Box(
            Modifier
                .fillMaxWidth()
                .height(176.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(brush)
        )
        // Shelf skeleton
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(140.dp, 20.dp).clip(RoundedCornerShape(6.dp)).background(brush))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(5) { idx ->
                    Column(
                        modifier = Modifier.graphicsLayer { alpha = (1f - idx * 0.13f).coerceAtLeast(0.45f) },
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.size(152.dp).clip(RoundedCornerShape(14.dp)).background(brush))
                        Box(Modifier.size(120.dp, 14.dp).clip(RoundedCornerShape(5.dp)).background(brush))
                        Box(Modifier.size(84.dp, 11.dp).clip(RoundedCornerShape(4.dp)).background(brush))
                    }
                }
            }
        }
    }
}

@Composable
fun TrackListSkeleton(rows: Int = 8, accentColor: Color = AmpColors.Amber, modifier: Modifier = Modifier) {
    val brush = rememberAmpShimmerBrush(accentColor)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(rows) { idx ->
            val widthFrac = 0.48f + ((idx * 17) % 25) / 100f
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0x55121620))
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(brush))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.fillMaxWidth(widthFrac).height(12.dp).clip(RoundedCornerShape(4.dp)).background(brush))
                    Box(Modifier.fillMaxWidth(widthFrac * 0.55f).height(9.dp).clip(RoundedCornerShape(4.dp)).background(brush))
                }
                Box(Modifier.size(38.dp, 11.dp).clip(RoundedCornerShape(4.dp)).background(brush))
            }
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
        LaunchedEffect(target) {
            withFrameNanos {}
            delay(30L)
            runCatching { primaryFocus.requestFocus() }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xC8040508))
                .focusGroup(),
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
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                AmpPillButton(
                                    label = "Play Now",
                                    icon = Icons.Rounded.PlayArrow,
                                    selected = true,
                                    compact = true,
                                    accentColor = accentColor,
                                    modifier = Modifier.focusRequester(primaryFocus),
                                    onClick = { onDismiss(); onPlayTrackNow(track) },
                                )
                                AmpPillButton(
                                    label = "Play Next",
                                    icon = Icons.Rounded.QueuePlayNext,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onPlayTrackNext(track) },
                                )
                                AmpPillButton(
                                    label = "Add to Queue",
                                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onAddTrackToQueue(track) },
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                AmpPillButton(
                                    label = "Track Radio",
                                    icon = Icons.Rounded.Radio,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onStartTrackRadio(track) },
                                )
                                AmpPillButton(
                                    label = "Add Playlist",
                                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onAddTrackToPlaylist(track) },
                                )
                                AmpPillButton(
                                    label = "Sonic Path",
                                    icon = Icons.Rounded.Radio,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onAddToSonicAdventure(track) },
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (!track.parentRatingKey.isNullOrBlank()) {
                                    AmpPillButton(
                                        label = "View Album",
                                        icon = Icons.Rounded.Album,
                                        compact = true,
                                        accentColor = accentColor,
                                        onClick = { onDismiss(); onOpenAlbum(track.parentRatingKey) },
                                    )
                                }
                                if (!track.grandparentRatingKey.isNullOrBlank()) {
                                    AmpPillButton(
                                        label = "View Artist",
                                        icon = Icons.Rounded.Person,
                                        compact = true,
                                        accentColor = accentColor,
                                        onClick = { onDismiss(); onOpenArtist(track.grandparentRatingKey) },
                                    )
                                }
                                AmpPillButton(
                                    label = "Cancel",
                                    icon = Icons.Rounded.Close,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = onDismiss,
                                )
                            }
                        }

                        is QuickActionTarget.Album -> {
                            val album = target.album
                            val key = album.resolvedRatingKey
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                AmpPillButton(
                                    label = "Play Album",
                                    icon = Icons.Rounded.PlayArrow,
                                    selected = true,
                                    compact = true,
                                    accentColor = accentColor,
                                    modifier = Modifier.focusRequester(primaryFocus),
                                    onClick = { onDismiss(); onPlayAlbum(key, false) },
                                )
                                AmpPillButton(
                                    label = "Shuffle Album",
                                    icon = Icons.Rounded.Shuffle,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onPlayAlbum(key, true) },
                                )
                                AmpPillButton(
                                    label = "Play Next",
                                    icon = Icons.Rounded.QueuePlayNext,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onQueueAlbumNext(key, album.title) },
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                AmpPillButton(
                                    label = "Add to Queue",
                                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onAddAlbumToQueue(key, album.title) },
                                )
                                AmpPillButton(
                                    label = "Add Playlist",
                                    icon = Icons.Rounded.Album,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onAddAlbumToPlaylist(key, album.title) },
                                )
                                AmpPillButton(
                                    label = "View Album",
                                    icon = Icons.Rounded.Album,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onOpenAlbum(key) },
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (!album.parentRatingKey.isNullOrBlank()) {
                                    AmpPillButton(
                                        label = "View Artist",
                                        icon = Icons.Rounded.Person,
                                        compact = true,
                                        accentColor = accentColor,
                                        onClick = { onDismiss(); onOpenArtist(album.parentRatingKey) },
                                    )
                                }
                                AmpPillButton(
                                    label = "Cancel",
                                    icon = Icons.Rounded.Close,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = onDismiss,
                                )
                            }
                        }

                        is QuickActionTarget.Artist -> {
                            val artist = target.artist
                            val key = artist.resolvedRatingKey
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                AmpPillButton(
                                    label = "Play Top Tracks",
                                    icon = Icons.Rounded.PlayArrow,
                                    selected = true,
                                    compact = true,
                                    accentColor = accentColor,
                                    modifier = Modifier.focusRequester(primaryFocus),
                                    onClick = { onDismiss(); onPlayArtistTop(key) },
                                )
                                AmpPillButton(
                                    label = "Shuffle Artist",
                                    icon = Icons.Rounded.Shuffle,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onShuffleArtist(key) },
                                )
                                AmpPillButton(
                                    label = "Artist Radio",
                                    icon = Icons.Rounded.Radio,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onStartArtistRadio(key) },
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                AmpPillButton(
                                    label = "Sonic Path",
                                    icon = Icons.Rounded.Radio,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onAddToSonicAdventure(artist) },
                                )
                                AmpPillButton(
                                    label = "Artist Mix",
                                    icon = Icons.Rounded.Shuffle,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onStartArtistMix(artist) },
                                )
                                AmpPillButton(
                                    label = "View Artist",
                                    icon = Icons.Rounded.Person,
                                    compact = true,
                                    accentColor = accentColor,
                                    onClick = { onDismiss(); onOpenArtist(key) },
                                )
                                AmpPillButton(
                                    label = "Cancel",
                                    icon = Icons.Rounded.Close,
                                    compact = true,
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
