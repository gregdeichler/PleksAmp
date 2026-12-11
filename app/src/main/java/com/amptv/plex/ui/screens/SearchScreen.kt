package com.amptv.plex.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.Mic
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
    onOpenItem: (PlexMetadata) -> Unit,
) {
    val sectionId = session.musicSectionId ?: return
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<PlexHub>>(emptyList()) }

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
        if (query.trim().length < 2) {
            results = emptyList()
            return@LaunchedEffect
        }
        delay(300L)
        results = runCatching { repository.search(sectionId, query) }.getOrDefault(emptyList())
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
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                AmpPillButton(
                    label = "Voice Search",
                    icon = Icons.Rounded.Mic,
                    selected = true,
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
                    placeholder = { Text("Artists, albums, or tracks…", color = AmpColors.TextMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AmpColors.Amber,
                        unfocusedBorderColor = AmpColors.Divider,
                        focusedTextColor = AmpColors.TextPrimary,
                        unfocusedTextColor = AmpColors.TextPrimary,
                        focusedContainerColor = AmpColors.Surface,
                        unfocusedContainerColor = AmpColors.Surface,
                    ),
                    modifier = Modifier.fillMaxWidth(0.62f),
                )
            }
        }

        Spacer(Modifier.height(22.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 92.dp),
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
                            AmpMediaCard(
                                title = item.title,
                                subtitle = item.grandparentTitle ?: item.parentTitle ?: "",
                                imageUrl = repository.buildThumbUrl(item.bestThumb, 340),
                                circularImage = item.type == "artist",
                                onClick = { onOpenItem(item) },
                            )
                        }
                    }
                }
            }
        }
    }
}
