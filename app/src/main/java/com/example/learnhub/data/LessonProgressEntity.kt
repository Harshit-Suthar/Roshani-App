
package com.example.learnhub.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "lesson_progress",
    primaryKeys = ["userEmail", "courseId", "lessonId"],
    indices = [Index(value = ["courseId"])],
    foreignKeys = [
        ForeignKey(
            entity = CourseEntity::class,
            parentColumns = ["id"],
            childColumns = ["courseId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE
        )
    ]
)
data class LessonProgressEntity(

    val userEmail: String,

    val courseId: String,

    val lessonId: Int,

    val lessonTitle: String,

    val completed: Boolean = true,

    val userId: String? = null,

    val lessonUuid: String? = null,

    val lastAccessedAt: Long = 0L,

    val completedAt: Long? = null,

    val syncStatus: String = "SYNCED"
)
