package com.example.learnhub.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "quiz_results")
data class QuizResultEntity(

    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,

    val courseTitle: String,

    val userEmail: String = "",

    val totalQuestions: Int,

    val correctAnswers: Int,

    val incorrectAnswers: Int,

    val unanswered: Int,

    val percentage: Float,

    val attemptDate: Long = System.currentTimeMillis()
)
