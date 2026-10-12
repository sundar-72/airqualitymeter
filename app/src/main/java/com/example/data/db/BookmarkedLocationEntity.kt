package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "bookmarked_locations")
data class BookmarkedLocationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val customName: String,
    val latitude: Double,
    val longitude: Double,
    val dateAdded: Long
)
