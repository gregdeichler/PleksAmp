package com.amptv.plex.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.amptv.plex.ui.theme.AmpColors

@Composable
fun RenamePlaylistDialog(
    currentTitle: String,
    accentColor: Color,
    onDismiss: () -> Unit,
    onConfirmRename: (String) -> Unit,
) {
    var title by remember(currentTitle) { mutableStateOf(currentTitle) }
    val saveFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { saveFocus.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xC8040508)),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.width(480.dp),
                shape = RoundedCornerShape(22.dp),
                color = AmpColors.SurfaceElevated,
                border = BorderStroke(1.5.dp, accentColor.copy(alpha = 0.72f)),
                shadowElevation = 28.dp,
            ) {
                Column(modifier = Modifier.padding(26.dp)) {
                    Text(
                        text = "Rename Playlist",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextPrimary,
                    )
                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        singleLine = true,
                        placeholder = { Text("Playlist name", color = AmpColors.TextMuted) },
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accentColor,
                            unfocusedBorderColor = AmpColors.Divider,
                            focusedTextColor = AmpColors.TextPrimary,
                            unfocusedTextColor = AmpColors.TextPrimary,
                            focusedContainerColor = AmpColors.Surface,
                            unfocusedContainerColor = AmpColors.Surface,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                    ) {
                        AmpPillButton(
                            label = "Cancel",
                            icon = Icons.Rounded.Close,
                            accentColor = accentColor,
                            onClick = onDismiss,
                        )
                        AmpPillButton(
                            label = "Save Name",
                            icon = Icons.Rounded.Check,
                            selected = true,
                            accentColor = accentColor,
                            modifier = Modifier.focusRequester(saveFocus),
                            onClick = {
                                val cleaned = title.trim()
                                if (cleaned.isNotBlank()) onConfirmRename(cleaned)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DeletePlaylistConfirmDialog(
    playlistTitle: String,
    accentColor: Color,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit,
) {
    // Cancel is focused by default for destructive safety on TV remote!
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { cancelFocus.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xC8040508)),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.width(480.dp),
                shape = RoundedCornerShape(22.dp),
                color = AmpColors.SurfaceElevated,
                border = BorderStroke(1.5.dp, AmpColors.ErrorSoft.copy(alpha = 0.75f)),
                shadowElevation = 28.dp,
            ) {
                Column(modifier = Modifier.padding(26.dp)) {
                    Text(
                        text = "Delete Playlist?",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextPrimary,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "This permanently removes \"$playlistTitle\" from your Plex server. Tracks remain in your library.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = AmpColors.TextSecondary,
                    )
                    Spacer(Modifier.height(20.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                    ) {
                        AmpPillButton(
                            label = "Cancel",
                            icon = Icons.Rounded.Close,
                            selected = true,
                            accentColor = accentColor,
                            modifier = Modifier.focusRequester(cancelFocus),
                            onClick = onDismiss,
                        )
                        AmpPillButton(
                            label = "Delete Playlist",
                            icon = Icons.Rounded.Delete,
                            accentColor = AmpColors.ErrorSoft,
                            onClick = onConfirmDelete,
                        )
                    }
                }
            }
        }
    }
}
