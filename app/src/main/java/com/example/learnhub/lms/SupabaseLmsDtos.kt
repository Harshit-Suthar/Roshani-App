package com.example.learnhub.lms

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SupabaseEnrollmentDto(
    @SerialName("id") val id: String = "",
    @SerialName("user_id") val userId: String = "",
    @SerialName("course_id") val courseId: String = "",
    @SerialName("status") val status: String = EnrollmentStatus.ACTIVE,
    @SerialName("progress") val progress: Float = 0f,
    @SerialName("last_lesson_id") val lastLessonId: String? = null,
    @SerialName("last_accessed_at") val lastAccessedAt: String? = null,
    @SerialName("enrolled_at") val enrolledAt: String? = null,
    @SerialName("completed_at") val completedAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class EnrollCourseRpcResult(
    @SerialName("enrollment_id") val enrollmentId: String,
    @SerialName("enrollment_status") val enrollmentStatus: String,
    @SerialName("enrolled_at") val enrolledAt: String? = null
)

@Serializable
data class SupabaseCourseSectionDto(
    @SerialName("id") val id: String = "",
    @SerialName("course_id") val courseId: String = "",
    @SerialName("title") val title: String = "",
    @SerialName("description") val description: String = "",
    @SerialName("sort_order") val sortOrder: Int = 0,
    @SerialName("is_published") val isPublished: Boolean = true,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class SupabaseLessonDto(
    @SerialName("id") val id: String = "",
    @SerialName("course_id") val courseId: String = "",
    @SerialName("section_id") val sectionId: String = "",
    @SerialName("legacy_lesson_number") val legacyLessonNumber: Int? = null,
    @SerialName("title") val title: String = "",
    @SerialName("description") val description: String = "",
    @SerialName("lesson_type") val lessonType: String = LessonType.VIDEO,
    @SerialName("content") val content: String = "",
    @SerialName("media_url") val mediaUrl: String? = null,
    @SerialName("duration") val duration: String = "",
    @SerialName("sort_order") val sortOrder: Int = 0,
    @SerialName("is_published") val isPublished: Boolean = true,
    @SerialName("is_preview") val isPreview: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class SupabaseLessonResourceDto(
    @SerialName("id") val id: String = "",
    @SerialName("lesson_id") val lessonId: String = "",
    @SerialName("course_id") val courseId: String = "",
    @SerialName("title") val title: String = "",
    @SerialName("resource_type") val resourceType: String = ResourceType.LINK,
    @SerialName("url") val url: String = "",
    @SerialName("mime_type") val mimeType: String? = null,
    @SerialName("sort_order") val sortOrder: Int = 0
)

@Serializable
data class SupabaseQuizDto(
    @SerialName("id") val id: String = "",
    @SerialName("course_id") val courseId: String = "",
    @SerialName("lesson_id") val lessonId: String? = null,
    @SerialName("title") val title: String = "",
    @SerialName("instructions") val instructions: String = "",
    @SerialName("passing_percentage") val passingPercentage: Float = 60f,
    @SerialName("max_attempts") val maxAttempts: Int = 3,
    @SerialName("is_published") val isPublished: Boolean = false,
    @SerialName("available_from") val availableFrom: String? = null,
    @SerialName("available_until") val availableUntil: String? = null,
    @SerialName("created_by") val createdBy: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

/** Student-safe question DTO: intentionally omits explanation. */
@Serializable
data class SupabaseStudentQuizQuestionDto(
    @SerialName("id") val id: String = "",
    @SerialName("quiz_id") val quizId: String = "",
    @SerialName("course_id") val courseId: String = "",
    @SerialName("question_text") val questionText: String = "",
    @SerialName("question_type") val questionType: String = QuestionType.MULTIPLE_CHOICE,
    @SerialName("points") val points: Int = 1,
    @SerialName("sort_order") val sortOrder: Int = 0
)

/** Student-safe option DTO: intentionally omits is_correct! */
@Serializable
data class SupabaseStudentQuizOptionDto(
    @SerialName("id") val id: String = "",
    @SerialName("question_id") val questionId: String = "",
    @SerialName("course_id") val courseId: String = "",
    @SerialName("option_text") val optionText: String = "",
    @SerialName("sort_order") val sortOrder: Int = 0
)

@Serializable
data class SubmitQuizAttemptRpcResult(
    @SerialName("attempt_id") val attemptId: String,
    @SerialName("total_questions") val totalQuestions: Int,
    @SerialName("correct_answers") val correctAnswers: Int,
    @SerialName("incorrect_answers") val incorrectAnswers: Int,
    @SerialName("unanswered") val unanswered: Int,
    @SerialName("score_points") val scorePoints: Int,
    @SerialName("max_points") val maxPoints: Int,
    @SerialName("percentage") val percentage: Float,
    @SerialName("passed") val passed: Boolean,
    @SerialName("submitted_at") val submittedAt: String? = null
)

@Serializable
data class SupabaseAssignmentDto(
    @SerialName("id") val id: String = "",
    @SerialName("course_id") val courseId: String = "",
    @SerialName("lesson_id") val lessonId: String? = null,
    @SerialName("title") val title: String = "",
    @SerialName("description") val description: String = "",
    @SerialName("due_at") val dueAt: String? = null,
    @SerialName("max_score") val maxScore: Int = 100,
    @SerialName("is_published") val isPublished: Boolean = false,
    @SerialName("created_by") val createdBy: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class SupabaseAssignmentSubmissionDto(
    @SerialName("id") val id: String = "",
    @SerialName("assignment_id") val assignmentId: String = "",
    @SerialName("course_id") val courseId: String = "",
    @SerialName("user_id") val userId: String = "",
    @SerialName("submission_text") val submissionText: String = "",
    @SerialName("attachment_url") val attachmentUrl: String? = null,
    @SerialName("attachment_name") val attachmentName: String? = null,
    @SerialName("status") val status: String = SubmissionStatus.SUBMITTED,
    @SerialName("score") val score: Int? = null,
    @SerialName("feedback") val feedback: String? = null,
    @SerialName("graded_by") val gradedBy: String? = null,
    @SerialName("submitted_at") val submittedAt: String? = null,
    @SerialName("graded_at") val gradedAt: String? = null
)

@Serializable
data class SupabaseAnnouncementDto(
    @SerialName("id") val id: String = "",
    @SerialName("course_id") val courseId: String? = null,
    @SerialName("title") val title: String = "",
    @SerialName("message") val message: String = "",
    @SerialName("target_audience") val targetAudience: String = AnnouncementAudience.ALL,
    @SerialName("status") val status: String = AnnouncementStatus.PUBLISHED,
    @SerialName("created_by") val createdBy: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class SupabaseLessonProgressDto(
    @SerialName("user_id") val userId: String = "",
    @SerialName("course_id") val courseId: String = "",
    @SerialName("lesson_id") val lessonId: String = "",
    @SerialName("completed") val completed: Boolean = false,
    @SerialName("completed_at") val completedAt: String? = null,
    @SerialName("last_accessed_at") val lastAccessedAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class SupabaseQuizAttemptDto(
    @SerialName("id") val id: String = "",
    @SerialName("quiz_id") val quizId: String = "",
    @SerialName("course_id") val courseId: String = "",
    @SerialName("user_id") val userId: String = "",
    @SerialName("status") val status: String = "submitted",
    @SerialName("total_questions") val totalQuestions: Int = 0,
    @SerialName("correct_answers") val correctAnswers: Int = 0,
    @SerialName("incorrect_answers") val incorrectAnswers: Int = 0,
    @SerialName("unanswered") val unanswered: Int = 0,
    @SerialName("score_points") val scorePoints: Int = 0,
    @SerialName("max_points") val maxPoints: Int = 0,
    @SerialName("percentage") val percentage: Float = 0f,
    @SerialName("passed") val passed: Boolean = false,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("submitted_at") val submittedAt: String? = null,
    @SerialName("client_request_id") val clientRequestId: String? = null
)

@Serializable
data class SupabaseCourseSectionWriteDto(
    @SerialName("id") val id: String,
    @SerialName("course_id") val courseId: String,
    @SerialName("title") val title: String,
    @SerialName("description") val description: String = "",
    @SerialName("sort_order") val sortOrder: Int = 0,
    @SerialName("is_published") val isPublished: Boolean = true
)

@Serializable
data class SupabaseLessonWriteDto(
    @SerialName("id") val id: String,
    @SerialName("course_id") val courseId: String,
    @SerialName("section_id") val sectionId: String,
    @SerialName("legacy_lesson_number") val legacyLessonNumber: Int? = null,
    @SerialName("title") val title: String,
    @SerialName("description") val description: String = "",
    @SerialName("lesson_type") val lessonType: String = LessonType.VIDEO,
    @SerialName("content") val content: String = "",
    @SerialName("media_url") val mediaUrl: String? = null,
    @SerialName("duration") val duration: String = "",
    @SerialName("sort_order") val sortOrder: Int = 0,
    @SerialName("is_published") val isPublished: Boolean = true,
    @SerialName("is_preview") val isPreview: Boolean = false
)

@Serializable
data class SupabaseLessonResourceWriteDto(
    @SerialName("id") val id: String,
    @SerialName("lesson_id") val lessonId: String,
    @SerialName("course_id") val courseId: String,
    @SerialName("title") val title: String,
    @SerialName("resource_type") val resourceType: String = ResourceType.LINK,
    @SerialName("url") val url: String,
    @SerialName("mime_type") val mimeType: String? = null,
    @SerialName("storage_bucket") val storageBucket: String? = null,
    @SerialName("storage_path") val storagePath: String? = null,
    @SerialName("file_name") val fileName: String? = null,
    @SerialName("file_size_bytes") val fileSizeBytes: Long? = null,
    @SerialName("sort_order") val sortOrder: Int = 0
)

@Serializable
data class SupabaseQuizWriteDto(
    @SerialName("id") val id: String,
    @SerialName("course_id") val courseId: String,
    @SerialName("lesson_id") val lessonId: String? = null,
    @SerialName("title") val title: String,
    @SerialName("instructions") val instructions: String = "",
    @SerialName("passing_percentage") val passingPercentage: Float = 60f,
    @SerialName("max_attempts") val maxAttempts: Int = 3,
    @SerialName("is_published") val isPublished: Boolean = false,
    @SerialName("available_from") val availableFrom: String? = null,
    @SerialName("available_until") val availableUntil: String? = null,
    @SerialName("created_by") val createdBy: String? = null
)

@Serializable
data class SupabaseQuizQuestionWriteDto(
    @SerialName("id") val id: String,
    @SerialName("quiz_id") val quizId: String,
    @SerialName("course_id") val courseId: String,
    @SerialName("question_text") val questionText: String,
    @SerialName("question_type") val questionType: String = QuestionType.MULTIPLE_CHOICE,
    @SerialName("explanation") val explanation: String = "",
    @SerialName("points") val points: Int = 1,
    @SerialName("sort_order") val sortOrder: Int = 0
)

@Serializable
data class SupabaseQuizOptionWriteDto(
    @SerialName("id") val id: String,
    @SerialName("question_id") val questionId: String,
    @SerialName("course_id") val courseId: String,
    @SerialName("option_text") val optionText: String,
    @SerialName("is_correct") val isCorrect: Boolean,
    @SerialName("sort_order") val sortOrder: Int = 0
)

@Serializable
data class SupabaseAssignmentWriteDto(
    @SerialName("id") val id: String,
    @SerialName("course_id") val courseId: String,
    @SerialName("lesson_id") val lessonId: String? = null,
    @SerialName("title") val title: String,
    @SerialName("description") val description: String = "",
    @SerialName("due_at") val dueAt: String? = null,
    @SerialName("max_score") val maxScore: Int = 100,
    @SerialName("is_published") val isPublished: Boolean = false,
    @SerialName("created_by") val createdBy: String? = null
)

/**
 * Student-safe INSERT DTO for public.assignment_submissions.
 * Intentionally omits id, score, feedback, graded_by, graded_at (revoked from authenticated).
 */
@Serializable
data class SupabaseSubmissionInsertDto(
    @SerialName("assignment_id") val assignmentId: String,
    @SerialName("course_id") val courseId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("submission_text") val submissionText: String = "",
    @SerialName("attachment_url") val attachmentUrl: String? = null,
    @SerialName("attachment_name") val attachmentName: String? = null,
    @SerialName("attachment_bucket") val attachmentBucket: String? = null,
    @SerialName("attachment_path") val attachmentPath: String? = null,
    @SerialName("attachment_mime_type") val attachmentMimeType: String? = null,
    @SerialName("attachment_size_bytes") val attachmentSizeBytes: Long? = null,
    @SerialName("status") val status: String = SubmissionStatus.SUBMITTED,
    @SerialName("client_request_id") val clientRequestId: String? = null
)

/** Student-safe UPDATE DTO (non-grading fields only). */
@Serializable
data class SupabaseSubmissionUpdateDto(
    @SerialName("submission_text") val submissionText: String = "",
    @SerialName("attachment_url") val attachmentUrl: String? = null,
    @SerialName("attachment_name") val attachmentName: String? = null,
    @SerialName("attachment_bucket") val attachmentBucket: String? = null,
    @SerialName("attachment_path") val attachmentPath: String? = null,
    @SerialName("attachment_mime_type") val attachmentMimeType: String? = null,
    @SerialName("attachment_size_bytes") val attachmentSizeBytes: Long? = null,
    @SerialName("status") val status: String = SubmissionStatus.SUBMITTED
)

@Serializable
data class SupabaseAnnouncementWriteDto(
    @SerialName("id") val id: String,
    @SerialName("course_id") val courseId: String? = null,
    @SerialName("title") val title: String,
    @SerialName("message") val message: String,
    @SerialName("target_audience") val targetAudience: String = AnnouncementAudience.ALL,
    @SerialName("status") val status: String = AnnouncementStatus.PUBLISHED,
    @SerialName("created_by") val createdBy: String? = null,
    @SerialName("published_at") val publishedAt: String? = null
)
