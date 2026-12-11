package com.example.learnhub.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "announcements",
    indices = [Index(value = ["courseId"])]
)
data class AnnouncementEntity(

    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,

    val title: String,

    val message: String,

    val courseId: String? = null,

    val courseTitle: String = "",

    val date: Long = System.currentTimeMillis(),

    val isRead: Boolean = false
)
