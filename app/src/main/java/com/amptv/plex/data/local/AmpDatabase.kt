package com.amptv.plex.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "cached_items")
data class CachedMediaEntity(
    @PrimaryKey val cacheKey: String,
    val bucket: String,
    val sortOrder: Int,
    val ratingKey: String,
    val type: String,
    val title: String,
    val subtitle: String,
    val thumb: String?,
    val year: Int?,
    val updatedAt: Long,
)

@Entity(tableName = "saved_queue")
data class SavedQueueEntity(
    @PrimaryKey val positionIndex: Int,
    val ratingKey: String,
    val key: String,
    val title: String,
    val parentTitle: String?,
    val grandparentTitle: String?,
    val parentRatingKey: String?,
    val grandparentRatingKey: String?,
    val thumb: String?,
    val duration: Long?,
    val year: Int?,
    val partKey: String?,
    val audioCodec: String?,
    val bitrate: Int?,
    val channels: Int?,
    val samplingRate: Int?,
    val bitDepth: Int?,
    val gain: String?,
    val peak: String?,
    val loudness: String?,
    val lra: String?,
    val startRamp: String?,
    val endRamp: String?,
)

@Entity(tableName = "track_bookmarks")
data class TrackBookmarkEntity(
    @PrimaryKey val ratingKey: String,
    val title: String,
    val artist: String,
    val thumb: String?,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "play_history",
    indices = [Index(value = ["playedAt"])],
)
data class PlayHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val ratingKey: String,
    val title: String,
    val artistName: String,
    val albumTitle: String,
    val artistKey: String?,
    val albumKey: String?,
    val thumb: String?,
    val durationMs: Long,
    val playedAt: Long,
)

@Entity(tableName = "pending_scrobbles")
data class PendingScrobbleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val provider: String, // "LASTFM" | "LISTENBRAINZ"
    val artist: String,
    val track: String,
    val album: String?,
    val durationSec: Int?,
    val timestampSec: Long,
    val attempts: Int = 0,
    val createdAt: Long,
)

@Dao
interface MediaCacheDao {
    @Query("SELECT * FROM cached_items WHERE bucket = :bucket ORDER BY sortOrder ASC")
    suspend fun getBucket(bucket: String): List<CachedMediaEntity>

    @Query("DELETE FROM cached_items WHERE bucket = :bucket")
    suspend fun clearBucket(bucket: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<CachedMediaEntity>)

    @Query("DELETE FROM cached_items")
    suspend fun clearAll()
}

@Dao
interface SavedQueueDao {
    @Query("SELECT * FROM saved_queue ORDER BY positionIndex ASC")
    suspend fun getAll(): List<SavedQueueEntity>

    @Query("DELETE FROM saved_queue")
    suspend fun clear()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<SavedQueueEntity>)

    @Transaction
    suspend fun replaceAll(items: List<SavedQueueEntity>) {
        clear()
        if (items.isNotEmpty()) insertAll(items)
    }
}

@Dao
interface TrackBookmarkDao {
    @Query("SELECT * FROM track_bookmarks WHERE ratingKey = :ratingKey LIMIT 1")
    suspend fun getBookmark(ratingKey: String): TrackBookmarkEntity?

    @Query("SELECT * FROM track_bookmarks ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun getRecentBookmarks(limit: Int = 20): List<TrackBookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: TrackBookmarkEntity)

    @Query("DELETE FROM track_bookmarks WHERE ratingKey = :ratingKey")
    suspend fun delete(ratingKey: String)
}

@Dao
interface PlayHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: PlayHistoryEntity)

    @Query("SELECT * FROM play_history WHERE playedAt >= :sinceMs ORDER BY playedAt DESC")
    suspend fun getSince(sinceMs: Long): List<PlayHistoryEntity>

    @Query("SELECT * FROM play_history ORDER BY playedAt DESC LIMIT :limit")
    suspend fun getAll(limit: Int = 1000): List<PlayHistoryEntity>

    @Query("DELETE FROM play_history WHERE id NOT IN (SELECT id FROM play_history ORDER BY playedAt DESC LIMIT :keep)")
    suspend fun pruneOld(keep: Int = 2000)
}

@Dao
interface PendingScrobbleDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(item: PendingScrobbleEntity): Long

    @Query("SELECT * FROM pending_scrobbles ORDER BY timestampSec ASC LIMIT :limit")
    suspend fun getPending(limit: Int = 50): List<PendingScrobbleEntity>

    @Query("DELETE FROM pending_scrobbles WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE pending_scrobbles SET attempts = attempts + 1 WHERE id = :id")
    suspend fun incrementAttempts(id: Long)

    @Query("DELETE FROM pending_scrobbles WHERE id NOT IN (SELECT id FROM pending_scrobbles ORDER BY id DESC LIMIT :limit)")
    suspend fun pruneToLimit(limit: Int = 500)

    @Query("SELECT COUNT(*) FROM pending_scrobbles")
    suspend fun count(): Int
}

@Database(
    entities = [
        CachedMediaEntity::class,
        SavedQueueEntity::class,
        TrackBookmarkEntity::class,
        PlayHistoryEntity::class,
        PendingScrobbleEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class AmpDatabase : RoomDatabase() {
    abstract fun mediaCacheDao(): MediaCacheDao
    abstract fun savedQueueDao(): SavedQueueDao
    abstract fun trackBookmarkDao(): TrackBookmarkDao
    abstract fun playHistoryDao(): PlayHistoryDao
    abstract fun pendingScrobbleDao(): PendingScrobbleDao

    companion object {
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `track_bookmarks` (
                        `ratingKey` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `thumb` TEXT,
                        `positionMs` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`ratingKey`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `play_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ratingKey` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artistName` TEXT NOT NULL,
                        `albumTitle` TEXT NOT NULL,
                        `artistKey` TEXT,
                        `albumKey` TEXT,
                        `thumb` TEXT,
                        `durationMs` INTEGER NOT NULL,
                        `playedAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_play_history_playedAt` ON `play_history` (`playedAt`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_scrobbles` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `provider` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `track` TEXT NOT NULL,
                        `album` TEXT,
                        `durationSec` INTEGER,
                        `timestampSec` INTEGER NOT NULL,
                        `attempts` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }
    }
}
