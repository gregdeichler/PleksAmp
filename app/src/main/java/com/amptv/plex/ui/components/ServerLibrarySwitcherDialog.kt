package com.amptv.plex.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.plex.PlexSection
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.data.repository.ResolvedServer
import com.amptv.plex.data.repository.ServerWithLibraries
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ServerLibrarySwitcherDialog(
    session: AmpSession,
    repository: PlexRepository,
    accentColor: Color,
    onDismiss: () -> Unit,
    onSwitched: (serverName: String, libraryTitle: String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var serverList by remember { mutableStateOf<List<ServerWithLibraries>>(emptyList()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val closeFocus = remember { FocusRequester() }
    val activeItemFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) {
        loading = true
        val res = runCatching { repository.discoverServersWithMusicLibraries() }
        res.onSuccess { list ->
            serverList = list
            if (list.isEmpty()) errorMsg = "No reachable Plex music libraries found"
        }.onFailure { err ->
            errorMsg = err.message ?: "Unable to probe Plex servers"
        }
        loading = false
    }

    val flatChoices = remember(serverList) {
        serverList.flatMap { sw ->
            sw.libraries.map { sec -> Triple(sw.server, sec, sw.server.bestConnection.local) }
        }
    }
    val initialChoiceIdx = remember(flatChoices, session.machineIdentifier, session.musicSectionId) {
        val idx = flatChoices.indexOfFirst { (server, section, _) ->
            server.resource.clientIdentifier == session.machineIdentifier && section.key == session.musicSectionId
        }
        if (idx >= 0) idx else 0
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        LaunchedEffect(Unit) {
            withFrameNanos {}
            delay(30L)
            runCatching { closeFocus.requestFocus() }
        }
        LaunchedEffect(loading, flatChoices.size) {
            if (!loading && flatChoices.isNotEmpty()) {
                runCatching { listState.scrollToItem(initialChoiceIdx) }
                withFrameNanos {}
                delay(20L)
                runCatching { activeItemFocus.requestFocus() }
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
                modifier = Modifier.width(620.dp),
                shape = RoundedCornerShape(22.dp),
                color = AmpColors.SurfaceElevated,
                border = BorderStroke(1.5.dp, accentColor.copy(alpha = 0.7f)),
                shadowElevation = 28.dp,
            ) {
                Column(modifier = Modifier.padding(26.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = "Switch Music Library / Server",
                                style = MaterialTheme.typography.headlineMedium,
                                color = AmpColors.TextPrimary,
                            )
                            Text(
                                text = "Active: ${session.musicSectionTitle ?: "—"} on ${session.serverName ?: "—"}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = accentColor,
                            )
                        }
                        AmpPillButton(
                            label = "Close",
                            icon = Icons.Rounded.Close,
                            compact = true,
                            accentColor = accentColor,
                            modifier = Modifier.focusRequester(closeFocus),
                            onClick = onDismiss,
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    when {
                        loading -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(180.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(color = accentColor)
                            }
                        }
                        errorMsg != null -> {
                            Text(
                                text = errorMsg ?: "",
                                style = MaterialTheme.typography.bodyLarge,
                                color = AmpColors.ErrorSoft,
                            )
                        }
                        else -> {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 320.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                itemsIndexed(
                                    items = flatChoices,
                                    key = { idx, item -> "srv_${idx}_${item.first.resource.clientIdentifier}_${item.second.key}" },
                                ) { idx, (server: ResolvedServer, section: PlexSection, isLocal: Boolean) ->
                                    val isCurrent = server.resource.clientIdentifier == session.machineIdentifier &&
                                        section.key == session.musicSectionId
                                    var focused by remember { mutableStateOf(false) }
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(if (idx == initialChoiceIdx) Modifier.focusRequester(activeItemFocus) else Modifier)
                                            .onFocusChanged { focused = it.isFocused }
                                            .clickable {
                                                scope.launch {
                                                    repository.switchServerAndLibrary(server, section)
                                                    onSwitched(server.resource.name, section.title)
                                                    onDismiss()
                                                }
                                            },
                                        shape = RoundedCornerShape(14.dp),
                                        color = when {
                                            focused -> accentColor
                                            isCurrent -> accentColor.copy(alpha = 0.16f)
                                            else -> AmpColors.Surface
                                        },
                                        border = BorderStroke(
                                            1.dp,
                                            if (focused || isCurrent) accentColor else AmpColors.Divider,
                                        ),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.LibraryMusic,
                                                contentDescription = null,
                                                tint = if (focused) Color(0xFF121008) else accentColor,
                                                modifier = Modifier.size(22.dp),
                                            )
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    text = section.title,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = if (focused) Color(0xFF121008) else AmpColors.TextPrimary,
                                                )
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Dns,
                                                        contentDescription = null,
                                                        tint = if (focused) Color(0xFF282210) else AmpColors.TextSecondary,
                                                        modifier = Modifier.size(13.dp),
                                                    )
                                                    Text(
                                                        text = "${server.resource.name} • ${if (isLocal) "Direct LAN" else "Remote"}",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = if (focused) Color(0xFF282210) else AmpColors.TextSecondary,
                                                    )
                                                }
                                            }
                                            if (isCurrent) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CheckCircle,
                                                    contentDescription = "Active",
                                                    tint = if (focused) Color(0xFF121008) else accentColor,
                                                    modifier = Modifier.size(20.dp),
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
