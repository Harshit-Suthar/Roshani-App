package com.example.learnhub.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "announcements")
data class AnnouncementEntity(

    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,

    val title: String,

    val message: String,

    val courseTitle: String = "",

    val date: Long = System.currentTimeMillis(),

    val isRead: Boolean = false
)
