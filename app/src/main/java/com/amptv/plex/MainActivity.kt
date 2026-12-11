package com.amptv.plex

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import coil3.compose.setSingletonImageLoaderFactory
import com.amptv.plex.audio.PlaybackController
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpNavRail
import com.amptv.plex.ui.components.MiniPlayerBar
import com.amptv.plex.ui.components.NavTab
import com.amptv.plex.ui.screens.AlbumDetailScreen
import com.amptv.plex.ui.screens.ArtistDetailScreen
import com.amptv.plex.ui.screens.AuthScreen
import com.amptv.plex.ui.screens.HomeScreen
import com.amptv.plex.ui.screens.LibraryScreen
import com.amptv.plex.ui.screens.NowPlayingScreen
import com.amptv.plex.ui.screens.ProfileSwitchScreen
import com.amptv.plex.ui.screens.RadioScreen
import com.amptv.plex.ui.screens.SearchScreen
import com.amptv.plex.ui.screens.SettingsScreen
import com.amptv.plex.ui.theme.AmpColors
import com.amptv.plex.ui.theme.AmpTheme
import kotlinx.coroutines.launch

private sealed interface DetailRoute {
    data class Album(val ratingKey: String) : DetailRoute
    data class Artist(val ratingKey: String) : DetailRoute
    data object ProfileSwitch : DetailRoute
}

class MainActivity : ComponentActivity() {

    private lateinit var playbackController: PlaybackController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as AmpTvApplication
        playbackController = app.playbackController
        playbackController.connect()

