package com.amptv.plex.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase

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
}

@Database(entities = [CachedMediaEntity::class, SavedQueueEntity::class], version = 2, exportSchema = false)
abstract class AmpDatabase : RoomDatabase() {
    abstract fun mediaCacheDao(): MediaCacheDao
    abstract fun savedQueueDao(): SavedQueueDao
}
