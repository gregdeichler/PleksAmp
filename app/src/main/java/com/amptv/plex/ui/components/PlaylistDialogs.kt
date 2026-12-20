package com.amptv.plex.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.delay

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SavePlaylistDialog(
    defaultTitle: String,
    trackCount: Int,
    accentColor: Color,
    onDismiss: () -> Unit,
    onConfirmSave: (String) -> Unit,
) {
    var title by remember(defaultTitle) { mutableStateOf(defaultTitle) }
    val saveFocus = remember { FocusRequester() }
    val selectedPresetFocus = remember { FocusRequester() }

    val quickNames = remember(defaultTitle) {
        listOf(defaultTitle, "PleksAmp Mix", "Late Night Hi-Fi", "Weekend Rotation").distinct()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        LaunchedEffect(Unit) {
            withFrameNanos {}
            delay(30L)
            runCatching { saveFocus.requestFocus() }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCA040508))
                .focusGroup(),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.widthIn(min = 420.dp, max = 580.dp),
                shape = RoundedCornerShape(22.dp),
                color = AmpColors.SurfaceElevated,
                border = BorderStroke(1.5.dp, accentColor.copy(alpha = 0.72f)),
                shadowElevation = 28.dp,
            ) {
                Column(Modifier.padding(26.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        text = "Save Queue to Plex Playlist",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextPrimary,
                    )
                    Text(
                        text = "$trackCount tracks will be saved to your Plex library",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AmpColors.TextSecondary,
                    )

                    LazyRow(
                        modifier = Modifier.focusRestorer { selectedPresetFocus },
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(quickNames) { idx, preset ->
                            val isSel = title == preset
                            AmpPillButton(
                                label = preset,
                                compact = true,
                                selected = isSel,
                                accentColor = accentColor,
                                modifier = if (isSel || idx == 0) Modifier.focusRequester(selectedPresetFocus) else Modifier,
                                onClick = { title = preset },
                            )
                        }
                    }

                    AmpTvTextField(
                        value = title,
                        onValueChange = { title = it },
                        placeholder = "Playlist name",
                        label = "Playlist name",
                        accentColor = accentColor,
                        imeAction = ImeAction.Done,
                        onImeSubmit = { runCatching { saveFocus.requestFocus() } },
                        modifier = Modifier.fillMaxWidth(),
                    )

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
                            label = "Save to Plex",
                            icon = Icons.Rounded.Check,
                            selected = true,
                            accentColor = accentColor,
                            modifier = Modifier.focusRequester(saveFocus),
                            onClick = { onConfirmSave(title.trim().ifBlank { "PleksAmp Mix" }) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AddToPlaylistDialog(
    targetLabel: String,
    playlists: List<PlexMetadata>,
    accentColor: Color,
    onDismiss: () -> Unit,
    onSelectPlaylist: (PlexMetadata) -> Unit,
    onCreateNew: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        LaunchedEffect(Unit) {
            withFrameNanos {}
            delay(30L)
            runCatching { firstFocus.requestFocus() }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCA040508))
                .focusGroup(),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.widthIn(min = 400.dp, max = 560.dp),
                shape = RoundedCornerShape(22.dp),
                color = AmpColors.SurfaceElevated,
                border = BorderStroke(1.5.dp, accentColor.copy(alpha = 0.72f)),
                shadowElevation = 28.dp,
            ) {
                Column(Modifier.padding(26.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Add to Playlist",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextPrimary,
                    )
                    Text(
                        text = targetLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    AmpPillButton(
                        label = "Create New Playlist…",
                        icon = Icons.Rounded.Add,
                        selected = true,
                        accentColor = accentColor,
                        modifier = Modifier.focusRequester(firstFocus),
                        onClick = onCreateNew,
                    )

                    if (playlists.isEmpty()) {
                        Text(
                            text = "No existing audio playlists found.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AmpColors.TextMuted,
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 240.dp),
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(
                                items = playlists,
                                key = { idx, pl -> "add_pl_${idx}_${pl.resolvedRatingKey}" },
                            ) { _, playlist ->
                                AmpPillButton(
                                    label = buildString {
                                        append(playlist.title)
                                        playlist.leafCount?.let { append(" ($it tracks)") }
                                    },
                                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                    accentColor = accentColor,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { onSelectPlaylist(playlist) },
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        AmpPillButton(
                            label = "Close",
                            icon = Icons.Rounded.Close,
                            accentColor = accentColor,
                            onClick = onDismiss,
                        )
                    }
                }
            }
        }
    }
}
