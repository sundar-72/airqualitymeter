package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "aqi_history")
data class AqiHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val locationName: String,
    val latitude: Double,
    val longitude: Double,
    val aqi: Int,
    val pm25: Double,
    val pm10: Double,
    val co: Double,
    val no2: Double,
    val o3: Double,
    val so2: Double,
    val alertTriggered: Boolean
)
