package com.amptv.plex.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amptv.plex.data.plex.PlexSection
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.data.repository.ResolvedServer
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private enum class AuthStep {
    REQUESTING_PIN,
    SHOWING_PIN,
    PICKING_SERVER,
    PICKING_LIBRARY,
    ERROR,
}

@Composable
fun AuthScreen(
    repository: PlexRepository,
    onAuthenticated: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(AuthStep.REQUESTING_PIN) }
    var pinCode by remember { mutableStateOf("") }
    var pinId by remember { mutableStateOf<Long?>(null) }
    var servers by remember { mutableStateOf<List<ResolvedServer>>(emptyList()) }
    var libraries by remember { mutableStateOf<List<PlexSection>>(emptyList()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryCounter by remember { mutableStateOf(0) }
    val stepPrimaryFocus = remember { FocusRequester() }

    LaunchedEffect(step, servers.size, libraries.size) {
        if (step == AuthStep.PICKING_SERVER || step == AuthStep.PICKING_LIBRARY || step == AuthStep.ERROR) {
            delay(50L)
            runCatching { stepPrimaryFocus.requestFocus() }
        }
    }

    fun handleServerSelected(server: ResolvedServer) {
        scope.launch {
            runCatching { repository.selectServer(server) }
                .onSuccess { musicSections ->
                    when {
                        musicSections.isEmpty() -> {
                            errorMessage = "No Music library found on ${server.resource.name}."
                            step = AuthStep.ERROR
                        }
                        musicSections.size == 1 -> {
                            repository.selectMusicLibrary(musicSections.first())
                            onAuthenticated()
                        }
                        else -> {
                            libraries = musicSections
                            step = AuthStep.PICKING_LIBRARY
                        }
                    }
                }
                .onFailure {
                    errorMessage = it.message ?: "Failed to connect to ${server.resource.name}."
                    step = AuthStep.ERROR
                }
        }
    }

    LaunchedEffect(retryCounter) {
        step = AuthStep.REQUESTING_PIN
        errorMessage = null
        val pinResult = runCatching { repository.requestAuthPin() }
        val pin = pinResult.getOrNull()
        if (pin == null) {
            errorMessage = pinResult.exceptionOrNull()?.message ?: "Unable to reach plex.tv."
            step = AuthStep.ERROR
            return@LaunchedEffect
        }
        pinCode = pin.code
        pinId = pin.id
        step = AuthStep.SHOWING_PIN

        while (isActive && step == AuthStep.SHOWING_PIN) {
            delay(2500L)
            val token = runCatching { repository.pollAuthPin(pin.id) }.getOrNull()
            if (!token.isNullOrBlank()) {
                val found = runCatching { repository.discoverServers() }.getOrDefault(emptyList())
                when {
                    found.isEmpty() -> {
                        errorMessage = "Signed in, but no reachable Plex Media Servers were found."
                        step = AuthStep.ERROR
                    }
                    found.size == 1 -> handleServerSelected(found.first())
                    else -> {
                        servers = found
                        step = AuthStep.PICKING_SERVER
                    }
                }
                break
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF241B0B), AmpColors.Obsidian),
                )
            )
            .padding(56.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = AmpColors.Amber,
                    modifier = Modifier.size(42.dp),
                )
                Text(
                    text = "PleksAmp",
                    style = MaterialTheme.typography.displaySmall,
                    color = AmpColors.TextPrimary,
                )
            }

            when (step) {
                AuthStep.REQUESTING_PIN -> {
                    CircularProgressIndicator(color = AmpColors.Amber)
                    Text(
                        text = "Connecting to Plex…",
                        style = MaterialTheme.typography.titleMedium,
                        color = AmpColors.TextSecondary,
                    )
                }

                AuthStep.SHOWING_PIN -> {
                    Text(
                        text = "Go to plex.tv/link on your phone or computer and enter:",
                        style = MaterialTheme.typography.titleLarge,
                        color = AmpColors.TextSecondary,
                    )
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = AmpColors.SurfaceElevated,
                    ) {
                        Text(
                            text = pinCode.chunked(1).joinToString("  "),
                            fontSize = 54.sp,
                            fontWeight = FontWeight.Bold,
                            color = AmpColors.Amber,
                            modifier = Modifier.padding(horizontal = 42.dp, vertical = 22.dp),
                        )
                    }
                    Text(
                        text = "Waiting for authorization…",
                        style = MaterialTheme.typography.bodyLarge,
                        color = AmpColors.TextMuted,
                    )
                }

                AuthStep.PICKING_SERVER -> {
                    Text(
                        text = "Choose your Plex Media Server",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextPrimary,
                    )
                    Spacer(Modifier.height(4.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        itemsIndexed(
                            items = servers,
                            key = { idx, s -> "srv_${idx}_${s.resource.clientIdentifier}" },
                        ) { idx, server ->
                            val badge = if (server.bestConnection.local) "LAN" else "Remote"
                            AmpPillButton(
                                label = "${server.resource.name} ($badge)",
                                icon = Icons.Rounded.Storage,
                                modifier = if (idx == 0) Modifier.focusRequester(stepPrimaryFocus) else Modifier,
                                onClick = { handleServerSelected(server) },
                            )
                        }
                    }
                }

                AuthStep.PICKING_LIBRARY -> {
                    Text(
                        text = "Choose your Music Library",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextPrimary,
                    )
                    Spacer(Modifier.height(4.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        itemsIndexed(
                            items = libraries,
                            key = { idx, lib -> "lib_${idx}_${lib.key}" },
                        ) { idx, lib ->
                            AmpPillButton(
                                label = lib.title,
                                icon = Icons.Rounded.LibraryMusic,
                                modifier = if (idx == 0) Modifier.focusRequester(stepPrimaryFocus) else Modifier,
                                onClick = {
                                    scope.launch {
                                        repository.selectMusicLibrary(lib)
                                        onAuthenticated()
                                    }
                                },
                            )
                        }
                    }
                }

                AuthStep.ERROR -> {
                    Text(
                        text = errorMessage ?: "Something went wrong.",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFFFF7A7A),
                    )
                    AmpPillButton(
                        label = "Try Again",
                        icon = Icons.Rounded.Refresh,
                        modifier = Modifier.focusRequester(stepPrimaryFocus),
                        onClick = { retryCounter++ },
                    )
                }
            }
        }
    }
}
