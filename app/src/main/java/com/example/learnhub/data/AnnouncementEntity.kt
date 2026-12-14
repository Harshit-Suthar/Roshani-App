package com.example.learnhub.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "announcements",
    indices = [Index(value = ["courseId"])],
    foreignKeys = [
        ForeignKey(
            entity = CourseEntity::class,
            parentColumns = ["id"],
            childColumns = ["courseId"],
            onDelete = ForeignKey.SET_NULL,
            onUpdate = ForeignKey.CASCADE
        )
    ]
)
data class AnnouncementEntity(

    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,

    val title: String,

    val message: String,

    val courseId: String? = null,

    val courseTitle: String = "",

    val date: Long = System.currentTimeMillis(),

    val isRead: Boolean = false,

    val targetAudience: String = "all",

    val status: String = "published",

    val createdByUserId: String? = null,

    val publishedAt: Long? = null,

    val updatedAt: Long? = null,

    val remoteId: String? = null,

    val syncStatus: String = "LOCAL_ONLY"
)
