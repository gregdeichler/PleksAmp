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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.plex.PlexHub
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.theme.AmpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed interface VoiceAction {
    data class Search(val query: String) : VoiceAction
    data class Play(val query: String) : VoiceAction
}

object VoiceCommandParser {
    private val playPrefixRegex = Regex("""^(?:play|listen to|put on)\s+(.+)$""", RegexOption.IGNORE_CASE)

    fun parse(spoken: String): VoiceAction {
        val trimmed = spoken.trim()
        val match = playPrefixRegex.matchEntire(trimmed)
        return if (match != null) {
            VoiceAction.Play(match.groupValues[1].trim())
        } else {
            VoiceAction.Search(trimmed)
        }
    }
}

@Composable
fun SearchScreen(
    session: AmpSession,
    repository: PlexRepository,
    accentColor: Color = AmpColors.Amber,
    triggerVoiceOnEntry: Boolean = false,
    onVoiceTriggerConsumed: () -> Unit = {},
    onOpenItem: (PlexMetadata) -> Unit,
    onQuickPlayItem: (PlexMetadata) -> Unit,
    onShowItemMenu: (PlexMetadata) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sectionId = session.musicSectionId ?: return
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<PlexHub>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var voiceHint by remember { mutableStateOf<String?>(null) }
    var focusFirstResultAfterVoice by remember { mutableStateOf(false) }

    val voiceBtnFocus = remember { FocusRequester() }
    val textFieldFocus = remember { FocusRequester() }
    val firstResultFocus = remember { FocusRequester() }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                voiceHint = null
                when (val parsed = VoiceCommandParser.parse(spoken)) {
                    is VoiceAction.Search -> {
                        query = parsed.query
                        focusFirstResultAfterVoice = true
                    }
                    is VoiceAction.Play -> {
                        query = parsed.query
                        scope.launch {
                            searching = true
                            val hubs = runCatching { repository.search(sectionId, parsed.query) }.getOrDefault(emptyList())
                            results = hubs
                            searching = false
                            val topPlayable = hubs.flatMap { it.items }.firstOrNull {
                                it.isPlayableTrack || it.type in setOf("album", "artist", "playlist")
                            }
                            if (topPlayable != null) {
                                onQuickPlayItem(topPlayable)
                            } else {
                                focusFirstResultAfterVoice = true
                            }
                        }
                    }
                }
            }
        }
    }

    fun launchVoiceRecognizer() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Say an artist, album, track, or 'play …'")
        }
        val canResolve = runCatching { intent.resolveActivity(context.packageManager) != null }.getOrDefault(false)
        if (!canResolve) {
            voiceHint = "Voice recognizer is unavailable on this TV — type below or use Phone Web Remote"
            runCatching { textFieldFocus.requestFocus() }
            return
        }
        runCatching { voiceLauncher.launch(intent) }.onFailure {
            voiceHint = "Could not launch Voice Search — type below or use Phone Web Remote"
            runCatching { textFieldFocus.requestFocus() }
        }
    }

    LaunchedEffect(Unit) {
        // Focus Voice Search pill instead of OutlinedTextField to avoid popping IME keyboard on entry
        runCatching { voiceBtnFocus.requestFocus() }
    }

    LaunchedEffect(triggerVoiceOnEntry) {
        if (triggerVoiceOnEntry) {
            onVoiceTriggerConsumed()
            launchVoiceRecognizer()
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
        if (focusFirstResultAfterVoice && results.isNotEmpty()) {
            focusFirstResultAfterVoice = false
            delay(50L)
            runCatching { firstResultFocus.requestFocus() }
        }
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
                    modifier = Modifier.focusRequester(voiceBtnFocus),
                    onClick = ::launchVoiceRecognizer,
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        focusFirstResultAfterVoice = false
                        query = it
                    },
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
                    modifier = Modifier
                        .fillMaxWidth(0.58f)
                        .focusRequester(textFieldFocus),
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
            if (!voiceHint.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = voiceHint!!,
                    style = MaterialTheme.typography.bodyMedium,
                    color = accentColor,
                )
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
                                ) { itemIdx, item ->
                                    val supportsMenu = item.type in setOf("album", "artist", "track") || item.isPlayableTrack
                                    AmpMediaCard(
                                        title = item.title,
                                        subtitle = item.grandparentTitle ?: item.parentTitle ?: "",
                                        imageUrl = repository.buildThumbUrl(item.bestThumb, 240),
                                        circularImage = item.type == "artist",
                                        accentColor = accentColor,
                                        badgeText = if (item.type == "album") item.year?.toString() else null,
                                        modifier = if (hubIdx == 0 && itemIdx == 0) Modifier.focusRequester(firstResultFocus) else Modifier,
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
