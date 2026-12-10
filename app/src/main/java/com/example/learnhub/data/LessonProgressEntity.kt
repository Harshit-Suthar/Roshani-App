
package com.example.learnhub.data

import androidx.room.Entity

@Entity(
    tableName = "lesson_progress",
    primaryKeys = ["courseTitle", "lessonId"]
)
data class LessonProgressEntity(

    val courseTitle: String,

    val lessonId: Int,

    val lessonTitle: String,

    val completed: Boolean = true
)
