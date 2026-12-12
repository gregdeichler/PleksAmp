package com.amptv.plex.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.amptv.plex.AmpTvApplication
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    session: AmpSession,
    repository: PlexRepository,
    onOpenProfileSwitch: () -> Unit,
    onSignedOut: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val app = LocalContext.current.applicationContext as? AmpTvApplication
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var lastCrash by remember { mutableStateOf(app?.readLastCrashSummary()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 36.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "Settings",
            style = MaterialTheme.typography.displaySmall,
            color = AmpColors.TextPrimary,
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Connected Server: ${session.serverName ?: "Unknown"}",
                style = MaterialTheme.typography.titleLarge,
                color = AmpColors.TextPrimary,
            )
            Text(
                text = "${session.serverUrl ?: ""} (${if (session.isLocalConnection) "Direct LAN" else "Remote"})",
                style = MaterialTheme.typography.bodyLarge,
                color = AmpColors.TextSecondary,
            )
            Text(
                text = "Library: ${session.musicSectionTitle ?: "—"} • Profile: ${session.activeUserName ?: "Primary"}",
                style = MaterialTheme.typography.bodyLarge,
                color = AmpColors.TextSecondary,
            )
        }

        Spacer(Modifier.height(2.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AmpPillButton(
                label = "Loudness Leveling: ${if (session.loudnessLevelingEnabled) "ON" else "OFF"}",
                icon = Icons.Rounded.Equalizer,
                selected = session.loudnessLevelingEnabled,
                onClick = { scope.launch { repository.setLoudnessLeveling(!session.loudnessLevelingEnabled) } },
            )
            AmpPillButton(
                label = "Sweet Fades: ${if (session.sweetFadesEnabled) "ON" else "OFF"}",
                icon = Icons.Rounded.Tune,
                selected = session.sweetFadesEnabled,
                onClick = { scope.launch { repository.setSweetFades(!session.sweetFadesEnabled) } },
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AmpPillButton(
                label = "Visualizer: ${session.visualizerMode.label}",
                icon = Icons.Rounded.GraphicEq,
                selected = true,
                onClick = { scope.launch { repository.setVisualizerMode(session.visualizerMode.next()) } },
            )
            AmpPillButton(
                label = "OLED Ambient Mode: ${if (session.ambientModeEnabled) "ON" else "OFF"}",
                icon = Icons.Rounded.AutoAwesome,
                selected = session.ambientModeEnabled,
                onClick = { scope.launch { repository.setAmbientMode(!session.ambientModeEnabled) } },
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AmpPillButton(
                label = "Switch Plex Home User",
                icon = Icons.Rounded.People,
                onClick = onOpenProfileSwitch,
            )
            AmpPillButton(
                label = "Reconnect Server",
                icon = Icons.Rounded.Refresh,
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
                onClick = {
                    scope.launch {
                        repository.clearCache()
                        statusMessage = "Local library cache cleared."
                    }
                },
            )
            AmpPillButton(
                label = "Sign Out",
                icon = Icons.Rounded.Logout,
                onClick = {
                    scope.launch {
                        repository.signOut()
                        onSignedOut()
                    }
                },
            )
        }

        if (!statusMessage.isNullOrBlank()) {
            Text(
                text = statusMessage!!,
                style = MaterialTheme.typography.titleMedium,
                color = AmpColors.AmberSoft,
            )
        }

        if (!lastCrash.isNullOrBlank()) {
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
                        onClick = {
                            app?.clearCrashLog()
                            lastCrash = null
                        },
                    )
                }
            }
        }
    }
}
