package com.amptv.plex

import android.app.Application
import androidx.room.Room
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.amptv.plex.audio.PlaybackController
import com.amptv.plex.data.local.AmpDatabase
import com.amptv.plex.data.local.AuthStore
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.ui.theme.PaletteCache
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.concurrent.TimeUnit

class AmpTvApplication : Application() {

    lateinit var apiOkHttpClient: OkHttpClient
        private set
    lateinit var imageOkHttpClient: OkHttpClient
        private set
    lateinit var streamOkHttpClient: OkHttpClient
        private set
    lateinit var imageLoader: ImageLoader
        private set
    lateinit var paletteCache: PaletteCache
        private set
    lateinit var database: AmpDatabase
        private set
    lateinit var authStore: AuthStore
        private set
    lateinit var repository: PlexRepository
        private set
    lateinit var playbackController: PlaybackController
        private set

    override fun onCreate() {
        super.onCreate()
        installCrashRecorder()

        // Dedicated dispatcher for Plex JSON API calls so artwork transcodes NEVER starve library browsing
        val apiDispatcher = Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 12
        }
        apiOkHttpClient = OkHttpClient.Builder()
            .dispatcher(apiDispatcher)
            .retryOnConnectionFailure(true)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

        // Separate dispatcher for Coil image transcodes tuned for 2GB+ Google TV boxes
        val imageDispatcher = Dispatcher().apply {
            maxRequests = 20
            maxRequestsPerHost = 6
        }
        imageOkHttpClient = OkHttpClient.Builder()
            .dispatcher(imageDispatcher)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

        // Isolated dispatcher for lossless audio streams so browsing never interrupts playback buffering
        val streamDispatcher = Dispatcher().apply {
            maxRequests = 16
            maxRequestsPerHost = 8
        }
        streamOkHttpClient = OkHttpClient.Builder()
            .dispatcher(streamDispatcher)
            .retryOnConnectionFailure(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

        imageLoader = ImageLoader.Builder(this)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { imageOkHttpClient }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(this, 0.14)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "artwork_cache").toOkioPath())
                    .maxSizeBytes(64L * 1024L * 1024L)
                    .build()
            }
            .build()

        paletteCache = PaletteCache(this, imageLoader)

        database = Room.databaseBuilder(
            this,
            AmpDatabase::class.java,
            "amptv_cache.db",
        ).fallbackToDestructiveMigration().build()

        authStore = AuthStore(this)
        repository = PlexRepository(authStore, database, apiOkHttpClient)
        playbackController = PlaybackController(this, repository, paletteCache)
    }

    private fun installCrashRecorder() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                File(filesDir, CRASH_LOG_FILE).writeText(sw.toString().take(4000))
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun readLastCrashSummary(): String? {
        val f = File(filesDir, CRASH_LOG_FILE)
        if (!f.exists()) return null
        return runCatching {
            f.readLines().take(3).joinToString(" | ").ifBlank { null }
        }.getOrNull()
    }

    fun clearCrashLog() {
        runCatching { File(filesDir, CRASH_LOG_FILE).delete() }
    }

    companion object {
        private const val CRASH_LOG_FILE = "last_crash.txt"
    }
}
