package com.amptv.plex

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.setSingletonImageLoaderFactory
import com.amptv.plex.audio.PlaybackController
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AddToPlaylistDialog
import com.amptv.plex.ui.components.AmpNavRail
import com.amptv.plex.ui.components.MiniPlayerBar
import com.amptv.plex.ui.components.NavTab
import com.amptv.plex.ui.components.QuickActionDialog
import com.amptv.plex.ui.components.QuickActionTarget
import com.amptv.plex.ui.components.SavePlaylistDialog
import com.amptv.plex.ui.components.ServerLibrarySwitcherDialog
import com.amptv.plex.ui.components.visualizers.LiquidCinemaMeshBackdrop
import com.amptv.plex.ui.components.visualizers.rememberAnimatedDynamicPalette
import com.amptv.plex.ui.components.visualizers.rememberCinemaVisualClock
import com.amptv.plex.ui.screens.AlbumDetailScreen
import com.amptv.plex.ui.screens.AlbumsScreen
import com.amptv.plex.ui.screens.ArtistDetailScreen
import com.amptv.plex.ui.screens.ArtistsScreen
import com.amptv.plex.ui.screens.AuthScreen
import com.amptv.plex.ui.screens.CinemaMediaHudEvent
import com.amptv.plex.ui.screens.ConnectRoomsModal
import com.amptv.plex.ui.screens.ContainerBrowseMode
import com.amptv.plex.ui.screens.FolderDetailScreen
import com.amptv.plex.ui.screens.HomeScreen
import com.amptv.plex.ui.screens.LibraryScreen
import com.amptv.plex.ui.screens.MixBuilderMode
import com.amptv.plex.ui.screens.NowPlayingScreen
import com.amptv.plex.ui.screens.ProfileSwitchScreen
import com.amptv.plex.ui.screens.RadioScreen
import com.amptv.plex.ui.screens.SearchScreen
import com.amptv.plex.ui.screens.SettingsScreen
import com.amptv.plex.ui.screens.SonicAdventureScreen
import com.amptv.plex.ui.screens.TagBrowseScreen
import com.amptv.plex.ui.screens.VideoExtraPlayerOverlay
import com.amptv.plex.ui.theme.AmpColors
import com.amptv.plex.ui.theme.AmpTheme
import com.amptv.plex.ui.theme.PaletteCache
import com.amptv.plex.update.UpdateUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sin

private sealed interface DetailRoute {
    data class Album(val ratingKey: String) : DetailRoute
    data class Artist(val ratingKey: String) : DetailRoute
    data class Playlist(val ratingKey: String, val title: String, val thumb: String?) : DetailRoute
    data class Collection(val ratingKey: String, val title: String, val thumb: String?) : DetailRoute
    data class Folder(
        val folderKey: String?,
        val title: String,
        val breadcrumbs: List<String>,
    ) : DetailRoute
    data class TagBrowse(
        val tagType: String,
        val tagKey: String,
        val title: String,
    ) : DetailRoute
    data class SonicAdventure(val initialSeeds: List<PlexMetadata> = emptyList()) : DetailRoute
    data class ArtistMixBuilder(val initialArtists: List<PlexMetadata> = emptyList()) : DetailRoute
    data class VideoPlayer(
        val videos: List<PlexMetadata>,
        val startIndex: Int,
        val artistName: String,
    ) : DetailRoute
    data object ProfileSwitch : DetailRoute
}

class MainActivity : ComponentActivity() {

    private lateinit var playbackController: PlaybackController
    private val deepLinkUri = MutableStateFlow<Uri?>(null)
    private val voiceShortcutTick = MutableStateFlow(0)
    private val _cinemaMediaHud = MutableStateFlow<CinemaMediaHudEvent?>(null)
    val cinemaMediaHud: StateFlow<CinemaMediaHudEvent?> = _cinemaMediaHud.asStateFlow()
    private var hudSeq = 1L
    @Volatile var isCinemaModeActive: Boolean = false

