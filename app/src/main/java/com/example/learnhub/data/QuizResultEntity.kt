package com.example.learnhub.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "quiz_results",
    indices = [
        Index(value = ["courseId"]),
        Index(value = ["userEmail"])
    ],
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
data class QuizResultEntity(

    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,

    val courseId: String? = null,

    val courseTitle: String,

    val userEmail: String = "",

    val totalQuestions: Int,

    val correctAnswers: Int,

    val incorrectAnswers: Int,

    val unanswered: Int,

    val percentage: Float,

    val attemptDate: Long = System.currentTimeMillis()
)
