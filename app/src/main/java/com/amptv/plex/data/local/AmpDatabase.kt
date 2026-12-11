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

@Database(entities = [CachedMediaEntity::class], version = 1, exportSchema = false)
abstract class AmpDatabase : RoomDatabase() {
    abstract fun mediaCacheDao(): MediaCacheDao
}
