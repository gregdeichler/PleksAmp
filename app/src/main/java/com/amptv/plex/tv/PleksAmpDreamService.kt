package com.amptv.plex.tv

import android.graphics.Bitmap
import android.service.dreams.DreamService
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.amptv.plex.AmpTvApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * OLED-safe Android TV Daydream Screensaver displaying either the live playing track
 * or a slow drifting album-art gallery from local cache with a subtle living-room clock.
 */
class PleksAmpDreamService : DreamService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var updateJob: Job? = null

    private lateinit var contentContainer: LinearLayout
    private lateinit var coverView: ImageView
    private lateinit var titleView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var badgeView: TextView
    private lateinit var clockView: TextView

    private val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())
    private var galleryOffset = 0

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = false

        val root = FrameLayout(this).apply {
            setBackgroundColor(0xFF030407.toInt())
        }

        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(88, 64, 88, 64)
        }

        coverView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0xFF11141C.toInt())
        }
        val coverParams = LinearLayout.LayoutParams(340, 340).apply {
            marginEnd = 56
        }
        contentContainer.addView(coverView, coverParams)

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }

        clockView = TextView(this).apply {
            textSize = 42f
            setTextColor(0xFFF2AD24.toInt())
            letterSpacing = 0.04f
        }
        titleView = TextView(this).apply {
            textSize = 30f
            setTextColor(0xFFF6F8FC.toInt())
            maxLines = 2
            setPadding(0, 12, 0, 6)
        }
        subtitleView = TextView(this).apply {
            textSize = 20f
            setTextColor(0xFFA7B0C2.toInt())
            maxLines = 2
        }
        badgeView = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFF7B859A.toInt())
            setPadding(0, 16, 0, 0)
        }

        textCol.addView(clockView)
        textCol.addView(titleView)
        textCol.addView(subtitleView)
        textCol.addView(badgeView)

        contentContainer.addView(
            textCol,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        root.addView(
            contentContainer,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )
        setContentView(root)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        val app = application as? AmpTvApplication ?: return
        updateJob?.cancel()
        updateJob = scope.launch {
            var tick = 0
            while (isActive) {
                clockView.text = timeFormat.format(Date())
                val pb = app.playbackController.state.value
                val track = pb.currentTrack
                if (track != null) {
                    titleView.text = track.title
                    subtitleView.text = listOfNotNull(track.grandparentTitle, track.parentTitle).joinToString(" • ")
                    badgeView.text = buildString {
                        append(if (pb.isPlaying) "NOW PLAYING" else "PAUSED")
                        if (pb.audioBadge.isNotBlank()) append("  •  ${pb.audioBadge}")
                    }
                    pb.artworkUrl?.let { loadArtIntoImageView(app, it) }
                } else {
                    val cached = withContext(Dispatchers.IO) {
                        runCatching {
                            app.database.mediaCacheDao().getBucket("albums_recent")
                                .ifEmpty { app.database.mediaCacheDao().getBucket("home_recent") }
                        }.getOrDefault(emptyList())
                    }
                    if (cached.isNotEmpty()) {
                        val pick = cached[galleryOffset % cached.size]
                        titleView.text = pick.title
                        subtitleView.text = pick.subtitle.ifBlank { "PleksAmp Library" }
                        badgeView.text = pick.year?.let { "PLEKSAMP HI-FI  •  $it" } ?: "PLEKSAMP HI-FI"
                        app.repository.buildThumbUrl(pick.thumb, 420)?.let { loadArtIntoImageView(app, it) }
                        if (tick % 3 == 0) galleryOffset++
                    } else {
                        titleView.text = "PleksAmp Studio"
                        subtitleView.text = "Lossless Plex Music for Google TV"
                        badgeView.text = "OLED AMBIENT SCREENSAVER"
                    }
                }

                // Subtle OLED burn-in shift every update
                val dx = (((tick % 7) - 3) * 14f)
                val dy = ((((tick / 2) % 5) - 2) * 10f)
                contentContainer.animate().translationX(dx).translationY(dy).setDuration(2400L).start()
                tick++
                delay(5_000L)
            }
        }
    }

    private suspend fun loadArtIntoImageView(app: AmpTvApplication, url: String) {
        val bmp: Bitmap? = withContext(Dispatchers.IO) {
            runCatching {
                val req = ImageRequest.Builder(this@PleksAmpDreamService)
                    .data(url)
                    .size(420)
                    .allowHardware(false)
                    .build()
                app.imageLoader.execute(req).image?.toBitmap()
            }.getOrNull()
        }
        if (bmp != null) {
            coverView.setImageBitmap(bmp)
        }
    }

    override fun onDreamingStopped() {
        updateJob?.cancel()
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        scope.cancel()
        super.onDetachedFromWindow()
    }
}
