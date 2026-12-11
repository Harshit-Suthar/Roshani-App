package com.example.learnhub.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "enrollments",
    primaryKeys = ["userEmail", "courseId"],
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
data class EnrollmentEntity(
    val userEmail: String,
    val courseId: String,
    val progress: Float = 0f,
    val enrolledAt: Long = System.currentTimeMillis()
)
