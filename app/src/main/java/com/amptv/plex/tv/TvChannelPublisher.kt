package com.amptv.plex.tv

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.net.Uri
import android.util.Log
import androidx.tvprovider.media.tv.Channel
import androidx.tvprovider.media.tv.ChannelLogoUtils
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import com.amptv.plex.MainActivity
import com.amptv.plex.R
import com.amptv.plex.data.plex.PlexMetadata
import com.amptv.plex.data.repository.PlexRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Publishes PleksAmp's "Listen Next" channel onto the Google TV / Android TV Home Launcher
 * using [TvContractCompat], linking items via `amptv://play/{type}/{ratingKey}` deep links.
 */
object TvChannelPublisher {
    private const val CHANNEL_INTERNAL_ID = "pleksamp_listen_next_v1"
    private const val PREF_NAME = "pleksamp_tv_channel"
    private const val KEY_CHANNEL_ID = "listen_next_channel_id"

    suspend fun publishListenNextChannel(
        context: Context,
        repository: PlexRepository,
        items: List<PlexMetadata>,
    ) = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext
        runCatching {
            val resolver = context.contentResolver
            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            var channelId = prefs.getLong(KEY_CHANNEL_ID, -1L)

            if (channelId > 0L && !channelExists(context, channelId)) {
                channelId = -1L
            }

            if (channelId <= 0L) {
                val existingId = findExistingChannelId(context)
                if (existingId > 0L) {
                    channelId = existingId
                } else {
                    val launchIntent = Intent(context, MainActivity::class.java)
                    val channel = Channel.Builder()
                        .setType(TvContractCompat.Channels.TYPE_PREVIEW)
                        .setDisplayName("PleksAmp • Listen Next")
                        .setDescription("Albums, heavy rotation, and mixes from your Plex music library")
                        .setInternalProviderId(CHANNEL_INTERNAL_ID)
                        .setAppLinkIntent(launchIntent)
                        .build()
                    val insertedUri = resolver.insert(TvContractCompat.Channels.CONTENT_URI, channel.toContentValues())
                    channelId = insertedUri?.let { ContentUris.parseId(it) } ?: -1L
                    if (channelId > 0L) {
                        runCatching {
                            val bmp = android.graphics.BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher)
                            if (bmp != null) ChannelLogoUtils.storeChannelLogo(context, channelId, bmp)
                        }
                        TvContractCompat.requestChannelBrowsable(context, channelId)
                    }
                }
                if (channelId > 0L) {
                    prefs.edit().putLong(KEY_CHANNEL_ID, channelId).apply()
                }
            }

            if (channelId <= 0L) return@withContext

            // Clear stale programs for this channel and publish fresh items
            runCatching {
                resolver.delete(
                    TvContractCompat.buildPreviewProgramsUriForChannel(channelId),
                    null,
                    null,
                )
            }

            val published = items
                .filter { it.resolvedRatingKey.isNotBlank() && it.type in setOf("album", "track", "artist", "playlist") }
                .distinctBy { "${it.type}_${it.resolvedRatingKey}" }
                .take(12)

            var added = 0
            published.forEachIndexed { idx, item ->
                val deepLink = Uri.parse("amptv://play/${item.type}/${item.resolvedRatingKey}")
                val posterUrl = repository.buildThumbUrl(item.bestThumb, 480)
                val subtitle = item.parentTitle ?: item.grandparentTitle ?: item.genreSummary
                val programType = when (item.type) {
                    "album" -> TvContractCompat.PreviewPrograms.TYPE_ALBUM
                    "artist" -> TvContractCompat.PreviewPrograms.TYPE_ARTIST
                    "playlist" -> TvContractCompat.PreviewPrograms.TYPE_PLAYLIST
                    else -> TvContractCompat.PreviewPrograms.TYPE_TRACK
                }
                val builder = PreviewProgram.Builder()
                    .setChannelId(channelId)
                    .setType(programType)
                    .setTitle(item.title)
                    .setDescription(subtitle.ifBlank { "PleksAmp Hi-Fi" })
                    .setIntentUri(deepLink)
                    .setInternalProviderId("amptv_${item.type}_${item.resolvedRatingKey}")
                    .setWeight(published.size - idx)
                    .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_1_1)
                if (!posterUrl.isNullOrBlank()) {
                    builder.setPosterArtUri(Uri.parse(posterUrl))
                }
                item.year?.let { builder.setReleaseDate(it.toString()) }
                val uri = resolver.insert(
                    TvContractCompat.PreviewPrograms.CONTENT_URI,
                    builder.build().toContentValues(),
                )
                if (uri != null) added++
            }
            Log.i("PleksAmp", "Published Google TV Listen Next channel (id=$channelId, programs=$added)")
        }.onFailure { err ->
            Log.w("PleksAmp", "TV channel publish skipped: ${err.message}")
        }
    }

    private fun channelExists(context: Context, channelId: Long): Boolean {
        val uri = TvContract.buildChannelUri(channelId)
        return runCatching {
            context.contentResolver.query(uri, arrayOf(TvContractCompat.Channels._ID), null, null, null)
                ?.use { it.moveToFirst() } ?: false
        }.getOrDefault(false)
    }

    private fun findExistingChannelId(context: Context): Long {
        return runCatching {
            context.contentResolver.query(
                TvContractCompat.Channels.CONTENT_URI,
                arrayOf(TvContractCompat.Channels._ID, TvContractCompat.Channels.COLUMN_INTERNAL_PROVIDER_ID),
                null,
                null,
                null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(TvContractCompat.Channels._ID)
                val provCol = cursor.getColumnIndex(TvContractCompat.Channels.COLUMN_INTERNAL_PROVIDER_ID)
                while (cursor.moveToNext()) {
                    if (provCol >= 0 && cursor.getString(provCol) == CHANNEL_INTERNAL_ID && idCol >= 0) {
                        return@use cursor.getLong(idCol)
                    }
                }
                -1L
            } ?: -1L
        }.getOrDefault(-1L)
    }
}
