package com.amptv.plex.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import com.amptv.plex.AmpTvApplication
import com.amptv.plex.BuildConfig
import com.amptv.plex.audio.AudioSpectrumBus
import com.amptv.plex.audio.BiquadEqAudioProcessor
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.local.EqPreset
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.launch
import kotlin.math.ln
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    session: AmpSession,
    repository: PlexRepository,
    accentColor: Color = AmpColors.Amber,
    onOpenProfileSwitch: () -> Unit,
    onPreviewScreensaver: () -> Unit = {},
    onSignedOut: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val app = LocalContext.current.applicationContext as? AmpTvApplication
    val telemetry by AudioSpectrumBus.telemetry.collectAsState()
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var lastCrash by remember { mutableStateOf(app?.readLastCrashSummary()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 36.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item(key = "settings_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.displaySmall,
                        color = AmpColors.TextPrimary,
                    )
                    Text(
                        text = "PleksAmp v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = accentColor,
                    )
                }
            }
        }

        item(key = "settings_audio") {
            val directSubtitle = if (session.pureDirectEnabled) {
                "Pure Direct ACTIVE: 10-Band EQ, ReplayGain, and Sweet Fades are bit-bypassed" +
                    if (telemetry.hardwareDirectSupported) " • Hardware Direct PCM ready" else ""
            } else {
                "Playback DSP, Pure Direct bit-perfect bypass, loudness leveling, and ramp-aware Sweet Fades"
            }
            SettingsCard(title = "Audio Engine", subtitle = directSubtitle) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    item(key = "pure_direct_toggle") {
                        AmpPillButton(
                            label = "Pure Direct: ${if (session.pureDirectEnabled) "ON" else "OFF"}",
                            icon = Icons.Rounded.HighQuality,
                            selected = session.pureDirectEnabled,
                            accentColor = accentColor,
                            onClick = { scope.launch { repository.setPureDirect(!session.pureDirectEnabled) } },
                        )
                    }
                    item(key = "loudness_toggle") {
                        AmpPillButton(
                            label = "Loudness Leveling: ${if (session.loudnessLevelingEnabled) "ON" else "OFF"}",
                            icon = Icons.Rounded.Equalizer,
                            selected = session.loudnessLevelingEnabled && !session.pureDirectEnabled,
                            accentColor = accentColor,
                            onClick = { scope.launch { repository.setLoudnessLeveling(!session.loudnessLevelingEnabled) } },
                        )
                    }
                    item(key = "sweet_fades_toggle") {
                        AmpPillButton(
                            label = "Sweet Fades: ${if (session.sweetFadesEnabled) "ON" else "OFF"}",
                            icon = Icons.Rounded.Tune,
                            selected = session.sweetFadesEnabled && !session.pureDirectEnabled,
                            accentColor = accentColor,
                            onClick = { scope.launch { repository.setSweetFades(!session.sweetFadesEnabled) } },
                        )
                    }
                }
            }
        }

        item(key = "settings_eq") {
            val activeBands = session.activeEqBandsDb
            val eqSubtitle = if (session.pureDirectEnabled) {
                "Bypassed while Pure Direct is ON — turn off Pure Direct to engage Parametric EQ"
            } else {
                "Preset: ${session.eqPreset.label} • Select any band and press OK, then ▲/▼ to tune (-12 to +12 dB)"
            }
            SettingsCard(title = "10-Band Parametric EQ & Acoustic DSP", subtitle = eqSubtitle) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(EqPreset.entries, key = { _, p -> p.name }) { _, preset ->
                        AmpPillButton(
                            label = preset.label,
                            compact = true,
                            selected = session.eqPreset == preset && !session.pureDirectEnabled,
                            accentColor = accentColor,
                            onClick = {
                                scope.launch {
                                    if (preset != EqPreset.CUSTOM) {
                                        repository.setEqPreset(preset)
                                    } else {
                                        repository.setEqPreset(EqPreset.CUSTOM)
                                    }
                                }
                            },
                        )
                    }
                    item(key = "eq_reset") {
                        AmpPillButton(
                            label = "Reset Flat",
                            compact = true,
                            accentColor = accentColor,
                            onClick = {
                                scope.launch {
                                    repository.setCustomEqBands(List(10) { 0f })
                                    repository.setEqPreset(EqPreset.FLAT)
                                }
                            },
                        )
                    }
                }

                // Real-time 10-band frequency response curve preview
                EqResponseCurveCanvas(
                    bandsDb = activeBands,
                    bypassed = session.pureDirectEnabled,
                    accentColor = accentColor,
                )

                // 10-Band Interactive Equalizer Sliders (arm with OK to tune ▲/▼ so scrolling isn't trapped)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BiquadEqAudioProcessor.BAND_LABELS.forEachIndexed { idx, freqLabel ->
                        val db = activeBands.getOrElse(idx) { 0f }
                        EqBandControl(
                            freqLabel = freqLabel,
                            gainDb = db,
                            accentColor = accentColor,
                            bypassed = session.pureDirectEnabled,
                            modifier = Modifier.weight(1f),
                            onChangeGain = { newDb ->
                                val nextBands = activeBands.toMutableList()
                                nextBands[idx] = newDb.coerceIn(-12f, 12f)
                                scope.launch {
                                    repository.setCustomEqBands(nextBands)
                                }
                            },
                        )
                    }
                }
            }
        }

        item(key = "settings_visual") {
            SettingsCard(
                title = "Visual Experience & TV Screensaver",
                subtitle = "Stage visualizer, OLED protection & Android TV Daydream ('PleksAmp Studio Screensaver')",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AmpPillButton(
                        label = "Visualizer: ${session.visualizerMode.label}",
                        icon = Icons.Rounded.GraphicEq,
                        selected = true,
                        accentColor = accentColor,
                        onClick = { scope.launch { repository.setVisualizerMode(session.visualizerMode.next()) } },
                    )
                    AmpPillButton(
                        label = "OLED Ambient Mode: ${if (session.ambientModeEnabled) "ON" else "OFF"}",
                        icon = Icons.Rounded.AutoAwesome,
                        selected = session.ambientModeEnabled,
                        accentColor = accentColor,
                        onClick = { scope.launch { repository.setAmbientMode(!session.ambientModeEnabled) } },
                    )
                    AmpPillButton(
                        label = "Preview Screensaver",
                        icon = Icons.Rounded.Slideshow,
                        accentColor = accentColor,
                        onClick = onPreviewScreensaver,
                    )
                }
            }
        }

        item(key = "settings_server") {
            SettingsCard(
                title = "Server & Account",
                subtitle = "${session.serverName ?: "Unknown"} • ${session.serverUrl ?: ""} (${if (session.isLocalConnection) "Direct LAN" else "Remote"}) • Library: ${session.musicSectionTitle ?: "—"} • Profile: ${session.activeUserName ?: "Primary"}",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AmpPillButton(
                        label = "Switch Home User",
                        icon = Icons.Rounded.People,
                        accentColor = accentColor,
                        onClick = onOpenProfileSwitch,
                    )
                    AmpPillButton(
                        label = "Reconnect Server",
                        icon = Icons.Rounded.Refresh,
                        accentColor = accentColor,
                        onClick = {
                            scope.launch {
                                statusMessage = "Probing Plex server connections…"
                                val servers = runCatching { repository.discoverServers() }.getOrDefault(emptyList())
                                val match = servers.firstOrNull { it.resource.clientIdentifier == session.machineIdentifier }
                                    ?: servers.firstOrNull()
                                if (match != null) {
                                    runCatching { repository.selectServer(match) }
                                    statusMessage = "Reconnected to ${match.resource.name} (${if (match.bestConnection.local) "Direct LAN" else "Remote"})."
                                } else {
                                    statusMessage = "Could not reach Plex server right now."
                                }
                            }
                        },
                    )
                    AmpPillButton(
                        label = "Clear Cache",
                        icon = Icons.Rounded.CleaningServices,
                        accentColor = accentColor,
                        onClick = {
                            scope.launch {
                                app?.paletteCache?.clear()
                                repository.clearCache()
                                statusMessage = "Local library and palette caches cleared."
                            }
                        },
                    )
                    AmpPillButton(
                        label = "Sign Out",
                        icon = Icons.AutoMirrored.Rounded.Logout,
                        accentColor = accentColor,
                        onClick = {
                            scope.launch {
                                app?.paletteCache?.clear()
                                repository.signOut()
                                onSignedOut()
                            }
                        },
                    )
                }
            }
        }

        if (!statusMessage.isNullOrBlank()) {
            item(key = "settings_status") {
                Text(
                    text = statusMessage!!,
                    style = MaterialTheme.typography.titleMedium,
                    color = accentColor,
                )
            }
        }

        if (!lastCrash.isNullOrBlank()) {
            item(key = "settings_crash") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0x33FF5252),
                    border = BorderStroke(1.dp, Color(0x88FF5252)),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Last Recorded Error: $lastCrash",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AmpColors.TextPrimary,
                        )
                        AmpPillButton(
                            label = "Dismiss Log",
                            accentColor = accentColor,
                            onClick = {
                                app?.clearCrashLog()
                                lastCrash = null
                            },
                        )
                    }
                }
            }
        }

        item(key = "settings_bottom_pad") {
            Spacer(Modifier.height(72.dp))
        }
    }
}

