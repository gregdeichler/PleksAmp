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
import com.amptv.plex.data.plex.PlexHeaderInterceptor
import com.amptv.plex.data.repository.PlexRepository
import com.amptv.plex.discovery.ArtistMixBuilder
import com.amptv.plex.discovery.ReplayStatsEngine
import com.amptv.plex.discovery.SonicAdventureEngine
import com.amptv.plex.lan.LanServiceManager
import com.amptv.plex.scrobble.ScrobbleManager
import com.amptv.plex.ui.theme.PaletteCache
import com.amptv.plex.update.GitHubUpdateManager
import okhttp3.ConnectionPool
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
    lateinit var updateOkHttpClient: OkHttpClient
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
    lateinit var sonicAdventureEngine: SonicAdventureEngine
        private set
    lateinit var artistMixBuilder: ArtistMixBuilder
        private set
    lateinit var replayStatsEngine: ReplayStatsEngine
        private set
    lateinit var scrobbleManager: ScrobbleManager
        private set
    lateinit var githubUpdateManager: GitHubUpdateManager
        private set
    lateinit var lanServiceManager: LanServiceManager
        private set

    override fun onCreate() {
        super.onCreate()
        installCrashRecorder()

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

        val imageDispatcher = Dispatcher().apply {
            maxRequests = 20
            maxRequestsPerHost = 6
        }
        imageOkHttpClient = OkHttpClient.Builder()
            .dispatcher(imageDispatcher)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

        val streamDispatcher = Dispatcher().apply {
            maxRequests = 16
            maxRequestsPerHost = 8
        }
        streamOkHttpClient = OkHttpClient.Builder()
            .dispatcher(streamDispatcher)
            .connectionPool(ConnectionPool(6, 2, TimeUnit.MINUTES))
            .addInterceptor(
                PlexHeaderInterceptor(
                    clientIdProvider = {
                        if (::repository.isInitialized) repository.currentClientId().ifBlank { "pleksamp-tv" }
                        else "pleksamp-tv"
                    },
                    tokenProvider = {
                        if (::repository.isInitialized) repository.currentServerToken() else null
                    },
                    includeJsonAccept = false,
                )
            )
            .retryOnConnectionFailure(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .build()

        updateOkHttpClient = apiOkHttpClient.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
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
        )
            .addMigrations(AmpDatabase.MIGRATION_2_3)
            .fallbackToDestructiveMigrationOnDowngrade()
            .build()

        authStore = AuthStore(this)
        repository = PlexRepository(authStore, database, apiOkHttpClient)
        playbackController = PlaybackController(
            this,
            repository,
            paletteCache,
            onEvictStreamPool = { streamOkHttpClient.connectionPool.evictAll() },
        )

        sonicAdventureEngine = SonicAdventureEngine(repository)
        artistMixBuilder = ArtistMixBuilder(repository)
        replayStatsEngine = ReplayStatsEngine(repository)
        scrobbleManager = ScrobbleManager(repository, playbackController, apiOkHttpClient)
        githubUpdateManager = GitHubUpdateManager(this, authStore, updateOkHttpClient)
        lanServiceManager = LanServiceManager(
            context = this,
            repository = repository,
            playbackController = playbackController,
            scrobbleManager = scrobbleManager,
            imageHttpClient = imageOkHttpClient,
            apiHttpClient = apiOkHttpClient,
        )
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
