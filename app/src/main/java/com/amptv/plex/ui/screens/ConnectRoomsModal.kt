package com.amptv.plex.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.Sync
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.lan.LanServiceManager
import com.amptv.plex.lan.SyncRole
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.components.QrCodeCanvas
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ConnectRoomsModal(
    session: AmpSession,
    repository: PlexRepository,
    lanServiceManager: LanServiceManager,
    accentColor: Color = AmpColors.Amber,
    initialTab: Int = 0,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val lanState by lanServiceManager.uiState.collectAsState()
    val peers by lanServiceManager.peers.collectAsState()
    val syncStatus by lanServiceManager.syncEngine.syncStatus.collectAsState()
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }

    val primaryFocus = remember { FocusRequester() }
    val enableServerFocus = remember { FocusRequester() }
    val partyModeFocus = remember { FocusRequester() }
    val refreshPeersFocus = remember { FocusRequester() }
    var prevServerRunning by remember { mutableStateOf(session.lanServerEnabled && lanState.running) }
    var peersListFocused by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        LaunchedEffect(Unit) {
            if (session.lanServerEnabled) lanServiceManager.refreshPeers()
            withFrameNanos {}
            delay(30L)
            runCatching { primaryFocus.requestFocus() }
        }
        val serverRunning = session.lanServerEnabled && lanState.running
        LaunchedEffect(activeTab, serverRunning) {
            if (activeTab == 0 && serverRunning != prevServerRunning) {
                withFrameNanos {}
                delay(20L)
                runCatching {
                    if (serverRunning) partyModeFocus.requestFocus() else enableServerFocus.requestFocus()
                }
            }
            prevServerRunning = serverRunning
        }
        LaunchedEffect(peers.size) {
            if (activeTab == 1 && peers.isEmpty() && peersListFocused) {
                peersListFocused = false
                withFrameNanos {}
                runCatching { refreshPeersFocus.requestFocus() }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xC8040508))
                .focusGroup(),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.width(740.dp),
                shape = RoundedCornerShape(24.dp),
                color = AmpColors.SurfaceElevated,
                border = BorderStroke(1.5.dp, accentColor.copy(alpha = 0.7f)),
                shadowElevation = 28.dp,
            ) {
                Column(modifier = Modifier.padding(24.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AmpPillButton(
                                label = "Phone Remote & Party",
                                icon = Icons.Rounded.PhoneAndroid,
                                compact = true,
                                selected = activeTab == 0,
                                accentColor = accentColor,
                                modifier = Modifier.focusRequester(primaryFocus),
                                onClick = { activeTab = 0 },
                            )
                            AmpPillButton(
                                label = "Rooms & Sync (${peers.size})",
                                icon = Icons.Rounded.SpeakerGroup,
                                compact = true,
                                selected = activeTab == 1,
                                accentColor = accentColor,
                                onClick = {
                                    activeTab = 1
                                    if (session.lanServerEnabled) lanServiceManager.refreshPeers()
                                },
                            )
                        }
                        AmpPillButton(
                            label = "Close",
                            icon = Icons.Rounded.Close,
                            compact = true,
                            accentColor = accentColor,
                            onClick = onDismiss,
                        )
                    }

                    Spacer(Modifier.height(18.dp))

                    if (activeTab == 0) {
                        if (!session.lanServerEnabled || !lanState.running) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = AmpColors.Surface,
                                border = BorderStroke(1.dp, AmpColors.Divider),
                            ) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text(
                                        text = "Phone Web Remote, Plex Companion & Multi-Box Sync",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = AmpColors.TextPrimary,
                                    )
                                    Text(
                                        text = "TV LAN services stay off by default to keep idle memory minimal. Enable them with 1 click to scan QR, control from any phone, accept Plex casts, or sync rooms.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = AmpColors.TextSecondary,
                                    )
                                    AmpPillButton(
                                        label = "Enable TV Server & Show QR",
                                        icon = Icons.Rounded.QrCode2,
                                        selected = true,
                                        accentColor = accentColor,
                                        modifier = Modifier.focusRequester(enableServerFocus),
                                        onClick = { scope.launch { repository.setLanServerEnabled(true) } },
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(22.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val qrUrl = lanState.remoteUrl ?: "http://127.0.0.1:${lanState.port}/remote"
                                QrCodeCanvas(content = qrUrl, sizeDp = 186.dp)
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "Scan with Phone Camera",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = AmpColors.TextPrimary,
                                    )
                                    Text(
                                        text = qrUrl,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = accentColor,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "Controls playback, Up Next, Party voting, and includes a Scrobble Setup tab to paste ListenBrainz/Last.fm tokens from your phone keyboard.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = AmpColors.TextSecondary,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        AmpPillButton(
                                            label = if (session.partyJukeboxEnabled) "Party Mode: ON" else "Party Mode: OFF",
                                            compact = true,
                                            selected = session.partyJukeboxEnabled,
                                            accentColor = accentColor,
                                            modifier = Modifier.focusRequester(partyModeFocus),
                                            onClick = { scope.launch { repository.setPartyJukeboxEnabled(!session.partyJukeboxEnabled) } },
                                        )
                                        AmpPillButton(
                                            label = "PIN: ${lanState.partyPin} (Rotate)",
                                            compact = true,
                                            accentColor = accentColor,
                                            onClick = { scope.launch { repository.rotatePartyPin() } },
                                        )
                                        AmpPillButton(
                                            label = "Turn Server Off",
                                            compact = true,
                                            accentColor = AmpColors.ErrorSoft,
                                            onClick = { scope.launch { repository.setLanServerEnabled(false) } },
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    Text(
                                        text = when (syncStatus.role) {
                                            SyncRole.LEADER -> "Sync Leader: ${syncStatus.leaderName}"
                                            SyncRole.FOLLOWER -> "Synced to ${syncStatus.leaderName} (${syncStatus.lastDriftMs}ms drift)"
                                            SyncRole.NONE -> "Nearby PleksAmp TV Boxes"
                                        },
                                        style = MaterialTheme.typography.titleLarge,
                                        color = AmpColors.TextPrimary,
                                    )
                                    Text(
                                        text = "Plex Companion Cast: ${if (session.plexCompanionEnabled && lanState.running) "Discoverable as '${lanState.deviceName}'" else "Off"}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = AmpColors.TextSecondary,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    // Single unified button so Host <-> Leave never unmounts while focused!
                                    if (syncStatus.role != SyncRole.NONE || lanState.running) {
                                        val isInSync = syncStatus.role != SyncRole.NONE
                                        AmpPillButton(
                                            label = if (isInSync) "Leave Sync" else "Host Sync",
                                            icon = if (isInSync) Icons.Rounded.Close else Icons.Rounded.Sync,
                                            compact = true,
                                            accentColor = if (isInSync) AmpColors.ErrorSoft else accentColor,
                                            onClick = {
                                                if (isInSync) lanServiceManager.syncEngine.leaveSyncGroup()
                                                else lanServiceManager.syncEngine.becomeLeader()
                                            },
                                        )
                                    }
                                    AmpPillButton(
                                        label = if (session.plexCompanionEnabled) "Companion: ON" else "Companion: OFF",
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
                                    AmpPillButton(
                                        label = "Refresh",
                                        icon = Icons.Rounded.Refresh,
                                        compact = true,
                                        accentColor = accentColor,
                                        modifier = Modifier.focusRequester(refreshPeersFocus),
                                        onClick = {
                                            if (!session.lanServerEnabled) {
                                                scope.launch { repository.setLanServerEnabled(true) }
                                            } else {
                                                lanServiceManager.refreshPeers()
                                            }
                                        },
                                    )
                                }
                            }

                            if (!lanState.running) {
                                Text(
                                    text = "Enable TV LAN server (or click Refresh) to discover your other Stream TV boxes.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = AmpColors.TextSecondary,
                                )
                            } else if (peers.isEmpty()) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = AmpColors.Surface,
                                    border = BorderStroke(1.dp, AmpColors.Divider),
                                ) {
                                    Text(
                                        text = "No other PleksAmp TV boxes detected on this Wi-Fi yet. Open Connect on your other box and enable TV Server to pair them.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = AmpColors.TextSecondary,
                                        modifier = Modifier.padding(18.dp),
                                    )
                                }
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 220.dp)
                                        .onFocusChanged { peersListFocused = it.hasFocus },
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    itemsIndexed(
                                        items = peers,
                                        key = { _, peer -> "peer_${peer.clientId}" },
                                    ) { _, peer ->
                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(14.dp),
                                            color = AmpColors.Surface,
                                            border = BorderStroke(1.dp, AmpColors.Divider),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            ) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(
                                                        text = peer.name,
                                                        style = MaterialTheme.typography.titleMedium,
                                                        color = AmpColors.TextPrimary,
                                                    )
                                                    val sub = if (peer.trackTitle.isNotBlank()) {
                                                        "${if (peer.isPlaying) "Playing" else "Paused"}: ${peer.trackTitle}"
                                                    } else "${peer.ipAddress}:${peer.port}"
                                                    Text(
                                                        text = sub,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = AmpColors.TextSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                AmpPillButton(
                                                    label = "Hand Off",
                                                    icon = Icons.Rounded.Link,
                                                    compact = true,
                                                    accentColor = accentColor,
                                                    onClick = { scope.launch { lanServiceManager.syncEngine.handoffToPeer(peer) } },
                                                )
                                                AmpPillButton(
                                                    label = "Sync With",
                                                    icon = Icons.Rounded.Sync,
                                                    compact = true,
                                                    selected = syncStatus.role == SyncRole.FOLLOWER && syncStatus.leaderName == peer.name,
                                                    accentColor = accentColor,
                                                    onClick = { lanServiceManager.syncEngine.joinSyncGroup(peer) },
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
    }
}