@Composable
private fun EqResponseCurveCanvas(
    bandsDb: List<Float>,
    bypassed: Boolean,
    accentColor: Color,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(74.dp),
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF0A0D14),
        border = BorderStroke(1.dp, AmpColors.DividerSubtle),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            val midY = size.height / 2f
            drawLine(
                color = Color(0x28FFFFFF),
                start = Offset(0f, midY),
                end = Offset(size.width, midY),
                strokeWidth = 1f,
            )
            val curveColor = if (bypassed) AmpColors.TextMuted else accentColor
            val path = Path()
            val fillPath = Path()
            val minLog = ln(25.0)
            val maxLog = ln(20000.0)
            val steps = 64
            for (s in 0..steps) {
                val frac = s / steps.toFloat()
                val freq = kotlin.math.exp(minLog + (maxLog - minLog) * frac)
                val db = if (bypassed) 0f else BiquadEqAudioProcessor.evaluateMagnitudeDb(freq, 44100.0, bandsDb).toFloat()
                val x = frac * size.width
                val y = (midY - (db / 12f) * (size.height * 0.44f)).coerceIn(2f, size.height - 2f)
                if (s == 0) {
                    path.moveTo(x, y)
                    fillPath.moveTo(x, midY)
                    fillPath.lineTo(x, y)
                } else {
                    path.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo(size.width, midY)
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(curveColor.copy(alpha = 0.28f), Color.Transparent),
                ),
            )
            drawPath(
                path = path,
                color = curveColor,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun EqBandControl(
    freqLabel: String,
    gainDb: Float,
    accentColor: Color,
    bypassed: Boolean,
    modifier: Modifier = Modifier,
    onChangeGain: (Float) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var armed by remember { mutableStateOf(false) }

    LaunchedEffect(focused) {
        if (!focused) armed = false
    }
    BackHandler(enabled = armed) {
        armed = false
    }

    val frac = ((gainDb + 12f) / 24f).coerceIn(0f, 1f)
    val dbInt = gainDb.roundToInt()

    Surface(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && armed) {
                    when (ev.key) {
                        Key.DirectionUp -> {
                            onChangeGain((gainDb + 1f).coerceAtMost(12f))
                            true
                        }
                        Key.DirectionDown -> {
                            onChangeGain((gainDb - 1f).coerceAtLeast(-12f))
                            true
                        }
                        else -> false
                    }
                } else false
            }
            .clickable { armed = !armed },
        shape = RoundedCornerShape(12.dp),
        color = when {
            armed -> accentColor.copy(alpha = 0.22f)
            focused -> AmpColors.SurfaceElevated
            else -> Color(0xFF0C0F16)
        },
        border = when {
            armed -> BorderStroke(1.5.dp, accentColor)
            focused -> BorderStroke(1.5.dp, accentColor.copy(alpha = 0.72f))
            else -> BorderStroke(1.dp, AmpColors.DividerSubtle)
        },
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = if (dbInt > 0) "+$dbInt" else "$dbInt",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (bypassed) AmpColors.TextMuted else if (dbInt != 0 || focused) accentColor else AmpColors.TextSecondary,
            )
            Box(
                modifier = Modifier
                    .width(8.dp)
                    .height(54.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(Color(0x28FFFFFF)),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((54f * frac).dp.coerceAtLeast(4.dp))
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (bypassed) AmpColors.TextMuted else accentColor),
                )
            }
            Text(
                text = if (armed) "▲▼" else freqLabel,
                style = MaterialTheme.typography.labelSmall,
                color = if (armed) accentColor else AmpColors.TextMuted,
            )
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = AmpColors.Surface,
        border = BorderStroke(1.dp, AmpColors.DividerSubtle),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = AmpColors.TextPrimary,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AmpColors.TextSecondary,
                )
            }
            content()
        }
    }
}
