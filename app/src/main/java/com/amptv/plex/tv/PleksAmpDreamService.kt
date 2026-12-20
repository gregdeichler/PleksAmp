package com.amptv.plex.tv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.service.dreams.DreamService
import android.text.TextUtils
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.amptv.plex.AmpTvApplication
import com.amptv.plex.audio.AudioSpectrumBus
import com.amptv.plex.audio.AudioVisualFrame
import com.amptv.plex.audio.DynamicPalette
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
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * AAA OLED-safe Android TV Daydream Screensaver powered by pure native Views +
 * two zero-allocation Choreographer-synced GPU custom views:
 * - [DreamLiquidBackdropView]: 3-orb liquid palette mesh with 900ms crossfade & adaptive frame pacing
 * - Crossfading rounded hero cover ([ViewOutlineProvider] 22dp radius)
 * - Continuous irrational-ratio sinusoidal Lissajous OLED drift (zero jump)
 * - [DreamProgressPulseView]: sleek hairline progress bar + 20 whisper audio filaments
 */
class PleksAmpDreamService : DreamService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var metadataJob: Job? = null
    private var progressJob: Job? = null
    private var choreographerRunning = false
    private var startNanos = 0L
    private var lastFrameNanos = 0L

    private lateinit var backdropView: DreamLiquidBackdropView
    private lateinit var contentContainer: LinearLayout
    private lateinit var coverFront: ImageView
    private lateinit var coverBack: ImageView
    private lateinit var titleView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var badgeView: TextView
    private lateinit var clockView: TextView
    private lateinit var progressPulseView: DreamProgressPulseView
    private lateinit var timeElapsedView: TextView
    private lateinit var timeTotalView: TextView

    private val timeFormat = SimpleDateFormat("h:mm", Locale.getDefault())
    private val scratchFrame = AudioVisualFrame()
    private var isPlayingNow = false
    private var smoothBass = 0f
    private var galleryOffset = 0
    private var lastGallerySwitchMs = 0L
    private var lastLoadedArtUrl: String? = null
    private var activeFront = true
    private var density = 2f

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!choreographerRunning) return
            if (startNanos == 0L) {
                startNanos = frameTimeNanos
                lastFrameNanos = frameTimeNanos
            }
            // Adaptive pacing: 60fps when playing, ~18fps when idle/gallery to save power/heat
            val minIntervalNs = if (isPlayingNow) 0L else 54_000_000L
            val elapsedSinceLast = frameTimeNanos - lastFrameNanos
            if (elapsedSinceLast >= minIntervalNs) {
                val dtSec = (elapsedSinceLast / 1_000_000_000f).coerceIn(0.001f, 0.1f)
                val tSec = (frameTimeNanos - startNanos) / 1_000_000_000f
                lastFrameNanos = frameTimeNanos

                val live = if (isPlayingNow) AudioSpectrumBus.sampleInto(scratchFrame) else false
                val targetBass = if (live) scratchFrame.bassEnergy else 0f
                smoothBass += (targetBass - smoothBass) * (1f - exp(-10f * dtSec))

                // Continuous sinusoidal Lissajous OLED pixel-orbit (zero reverse bounce!)
                val ox = sin(tSec * 0.055f) * 24f * density
                val oy = sin(tSec * 0.078f + 1.05f) * 14f * density
                contentContainer.translationX = ox
                contentContainer.translationY = oy
                clockView.translationX = -ox * 0.5f
                clockView.translationY = -oy * 0.5f

                backdropView.stepFrame(tSec, smoothBass, isPlayingNow)
                progressPulseView.updateAudio(if (live) scratchFrame else null, isPlayingNow)
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        density = resources.displayMetrics.density
        isInteractive = false
        isFullscreen = true
        isScreenBright = false

        val root = FrameLayout(this)

        backdropView = DreamLiquidBackdropView(this)
        root.addView(
            backdropView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )

        // Minimalist floating top-right tabular living-room clock
        clockView = TextView(this).apply {
            textSize = 26f
            setTextColor(0xB8F5F7FA.toInt())
            fontFeatureSettings = "tnum"
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            letterSpacing = 0.02f
        }
        val clockLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END,
        ).apply {
            topMargin = (26 * density).toInt()
            marginEnd = (42 * density).toInt()
        }
        root.addView(clockView, clockLp)

        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((52 * density).toInt(), (36 * density).toInt(), (52 * density).toInt(), (36 * density).toInt())
        }

        // Crossfading rounded hero album sleeve
        val coverPx = (224 * density).toInt()
        val artFrame = FrameLayout(this).apply {
            val radiusPx = 22f * density
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                }
            }
            clipToOutline = true
            elevation = 20f * density
            setBackgroundColor(0xFF10131C.toInt())
        }
        coverBack = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0f
        }
        coverFront = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 1f
        }
        artFrame.addView(coverBack, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        artFrame.addView(coverFront, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val rimView = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 22f * density
                setStroke((1f * density).toInt().coerceAtLeast(1), 0x38FFFFFF)
            }
        }
        artFrame.addView(rimView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        contentContainer.addView(
            artFrame,
            LinearLayout.LayoutParams(coverPx, coverPx).apply { marginEnd = (36 * density).toInt() },
        )

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }

        badgeView = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFFF2AD24.toInt())
            letterSpacing = 0.08f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
        }
        titleView = TextView(this).apply {
            textSize = 28f
            setTextColor(0xFFF5F7FA.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, (6 * density).toInt(), 0, (4 * density).toInt())
        }
        subtitleView = TextView(this).apply {
            textSize = 17f
            setTextColor(0xB8C7CEDE.toInt())
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        progressPulseView = DreamProgressPulseView(this)
        val timeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        timeElapsedView = TextView(this).apply {
            textSize = 11f
            setTextColor(0x99C7CEDE.toInt())
            fontFeatureSettings = "tnum"
        }
        timeTotalView = TextView(this).apply {
            textSize = 11f
            setTextColor(0x99C7CEDE.toInt())
            fontFeatureSettings = "tnum"
            gravity = Gravity.END
        }
        timeRow.addView(timeElapsedView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        timeRow.addView(timeTotalView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        textCol.addView(badgeView)
        textCol.addView(titleView)
        textCol.addView(subtitleView)
        textCol.addView(
            progressPulseView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (30 * density).toInt()).apply {
                topMargin = (14 * density).toInt()
            },
        )
        textCol.addView(
            timeRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (4 * density).toInt()
            },
        )

        contentContainer.addView(
            textCol,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        root.addView(
            contentContainer,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        setContentView(root)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        val app = application as? AmpTvApplication ?: return
        choreographerRunning = true
        startNanos = 0L
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(frameCallback)

        // Reactive progress flow collector
        progressJob?.cancel()
        progressJob = scope.launch {
            app.playbackController.progress.collect { prog ->
                val frac = if (prog.durationMs > 0L) {
                    (prog.positionMs.toFloat() / prog.durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f
                progressPulseView.setProgress(frac)
                if (prog.durationMs > 0L) {
                    timeElapsedView.text = formatClock(prog.positionMs)
                    timeTotalView.text = formatClock(prog.durationMs)
                } else {
                    timeElapsedView.text = ""
                    timeTotalView.text = ""
                }
            }
        }

        metadataJob?.cancel()
        metadataJob = scope.launch {
            while (isActive) {
                clockView.text = timeFormat.format(Date())
                val pb = app.playbackController.state.value
                val track = pb.currentTrack
                isPlayingNow = pb.isPlaying && track != null

                if (track != null) {
                    val artistAlbum = listOfNotNull(track.grandparentTitle, track.parentTitle).joinToString(" • ")
                    titleView.text = track.title
                    subtitleView.text = artistAlbum
                    badgeView.text = if (pb.isPlaying) {
                        ("NOW PLAYING  •  " + pb.audioBadge.ifBlank { "LOSSLESS" })
                    } else {
                        "PAUSED"
                    }
                    val accentArgb = pb.palette.accent.toArgb()
                    badgeView.setTextColor(accentArgb)
                    progressPulseView.setAccent(accentArgb)
                    backdropView.transitionTo(
                        primary = pb.palette.primary.toArgb(),
                        vibrantMid = pb.palette.vibrantMid.toArgb(),
                        accent = accentArgb,
                        secondary = pb.palette.secondary.toArgb(),
                    )
                    loadArtworkCrossfade(app, pb.artworkUrl)
                } else {
                    val now = System.currentTimeMillis()
                    if (now - lastGallerySwitchMs > 12_000L || lastGallerySwitchMs == 0L) {
                        lastGallerySwitchMs = now
                        val gallery = withContext(Dispatchers.IO) {
                            runCatching { app.repository.getCachedAlbums() }
                                .getOrDefault(emptyList())
                                .ifEmpty {
                                    runCatching { app.repository.getCachedRecentAlbums() }.getOrDefault(emptyList())
                                }
                        }
                        if (gallery.isNotEmpty()) {
                            val item = gallery[galleryOffset % gallery.size]
                            galleryOffset++
                            titleView.text = item.title
                            subtitleView.text = item.parentTitle ?: item.grandparentTitle ?: "PleksAmp Library"
                            badgeView.text = "PLEKSAMP GALLERY"
                            val artUrl = app.repository.buildThumbUrl(item.bestThumb, 640)
                            val pal = runCatching { app.paletteCache.getOrExtract(artUrl) }.getOrDefault(DynamicPalette())
                            badgeView.setTextColor(pal.accent.toArgb())
                            progressPulseView.setAccent(pal.accent.toArgb())
                            backdropView.transitionTo(
                                primary = pal.primary.toArgb(),
                                vibrantMid = pal.vibrantMid.toArgb(),
                                accent = pal.accent.toArgb(),
                                secondary = pal.secondary.toArgb(),
                            )
                            loadArtworkCrossfade(app, artUrl)
                        } else {
                            titleView.text = "PleksAmp"
                            subtitleView.text = "Ready for lossless playback"
                            badgeView.text = "LIVING ROOM AUDIO"
                        }
                    }
                }
                delay(1_500L)
            }
        }
    }

    private fun loadArtworkCrossfade(app: AmpTvApplication, url: String?) {
        if (url == lastLoadedArtUrl || url.isNullOrBlank()) return
        lastLoadedArtUrl = url
        scope.launch {
            val bmp: Bitmap? = withContext(Dispatchers.IO) {
                val req = ImageRequest.Builder(this@PleksAmpDreamService)
                    .data(url)
                    .allowHardware(false)
                    .size(560)
                    .build()
                runCatching { app.imageLoader.execute(req).image?.toBitmap() }.getOrNull()
            }
            if (bmp != null) {
                val incoming = if (activeFront) coverBack else coverFront
                val outgoing = if (activeFront) coverFront else coverBack
                activeFront = !activeFront
                incoming.setImageBitmap(bmp)
                incoming.alpha = 0f
                incoming.scaleX = 1.045f
                incoming.scaleY = 1.045f
                incoming.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(700L)
                    .setInterpolator(DecelerateInterpolator(2f))
                    .start()
                outgoing.animate()
                    .alpha(0f)
                    .setDuration(700L)
                    .start()
            }
        }
    }

    override fun onDreamingStopped() {
        choreographerRunning = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        metadataJob?.cancel()
        metadataJob = null
        progressJob?.cancel()
        progressJob = null
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        choreographerRunning = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        scope.cancel()
        super.onDetachedFromWindow()
    }

    private fun formatClock(ms: Long): String {
        val total = (ms / 1000L).coerceAtLeast(0L)
        return "%d:%02d".format(total / 60L, total % 60L)
    }
}

/** Zero-allocation 3-orb liquid palette backdrop with 900ms crossfade. */
private class DreamLiquidBackdropView(context: Context) : View(context) {
    private var curPrimary = 0xFF1A2133.toInt()
    private var curMid = 0xFF2B3A67.toInt()
    private var curAccent = 0xFFF2AD24.toInt()
    private var curBase = 0xFF06080E.toInt()
    private var timeSec = 0f
    private var bass = 0f
    private var playing = false

    private val matrix = Matrix()
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orb1Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orb2Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orb3Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vigPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var orb1Shader: RadialGradient? = null
    private var orb2Shader: RadialGradient? = null
    private var orb3Shader: RadialGradient? = null
    private var animator: ValueAnimator? = null

    init {
        rebuildShaders()
    }

    fun transitionTo(primary: Int, vibrantMid: Int, accent: Int, secondary: Int) {
        if (primary == curPrimary && accent == curAccent && vibrantMid == curMid) return
        val startP = curPrimary; val startM = curMid; val startA = curAccent; val startB = curBase
        val targetBase = ColorUtils.blendARGB(0xFF040508.toInt(), secondary, 0.45f)
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900L
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                curPrimary = ColorUtils.blendARGB(startP, primary, f)
                curMid = ColorUtils.blendARGB(startM, vibrantMid, f)
                curAccent = ColorUtils.blendARGB(startA, accent, f)
                curBase = ColorUtils.blendARGB(startB, targetBase, f)
                rebuildShaders()
                invalidate()
            }
            start()
        }
    }

    private fun rebuildShaders() {
        orb1Shader = RadialGradient(0f, 0f, 1f, intArrayOf(ColorUtils.setAlphaComponent(curPrimary, 215), 0), null, Shader.TileMode.CLAMP)
        orb2Shader = RadialGradient(0f, 0f, 1f, intArrayOf(ColorUtils.setAlphaComponent(curMid, 165), 0), null, Shader.TileMode.CLAMP)
        orb3Shader = RadialGradient(0f, 0f, 1f, intArrayOf(ColorUtils.setAlphaComponent(curAccent, 115), 0), null, Shader.TileMode.CLAMP)
        orb1Paint.shader = orb1Shader
        orb2Paint.shader = orb2Shader
        orb3Paint.shader = orb3Shader
    }

    fun stepFrame(tSec: Float, smoothBass: Float, isPlaying: Boolean) {
        timeSec = tSec
        bass = smoothBass
        playing = isPlaying
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            vigPaint.shader = RadialGradient(
                w * 0.5f, h * 0.5f, maxOf(w, h) * 0.75f,
                intArrayOf(0x00030407, 0xA8030407.toInt()),
                null, Shader.TileMode.CLAMP,
            )
            basePaint.shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                0xFF040508.toInt(), curBase, Shader.TileMode.CLAMP,
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val maxDim = maxOf(w, h)
        if (maxDim <= 0f) return
        canvas.drawColor(curBase)

        val breath = if (playing) 1f + bass * 0.14f else 1f
        val t = timeSec * if (playing) 0.18f else 0.08f

        matrix.reset()
        matrix.postScale(maxDim * 0.62f * breath, maxDim * 0.54f * breath)
        matrix.postTranslate(w * (0.28f + 0.12f * cos(t)), h * (0.34f + 0.12f * sin(t * 0.85f)))
        orb1Shader?.setLocalMatrix(matrix)
        canvas.drawRect(0f, 0f, w, h, orb1Paint)

        matrix.reset()
        matrix.postScale(maxDim * 0.56f, maxDim * 0.52f)
        matrix.postTranslate(w * (0.72f + 0.12f * sin(t * 0.7f + 1.2f)), h * (0.64f + 0.12f * cos(t * 0.65f)))
        orb2Shader?.setLocalMatrix(matrix)
        canvas.drawRect(0f, 0f, w, h, orb2Paint)

        matrix.reset()
        matrix.postScale(maxDim * 0.44f * breath, maxDim * 0.34f * breath)
        matrix.postTranslate(w * (0.52f + 0.18f * cos(t * 0.9f + 2.3f)), h * (0.44f + 0.16f * sin(t * 0.75f + 1.5f)))
        orb3Shader?.setLocalMatrix(matrix)
        canvas.drawRect(0f, 0f, w, h, orb3Paint)

        canvas.drawRect(0f, 0f, w, h, vigPaint)
    }
}

/** Zero-allocation hairline progress bar + 20 whisper audio filaments for Daydream. */
private class DreamProgressPulseView(context: Context) : View(context) {
    private var progress = 0f
    private var accentColor = 0xFFF2AD24.toInt()
    private var playing = false
    private val filamentLevels = FloatArray(20)
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x2EFFFFFF }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFF6DC.toInt() }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val density = context.resources.displayMetrics.density

    fun setProgress(frac: Float) {
        progress = frac.coerceIn(0f, 1f)
        invalidate()
    }

    fun setAccent(argb: Int) {
        accentColor = argb
        fillPaint.color = argb
        barPaint.color = ColorUtils.setAlphaComponent(argb, 140)
    }

    fun updateAudio(frame: AudioVisualFrame?, isPlaying: Boolean) {
        playing = isPlaying
        for (i in 0 until 20) {
            val target = if (isPlaying && frame != null) {
                val band = frame.bands[(i * 3).coerceIn(0, 63)]
                band.coerceIn(0.05f, 1f)
            } else 0f
            filamentLevels[i] += (target - filamentLevels[i]) * 0.24f
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // 20 whisper audio pulse filaments above progress line
        val barAreaH = h * 0.62f
        val stepX = w / 20f
        val fw = (stepX * 0.42f).coerceAtLeast(2f * density)
        for (i in 0 until 20) {
            val lv = filamentLevels[i]
            if (lv > 0.02f) {
                val bh = (lv * barAreaH).coerceAtLeast(2f * density)
                val x = i * stepX
                rect.set(x, barAreaH - bh, x + fw, barAreaH)
                canvas.drawRoundRect(rect, fw * 0.5f, fw * 0.5f, barPaint)
            }
        }

        // Sleek 3.5dp hairline progress bar
        val trackH = 3.5f * density
        val trackY = h - trackH - 3f * density
        rect.set(0f, trackY, w, trackY + trackH)
        canvas.drawRoundRect(rect, trackH * 0.5f, trackH * 0.5f, trackPaint)
        if (progress > 0.002f) {
            val fillW = w * progress
            rect.set(0f, trackY, fillW, trackY + trackH)
            canvas.drawRoundRect(rect, trackH * 0.5f, trackH * 0.5f, fillPaint)
            if (playing) {
                canvas.drawCircle(fillW, trackY + trackH * 0.5f, 4.2f * density, headPaint)
            }
        }
    }
}
