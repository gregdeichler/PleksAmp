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
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File
import java.util.concurrent.TimeUnit

class AmpTvApplication : Application() {

    lateinit var okHttpClient: OkHttpClient
        private set
    lateinit var imageLoader: ImageLoader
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

        okHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()

        // Tuned for modest RAM (2-3GB) Google TV cable boxes like Verizon Fios TV+
        imageLoader = ImageLoader.Builder(this)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(this, 0.18)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "artwork_cache").toOkioPath())
                    .maxSizeBytes(96L * 1024L * 1024L)
                    .build()
            }
            .build()

        database = Room.databaseBuilder(
            this,
            AmpDatabase::class.java,
            "amptv_cache.db",
        ).fallbackToDestructiveMigration().build()

        authStore = AuthStore(this)
        repository = PlexRepository(authStore, database, okHttpClient)
        playbackController = PlaybackController(this, repository, imageLoader)
    }
}
