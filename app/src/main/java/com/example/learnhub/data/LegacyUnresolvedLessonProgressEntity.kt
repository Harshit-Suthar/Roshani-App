package com.example.learnhub.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "legacy_unresolved_lesson_progress",
    indices = [
        Index(value = ["resolvedCourseId"]),
        Index(value = ["sourceCourseId"]),
        Index(value = ["claimedBySupabaseUserId"])
    ]
)
data class LegacyUnresolvedLessonProgressEntity(

    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    val sourceCourseTitle: String,

    val sourceCourseId: String? = null,

    val candidateCourseIds: String? = null,

    val lessonId: Int,

    val lessonTitle: String,

    val completed: Boolean,

    val resolutionReason: String,

    val claimedByUserEmail: String? = null,

    val claimedBySupabaseUserId: String? = null,

    val resolvedCourseId: String? = null,

    val resolutionStatus: String = "PENDING",

    val resolvedAt: Long? = null
)
