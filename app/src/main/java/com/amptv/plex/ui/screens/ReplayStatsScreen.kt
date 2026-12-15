package com.amptv.plex.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.amptv.plex.AmpTvApplication
import com.amptv.plex.data.local.AmpSession
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.discovery.ReplayStatsBundle
import com.amptv.plex.discovery.ReplayTimeframe
import com.amptv.plex.ui.components.AmpMediaCard
import com.amptv.plex.ui.components.AmpPillButton
import com.amptv.plex.ui.theme.AmpColors

@Composable
fun ReplayStatsSection(
    session: AmpSession,
    repository: PlexRepository,
    accentColor: Color,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onPlayTracks: (List<PlexMetadata>, Int, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as? AmpTvApplication
    val sectionId = session.musicSectionId ?: return
    var timeframe by remember { mutableStateOf(ReplayTimeframe.DAYS_30) }
    var bundle by remember { mutableStateOf<ReplayStatsBundle?>(null) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(sectionId, timeframe) {
        if (app == null) return@LaunchedEffect
        loading = true
        bundle = runCatching { app.replayStatsEngine.loadStats(sectionId, timeframe) }.getOrNull()
        loading = false
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReplayTimeframe.entries.forEach { tf ->
                    AmpPillButton(
                        label = tf.label,
                        compact = true,
                        selected = timeframe == tf,
                        accentColor = accentColor,
                        onClick = { timeframe = tf },
                    )
                }
            }
            val topTracks = bundle?.topTracks.orEmpty()
            if (topTracks.isNotEmpty()) {
                AmpPillButton(
                    label = "Play Top Mix (${topTracks.size})",
                    icon = Icons.Rounded.PlayArrow,
                    compact = true,
                    selected = true,
                    accentColor = accentColor,
                    onClick = { onPlayTracks(topTracks, 0, true) },
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        when {
            loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = accentColor)
                }
            }
            bundle == null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No listening history available yet — play some music to build your Replay.",
                        style = MaterialTheme.typography.titleMedium,
                        color = AmpColors.TextSecondary,
                    )
                }
            }
            else -> {
                val data = bundle!!
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    item(key = "replay_hero") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            ReplayMetricTile(
                                label = "PLAYS (${data.timeframe.label.uppercase()})",
                                value = "${data.totalPlays}",
                                accentColor = accentColor,
                                modifier = Modifier.weight(1f),
                            )
                            val hrs = data.estimatedMinutes / 60L
                            val mins = data.estimatedMinutes % 60L
                            val timeStr = if (hrs > 0) "${hrs}h ${mins}m" else "${mins}m"
                            ReplayMetricTile(
                                label = "LISTENING TIME",
                                value = timeStr,
                                accentColor = accentColor,
                                modifier = Modifier.weight(1f),
                            )
                            ReplayMetricTile(
                                label = "#1 ARTIST",
                                value = data.topArtistName,
                                accentColor = accentColor,
                                modifier = Modifier.weight(1.3f),
                            )
                            ReplayMetricTile(
                                label = "SOURCE",
                                value = data.sourceNote,
                                accentColor = accentColor,
                                modifier = Modifier.weight(1.1f),
                            )
                        }
                    }

                    if (data.topArtists.isNotEmpty()) {
                        item(key = "replay_artists") {
                            Column {
                                Text("Top Artists", style = MaterialTheme.typography.headlineSmall, color = AmpColors.TextPrimary)
                                Spacer(Modifier.height(10.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    itemsIndexed(
                                        items = data.topArtists,
                                        key = { idx, a -> "rep_art_${idx}_${a.title}" },
                                    ) { idx, a ->
                                        AmpMediaCard(
                                            title = "#${idx + 1} ${a.title}",
                                            subtitle = a.subtitle,
                                            imageUrl = repository.buildThumbUrl(a.thumb, 240),
                                            circularImage = true,
                                            cardWidth = 152.dp,
                                            accentColor = accentColor,
                                            onClick = { a.ratingKey?.let(onOpenArtist) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (data.topAlbums.isNotEmpty()) {
                        item(key = "replay_albums") {
                            Column {
                                Text("Top Albums", style = MaterialTheme.typography.headlineSmall, color = AmpColors.TextPrimary)
                                Spacer(Modifier.height(10.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    itemsIndexed(
                                        items = data.topAlbums,
                                        key = { idx, alb -> "rep_alb_${idx}_${alb.title}" },
                                    ) { idx, alb ->
                                        AmpMediaCard(
                                            title = "#${idx + 1} ${alb.title}",
                                            subtitle = alb.subtitle,
                                            imageUrl = repository.buildThumbUrl(alb.thumb, 240),
                                            cardWidth = 160.dp,
                                            accentColor = accentColor,
                                            onClick = { alb.ratingKey?.let(onOpenAlbum) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (data.recentHistory.isNotEmpty()) {
                        item(key = "replay_recent") {
                            Column {
                                Text("Recently Played History", style = MaterialTheme.typography.headlineSmall, color = AmpColors.TextPrimary)
                                Spacer(Modifier.height(10.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    itemsIndexed(
                                        items = data.recentHistory,
                                        key = { idx, tr -> "rep_hist_${idx}_${tr.resolvedRatingKey}_${tr.viewedAt ?: idx}" },
                                    ) { idx, tr ->
                                        AmpMediaCard(
                                            title = tr.title,
                                            subtitle = listOfNotNull(tr.grandparentTitle, tr.parentTitle).joinToString(" • "),
                                            imageUrl = repository.buildThumbUrl(tr.bestThumb, 240),
                                            cardWidth = 156.dp,
                                            accentColor = accentColor,
                                            onClick = { onPlayTracks(data.recentHistory, idx, false) },
                                            onQuickPlay = { onPlayTracks(listOf(tr), 0, false) },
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

@Composable
private fun ReplayMetricTile(
    label: String,
    value: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = AmpColors.Surface,
        border = BorderStroke(1.dp, AmpColors.Divider),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = AmpColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
