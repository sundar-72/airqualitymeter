package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AirQualityDao {

    // --- AQI History Operations ---
    @Query("SELECT * FROM aqi_history ORDER BY timestamp DESC")
    fun getAllHistory(): Flow<List<AqiHistoryEntity>>

    @Query("SELECT * FROM aqi_history ORDER BY timestamp DESC LIMIT 100")
    fun getRecentHistory(): Flow<List<AqiHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(entry: AqiHistoryEntity)

    @Query("DELETE FROM aqi_history WHERE id = :id")
    suspend fun deleteHistoryById(id: Long)

    @Query("DELETE FROM aqi_history")
    suspend fun clearHistory()

    // --- Bookmarked Locations Operations ---
    @Query("SELECT * FROM bookmarked_locations ORDER BY dateAdded DESC")
    fun getBookmarkedLocations(): Flow<List<BookmarkedLocationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBookmark(location: BookmarkedLocationEntity)

    @Query("DELETE FROM bookmarked_locations WHERE id = :id")
    suspend fun deleteBookmarkById(id: Long)

    @Query("DELETE FROM bookmarked_locations WHERE latitude = :latitude AND longitude = :longitude")
    suspend fun deleteBookmarkByCoords(latitude: Double, longitude: Double)
}
