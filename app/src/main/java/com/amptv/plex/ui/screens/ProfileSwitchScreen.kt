package com.amptv.plex.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.amptv.plex.data.plex.PlexHomeUser
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.launch

@Composable
fun ProfileSwitchScreen(
    repository: PlexRepository,
    onBack: () -> Unit,
    onUserSwitched: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var users by remember { mutableStateOf<List<PlexHomeUser>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var pinUser by remember { mutableStateOf<PlexHomeUser?>(null) }
    var pinDigits by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val firstUserFocus = remember { FocusRequester() }
    val pinDigit1Focus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        users = repository.getHomeUsers()
        loading = false
    }

    LaunchedEffect(loading, pinUser, users.size) {
        if (!loading) {
            kotlinx.coroutines.delay(50L)
            if (pinUser != null) {
                runCatching { pinDigit1Focus.requestFocus() }
            } else if (users.isNotEmpty()) {
                runCatching { firstUserFocus.requestFocus() }
            }
        }
    }

    fun performSwitch(user: PlexHomeUser, pin: String?) {
        scope.launch {
            loading = true
            errorMessage = null
            val ok = runCatching { repository.switchHomeUser(user, pin) }.getOrDefault(false)
            loading = false
            if (ok) {
                onUserSwitched()
            } else {
                pinDigits = ""
                errorMessage = "Incorrect PIN or unable to switch to ${user.title}."
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 36.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            AmpPillButton(
                label = "Back",
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                onClick = {
                    if (pinUser != null) {
                        pinUser = null
                        pinDigits = ""
                        errorMessage = null
                    } else {
                        onBack()
                    }
                },
            )
            Text(
                text = if (pinUser != null) "Enter PIN for ${pinUser!!.title}" else "Switch Plex Home User",
                style = MaterialTheme.typography.displaySmall,
                color = AmpColors.TextPrimary,
            )
        }

        if (loading) {
            Box(Modifier.fillMaxSize().focusable(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AmpColors.Amber)
            }
            return
        }

        if (pinUser != null) {
            val target = pinUser!!
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                Text(
                    text = "• ".repeat(pinDigits.length) + "○ ".repeat((4 - pinDigits.length).coerceAtLeast(0)),
                    style = MaterialTheme.typography.displaySmall,
                    color = AmpColors.Amber,
                )
                if (errorMessage != null) {
                    Text(errorMessage!!, color = Color(0xFFFF7A7A), style = MaterialTheme.typography.bodyLarge)
                }

                val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("0"))
                rows.forEach { rowDigits ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        rowDigits.forEach { digit ->
                            AmpPillButton(
                                label = digit,
                                modifier = if (digit == "1") Modifier.focusRequester(pinDigit1Focus) else Modifier,
                                onClick = {
                                    if (pinDigits.length < 4) {
                                        val next = pinDigits + digit
                                        pinDigits = next
                                        if (next.length == 4) performSwitch(target, next)
                                    }
                                },
                            )
                        }
                        if (rowDigits.size == 1) {
                            AmpPillButton(
                                label = "Clear",
                                icon = Icons.AutoMirrored.Rounded.Backspace,
                                onClick = { pinDigits = pinDigits.dropLast(1) },
                            )
                        }
                    }
                }
            }
            return
        }

        if (users.isEmpty()) {
            Text(
                text = "No Plex Home profiles found on this account.",
                style = MaterialTheme.typography.titleMedium,
                color = AmpColors.TextSecondary,
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                users.forEachIndexed { idx, user ->
                    var focused by remember { mutableStateOf(false) }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .then(if (idx == 0) Modifier.focusRequester(firstUserFocus) else Modifier)
                            .onFocusChanged { focused = it.isFocused }
                            .clickable {
                                if (user.isProtected) {
                                    pinUser = user
                                    pinDigits = ""
                                } else {
                                    performSwitch(user, null)
                                }
                            },
                    ) {
                        Surface(
                            modifier = Modifier.size(116.dp),
                            shape = CircleShape,
                            color = AmpColors.SurfaceElevated,
                            border = BorderStroke(
                                width = if (focused) 3.dp else 1.dp,
                                color = if (focused) AmpColors.Amber else AmpColors.Divider,
                            ),
                        ) {
                            if (!user.thumb.isNullOrBlank()) {
                                AsyncImage(
                                    model = user.thumb,
                                    contentDescription = user.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                                )
                            } else {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Person, null, tint = AmpColors.TextMuted, modifier = Modifier.size(48.dp))
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = user.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (focused) AmpColors.Amber else AmpColors.TextPrimary,
                            )
                            if (user.isProtected) {
                                Icon(Icons.Rounded.Lock, null, tint = AmpColors.TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