        setContent {
            setSingletonImageLoaderFactory { app.imageLoader }
            AmpTheme {
                AmpTvRoot(
                    repository = app.repository,
                    playbackController = playbackController,
                )
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                playbackController.togglePlayPause()
                true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                playbackController.skipNext()
                true
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                playbackController.skipPrevious()
                true
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                playbackController.seekBy(15_000L)
                true
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                playbackController.seekBy(-15_000L)
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }
}

@Composable
private fun AmpTvRoot(
    repository: PlexRepository,
    playbackController: PlaybackController,
) {
    val scope = rememberCoroutineScope()
    val session by repository.sessionFlow.collectAsState(initial = null)
    val playbackState by playbackController.state.collectAsState()
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        repository.initSession()
        initialized = true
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
    var detailRoute by remember { mutableStateOf<DetailRoute?>(null) }

    BackHandler(enabled = detailRoute != null || selectedTab != NavTab.HOME) {
        if (detailRoute != null) {
            detailRoute = null
        } else {
            selectedTab = NavTab.HOME
        }
    }

    fun playTracksAndFocus(tracks: List<PlexMetadata>, startIndex: Int, shuffle: Boolean) {
        if (tracks.isEmpty()) return
        playbackController.playTracks(tracks, startIndex, shuffle)
        detailRoute = null
        selectedTab = NavTab.NOW_PLAYING
    }

    fun playStation(station: PlexMetadata) {
        scope.launch {
            val tracks = repository.startStationOrRadio(station.key, activeSession.machineIdentifier)
            if (tracks.isNotEmpty()) {
                playTracksAndFocus(tracks, 0, false)
            }
        }
    }

    fun playPlaylist(playlist: PlexMetadata) {
        scope.launch {
            val tracks = repository.getPlaylistTracks(playlist.ratingKey)
            if (tracks.isNotEmpty()) {
                playTracksAndFocus(tracks, 0, false)
            }
        }
    }

    fun playTagMix(tagType: String, tagKey: String) {
        val sectionId = activeSession.musicSectionId ?: return
        scope.launch {
            val tracks = repository.getTracksForTag(sectionId, tagType, tagKey)
            if (tracks.isNotEmpty()) {
                playTracksAndFocus(tracks, 0, true)
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(AmpColors.Obsidian),
    ) {
        AmpNavRail(
            selectedTab = selectedTab,
            hasActiveTrack = playbackState.currentTrack != null,
            isPlaying = playbackState.isPlaying,
            onSelectTab = { tab ->
                detailRoute = null
                selectedTab = tab
            },
        )

        Box(modifier = Modifier.weight(1f).fillMaxSize()) {
            val route = detailRoute
            if (route != null) {
                when (route) {
                    is DetailRoute.Album -> AlbumDetailScreen(
                        albumRatingKey = route.ratingKey,
                        repository = repository,
                        onBack = { detailRoute = null },
                        onOpenAlbum = { detailRoute = DetailRoute.Album(it) },
                        onPlayTracks = ::playTracksAndFocus,
                        onPlayNext = { playbackController.playNext(it) },
                    )
                    is DetailRoute.Artist -> ArtistDetailScreen(
                        session = activeSession,
                        artistRatingKey = route.ratingKey,
                        repository = repository,
                        onBack = { detailRoute = null },
                        onOpenAlbum = { detailRoute = DetailRoute.Album(it) },
                        onPlayTracks = ::playTracksAndFocus,
                    )
                    DetailRoute.ProfileSwitch -> ProfileSwitchScreen(
                        repository = repository,
                        onBack = { detailRoute = null },
                        onUserSwitched = {
                            detailRoute = null
                            selectedTab = NavTab.HOME
                        },
                    )
                }
            } else {
                when (selectedTab) {
                    NavTab.HOME -> HomeScreen(
                        session = activeSession,
                        repository = repository,
                        onOpenAlbum = { detailRoute = DetailRoute.Album(it) },
                        onOpenArtist = { detailRoute = DetailRoute.Artist(it) },
                        onPlayTrack = { playTracksAndFocus(listOf(it), 0, false) },
                        onPlayStation = ::playStation,
                    )
                    NavTab.LIBRARY -> LibraryScreen(
                        session = activeSession,
                        repository = repository,
                        onOpenAlbum = { detailRoute = DetailRoute.Album(it) },
                        onOpenArtist = { detailRoute = DetailRoute.Artist(it) },
                        onPlayPlaylist = ::playPlaylist,
                    )
                    NavTab.RADIO -> RadioScreen(
                        session = activeSession,
                        repository = repository,
                        onPlayStation = ::playStation,
                        onPlayTagMix = ::playTagMix,
                    )
                    NavTab.SEARCH -> SearchScreen(
                        session = activeSession,
                        repository = repository,
                        onOpenAlbum = { detailRoute = DetailRoute.Album(it) },
                        onOpenArtist = { detailRoute = DetailRoute.Artist(it) },
                        onPlayTrack = { playTracksAndFocus(listOf(it), 0, false) },
                    )
                    NavTab.NOW_PLAYING -> NowPlayingScreen(
                        playbackState = playbackState,
                        controller = playbackController,
                        ambientEnabledSetting = activeSession.ambientModeEnabled,
                        visualizerMode = activeSession.visualizerMode,
                        onCycleVisualizer = {
                            scope.launch {
                                repository.setVisualizerMode(activeSession.visualizerMode.next())
                            }
                        },
                    )
                    NavTab.SETTINGS -> SettingsScreen(
                        session = activeSession,
                        repository = repository,
                        onOpenProfileSwitch = { detailRoute = DetailRoute.ProfileSwitch },
                        onSignedOut = {
                            detailRoute = null
                            selectedTab = NavTab.HOME
                        },
                    )
                }
            }

            if (playbackState.currentTrack != null && selectedTab != NavTab.NOW_PLAYING && detailRoute != DetailRoute.ProfileSwitch) {
                MiniPlayerBar(
                    playbackState = playbackState,
                    onOpenNowPlaying = {
                        detailRoute = null
                        selectedTab = NavTab.NOW_PLAYING
                    },
                    onTogglePlayPause = { playbackController.togglePlayPause() },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}