    private fun emitCinemaHud(label: String, subtitle: String = "") {
        if (isCinemaModeActive) {
            _cinemaMediaHud.value = CinemaMediaHudEvent(id = hudSeq++, label = label, subtitle = subtitle)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as AmpTvApplication
        playbackController = app.playbackController
        playbackController.connect()
        if (intent?.action == Intent.ACTION_VIEW) {
            deepLinkUri.value = intent.data
        }

        setContent {
            setSingletonImageLoaderFactory { app.imageLoader }
            AmpTheme {
                AmpTvRoot(
                    app = app,
                    repository = app.repository,
                    playbackController = playbackController,
                    paletteCache = app.paletteCache,
                    deepLinkFlow = deepLinkUri,
                    voiceShortcutFlow = voiceShortcutTick,
                    cinemaMediaHudFlow = cinemaMediaHud,
                    onClearCinemaHud = { _cinemaMediaHud.value = null },
                    onCinemaActiveChanged = { isCinemaModeActive = it },
                    onConsumeDeepLink = { deepLinkUri.value = null },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        playbackController.ensureConnected()
        (application as? AmpTvApplication)?.githubUpdateManager?.onHostResumed()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Intent.ACTION_VIEW) {
            deepLinkUri.value = intent.data
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_SEARCH,
            KeyEvent.KEYCODE_VOICE_ASSIST -> {
                voiceShortcutTick.value += 1
                true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                val wasPlaying = playbackController.state.value.isPlaying
                playbackController.togglePlayPause()
                emitCinemaHud(if (wasPlaying) "Paused" else "Playing", playbackController.state.value.currentTrack?.title.orEmpty())
                true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                playbackController.skipNext()
                emitCinemaHud("Next Track", playbackController.state.value.nextTrack?.title.orEmpty())
                true
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                playbackController.skipPrevious()
                emitCinemaHud("Previous Track")
                true
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                playbackController.seekBy(15_000L)
                emitCinemaHud("+15s")
                true
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                playbackController.seekBy(-15_000L)
                emitCinemaHud("−15s")
                true
            }
            KeyEvent.KEYCODE_MEDIA_STOP -> {
                if (playbackController.state.value.isPlaying) {
                    playbackController.togglePlayPause()
                }
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun AmpTvRoot(
    app: AmpTvApplication,
    repository: PlexRepository,
    playbackController: PlaybackController,
    paletteCache: PaletteCache,
    deepLinkFlow: StateFlow<Uri?>,
    voiceShortcutFlow: StateFlow<Int>,
    cinemaMediaHudFlow: StateFlow<CinemaMediaHudEvent?>,
    onClearCinemaHud: () -> Unit,
    onCinemaActiveChanged: (Boolean) -> Unit,
    onConsumeDeepLink: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val session by repository.sessionFlow.collectAsState(initial = null)
    val playbackState by playbackController.state.collectAsState()
    val savedSession by playbackController.savedSession.collectAsState()
    val pendingDeepLink by deepLinkFlow.collectAsState()
    val voiceTick by voiceShortcutFlow.collectAsState()
    val libraryContextVersion by repository.libraryContextVersion.collectAsState()
    val updateState by app.githubUpdateManager.state.collectAsState()
    val lanState by app.lanServiceManager.uiState.collectAsState()
    val syncStatus by app.lanServiceManager.syncEngine.syncStatus.collectAsState()
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        repository.initSession()
        initialized = true
        app.githubUpdateManager.scheduleStartupCheckIfDue()
    }

    if (!initialized || session == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AmpColors.Obsidian),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(color = AmpColors.Amber)
        }
        return
    }

    val activeSession = session!!
    if (!activeSession.isConfigured) {
        AuthScreen(
            repository = repository,
            onAuthenticated = {
                scope.launch { repository.initSession() }
            },
        )
        return
    }

    var selectedTab by remember { mutableStateOf(NavTab.HOME) }
    val backStack = remember { mutableStateListOf<DetailRoute>() }
    var pendingQuickAction by remember { mutableStateOf<QuickActionTarget?>(null) }
    var playlistPickerTarget by remember { mutableStateOf<Pair<String, List<PlexMetadata>>?>(null) }
    var playlistList by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var saveNewPlaylistTarget by remember { mutableStateOf<Pair<String, List<PlexMetadata>>?>(null) }
    var showScreensaverPreview by remember { mutableStateOf(false) }
    var showServerLibrarySwitcher by remember { mutableStateOf(false) }
    var showConnectModal by remember { mutableStateOf(false) }
    var triggerVoiceOnSearchEntry by remember { mutableStateOf(false) }
    var isCinemaMode by remember { mutableStateOf(false) }
    var pendingTabFocusTick by remember { mutableIntStateOf(0) }
    var previousStackDepth by remember { mutableIntStateOf(0) }
    var wasShowingPreview by remember { mutableStateOf(false) }
    val navRailFocusRequester = remember { FocusRequester() }
    val baseTabGroupRequester = remember { FocusRequester() }
    val routeGroupRequesters = remember { mutableMapOf<DetailRoute, FocusRequester>() }
    val nowPlayingPrimaryFocus = remember { FocusRequester() }
    val miniBarGroupRequester = remember { FocusRequester() }

    fun requesterFor(route: DetailRoute): FocusRequester =
        routeGroupRequesters.getOrPut(route) { FocusRequester() }

    val activeRoute = backStack.lastOrNull()
    val activeContentGroupRequester = if (activeRoute != null) requesterFor(activeRoute) else baseTabGroupRequester
    val effectiveCinemaMode = isCinemaMode && selectedTab == NavTab.NOW_PLAYING && activeRoute == null && playbackState.currentTrack != null

    LaunchedEffect(effectiveCinemaMode) {
        onCinemaActiveChanged(effectiveCinemaMode)
    }
    LaunchedEffect(selectedTab, activeRoute) {
        if (selectedTab != NavTab.NOW_PLAYING || activeRoute != null) {
            isCinemaMode = false
        }
    }

    LaunchedEffect(voiceTick) {
        if (voiceTick > 0) {
            backStack.clear()
            selectedTab = NavTab.SEARCH
            triggerVoiceOnSearchEntry = true
            pendingTabFocusTick++
        }
    }

    fun pushRoute(route: DetailRoute) {
        if (backStack.lastOrNull() != route) {
            val outgoing = backStack.lastOrNull()?.let { requesterFor(it) } ?: baseTabGroupRequester
            runCatching { outgoing.saveFocusedChild() }
            backStack.add(route)
        }
    }

    fun popRoute() {
        if (backStack.isNotEmpty()) {
            val removed = backStack.removeAt(backStack.lastIndex)
            routeGroupRequesters.remove(removed)
        }
    }

    // Layered back-stack focus push/pop choreography
    LaunchedEffect(backStack.size, activeRoute) {
        val currentDepth = backStack.size
        withFrameNanos {}
        if (currentDepth < previousStackDepth) {
            val restored = runCatching { activeContentGroupRequester.restoreFocusedChild() }.getOrDefault(false)
            if (!restored) {
                runCatching { activeContentGroupRequester.requestFocus() }
            }
        } else if (currentDepth > previousStackDepth && activeRoute != null) {
            runCatching { requesterFor(activeRoute).requestFocus() }
        }
        previousStackDepth = currentDepth
    }

    // Consistent tab selection focus entry
    LaunchedEffect(selectedTab, pendingTabFocusTick) {
        if (pendingTabFocusTick > 0) {
            withFrameNanos {}
            if (selectedTab == NavTab.NOW_PLAYING && playbackState.currentTrack != null) {
                runCatching { nowPlayingPrimaryFocus.requestFocus() }
            } else {
                val restored = runCatching { baseTabGroupRequester.restoreFocusedChild() }.getOrDefault(false)
                if (!restored) runCatching { baseTabGroupRequester.requestFocus() }
            }
        }
    }

    // Screensaver preview focus restore
    LaunchedEffect(showScreensaverPreview) {
        if (wasShowingPreview && !showScreensaverPreview) {
            withFrameNanos {}
            val restored = runCatching { activeContentGroupRequester.restoreFocusedChild() }.getOrDefault(false)
            if (!restored) runCatching { activeContentGroupRequester.requestFocus() }
        }
        wasShowingPreview = showScreensaverPreview
    }

    // Refocus cleanly when server/library context changes (key remount)
    LaunchedEffect(activeSession.machineIdentifier, activeSession.musicSectionId, libraryContextVersion) {
        withFrameNanos {}
        // Always focus nav rail first so focus is immediately visible even while Home loads
        runCatching { navRailFocusRequester.requestFocus() }
        runCatching { baseTabGroupRequester.requestFocus() }
    }

    BackHandler(
        enabled = showScreensaverPreview ||
            showServerLibrarySwitcher ||
            showConnectModal ||
            saveNewPlaylistTarget != null ||
            playlistPickerTarget != null ||
            pendingQuickAction != null ||
            backStack.isNotEmpty() ||
            selectedTab != NavTab.HOME
    ) {
        when {
            showScreensaverPreview -> showScreensaverPreview = false
            showConnectModal -> showConnectModal = false
            showServerLibrarySwitcher -> showServerLibrarySwitcher = false
            saveNewPlaylistTarget != null -> saveNewPlaylistTarget = null
            playlistPickerTarget != null -> playlistPickerTarget = null
            pendingQuickAction != null -> pendingQuickAction = null
            backStack.isNotEmpty() -> popRoute()
            else -> selectedTab = NavTab.HOME
        }
    }

    fun playTracksAndFocus(tracks: List<PlexMetadata>, startIndex: Int, shuffle: Boolean) {
        if (tracks.isEmpty()) {
            playbackController.showToast("No playable tracks found")
            return
        }
        playbackController.playTracks(tracks, startIndex, shuffle)
        pendingQuickAction = null
        selectedTab = NavTab.NOW_PLAYING
        backStack.clear()
    }

    fun handleTrackSelected(track: PlexMetadata) {
        if (playbackState.currentTrack != null) {
            pendingQuickAction = QuickActionTarget.Track(track)
        } else {
            playTracksAndFocus(listOf(track), 0, false)
        }
    }

    fun playAlbumDirectly(albumRatingKey: String, shuffle: Boolean = false) {
        if (albumRatingKey.isBlank()) return
        scope.launch {
            val (_, tracks) = repository.getAlbumWithTracks(albumRatingKey)
            if (tracks.isNotEmpty()) {
                playTracksAndFocus(tracks, 0, shuffle)
            } else {
                playbackController.showToast("No playable tracks in this album")
            }
        }
    }

    fun queueAlbumNext(albumRatingKey: String, title: String?) {
        if (albumRatingKey.isBlank()) return
        scope.launch {
            val (_, tracks) = repository.getAlbumWithTracks(albumRatingKey)
            if (tracks.isNotEmpty()) playbackController.playNext(tracks, title)
        }
    }

    fun addAlbumToQueue(albumRatingKey: String, title: String?) {
        if (albumRatingKey.isBlank()) return
        scope.launch {
            val (_, tracks) = repository.getAlbumWithTracks(albumRatingKey)
            if (tracks.isNotEmpty()) playbackController.appendToQueue(tracks, title)
        }
    }

    fun openPlaylistPicker(label: String, tracks: List<PlexMetadata>) {
        if (tracks.isEmpty()) return
        scope.launch {
            playlistList = runCatching { repository.getPlaylists() }.getOrDefault(emptyList())
            playlistPickerTarget = label to tracks
        }
    }

    fun addAlbumToPlaylist(albumRatingKey: String, title: String?) {
        if (albumRatingKey.isBlank()) return
        scope.launch {
            val (_, tracks) = repository.getAlbumWithTracks(albumRatingKey)
            if (tracks.isNotEmpty()) {
                openPlaylistPicker(title ?: "Album", tracks)
            } else {
                playbackController.showToast("No tracks in album")
            }
        }
    }

    fun playArtistTop(artistRatingKey: String, shuffle: Boolean = false) {
        val sectionId = activeSession.musicSectionId ?: return
        if (artistRatingKey.isBlank()) return
        scope.launch {
            val tracks = if (shuffle) {
                repository.getArtistAllTracks(sectionId, artistRatingKey)
                    .ifEmpty { repository.getArtistTopTracks(sectionId, artistRatingKey) }
            } else {
                repository.getArtistTopTracks(sectionId, artistRatingKey)
                    .ifEmpty { repository.getArtistAllTracks(sectionId, artistRatingKey) }
            }
            if (tracks.isNotEmpty()) {
                playTracksAndFocus(tracks, 0, shuffle)
            } else {
                playbackController.showToast("No playable tracks for this artist")
            }
        }
    }

    LaunchedEffect(pendingDeepLink, activeSession.isConfigured) {
        val uri = pendingDeepLink ?: return@LaunchedEffect
        if (!activeSession.isConfigured) return@LaunchedEffect
        onConsumeDeepLink()
        val segments = uri.pathSegments
        val itemType = segments.getOrNull(0).orEmpty()
        val ratingKey = segments.getOrNull(1).orEmpty()
        if (ratingKey.isNotBlank()) {
            when (itemType) {
                "album" -> playAlbumDirectly(ratingKey, false)
                "artist" -> playArtistTop(ratingKey, false)
                "playlist" -> {
                    val tracks = repository.getPlaylistTracks(ratingKey)
                    playTracksAndFocus(tracks, 0, false)
                }
                "track" -> {
                    val item = repository.hydrateTrackIfNeeded(PlexMetadata(ratingKey = ratingKey, type = "track"))
                    playTracksAndFocus(listOf(item), 0, false)
                }
                else -> playAlbumDirectly(ratingKey, false)
            }
        }
    }

    fun startArtistRadio(artistRatingKey: String) {
        val sectionId = activeSession.musicSectionId ?: return
        if (artistRatingKey.isBlank()) return
        scope.launch {
            val top = repository.getArtistTopTracks(sectionId, artistRatingKey)
                .ifEmpty { repository.getArtistAllTracks(sectionId, artistRatingKey) }
            val seed = top.firstOrNull()
            if (seed != null) {
                val radio = repository.getTrackRadioWithFallback(sectionId, seed)
                playTracksAndFocus((top.take(5) + radio.tracks).distinctBy { it.resolvedRatingKey }, 0, true)
            } else {
                playbackController.showToast("No playable tracks found for this artist")
            }
        }
    }

    fun playStation(station: PlexMetadata) {
        scope.launch {
            val tracks = repository.startStationOrRadio(station.key, activeSession.machineIdentifier)
            if (tracks.isNotEmpty()) {
                playTracksAndFocus(tracks, 0, false)
            } else {
                playbackController.showToast("Couldn't start ${station.title}")
            }
        }
    }

    fun playTagMix(tagType: String, tagKey: String) {
        val sectionId = activeSession.musicSectionId ?: return
        scope.launch {
            val tracks = repository.getTracksForTag(sectionId, tagType, tagKey)
            if (tracks.isNotEmpty()) {
                playTracksAndFocus(tracks, 0, true)
            } else {
                playbackController.showToast("No tracks matched this radio mix")
            }
        }
    }

    fun quickPlayItem(item: PlexMetadata) {
        val id = item.resolvedRatingKey
        val sectionId = activeSession.musicSectionId
        when {
            item.isPlayableTrack -> playTracksAndFocus(listOf(item), 0, false)
            item.type == "album" && id.isNotBlank() -> playAlbumDirectly(id, false)
            item.type == "artist" && id.isNotBlank() -> playArtistTop(id, false)
            item.type == "playlist" && id.isNotBlank() -> scope.launch {
                val tracks = repository.getPlaylistTracks(id)
                playTracksAndFocus(tracks, 0, false)
            }
            item.type == "collection" && id.isNotBlank() -> scope.launch {
                val (_, items) = repository.getCollectionItems(id)
                val tracks = items.filter { it.isPlayableTrack }
                if (tracks.isNotEmpty()) playTracksAndFocus(tracks, 0, false)
            }
            item.isFolderLike && item.key.isNotBlank() && sectionId != null -> scope.launch {
                val tracks = repository.getFolderTracksRecursive(sectionId, item.key)
                playTracksAndFocus(tracks, 0, false)
            }
            item.key.isNotBlank() -> playStation(item)
        }
    }

    fun showContextMenuForItem(item: PlexMetadata) {
        when {
            item.isPlayableTrack -> pendingQuickAction = QuickActionTarget.Track(item)
            item.type == "album" && item.resolvedRatingKey.isNotBlank() -> pendingQuickAction = QuickActionTarget.Album(item)
            item.type == "artist" && item.resolvedRatingKey.isNotBlank() -> pendingQuickAction = QuickActionTarget.Artist(item)
        }
    }

    fun openMediaItem(item: PlexMetadata) {
        val id = item.resolvedRatingKey
        when {
            item.isPlayableTrack -> handleTrackSelected(item)
            item.type == "album" && id.isNotBlank() -> pushRoute(DetailRoute.Album(id))
            item.type == "artist" && id.isNotBlank() -> pushRoute(DetailRoute.Artist(id))
            item.type == "playlist" && id.isNotBlank() -> pushRoute(DetailRoute.Playlist(id, item.title, item.bestThumb))
            item.type == "collection" && id.isNotBlank() -> pushRoute(DetailRoute.Collection(id, item.title, item.bestThumb))
            item.isFolderLike && item.key.isNotBlank() -> pushRoute(
                DetailRoute.Folder(
                    folderKey = item.key,
                    title = item.title.ifBlank { "Folder" },
                    breadcrumbs = listOf("Folders", item.title.ifBlank { "Folder" }),
                )
            )
            item.key.isNotBlank() -> playStation(item)
            else -> playbackController.showToast("Unable to open ${item.title}")
        }
    }

    val activeAccent = playbackState.palette.accent
    val currentPlayingKey = playbackState.currentTrack?.resolvedRatingKey
    val updateReadyRelease = (updateState as? UpdateUiState.UpdateAvailable)?.release
    val hasActiveConnectOrSync = lanState.running || syncStatus.role != com.amptv.plex.lan.SyncRole.NONE

    val cinemaNavProgress by animateFloatAsState(
        targetValue = if (effectiveCinemaMode) 1f else 0f,
        animationSpec = tween(durationMillis = 750, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)),
        label = "cinemaNavProg",
    )
    val isFullBleedNowPlaying = selectedTab == NavTab.NOW_PLAYING && activeRoute == null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AmpColors.Obsidian),
    ) {
        // Full-bleed viewport Box: NowPlaying draws edge-to-edge 960x540dp beneath sliding AmpNavRail!
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (showScreensaverPreview) {
                        Modifier.focusProperties {
                            canFocus = false
                            enter = { FocusRequester.Cancel }
                        }
                    } else Modifier
                )
                .focusGroup(),
        ) {
            // Content Column (padded by 80dp except when full-bleed NowPlaying handles its own inset)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = if (isFullBleedNowPlaying) 0.dp else 80.dp),
            ) {
                val route = activeRoute
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = if (route != null) 0f else 1f }
                            .then(
                                if (route != null) {
                                    Modifier.focusProperties {
                                        canFocus = false
                                        enter = { FocusRequester.Cancel }
                                    }
                                } else Modifier
                            )
                            .focusRequester(baseTabGroupRequester)
                            .focusRestorer()
                            .focusGroup(),
                    ) {
                    key(activeSession.machineIdentifier, activeSession.musicSectionId, libraryContextVersion) {
                        when (selectedTab) {
                            NavTab.HOME -> HomeScreen(
                                session = activeSession,
                                repository = repository,
                                paletteCache = paletteCache,
                                savedSession = savedSession,
                                hasActivePlayback = playbackState.currentTrack != null,
                                updateReadyVersion = updateReadyRelease?.versionTag,
                                onSwitchLibraryServer = { showServerLibrarySwitcher = true },
                                onOpenUpdates = {
                                    backStack.clear()
                                    selectedTab = NavTab.SETTINGS
                                },
                                onResumeSession = {
                                    playbackController.resumeSavedSession(autoPlay = true)
                                    backStack.clear()
                                    selectedTab = NavTab.NOW_PLAYING
                                },
                                onOpenItem = ::openMediaItem,
                                onPlayAlbum = ::playAlbumDirectly,
                                onOpenArtist = { if (it.isNotBlank()) pushRoute(DetailRoute.Artist(it)) },
                                onQuickPlayItem = ::quickPlayItem,
                                onShowItemMenu = ::showContextMenuForItem,
                            )
                            NavTab.ARTISTS -> ArtistsScreen(
                                session = activeSession,
                                repository = repository,
                                accentColor = activeAccent,
                                onOpenArtist = { if (it.isNotBlank()) pushRoute(DetailRoute.Artist(it)) },
                                onQuickPlayArtist = { playArtistTop(it, false) },
                                onShowArtistMenu = { pendingQuickAction = QuickActionTarget.Artist(it) },
                            )
                            NavTab.ALBUMS -> AlbumsScreen(
                                session = activeSession,
                                repository = repository,
                                accentColor = activeAccent,
                                onOpenAlbum = { if (it.isNotBlank()) pushRoute(DetailRoute.Album(it)) },
                                onQuickPlayAlbum = { playAlbumDirectly(it, false) },
                                onShowAlbumMenu = { pendingQuickAction = QuickActionTarget.Album(it) },
                            )
                            NavTab.LIBRARY -> LibraryScreen(
                                session = activeSession,
                                repository = repository,
                                accentColor = activeAccent,
                                onOpenItem = ::openMediaItem,
                                onQuickPlayContainer = ::quickPlayItem,
                                onOpenTag = { tagType, tagKey, title ->
                                    pushRoute(DetailRoute.TagBrowse(tagType, tagKey, title))
                                },
                                onOpenArtist = { if (it.isNotBlank()) pushRoute(DetailRoute.Artist(it)) },
                                onOpenAlbum = { if (it.isNotBlank()) pushRoute(DetailRoute.Album(it)) },
                                onPlayTracks = ::playTracksAndFocus,
                            )
                            NavTab.RADIO -> RadioScreen(
                                session = activeSession,
                                repository = repository,
                                accentColor = activeAccent,
                                onPlayStation = ::playStation,
                                onPlayTagMix = ::playTagMix,
                                onOpenSonicAdventure = { pushRoute(DetailRoute.SonicAdventure()) },
                                onOpenArtistMixBuilder = { pushRoute(DetailRoute.ArtistMixBuilder()) },
                            )
                            NavTab.SEARCH -> SearchScreen(
                                session = activeSession,
                                repository = repository,
                                accentColor = activeAccent,
                                triggerVoiceOnEntry = triggerVoiceOnSearchEntry,
                                onVoiceTriggerConsumed = { triggerVoiceOnSearchEntry = false },
                                onOpenItem = ::openMediaItem,
                                onQuickPlayItem = ::quickPlayItem,
                                onShowItemMenu = ::showContextMenuForItem,
                            )
                            NavTab.NOW_PLAYING -> NowPlayingScreen(
                                playbackState = playbackState,
                                progressFlow = playbackController.progress,
                                controller = playbackController,
                                repository = repository,
                                ambientEnabledSetting = activeSession.ambientModeEnabled,
                                visualizerMode = activeSession.visualizerMode,
                                navRailFocusRequester = navRailFocusRequester,
                                onCycleVisualizer = {
                                    scope.launch {
                                        repository.setVisualizerMode(activeSession.visualizerMode.next())
                                    }
                                },
                                onOpenArtist = { artistKey ->
                                    if (artistKey.isNotBlank()) {
                                        pushRoute(DetailRoute.Artist(artistKey))
                                    }
                                },
                                onOpenAlbum = { albumKey ->
                                    if (albumKey.isNotBlank()) {
                                        pushRoute(DetailRoute.Album(albumKey))
                                    }
                                },
                                onOpenConnectModal = { showConnectModal = true },
                                onPlayVideoExtras = { videos, startIdx, artistName ->
                                    pushRoute(DetailRoute.VideoPlayer(videos, startIdx, artistName))
                                },
                                hasActiveConnectOrSync = hasActiveConnectOrSync,
                                cinemaMode = effectiveCinemaMode,
                                onCinemaModeChange = { isCinemaMode = it },
                                cinemaTimeout = activeSession.cinemaTimeout,
                                cinemaLyricsEnabled = activeSession.cinemaLyricsEnabled,
                                vuMeterTheme = activeSession.vuMeterTheme,
                                cinemaMediaHudFlow = cinemaMediaHudFlow,
                                onClearCinemaHud = onClearCinemaHud,
                                primaryFocusRequester = nowPlayingPrimaryFocus,
                            )
                            NavTab.SETTINGS -> SettingsScreen(
                                session = activeSession,
                                repository = repository,
                                accentColor = activeAccent,
                                onOpenProfileSwitch = { pushRoute(DetailRoute.ProfileSwitch) },
                                onOpenServerLibrarySwitcher = { showServerLibrarySwitcher = true },
                                onOpenConnectModal = { showConnectModal = true },
                                onPreviewScreensaver = {
                                    runCatching { activeContentGroupRequester.saveFocusedChild() }
                                    showScreensaverPreview = true
                                },
                                onSignedOut = {
                                    backStack.clear()
                                    selectedTab = NavTab.HOME
                                },
                            )
                        }
                    }
                    }

                    // Layered DetailRoute stack preserves scroll/focus of covered parent routes
                    backStack.forEachIndexed { idx, stackRoute ->
                        val isTop = idx == backStack.lastIndex
                        val layerRequester = requesterFor(stackRoute)
                        key(stackRoute) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(AmpColors.Obsidian)
                                    .graphicsLayer { alpha = if (isTop) 1f else 0f }
                                    .then(
                                        if (!isTop) {
                                            Modifier.focusProperties {
                                                canFocus = false
                                                enter = { FocusRequester.Cancel }
                                            }
                                        } else Modifier
                                    )
                                    .focusRequester(layerRequester)
                                    .focusRestorer()
                                    .focusGroup(),
                            ) {
                                val route = stackRoute
                                when (route) {
                                    is DetailRoute.Album -> AlbumDetailScreen(
                                        albumRatingKey = route.ratingKey,
                                        repository = repository,
                                        paletteCache = paletteCache,
                                        currentPlayingTrackKey = currentPlayingKey,
                                        isPlaying = playbackState.isPlaying,
                                        onBack = ::popRoute,
                                        onOpenAlbum = { if (it.isNotBlank()) pushRoute(DetailRoute.Album(it)) },
                                        onOpenArtist = { if (it.isNotBlank()) pushRoute(DetailRoute.Artist(it)) },
                                        onPlayAlbum = { playAlbumDirectly(it, false) },
                                        onShowAlbumMenu = { pendingQuickAction = QuickActionTarget.Album(it) },
                                        onPlayTracks = ::playTracksAndFocus,
                                        onPlayNext = { tracks, label -> playbackController.playNext(tracks, label) },
                                        onAddToQueue = { tracks, label -> playbackController.appendToQueue(tracks, label) },
                                        onOpenTag = { tagType, tagKey, title ->
                                            pushRoute(DetailRoute.TagBrowse(tagType, tagKey, title))
                                        },
                                    )
                                    is DetailRoute.Artist -> ArtistDetailScreen(
                                        session = activeSession,
                                        artistRatingKey = route.ratingKey,
                                        repository = repository,
                                        paletteCache = paletteCache,
                                        currentPlayingTrackKey = currentPlayingKey,
                                        isPlaying = playbackState.isPlaying,
                                        onBack = ::popRoute,
                                        onOpenAlbum = { if (it.isNotBlank()) pushRoute(DetailRoute.Album(it)) },
                                        onOpenArtist = { if (it.isNotBlank()) pushRoute(DetailRoute.Artist(it)) },
                                        onPlayAlbum = { playAlbumDirectly(it, false) },
                                        onShowAlbumMenu = { pendingQuickAction = QuickActionTarget.Album(it) },
                                        onPlayTracks = ::playTracksAndFocus,
                                        onPlayNext = { tracks, label -> playbackController.playNext(tracks, label) },
                                        onAddToQueue = { tracks, label -> playbackController.appendToQueue(tracks, label) },
                                        onPlayVideoExtras = { videos, startIdx, artistName ->
                                            pushRoute(DetailRoute.VideoPlayer(videos, startIdx, artistName))
                                        },
                                    )
                                    is DetailRoute.Playlist -> FolderDetailScreen(
                                        mode = ContainerBrowseMode.PLAYLIST,
                                        session = activeSession,
                                        targetKey = route.ratingKey,
                                        title = route.title,
                                        breadcrumbs = listOf("Playlists", route.title),
                                        thumbPath = route.thumb,
                                        repository = repository,
                                        onBack = ::popRoute,
                                        onOpenSubfolder = { key, title ->
                                            pushRoute(DetailRoute.Folder(key, title, listOf(route.title, title)))
                                        },
                                        onOpenAlbum = { if (it.isNotBlank()) pushRoute(DetailRoute.Album(it)) },
                                        onOpenArtist = { if (it.isNotBlank()) pushRoute(DetailRoute.Artist(it)) },
                                        onPlayTracks = ::playTracksAndFocus,
                                        onPlayNext = { tracks, label -> playbackController.playNext(tracks, label) },
                                        onAddToQueue = { tracks, label -> playbackController.appendToQueue(tracks, label) },
                                        onToast = { msg -> playbackController.showToast(msg) },
                                        onPlaylistDeleted = ::popRoute,
                                    )
                                    is DetailRoute.Collection -> FolderDetailScreen(
                                        mode = ContainerBrowseMode.COLLECTION,
                                        session = activeSession,
                                        targetKey = route.ratingKey,
                                        title = route.title,
                                        breadcrumbs = listOf("Collections", route.title),
                                        thumbPath = route.thumb,
                                        repository = repository,
                                        onBack = ::popRoute,
                                        onOpenSubfolder = { key, title ->
                                            pushRoute(DetailRoute.Folder(key, title, listOf(route.title, title)))
                                        },
                                        onOpenAlbum = { if (it.isNotBlank()) pushRoute(DetailRoute.Album(it)) },
                                        onOpenArtist = { if (it.isNotBlank()) pushRoute(DetailRoute.Artist(it)) },
                                        onPlayTracks = ::playTracksAndFocus,
                                        onPlayNext = { tracks, label -> playbackController.playNext(tracks, label) },
                                        onAddToQueue = { tracks, label -> playbackController.appendToQueue(tracks, label) },
                                    )
                                    is DetailRoute.Folder -> FolderDetailScreen(
                                        mode = ContainerBrowseMode.FOLDER,
                                        session = activeSession,
                                        targetKey = route.folderKey,
                                        title = route.title,
                                        breadcrumbs = route.breadcrumbs,
                                        thumbPath = null,
                                        repository = repository,
                                        onBack = ::popRoute,
                                        onOpenSubfolder = { key, subTitle ->
                                            pushRoute(
                                                DetailRoute.Folder(
                                                    folderKey = key,
                                                    title = subTitle,
                                                    breadcrumbs = route.breadcrumbs + subTitle,
                                                )
                                            )
                                        },
                                        onOpenAlbum = { if (it.isNotBlank()) pushRoute(DetailRoute.Album(it)) },
                                        onOpenArtist = { if (it.isNotBlank()) pushRoute(DetailRoute.Artist(it)) },
                                        onPlayTracks = ::playTracksAndFocus,
                                        onPlayNext = { tracks, label -> playbackController.playNext(tracks, label) },
                                        onAddToQueue = { tracks, label -> playbackController.appendToQueue(tracks, label) },
                                    )
                                    is DetailRoute.TagBrowse -> TagBrowseScreen(
                                        session = activeSession,
                                        repository = repository,
                                        tagType = route.tagType,
                                        tagKey = route.tagKey,
                                        title = route.title,
                                        accentColor = activeAccent,
                                        onBack = ::popRoute,
                                        onOpenAlbum = { if (it.isNotBlank()) pushRoute(DetailRoute.Album(it)) },
                                        onQuickPlayAlbum = { playAlbumDirectly(it, false) },
                                        onShowAlbumMenu = { pendingQuickAction = QuickActionTarget.Album(it) },
                                    )
                                    is DetailRoute.SonicAdventure -> SonicAdventureScreen(
                                        mode = MixBuilderMode.SONIC_ADVENTURE,
                                        session = activeSession,
                                        repository = repository,
                                        initialSeeds = route.initialSeeds,
                                        accentColor = activeAccent,
                                        onBack = ::popRoute,
                                        onPlayTracks = ::playTracksAndFocus,
                                        onSaveMixAsPlaylist = { defTitle, tracks ->
                                            saveNewPlaylistTarget = defTitle to tracks
                                        },
                                    )
                                    is DetailRoute.ArtistMixBuilder -> SonicAdventureScreen(
                                        mode = MixBuilderMode.ARTIST_MIX,
                                        session = activeSession,
                                        repository = repository,
                                        initialSeeds = route.initialArtists,
                                        accentColor = activeAccent,
                                        onBack = ::popRoute,
                                        onPlayTracks = ::playTracksAndFocus,
                                        onSaveMixAsPlaylist = { defTitle, tracks ->
                                            saveNewPlaylistTarget = defTitle to tracks
                                        },
                                    )
                                    is DetailRoute.VideoPlayer -> VideoExtraPlayerOverlay(
                                        videos = route.videos,
                                        startIndex = route.startIndex,
                                        artistName = route.artistName,
                                        repository = repository,
                                        playbackController = playbackController,
                                        accentColor = activeAccent,
                                        onBack = ::popRoute,
                                    )
                                    DetailRoute.ProfileSwitch -> ProfileSwitchScreen(
                                        repository = repository,
                                        onBack = ::popRoute,
                                        onUserSwitched = {
                                            backStack.clear()
                                            selectedTab = NavTab.HOME
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                val keepAwake = playbackState.isPlaying && selectedTab == NavTab.NOW_PLAYING
                val activity = LocalContext.current as? ComponentActivity
                DisposableEffect(keepAwake) {
                    if (keepAwake) {
                        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    onDispose {
                        activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                if (playbackState.currentTrack != null &&
                    (selectedTab != NavTab.NOW_PLAYING || route != null) &&
                    route != DetailRoute.ProfileSwitch &&
                    route !is DetailRoute.VideoPlayer
                ) {
                    MiniPlayerBar(
                        playbackState = playbackState,
                        progressFlow = playbackController.progress,
                        onOpenNowPlaying = {
                            backStack.clear()
                            selectedTab = NavTab.NOW_PLAYING
                        },
                        onTogglePlayPause = { playbackController.togglePlayPause() },
                        onSkipPrevious = { playbackController.skipPrevious() },
                        onSkipNext = { playbackController.skipNext() },
                        miniBarGroupRequester = miniBarGroupRequester,
                        upTargetRequester = activeContentGroupRequester,
                    )
                }
            }

            // Floating AmpNavRail slides cleanly off-screen during Cinema Mode
            AmpNavRail(
                selectedTab = selectedTab,
                hasActiveTrack = playbackState.currentTrack != null,
                isPlaying = playbackState.isPlaying,
                showUpdateDot = updateReadyRelease != null,
                accentColor = activeAccent,
                navFocusRequester = navRailFocusRequester,
                contentEntryFocusRequester = if (isFullBleedNowPlaying && playbackState.currentTrack != null) nowPlayingPrimaryFocus else activeContentGroupRequester,
                canAcceptFocus = !effectiveCinemaMode,
                onSelectTab = { tab ->
                    backStack.clear()
                    pendingQuickAction = null
                    isCinemaMode = false
                    selectedTab = tab
                    pendingTabFocusTick++
                },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .graphicsLayer {
                        translationX = -80.dp.toPx() * cinemaNavProgress
                        alpha = 1f - cinemaNavProgress
                    },
            )
        }

        val actionTarget = pendingQuickAction
        if (actionTarget != null) {
            QuickActionDialog(
                target = actionTarget,
                accentColor = activeAccent,
                onDismiss = { pendingQuickAction = null },
                onPlayTrackNow = { track -> playTracksAndFocus(listOf(track), 0, false) },
                onPlayTrackNext = { track -> playbackController.playNext(listOf(track)) },
                onAddTrackToQueue = { track -> playbackController.appendToQueue(listOf(track)) },
                onStartTrackRadio = { track ->
                    scope.launch {
                        val radio = repository.getTrackRadioWithFallback(activeSession.musicSectionId, track)
                        playTracksAndFocus(listOf(track) + radio.tracks, 0, false)
                    }
                },
                onPlayAlbum = { key, shuffle -> playAlbumDirectly(key, shuffle) },
                onQueueAlbumNext = { key, title -> queueAlbumNext(key, title) },
                onAddAlbumToQueue = { key, title -> addAlbumToQueue(key, title) },
                onOpenAlbum = { key -> if (key.isNotBlank()) pushRoute(DetailRoute.Album(key)) },
                onPlayArtistTop = { key -> playArtistTop(key, false) },
                onShuffleArtist = { key -> playArtistTop(key, true) },
                onStartArtistRadio = { key -> startArtistRadio(key) },
                onOpenArtist = { key -> if (key.isNotBlank()) pushRoute(DetailRoute.Artist(key)) },
                onAddTrackToPlaylist = { track -> openPlaylistPicker(track.title, listOf(track)) },
                onAddAlbumToPlaylist = { key, title -> addAlbumToPlaylist(key, title) },
                onAddToSonicAdventure = { seed -> pushRoute(DetailRoute.SonicAdventure(listOf(seed))) },
                onStartArtistMix = { artist -> pushRoute(DetailRoute.ArtistMixBuilder(listOf(artist))) },
            )
        }

        if (showServerLibrarySwitcher) {
            ServerLibrarySwitcherDialog(
                session = activeSession,
                repository = repository,
                accentColor = activeAccent,
                onDismiss = { showServerLibrarySwitcher = false },
                onSwitched = { serverName, libTitle ->
                    backStack.clear()
                    playbackController.showToast("Switched to $libTitle on $serverName")
                },
            )
        }

        if (showConnectModal) {
            ConnectRoomsModal(
                session = activeSession,
                repository = repository,
                lanServiceManager = app.lanServiceManager,
                accentColor = activeAccent,
                onDismiss = { showConnectModal = false },
            )
        }

        val plPicker = playlistPickerTarget
        if (plPicker != null) {
            AddToPlaylistDialog(
                targetLabel = plPicker.first,
                playlists = playlistList,
                accentColor = activeAccent,
                onDismiss = { playlistPickerTarget = null },
                onSelectPlaylist = { pl ->
                    playlistPickerTarget = null
                    scope.launch {
                        val ok = repository.addTracksToPlaylist(pl.resolvedRatingKey, plPicker.second)
                        playbackController.showToast(
                            if (ok) "Added \"${plPicker.first}\" to ${pl.title}" else "Couldn't add to playlist"
                        )
                    }
                },
                onCreateNew = {
                    val pending = plPicker
                    playlistPickerTarget = null
                    saveNewPlaylistTarget = pending
                },
            )
        }

        val savePl = saveNewPlaylistTarget
        if (savePl != null) {
            SavePlaylistDialog(
                defaultTitle = savePl.first,
                trackCount = savePl.second.size,
                accentColor = activeAccent,
                onDismiss = { saveNewPlaylistTarget = null },
                onConfirmSave = { title ->
                    saveNewPlaylistTarget = null
                    scope.launch {
                        repository.createPlaylistFromTracks(title, savePl.second)
                        playbackController.showToast("Created playlist \"$title\"")
                    }
                },
            )
        }

        if (showScreensaverPreview) {
            ScreensaverPreviewOverlay(
                playbackState = playbackState,
                progressFlow = playbackController.progress,
                repository = repository,
                accentColor = activeAccent,
                onDismiss = { showScreensaverPreview = false },
            )
        }

        val toast = playbackState.toastMessage
        if (!toast.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 18.dp, end = 28.dp),
                shape = RoundedCornerShape(999.dp),
                color = activeAccent,
                shadowElevation = 12.dp,
            ) {
                Text(
                    text = toast,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color(0xFF121008),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun ScreensaverPreviewOverlay(
    playbackState: com.amptv.plex.audio.PlaybackUiState,
    progressFlow: StateFlow<com.amptv.plex.audio.PlaybackProgress>,
    repository: PlexRepository,
    accentColor: Color,
    onDismiss: () -> Unit,
) {
    val overlayFocus = remember { FocusRequester() }
    val density = LocalDensity.current.density
    var timeText by remember { mutableStateOf("") }
    var galleryItems by remember { mutableStateOf<List<PlexMetadata>>(emptyList()) }
    var galleryTick by remember { mutableIntStateOf(0) }
    val clock = rememberCinemaVisualClock(isPlaying = playbackState.isPlaying, active = true)
    val animatedPalette = rememberAnimatedDynamicPalette(playbackState.palette)
    val prog by progressFlow.collectAsState()
    val frac = if (prog.durationMs > 0L) (prog.positionMs.toFloat() / prog.durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    LaunchedEffect(Unit) {
        withFrameNanos {}
        runCatching { overlayFocus.requestFocus() }
        galleryItems = runCatching {
            repository.getCachedAlbums().ifEmpty { repository.getCachedRecentAlbums() }
        }.getOrDefault(emptyList())
        val fmt = SimpleDateFormat("h:mm", Locale.getDefault())
        while (isActive) {
            timeText = fmt.format(Date())
            delay(10_000L)
            galleryTick++
        }
    }

    val track = playbackState.currentTrack
    val fallback = if (galleryItems.isNotEmpty()) galleryItems[galleryTick % galleryItems.size] else null
    val artUrl = playbackState.artworkUrl ?: fallback?.let { repository.buildThumbUrl(it.bestThumb, 560) }
    val headline = track?.title ?: fallback?.title ?: "PleksAmp Studio"
    val subline = track?.let { listOfNotNull(it.grandparentTitle, it.parentTitle).joinToString(" • ") }
        ?: fallback?.parentTitle
        ?: "OLED Ambient Screensaver"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(overlayFocus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    onDismiss()
                    true
                } else false
            }
            .clickable { onDismiss() },
    ) {
        LiquidCinemaMeshBackdrop(
            palette = animatedPalette,
            clock = clock,
            cinemaBoost = 1f,
            modifier = Modifier.fillMaxSize(),
        )
        Text(
            text = timeText,
            style = MaterialTheme.typography.headlineMedium.copy(
                fontFeatureSettings = "tnum",
                fontSize = 26.sp,
                fontWeight = FontWeight.Light,
            ),
            color = AmpColors.TextPrimary.copy(alpha = 0.72f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 26.dp, end = 42.dp)
                .graphicsLayer {
                    clock.frameTick.longValue
                    val t = clock.orbitTimeSec
                    translationX = -sin(t * 0.055f) * 12f * density
                    translationY = -sin(t * 0.078f + 1.05f) * 7f * density
                },
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 56.dp)
                .graphicsLayer {
                    clock.frameTick.longValue
                    val t = clock.orbitTimeSec
                    translationX = sin(t * 0.055f) * 20f * density
                    translationY = sin(t * 0.078f + 1.05f) * 12f * density
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(38.dp),
        ) {
            if (artUrl != null) {
                Surface(
                    modifier = Modifier.size(224.dp),
                    shape = RoundedCornerShape(22.dp),
                    border = BorderStroke(1.dp, Color(0x38FFFFFF)),
                    shadowElevation = 24.dp,
                ) {
                    AsyncImage(
                        model = artUrl,
                        contentDescription = headline,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(22.dp)),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (track != null && playbackState.isPlaying) "NOW PLAYING  •  ${playbackState.audioBadge.ifBlank { "LOSSLESS" }}" else "PLEKSAMP GALLERY",
                    style = MaterialTheme.typography.labelMedium,
                    color = accentColor,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = headline,
                    style = MaterialTheme.typography.displaySmall,
                    color = AmpColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subline,
                    style = MaterialTheme.typography.titleLarge,
                    color = AmpColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(16.dp))
                LinearProgressIndicator(
                    progress = { frac },
                    color = accentColor,
                    trackColor = Color(0x33FFFFFF),
                    modifier = Modifier
                        .fillMaxWidth(0.84f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(99.dp)),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Press any button to exit preview",
                    style = MaterialTheme.typography.labelMedium,
                    color = AmpColors.TextMuted,
                )
            }
        }
    }
}
