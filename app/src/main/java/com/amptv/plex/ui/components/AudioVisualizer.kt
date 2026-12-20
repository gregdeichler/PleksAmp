package com.amptv.plex.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.amptv.plex.audio.DynamicPalette
import com.amptv.plex.audio.PlaybackProgress
import com.amptv.plex.data.local.VisualizerMode
import com.amptv.plex.data.local.VuMeterTheme
import com.amptv.plex.ui.components.visualizers.CinemaVisualClock
import com.amptv.plex.ui.components.visualizers.LiquidCinemaMeshBackdrop
import com.amptv.plex.ui.components.visualizers.MasteringVuConsole
import com.amptv.plex.ui.components.visualizers.ReferenceTurntableView
import com.amptv.plex.ui.components.visualizers.SilkAuroraCanvas
import com.amptv.plex.ui.components.visualizers.StereoOscilloscopeCanvas
import com.amptv.plex.ui.components.visualizers.StudioRtaConsole
import com.amptv.plex.ui.components.visualizers.rememberCinemaVisualClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Compatibility facade routing legacy visualizer call sites into the v4.0 modular
 * zero-allocation Studio Visualizer Suite.
 */
@Composable
fun CinemaMeshBackdrop(
    palette: DynamicPalette,
    modifier: Modifier = Modifier,
    clock: CinemaVisualClock = rememberCinemaVisualClock(isPlaying = false, active = true),
    cinemaBoost: Float = 0f,
) {
    LiquidCinemaMeshBackdrop(
        palette = palette,
        clock = clock,
        cinemaBoost = cinemaBoost,
        modifier = modifier.fillMaxSize(),
    )
}

@Composable
fun VinylTurntableView(
    artworkUrl: String?,
    title: String,
    isPlaying: Boolean,
    accentColor: Color,
    size: Dp = 186.dp,
    modifier: Modifier = Modifier,
    palette: DynamicPalette = DynamicPalette(accent = accentColor),
    progressFlow: StateFlow<PlaybackProgress> = MutableStateFlow(PlaybackProgress()),
    clock: CinemaVisualClock = rememberCinemaVisualClock(isPlaying = isPlaying, active = true),
) {
    ReferenceTurntableView(
        artworkUrl = artworkUrl,
        title = title,
        isPlaying = isPlaying,
        progressFlow = progressFlow,
        clock = clock,
        palette = palette,
        size = size,
        modifier = modifier,
    )
}

@Composable
fun DualVuMeters(
    isPlaying: Boolean,
    accentColor: Color,
    meterHeight: Dp = 68.dp,
    modifier: Modifier = Modifier,
    palette: DynamicPalette = DynamicPalette(accent = accentColor),
    vuTheme: VuMeterTheme = VuMeterTheme.ALBUM_ADAPTIVE,
    isCinema: Boolean = false,
    clock: CinemaVisualClock = rememberCinemaVisualClock(isPlaying = isPlaying, active = true),
) {
    MasteringVuConsole(
        clock = clock,
        palette = palette,
        vuTheme = vuTheme,
        isCinema = isCinema,
        modifier = modifier,
    )
}

@Composable
fun LiveAudioVisualizer(
    mode: VisualizerMode,
    isPlaying: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    palette: DynamicPalette = DynamicPalette(accent = accentColor),
    vuTheme: VuMeterTheme = VuMeterTheme.ALBUM_ADAPTIVE,
    barCount: Int = 64,
    isCinema: Boolean = false,
    clock: CinemaVisualClock = rememberCinemaVisualClock(isPlaying = isPlaying, active = true),
) {
    when (mode) {
        VisualizerMode.VU_METERS -> MasteringVuConsole(
            clock = clock,
            palette = palette,
            vuTheme = vuTheme,
            isCinema = isCinema,
            modifier = modifier,
        )
        VisualizerMode.SPECTRUM -> StudioRtaConsole(
            clock = clock,
            palette = palette,
            barCount = barCount,
            isCinema = isCinema,
            modifier = modifier,
        )
        VisualizerMode.AURORA -> SilkAuroraCanvas(
            clock = clock,
            palette = palette,
            isCinema = isCinema,
            modifier = modifier,
        )
        VisualizerMode.WAVEFORM -> StereoOscilloscopeCanvas(
            clock = clock,
            palette = palette,
            isCinema = isCinema,
            modifier = modifier,
        )
        else -> Unit
    }
}
