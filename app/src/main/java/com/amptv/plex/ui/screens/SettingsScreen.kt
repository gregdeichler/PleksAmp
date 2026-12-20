package com.amptv.plex.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.amptv.plex.AmpTvApplication
import com.amptv.plex.BuildConfig
import com.amptv.plex.audio.AudioSpectrumBus
import com.amptv.plex.audio.BiquadEqAudioProcessor
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.local.AudioOutputMode
import com.amptv.plex.data.local.EqPreset
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.components.AmpTvTextField
import com.amptv.plex.ui.theme.AmpColors
import com.amptv.plex.update.UpdateUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreen(
    session: AmpSession,
    repository: PlexRepository,
    accentColor: Color = AmpColors.Amber,
    onOpenProfileSwitch: () -> Unit,
    onOpenServerLibrarySwitcher: () -> Unit = {},
    onOpenConnectModal: () -> Unit = {},
    onPreviewScreensaver: () -> Unit = {},
    onSignedOut: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val app = LocalContext.current.applicationContext as? AmpTvApplication
    val telemetry by AudioSpectrumBus.telemetry.collectAsState()
    val updateState by (app?.githubUpdateManager?.state?.collectAsState() ?: remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) })
    val pendingScrobbles by (app?.scrobbleManager?.pendingCount?.collectAsState() ?: remember { mutableStateOf(0) })
    val scrobbleStatus by (app?.scrobbleManager?.statusMessage?.collectAsState() ?: remember { mutableStateOf<String?>(null) })
    val lanState by (app?.lanServiceManager?.uiState?.collectAsState() ?: remember { mutableStateOf(com.amptv.plex.lan.LanServerUiState()) })

    var statusMessage by remember { mutableStateOf<String?>(null) }
    var lastCrash by remember { mutableStateOf(app?.readLastCrashSummary()) }
    var showLbDialog by remember { mutableStateOf(false) }
    var wasShowingLb by remember { mutableStateOf(false) }
    var showLfmDialog by remember { mutableStateOf(false) }
    var wasShowingLfm by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val sectionFocusRequesters = remember { List(7) { FocusRequester() } }
    val lfmBtnFocus = remember { FocusRequester() }
    val phoneTokenFocus = remember { FocusRequester() }

    LaunchedEffect(showLbDialog) {
        if (wasShowingLb && !showLbDialog) {
            withFrameNanos {}
            runCatching { sectionFocusRequesters[3].requestFocus() }
        }
        wasShowingLb = showLbDialog
    }
    LaunchedEffect(showLfmDialog) {
        if (wasShowingLfm && !showLfmDialog) {
            withFrameNanos {}
            runCatching { lfmBtnFocus.requestFocus() }
        }
        wasShowingLfm = showLfmDialog
    }

    val jumpTargets = remember {
        listOf(
            "Audio" to 0,
            "EQ" to 1,
            "Connect" to 2,
            "Scrobbling" to 3,
            "Visual" to 4,
            "System" to 5,
            "Updates" to 6,
        )
    }

    // Pinned header + jump pills stay outside LazyColumn so clicking a jump pill NEVER unmounts itself!
    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 36.dp, end = 36.dp, top = 18.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineLarge,
                        color = AmpColors.TextPrimary,
                    )
                    Text(
                        text = "PleksAmp v${BuildConfig.VERSION_NAME} • ${session.serverName ?: "Plex"} (${session.musicSectionTitle ?: "—"})",
                        style = MaterialTheme.typography.bodyMedium,
                        color = accentColor,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
            }
            LazyRow(
                modifier = Modifier.focusRestorer(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(jumpTargets, key = { _, p -> "jmp_${p.first}" }) { _, (label, targetIdx) ->
                    AmpPillButton(
                        label = label,
                        compact = true,
                        accentColor = accentColor,
                        onClick = {
                            scope.launch {
                                listState.scrollToItem(targetIdx)
                                snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.index == targetIdx } }
                                    .first { it }
                                withFrameNanos {}
                                runCatching { sectionFocusRequesters[targetIdx].requestFocus() }
                            }
                        },
                    )
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 36.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
        // item index 0: Audio Engine & DSP Tuning
        item(key = "settings_audio") {
            val nonPcm = session.audioOutputMode != AudioOutputMode.PCM_DIRECT
            val dspBypassed = session.pureDirectEnabled || nonPcm
            val liveOut = telemetry.audioTrackOutputLabel.takeIf { it.isNotBlank() }
            val hdmiCapsSummary = buildString {
                append("HDMI Capabilities: ")
                append(if (telemetry.hdmiAc3Supported) "AC-3 ✓" else "AC-3 ✗")
                append(" • ")
                append(if (telemetry.hdmiEac3Supported) "E-AC-3 ✓" else "E-AC-3 ✗")
                if (telemetry.hdmiDtsSupported) append(" • DTS ✓")
            }
            val directSubtitle = when {
                nonPcm -> {
                    "Output: ${session.audioOutputMode.label} • DSP bypassed for encoded/offload output" +
                        (if (liveOut != null) " • Active: $liveOut" else "") +
                        " • $hdmiCapsSummary"
                }
                session.pureDirectEnabled -> {
                    "Pure Direct ACTIVE: Bit-Exact Bypass • Spatializer OFF" +
                        (if (liveOut != null) " • Active: $liveOut" else "") +
                        " • $hdmiCapsSummary"
                }
                else -> {
                    "Loudness leveling, preamp (${String.format("%+.1fdB", session.replayGainPreampDb)}), crossfade (${session.crossfadeOption.label}), balance & mono" +
                        (if (liveOut != null) " • Active: $liveOut" else "") +
                        " • $hdmiCapsSummary"
                }
            }

            fun applyDspAction(
                featureName: String,
                autoDisablePureDirect: Boolean,
                action: suspend () -> Unit,
            ) {
                if (nonPcm) {
                    val msg = "Switch Output Mode to PCM to use EQ & DSP"
                    statusMessage = msg
                    app?.playbackController?.showToast(msg)
                    return
                }
                scope.launch {
                    if (autoDisablePureDirect && session.pureDirectEnabled) {
                        repository.setPureDirect(false)
                        val msg = "Pure Direct turned OFF to apply $featureName"
                        statusMessage = msg
                        app?.playbackController?.showToast(msg)
                    }
                    action()
                }
            }

            SettingsCard(title = "Audio Engine & Tuning", subtitle = directSubtitle) {
                val outputWarn = telemetry.outputModeWarning
                LazyRow(
                    modifier = Modifier.focusRestorer { sectionFocusRequesters[0] },
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "audio_output_mode_cycle") {
                        AmpPillButton(
                            label = "Output: ${session.audioOutputMode.label}",
                            icon = Icons.Rounded.HighQuality,
                            compact = true,
                            selected = nonPcm,
                            accentColor = accentColor,
                            modifier = Modifier.focusRequester(sectionFocusRequesters[0]),
                            onClick = { scope.launch { repository.setAudioOutputMode(session.audioOutputMode.next()) } },
                        )
                    }
                    item(key = "pure_direct_toggle") {
                        AmpPillButton(
                            label = "Pure Direct: ${if (session.pureDirectEnabled) "ON" else "OFF"}",
                            icon = Icons.Rounded.HighQuality,
                            compact = true,
                            selected = session.pureDirectEnabled && !nonPcm,
                            accentColor = accentColor,
                            onClick = { scope.launch { repository.setPureDirect(!session.pureDirectEnabled) } },
                        )
                    }
                    item(key = "loudness_toggle") {
                        AmpPillButton(
                            label = "Loudness Leveling: ${if (session.loudnessLevelingEnabled) "ON" else "OFF"}",
                            icon = Icons.Rounded.Equalizer,
                            compact = true,
                            selected = session.loudnessLevelingEnabled && !dspBypassed,
                            accentColor = accentColor,
                            onClick = {
                                val next = !session.loudnessLevelingEnabled
                                applyDspAction("Loudness Leveling", autoDisablePureDirect = next) {
                                    repository.setLoudnessLeveling(next)
                                }
                            },
                        )
                    }
                    item(key = "crossfade_cycle") {
                        AmpPillButton(
                            label = "Crossfade: ${session.crossfadeOption.label}",
                            icon = Icons.Rounded.Tune,
                            compact = true,
                            selected = session.crossfadeOption != com.amptv.plex.data.local.CrossfadeOption.OFF && !dspBypassed,
                            accentColor = accentColor,
                            onClick = {
                                val next = session.crossfadeOption.next()
                                applyDspAction(
                                    "Crossfade",
                                    autoDisablePureDirect = next != com.amptv.plex.data.local.CrossfadeOption.OFF,
                                ) {
                                    repository.setCrossfadeOption(next)
                                }
                            },
                        )
                    }
                    item(key = "mono_toggle") {
                        AmpPillButton(
                            label = "Mono: ${if (session.monoDownmixEnabled) "ON" else "OFF"}",
                            compact = true,
                            selected = session.monoDownmixEnabled && !dspBypassed,
                            accentColor = accentColor,
                            onClick = {
                                val next = !session.monoDownmixEnabled
                                applyDspAction("Mono Downmix", autoDisablePureDirect = next) {
                                    repository.setMonoDownmix(next)
                                }
                            },
                        )
                    }
                }
                LazyRow(
                    modifier = Modifier.focusRestorer(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "preamp_minus") {
                        AmpPillButton(
                            label = "Preamp -0.5",
                            compact = true,
                            accentColor = accentColor,
                            onClick = {
                                val next = (session.replayGainPreampDb - 0.5f).coerceAtLeast(-6f)
                                applyDspAction("Preamp", autoDisablePureDirect = abs(next) > 0.05f) {
                                    repository.setReplayGainPreampDb(next)
                                }
                            },
                        )
                    }
                    item(key = "preamp_val") {
                        AmpPillButton(
                            label = String.format("Preamp: %+.1f dB", session.replayGainPreampDb),
                            compact = true,
                            selected = abs(session.replayGainPreampDb) > 0.05f && !dspBypassed,
                            accentColor = accentColor,
                            onClick = {
                                applyDspAction("Preamp Reset", autoDisablePureDirect = false) {
                                    repository.setReplayGainPreampDb(0f)
                                }
                            },
                        )
                    }
                    item(key = "preamp_plus") {
                        AmpPillButton(
                            label = "Preamp +0.5",
                            compact = true,
                            accentColor = accentColor,
                            onClick = {
                                val next = (session.replayGainPreampDb + 0.5f).coerceAtMost(6f)
                                applyDspAction("Preamp", autoDisablePureDirect = abs(next) > 0.05f) {
                                    repository.setReplayGainPreampDb(next)
                                }
                            },
                        )
                    }
                    item(key = "bal_l") {
                        AmpPillButton(
                            label = "Bal L",
                            compact = true,
                            accentColor = accentColor,
                            onClick = {
                                val next = (session.stereoBalance - 0.25f).coerceAtLeast(-1f)
                                applyDspAction("Stereo Balance", autoDisablePureDirect = abs(next) > 0.05f) {
                                    repository.setStereoBalance(next)
                                }
                            },
                        )
                    }
                    item(key = "bal_c") {
                        val balStr = when {
                            abs(session.stereoBalance) < 0.05f -> "Balance: Center"
                            session.stereoBalance < 0f -> "Balance: L ${(-session.stereoBalance * 100).roundToInt()}%"
                            else -> "Balance: R ${(session.stereoBalance * 100).roundToInt()}%"
                        }
                        AmpPillButton(
                            label = balStr,
                            compact = true,
                            selected = abs(session.stereoBalance) > 0.05f && !dspBypassed,
                            accentColor = accentColor,
                            onClick = {
                                applyDspAction("Balance Center", autoDisablePureDirect = false) {
                                    repository.setStereoBalance(0f)
                                }
                            },
                        )
                    }
                    item(key = "bal_r") {
                        AmpPillButton(
                            label = "Bal R",
                            compact = true,
                            accentColor = accentColor,
                            onClick = {
                                val next = (session.stereoBalance + 0.25f).coerceAtMost(1f)
                                applyDspAction("Stereo Balance", autoDisablePureDirect = abs(next) > 0.05f) {
                                    repository.setStereoBalance(next)
                                }
                            },
                        )
                    }
                }
                if (!outputWarn.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = AmpColors.ErrorSoft.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, AmpColors.ErrorSoft.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = outputWarn,
                            style = MaterialTheme.typography.bodySmall,
                            color = AmpColors.ErrorSoft,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }

        // item index 1: 10-Band EQ
        item(key = "settings_eq") {
            val nonPcm = session.audioOutputMode != AudioOutputMode.PCM_DIRECT
            val dspBypassed = session.pureDirectEnabled || nonPcm
            val activeBands = session.activeEqBandsDb
            val eqSubtitle = when {
                nonPcm -> "Bypassed in ${session.audioOutputMode.label} — switch Output Mode to PCM to use Parametric EQ"
                session.pureDirectEnabled -> "Bypassed while Pure Direct is ON — picking a preset or adjusting a band will disable Pure Direct"
                else -> "Preset: ${session.eqPreset.label} • Select any band and press OK, then ▲/▼ to tune (-12 to +12 dB)"
            }
            SettingsCard(title = "10-Band Parametric EQ & Acoustic DSP", subtitle = eqSubtitle) {
                LazyRow(
                    modifier = Modifier.focusRestorer { sectionFocusRequesters[1] },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(EqPreset.entries, key = { _, p -> p.name }) { idx, preset ->
                        AmpPillButton(
                            label = preset.label,
                            compact = true,
                            selected = session.eqPreset == preset && !dspBypassed,
                            accentColor = accentColor,
                            modifier = if (idx == 0) Modifier.focusRequester(sectionFocusRequesters[1]) else Modifier,
                            onClick = {
                                if (nonPcm) {
                                    val msg = "Switch Output Mode to PCM to use EQ & DSP"
                                    statusMessage = msg
                                    app?.playbackController?.showToast(msg)
                                } else {
                                    scope.launch {
                                        if (session.pureDirectEnabled && preset != EqPreset.FLAT) {
                                            repository.setPureDirect(false)
                                            val msg = "Pure Direct turned OFF to apply ${preset.label}"
                                            statusMessage = msg
                                            app?.playbackController?.showToast(msg)
                                        }
                                        repository.setEqPreset(preset)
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
                                if (nonPcm) {
                                    val msg = "Switch Output Mode to PCM to use EQ & DSP"
                                    statusMessage = msg
                                    app?.playbackController?.showToast(msg)
                                } else {
                                    scope.launch {
                                        repository.setCustomEqBands(List(10) { 0f })
                                        repository.setEqPreset(EqPreset.FLAT)
                                    }
                                }
                            },
                        )
                    }
                }

                EqResponseCurveCanvas(
                    bandsDb = activeBands,
                    bypassed = dspBypassed,
                    accentColor = accentColor,
                )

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
                            bypassed = dspBypassed,
                            modifier = Modifier.weight(1f),
                            onChangeGain = { newDb ->
                                if (nonPcm) {
                                    val msg = "Switch Output Mode to PCM to use EQ & DSP"
                                    statusMessage = msg
                                    app?.playbackController?.showToast(msg)
                                } else {
                                    val clamped = newDb.coerceIn(-12f, 12f)
                                    val nextBands = activeBands.toMutableList()
                                    nextBands[idx] = clamped
                                    scope.launch {
                                        if (session.pureDirectEnabled && abs(clamped) > 0.05f) {
                                            repository.setPureDirect(false)
                                            val msg = "Pure Direct turned OFF to apply Custom EQ"
                                            statusMessage = msg
                                            app?.playbackController?.showToast(msg)
                                        }
                                        repository.setCustomEqBands(nextBands)
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }

        // item index 3: Connect, Phone Web Remote & Multi-Room
        item(key = "settings_connect") {
            val lanSub = if (session.lanServerEnabled && lanState.running) {
                "Active at ${lanState.remoteUrl ?: "http://${lanState.ipAddress}:${lanState.port}/remote"} • Party Mode: ${if (session.partyJukeboxEnabled) "ON (PIN ${lanState.partyPin})" else "OFF"}"
            } else {
                "Off by default for zero idle sockets. Enable to use Phone Web Remote QR, Plex Companion Cast, or Whole-Home Sync."
            }
            SettingsCard(title = "Connect, Phone Web Remote & Multi-Box Sync", subtitle = lanSub) {
                LazyRow(
                    modifier = Modifier.focusRestorer { sectionFocusRequesters[2] },
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "lan_toggle") {
                        AmpPillButton(
                            label = "TV LAN Server: ${if (session.lanServerEnabled) "ON" else "OFF"}",
                            icon = Icons.Rounded.PhoneAndroid,
                            compact = true,
                            selected = session.lanServerEnabled,
                            accentColor = accentColor,
                            modifier = Modifier.focusRequester(sectionFocusRequesters[2]),
                            onClick = { scope.launch { repository.setLanServerEnabled(!session.lanServerEnabled) } },
                        )
                    }
                    item(key = "companion_toggle") {
                        AmpPillButton(
                            label = "Plex Companion: ${if (session.plexCompanionEnabled) "ON" else "OFF"}",
                            icon = Icons.Rounded.Cast,
                            compact = true,
                            selected = session.plexCompanionEnabled,
                            accentColor = accentColor,
                            onClick = {
                                scope.launch {
                                    if (!session.lanServerEnabled) repository.setLanServerEnabled(true)
                                    repository.setPlexCompanionEnabled(!session.plexCompanionEnabled)
                                }
                            },
                        )
                    }
                    item(key = "party_toggle") {
                        AmpPillButton(
                            label = "Party Jukebox: ${if (session.partyJukeboxEnabled) "ON" else "OFF"}",
                            compact = true,
                            selected = session.partyJukeboxEnabled,
                            accentColor = accentColor,
                            onClick = { scope.launch { repository.setPartyJukeboxEnabled(!session.partyJukeboxEnabled) } },
                        )
                    }
                    item(key = "avr_offset_minus") {
                        AmpPillButton(
                            label = "Sync -25ms",
                            compact = true,
                            accentColor = accentColor,
                            onClick = { scope.launch { repository.setSyncAvrOffsetMs((session.syncAvrOffsetMs - 25).coerceAtLeast(-300)) } },
                        )
                    }
                    item(key = "avr_offset_val") {
                        AmpPillButton(
                            label = "AVR Offset: ${session.syncAvrOffsetMs}ms",
                            compact = true,
                            selected = session.syncAvrOffsetMs != 0,
                            accentColor = accentColor,
                            onClick = { scope.launch { repository.setSyncAvrOffsetMs(0) } },
                        )
                    }
                    item(key = "avr_offset_plus") {
                        AmpPillButton(
                            label = "Sync +25ms",
                            compact = true,
                            accentColor = accentColor,
                            onClick = { scope.launch { repository.setSyncAvrOffsetMs((session.syncAvrOffsetMs + 25).coerceAtMost(300)) } },
                        )
                    }
                    item(key = "open_connect_qr") {
                        AmpPillButton(
                            label = "Open QR & Rooms",
                            icon = Icons.Rounded.QrCode2,
                            compact = true,
                            selected = true,
                            accentColor = accentColor,
                            onClick = onOpenConnectModal,
                        )
                    }
                }
            }
        }

        // item index 4: Scrobbling
        item(key = "settings_scrobble") {
            val lbSummary = if (session.listenBrainzEnabled && session.listenBrainzToken.isNotBlank()) {
                "ListenBrainz: ${session.listenBrainzUsername.ifBlank { "Connected" }}"
            } else "ListenBrainz: Off"
            val lfmSummary = if (session.lastFmEnabled && session.lastFmSessionKey.isNotBlank()) {
                "Last.fm: ${session.lastFmUsername.ifBlank { "Connected" }}"
            } else "Last.fm: Off"
            SettingsCard(
                title = "External Scrobbling (ListenBrainz & Last.fm)",
                subtitle = "$lbSummary  •  $lfmSummary  •  Offline Queue: $pendingScrobbles" +
                    (scrobbleStatus?.let { " • $it" }.orEmpty()),
            ) {
                LazyRow(
                    modifier = Modifier.focusRestorer { sectionFocusRequesters[3] },
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "lb_btn") {
                        AmpPillButton(
                            label = if (session.listenBrainzEnabled) "ListenBrainz: ON" else "Connect ListenBrainz",
                            icon = Icons.Rounded.CloudUpload,
                            compact = true,
                            selected = session.listenBrainzEnabled,
                            accentColor = accentColor,
                            modifier = Modifier.focusRequester(sectionFocusRequesters[3]),
                            onClick = { showLbDialog = true },
                        )
                    }
                    item(key = "lfm_btn") {
                        AmpPillButton(
                            label = if (session.lastFmEnabled) "Last.fm: ON" else "Connect Last.fm",
                            icon = Icons.Rounded.CloudUpload,
                            compact = true,
                            selected = session.lastFmEnabled,
                            accentColor = accentColor,
                            modifier = Modifier.focusRequester(lfmBtnFocus),
                            onClick = { showLfmDialog = true },
                        )
                    }
                    item(key = "phone_token_tip") {
                        AmpPillButton(
                            label = "Enter Tokens via Phone QR",
                            icon = Icons.Rounded.QrCode2,
                            compact = true,
                            accentColor = accentColor,
                            modifier = Modifier.focusRequester(phoneTokenFocus),
                            onClick = onOpenConnectModal,
                        )
                    }
                    if (pendingScrobbles > 0) {
                        item(key = "flush_scrobbles") {
                            AmpPillButton(
                                label = "Flush Pending ($pendingScrobbles)",
                                icon = Icons.Rounded.Refresh,
                                compact = true,
                                accentColor = accentColor,
                                onClick = {
                                    runCatching { phoneTokenFocus.requestFocus() }
                                    app?.scrobbleManager?.flushPendingNow()
                                    statusMessage = "Flushing queued offline scrobbles…"
                                },
                            )
                        }
                    }
                }
            }
        }

        // item index 4: Visual & Screensaver
        item(key = "settings_visual") {
            SettingsCard(
                title = "Visual Experience & TV Screensaver",
                subtitle = "7-mode Studio Visualizers, VU glass theme, Cinema timeout & Android TV Daydream",
            ) {
                LazyRow(
                    modifier = Modifier.focusRestorer { sectionFocusRequesters[4] },
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "viz_mode_cycle") {
                        AmpPillButton(
                            label = "Visualizer: ${session.visualizerMode.label}",
                            icon = Icons.Rounded.GraphicEq,
                            compact = true,
                            selected = true,
                            accentColor = accentColor,
                            modifier = Modifier.focusRequester(sectionFocusRequesters[4]),
                            onClick = { scope.launch { repository.setVisualizerMode(session.visualizerMode.next()) } },
                        )
                    }
                    item(key = "vu_theme_cycle") {
                        AmpPillButton(
                            label = "VU Glass: ${session.vuMeterTheme.label}",
                            icon = Icons.Rounded.Equalizer,
                            compact = true,
                            accentColor = accentColor,
                            onClick = { scope.launch { repository.setVuMeterTheme(session.vuMeterTheme.next()) } },
                        )
                    }
                    item(key = "cinema_timeout_cycle") {
                        AmpPillButton(
                            label = "Cinema Timeout: ${session.cinemaTimeout.label}",
                            icon = Icons.Rounded.AutoAwesome,
                            compact = true,
                            selected = session.cinemaTimeout != com.amptv.plex.data.local.CinemaTimeoutOption.OFF,
                            accentColor = accentColor,
                            onClick = { scope.launch { repository.setCinemaTimeout(session.cinemaTimeout.next()) } },
                        )
                    }
                    item(key = "cinema_lyrics_toggle") {
                        AmpPillButton(
                            label = "Cinema Lyrics: ${if (session.cinemaLyricsEnabled) "ON" else "OFF"}",
                            compact = true,
                            selected = session.cinemaLyricsEnabled,
                            accentColor = accentColor,
                            onClick = { scope.launch { repository.setCinemaLyricsEnabled(!session.cinemaLyricsEnabled) } },
                        )
                    }
                    item(key = "preview_screensaver") {
                        AmpPillButton(
                            label = "Preview Screensaver",
                            icon = Icons.Rounded.Slideshow,
                            compact = true,
                            accentColor = accentColor,
                            onClick = onPreviewScreensaver,
                        )
                    }
                }
            }
        }

        // item index 5: Server, Libraries & Account
        item(key = "settings_server") {
            SettingsCard(
                title = "Server, Libraries & Account",
                subtitle = "${session.serverName ?: "Unknown"} • ${session.serverUrl ?: ""} (${if (session.isLocalConnection) "Direct LAN" else "Remote"}) • Library: ${session.musicSectionTitle ?: "—"} • Profile: ${session.activeUserName ?: "Primary"}",
            ) {
                LazyRow(
                    modifier = Modifier.focusRestorer { sectionFocusRequesters[5] },
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "switch_lib") {
                        AmpPillButton(
                            label = "Switch Server / Library",
                            icon = Icons.Rounded.LibraryMusic,
                            selected = true,
                            accentColor = accentColor,
                            modifier = Modifier.focusRequester(sectionFocusRequesters[5]),
                            onClick = onOpenServerLibrarySwitcher,
                        )
                    }
                    item(key = "switch_user") {
                        AmpPillButton(
                            label = "Switch Home User",
                            icon = Icons.Rounded.People,
                            accentColor = accentColor,
                            onClick = onOpenProfileSwitch,
                        )
                    }
                    item(key = "reconnect_srv") {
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
                    }
                    item(key = "clear_cache") {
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
                    }
                    item(key = "sign_out") {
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
        }

        // item index 7: GitHub Auto-Updater
        item(key = "settings_updater") {
            val updateSub = when (val st = updateState) {
                UpdateUiState.Idle -> "Installed: v${BuildConfig.VERSION_NAME} • Repo: github.com/gregdeichler/PleksAmp"
                UpdateUiState.Checking -> "Checking GitHub Releases…"
                UpdateUiState.UpToDate -> "You are up to date (v${BuildConfig.VERSION_NAME})"
                is UpdateUiState.UpdateAvailable -> "New release ${st.release.versionTag} (${st.release.assetName}) available!"
                is UpdateUiState.Downloading -> "Downloading ${st.release.versionTag}: ${st.percent}%"
                is UpdateUiState.NeedsInstallPermission -> "Grant 'Install unknown apps' permission for PleksAmp, then press Back to install ${st.release.versionTag}"
                is UpdateUiState.ReadyToInstall -> "Downloaded ${st.release.versionTag} — ready to install"
                is UpdateUiState.Error -> st.message
            }
            SettingsCard(title = "App Updates (GitHub Releases)", subtitle = updateSub) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AmpPillButton(
                        label = "Check for Updates",
                        icon = Icons.Rounded.SystemUpdate,
                        compact = true,
                        selected = updateState is UpdateUiState.Idle || updateState is UpdateUiState.UpToDate,
                        accentColor = accentColor,
                        modifier = Modifier.focusRequester(sectionFocusRequesters[6]),
                        onClick = { app?.githubUpdateManager?.checkForUpdates(manual = true) },
                    )
                    AmpPillButton(
                        label = "Auto-Check: ${if (session.updateCheckOnLaunch) "ON" else "OFF"}",
                        compact = true,
                        selected = session.updateCheckOnLaunch,
                        accentColor = accentColor,
                        onClick = { scope.launch { repository.setUpdateCheckOnLaunch(!session.updateCheckOnLaunch) } },
                    )
                    when (val st = updateState) {
                        is UpdateUiState.UpdateAvailable -> {
                            AmpPillButton(
                                label = "Download & Install ${st.release.versionTag}",
                                icon = Icons.Rounded.SystemUpdate,
                                compact = true,
                                selected = true,
                                accentColor = accentColor,
                                onClick = {
                                    runCatching { sectionFocusRequesters[6].requestFocus() }
                                    app?.githubUpdateManager?.downloadAndInstall(st.release)
                                },
                            )
                        }
                        is UpdateUiState.NeedsInstallPermission -> {
                            AmpPillButton(
                                label = "Allow Install Unknown Apps",
                                compact = true,
                                selected = true,
                                accentColor = accentColor,
                                onClick = {
                                    runCatching { sectionFocusRequesters[6].requestFocus() }
                                    val opened = app?.githubUpdateManager?.openInstallUnknownAppsSettings() ?: false
                                    if (!opened) {
                                        statusMessage = "Open TV Settings → Apps → Special app access → Install unknown apps → PleksAmp"
                                    }
                                },
                            )
                        }
                        is UpdateUiState.ReadyToInstall -> {
                            AmpPillButton(
                                label = "Install ${st.release.versionTag}",
                                icon = Icons.Rounded.SystemUpdate,
                                compact = true,
                                selected = true,
                                accentColor = accentColor,
                                onClick = {
                                    runCatching { sectionFocusRequesters[6].requestFocus() }
                                    app?.githubUpdateManager?.triggerPendingInstall()
                                },
                            )
                        }
                        else -> Unit
                    }
                }
                val dl = updateState as? UpdateUiState.Downloading
                if (dl != null) {
                    LinearProgressIndicator(
                        progress = { (dl.percent / 100f).coerceIn(0f, 1f) },
                        color = accentColor,
                        trackColor = Color(0x33FFFFFF),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(99.dp)),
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
                                runCatching { sectionFocusRequesters[6].requestFocus() }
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

    if (showLbDialog && app != null) {
        ListenBrainzSetupDialog(
            currentToken = session.listenBrainzToken,
            enabled = session.listenBrainzEnabled,
            accentColor = accentColor,
            onDismiss = { showLbDialog = false },
            onDisconnect = {
                scope.launch { repository.clearListenBrainzSession() }
                showLbDialog = false
            },
            onConnectToken = { token ->
                scope.launch {
                    val res = app.scrobbleManager.connectListenBrainzToken(token)
                    res.onSuccess { user ->
                        statusMessage = "Connected ListenBrainz as $user"
                        showLbDialog = false
                    }.onFailure { err ->
                        statusMessage = err.message ?: "Invalid ListenBrainz token"
                    }
                }
            },
        )
    }

    if (showLfmDialog && app != null) {
        LastFmSetupDialog(
            initialApiKey = session.lastFmApiKey,
            initialApiSecret = session.lastFmApiSecret,
            initialUsername = session.lastFmUsername,
            connected = session.lastFmEnabled && session.lastFmSessionKey.isNotBlank(),
            accentColor = accentColor,
            onDismiss = { showLfmDialog = false },
            onDisconnect = {
                scope.launch { repository.clearLastFmSession() }
                showLfmDialog = false
            },
            onConnectMobile = { key, secret, user, pass ->
                scope.launch {
                    val res = app.scrobbleManager.connectLastFmMobile(key, secret, user, pass)
                    res.onSuccess { name ->
                        statusMessage = "Connected Last.fm as $name"
                        showLfmDialog = false
                    }.onFailure { err ->
                        statusMessage = err.message ?: "Last.fm auth failed"
                    }
                }
            },
        )
    }
}

@Composable
private fun ListenBrainzSetupDialog(
    currentToken: String,
    enabled: Boolean,
    accentColor: Color,
    onDismiss: () -> Unit,
    onDisconnect: () -> Unit,
    onConnectToken: (String) -> Unit,
) {
    var token by remember(currentToken) { mutableStateOf(currentToken) }
    val saveFocus = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        LaunchedEffect(Unit) {
            withFrameNanos {}
            delay(30L)
            runCatching { saveFocus.requestFocus() }
        }
        Box(
            modifier = Modifier.fillMaxSize().background(Color(0xC8040508)).focusGroup(),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.width(540.dp),
                shape = RoundedCornerShape(22.dp),
                color = AmpColors.SurfaceElevated,
                border = BorderStroke(1.5.dp, accentColor),
            ) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("ListenBrainz Setup", style = MaterialTheme.typography.headlineMedium, color = AmpColors.TextPrimary)
                    Text(
                        "Paste your user token from listenbrainz.org/settings (or open Connect QR on your phone and use the Scrobble Setup tab).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AmpColors.TextSecondary,
                    )
                    AmpTvTextField(
                        value = token,
                        onValueChange = { token = it },
                        placeholder = "ListenBrainz User Token",
                        accentColor = accentColor,
                        imeAction = ImeAction.Done,
                        onImeSubmit = { runCatching { saveFocus.requestFocus() } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AmpPillButton(
                            label = "Save & Verify",
                            selected = true,
                            accentColor = accentColor,
                            modifier = Modifier.focusRequester(saveFocus),
                            onClick = { onConnectToken(token) },
                        )
                        if (enabled) {
                            AmpPillButton(
                                label = "Disconnect",
                                accentColor = AmpColors.ErrorSoft,
                                onClick = {
                                    runCatching { saveFocus.requestFocus() }
                                    onDisconnect()
                                },
                            )
                        }
                        AmpPillButton(label = "Close", icon = Icons.Rounded.Close, accentColor = accentColor, onClick = onDismiss)
                    }
                }
            }
        }
    }
}

@Composable
private fun LastFmSetupDialog(
    initialApiKey: String,
    initialApiSecret: String,
    initialUsername: String,
    connected: Boolean,
    accentColor: Color,
    onDismiss: () -> Unit,
    onDisconnect: () -> Unit,
    onConnectMobile: (apiKey: String, apiSecret: String, username: String, password: String) -> Unit,
) {
    var apiKey by remember(initialApiKey) { mutableStateOf(initialApiKey) }
    var apiSecret by remember(initialApiSecret) { mutableStateOf(initialApiSecret) }
    var username by remember(initialUsername) { mutableStateOf(initialUsername) }
    var password by remember { mutableStateOf("") }
    val secretFocus = remember { FocusRequester() }
    val userFocus = remember { FocusRequester() }
    val passFocus = remember { FocusRequester() }
    val connectFocus = remember { FocusRequester() }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        LaunchedEffect(Unit) {
            withFrameNanos {}
            delay(30L)
            runCatching { connectFocus.requestFocus() }
        }
        Box(
            modifier = Modifier.fillMaxSize().background(Color(0xC8040508)).focusGroup(),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.width(560.dp),
                shape = RoundedCornerShape(22.dp),
                color = AmpColors.SurfaceElevated,
                border = BorderStroke(1.5.dp, accentColor),
            ) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Last.fm Scrobbling Setup", style = MaterialTheme.typography.headlineMedium, color = AmpColors.TextPrimary)
                    Text(
                        "Enter Last.fm API credentials (only your session key is stored; password is never saved). Tip: Use Phone Web Remote QR → Scrobble Setup to type on your phone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AmpColors.TextSecondary,
                    )
                    AmpTvTextField(
                        value = apiKey, onValueChange = { apiKey = it },
                        placeholder = "Last.fm API Key",
                        label = "API Key",
                        accentColor = accentColor,
                        imeAction = ImeAction.Next,
                        onImeSubmit = { runCatching { secretFocus.requestFocus() } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AmpTvTextField(
                        value = apiSecret, onValueChange = { apiSecret = it },
                        placeholder = "Last.fm API Secret",
                        label = "API Secret",
                        accentColor = accentColor,
                        imeAction = ImeAction.Next,
                        outerFocusRequester = secretFocus,
                        onImeSubmit = { runCatching { userFocus.requestFocus() } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AmpTvTextField(
                        value = username, onValueChange = { username = it },
                        placeholder = "Username",
                        label = "Username",
                        accentColor = accentColor,
                        imeAction = ImeAction.Next,
                        outerFocusRequester = userFocus,
                        onImeSubmit = { runCatching { passFocus.requestFocus() } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AmpTvTextField(
                        value = password, onValueChange = { password = it },
                        placeholder = "Password",
                        label = "Password",
                        isPassword = true,
                        accentColor = accentColor,
                        imeAction = ImeAction.Done,
                        outerFocusRequester = passFocus,
                        onImeSubmit = { runCatching { connectFocus.requestFocus() } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AmpPillButton(
                            label = "Connect",
                            selected = true,
                            accentColor = accentColor,
                            modifier = Modifier.focusRequester(connectFocus),
                            onClick = { onConnectMobile(apiKey, apiSecret, username, password) },
                        )
                        if (connected) {
                            AmpPillButton(
                                label = "Disconnect",
                                accentColor = AmpColors.ErrorSoft,
                                onClick = {
                                    runCatching { connectFocus.requestFocus() }
                                    onDisconnect()
                                },
                            )
                        }
                        AmpPillButton(label = "Close", icon = Icons.Rounded.Close, accentColor = accentColor, onClick = onDismiss)
                    }
                }
            }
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
                        Key.DirectionLeft, Key.DirectionRight -> true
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
