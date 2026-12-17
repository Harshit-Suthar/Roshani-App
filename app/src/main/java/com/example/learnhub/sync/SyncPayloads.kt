package com.example.learnhub.sync

import kotlinx.serialization.Serializable

@Serializable
data class CourseSyncPayload(
    val id: String,
    val title: String,
    val instructor: String,
    val description: String,
    val duration: String,
    val category: String,
    val status: String = "published",
    val thumbnailUrl: String? = null,
    val instructorId: String? = null,
    val enrollmentType: String = "open",
    val updatedAtMs: Long? = null
)

@Serializable
data class CourseSectionSyncPayload(
    val id: String,
    val courseId: String,
    val title: String,
    val description: String = "",
    val sortOrder: Int = 0,
    val isPublished: Boolean = true,
    val updatedAtMs: Long? = null
)

@Serializable
data class LessonSyncPayload(
    val id: String,
    val courseId: String,
    val sectionId: String,
    val legacyLessonNumber: Int? = null,
    val title: String,
    val description: String = "",
    val lessonType: String = "video",
    val content: String = "",
    val mediaUrl: String? = null,
    val duration: String = "",
    val sortOrder: Int = 0,
    val isPublished: Boolean = true,
    val isPreview: Boolean = false,
    val updatedAtMs: Long? = null
)

@Serializable
data class LessonResourceSyncPayload(
    val id: String,
    val lessonId: String,
    val courseId: String,
    val title: String,
    val resourceType: String = "link",
    val url: String,
    val mimeType: String? = null,
    val storageBucket: String? = null,
    val storagePath: String? = null,
    val fileName: String? = null,
    val fileSizeBytes: Long? = null,
    val sortOrder: Int = 0
)

@Serializable
data class EnrollmentSyncPayload(
    val courseId: String,
    val targetUserId: String? = null,
    val targetUserEmail: String = "",
    val action: String, // "REQUEST", "CANCEL", "STAFF_STATUS"
    val newStatus: String? = null
)

@Serializable
data class LessonProgressSyncPayload(
    val courseId: String,
    val lessonUuid: String,
    val lessonTitle: String = "",
    val completed: Boolean,
    val completedAtMs: Long? = null,
    val lastAccessedAtMs: Long
)

@Serializable
data class QuizSyncPayload(
    val id: String,
    val courseId: String,
    val lessonId: String? = null,
    val title: String,
    val instructions: String = "",
    val passingPercentage: Float = 60f,
    val maxAttempts: Int = 3,
    val isPublished: Boolean = false,
    val availableFromMs: Long? = null,
    val availableUntilMs: Long? = null,
    val updatedAtMs: Long? = null
)

@Serializable
data class QuizQuestionSyncPayload(
    val id: String,
    val quizId: String,
    val courseId: String,
    val questionText: String,
    val questionType: String = "multiple_choice",
    val explanation: String = "",
    val points: Int = 1,
    val sortOrder: Int = 0,
    val options: List<QuizOptionSyncPayload> = emptyList()
)

@Serializable
data class QuizOptionSyncPayload(
    val id: String,
    val questionId: String,
    val courseId: String,
    val optionText: String,
    val isCorrect: Boolean,
    val sortOrder: Int = 0
)

@Serializable
data class QuizAttemptSubmitPayload(
    val localAttemptId: String,
    val quizId: String,
    val courseId: String,
    val clientRequestId: String,
    val answersByQuestionId: Map<String, String>
)

@Serializable
data class AssignmentSyncPayload(
    val id: String,
    val courseId: String,
    val lessonId: String? = null,
    val title: String,
    val description: String = "",
    val dueAtMs: Long? = null,
    val maxScore: Int = 100,
    val isPublished: Boolean = false,
    val updatedAtMs: Long? = null
)

@Serializable
data class AssignmentSubmissionSyncPayload(
    val localSubmissionId: String,
    val assignmentId: String,
    val courseId: String,
    val clientRequestId: String,
    val submissionText: String = "",
    val attachmentUrl: String? = null,
    val attachmentName: String? = null,
    val attachmentBucket: String? = null,
    val attachmentPath: String? = null,
    val attachmentMimeType: String? = null,
    val attachmentSizeBytes: Long? = null,
    val status: String = "submitted"
)

@Serializable
data class GradeSubmissionSyncPayload(
    val submissionId: String,
    val score: Int,
    val feedback: String,
    val status: String = "graded"
)

@Serializable
data class AnnouncementSyncPayload(
    val localId: Int = 0,
    val remoteId: String,
    val courseId: String? = null,
    val title: String,
    val message: String,
    val targetAudience: String = "all",
    val status: String = "published",
    val publishedAtMs: Long? = null,
    val updatedAtMs: Long? = null
)
