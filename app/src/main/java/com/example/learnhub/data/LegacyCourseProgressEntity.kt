package com.example.learnhub.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "legacy_course_progress",
    indices = [Index(value = ["courseId"], unique = true)]
)
data class LegacyCourseProgressEntity(

    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    val courseId: String,

    val sourceCourseTitle: String,

    val legacyProgress: Float,

    val claimedByUserEmail: String? = null,

    val resolutionStatus: String = "PENDING",

    val resolvedAt: Long? = null
)
