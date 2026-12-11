package com.example.learnhub.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "legacy_unresolved_enrollments",
    indices = [
        Index(value = ["resolvedCourseId"]),
        Index(value = ["sourceCourseId"])
    ]
)
data class LegacyUnresolvedEnrollmentEntity(

    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    val userEmail: String,

    val sourceCourseTitle: String,

    val sourceCourseId: String? = null,

    val candidateCourseIds: String? = null,

    val progress: Float,

    val enrolledAt: Long,

    val resolutionReason: String,

    val resolvedCourseId: String? = null,

    val resolutionStatus: String = "PENDING",

    val resolvedAt: Long? = null
)
