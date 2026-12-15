package com.amptv.plex.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.plex.PlexHub
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.delay

@Composable
fun SearchScreen(
    session: AmpSession,
    repository: PlexRepository,
    accentColor: Color = AmpColors.Amber,
    onOpenItem: (PlexMetadata) -> Unit,
    onQuickPlayItem: (PlexMetadata) -> Unit,
    onShowItemMenu: (PlexMetadata) -> Unit,
) {
    val sectionId = session.musicSectionId ?: return
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<PlexHub>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                query = spoken
            }
        }
    }

    LaunchedEffect(query) {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            results = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(260L)
        results = runCatching { repository.search(sectionId, trimmed) }.getOrDefault(emptyList())
        searching = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 32.dp),
    ) {
        Column(Modifier.padding(horizontal = 36.dp)) {
            Text(
                text = "Search",
                style = MaterialTheme.typography.displaySmall,
                color = AmpColors.TextPrimary,
            )
            Spacer(Modifier.height(14.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AmpPillButton(
                    label = "Voice Search",
                    icon = Icons.Rounded.Mic,
                    selected = true,
                    accentColor = accentColor,
                    onClick = {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Say an artist, album, or track…")
                        }
                        runCatching { voiceLauncher.launch(intent) }
                    },
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Artists, albums, tracks, playlists…", color = AmpColors.TextMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accentColor,
                        unfocusedBorderColor = AmpColors.Divider,
                        focusedTextColor = AmpColors.TextPrimary,
                        unfocusedTextColor = AmpColors.TextPrimary,
                        focusedContainerColor = AmpColors.Surface,
                        unfocusedContainerColor = AmpColors.Surface,
                    ),
                    modifier = Modifier.fillMaxWidth(0.58f),
                )
                if (query.isNotEmpty()) {
                    AmpPillButton(
                        label = "Clear",
                        icon = Icons.Rounded.Clear,
                        accentColor = accentColor,
                        onClick = { query = "" },
                    )
                }
            }
        }

        Spacer(Modifier.height(22.dp))

        when {
            searching -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = accentColor)
                }
            }
            query.trim().length >= 2 && results.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No matches found for \"${query.trim()}\"",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AmpColors.TextSecondary,
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    itemsIndexed(
                        items = results,
                        key = { hubIdx, hub -> "srch_h${hubIdx}_${hub.hubIdentifier}_${hub.title}" },
                    ) { hubIdx, hub ->
                        Column {
                            Text(
                                text = hub.title,
                                style = MaterialTheme.typography.headlineMedium,
                                color = AmpColors.TextPrimary,
                                modifier = Modifier.padding(horizontal = 36.dp),
                            )
                            Spacer(Modifier.height(12.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 36.dp),
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                            ) {
                                itemsIndexed(
                                    items = hub.items,
                                    key = { itemIdx, item -> "srch_h${hubIdx}_i${itemIdx}_${item.resolvedRatingKey}_${item.title}" },
                                ) { _, item ->
                                    val supportsMenu = item.type in setOf("album", "artist", "track") || item.isPlayableTrack
                                    AmpMediaCard(
                                        title = item.title,
                                        subtitle = item.grandparentTitle ?: item.parentTitle ?: "",
                                        imageUrl = repository.buildThumbUrl(item.bestThumb, 240),
                                        circularImage = item.type == "artist",
                                        accentColor = accentColor,
                                        badgeText = if (item.type == "album") item.year?.toString() else null,
                                        onClick = { onOpenItem(item) },
                                        onQuickPlay = if (supportsMenu) ({ onQuickPlayItem(item) }) else null,
                                        onContextMenu = if (supportsMenu) ({ onShowItemMenu(item) }) else null,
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
