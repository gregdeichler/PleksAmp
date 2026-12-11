package com.amptv.plex.audio

import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

class AmpPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val replayGainProcessor = ReplayGainAudioProcessor()

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(replayGainProcessor))
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        player = ExoPlayer.Builder(this, renderersFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                applyReplayGainFor(mediaItem)
            }
        })

        mediaSession = MediaSession.Builder(this, player).build()
    }

    @OptIn(UnstableApi::class)
    private fun applyReplayGainFor(mediaItem: MediaItem?) {
        val extras: Bundle? = mediaItem?.mediaMetadata?.extras
        val enabled = extras?.getBoolean(EXTRA_LOUDNESS_ENABLED, true) ?: true
        val gainDb = if (extras?.containsKey(EXTRA_GAIN_DB) == true) extras.getFloat(EXTRA_GAIN_DB) else null
        val peak = if (extras?.containsKey(EXTRA_PEAK) == true) extras.getFloat(EXTRA_PEAK) else null
        replayGainProcessor.enabled = enabled
        replayGainProcessor.setTrackLoudness(gainDb, peak)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RATING_KEY = "rating_key"
        const val EXTRA_KEY = "plex_key"
        const val EXTRA_AUDIO_BADGE = "audio_badge"
        const val EXTRA_ALBUM_YEAR = "album_year"
        const val EXTRA_GAIN_DB = "gain_db"
        const val EXTRA_PEAK = "peak"
        const val EXTRA_LOUDNESS_ENABLED = "loudness_enabled"
    }
}
