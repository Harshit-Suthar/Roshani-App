package com.example.learnhub.data

import androidx.room.Entity

@Entity(
    tableName = "enrollments",
    primaryKeys = ["userEmail", "courseTitle"]
)
data class EnrollmentEntity(
    val userEmail: String,
    val courseTitle: String,
    val progress: Float = 0f,
    val enrolledAt: Long = System.currentTimeMillis()
)
