package com.example.learnhub.lms

import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.phase3.AssignmentEntity
import com.example.learnhub.data.phase3.LessonEntity
import com.example.learnhub.data.phase3.QuizAttemptEntity
import java.net.URI

object CourseStatus {
    const val DRAFT = "draft"
    const val PUBLISHED = "published"
    const val ARCHIVED = "archived"
    val ALL = listOf(DRAFT, PUBLISHED, ARCHIVED)
    fun isValid(value: String): Boolean = value.lowercase() in ALL
}

object EnrollmentType {
    const val OPEN = "open"
    const val APPROVAL_REQUIRED = "approval_required"
    const val RESTRICTED = "restricted"
    val ALL = listOf(OPEN, APPROVAL_REQUIRED, RESTRICTED)
    fun isValid(value: String): Boolean = value.lowercase() in ALL
}

object EnrollmentStatus {
    const val PENDING = "pending"
    const val ACTIVE = "active"
    const val CANCELLED = "cancelled"
    const val COMPLETED = "completed"
    const val REJECTED = "rejected"
    val ALL = listOf(PENDING, ACTIVE, CANCELLED, COMPLETED, REJECTED)
    val ACTIVE_LIKE = setOf(ACTIVE, COMPLETED)
    fun isValid(value: String): Boolean = value.lowercase() in ALL
}

object LessonType {
    const val VIDEO = "video"
    const val TEXT = "text"
    const val DOCUMENT = "document"
    val ALL = listOf(VIDEO, TEXT, DOCUMENT)
    fun isValid(value: String): Boolean = value.lowercase() in ALL
}

object ResourceType {
    const val PDF = "pdf"
    const val DOCUMENT = "document"
    const val VIDEO = "video"
    const val LINK = "link"
    val ALL = listOf(PDF, DOCUMENT, VIDEO, LINK)
    fun isValid(value: String): Boolean = value.lowercase() in ALL
}

object QuestionType {
    const val MULTIPLE_CHOICE = "multiple_choice"
    const val TRUE_FALSE = "true_false"
    val ALL = listOf(MULTIPLE_CHOICE, TRUE_FALSE)
    fun isValid(value: String): Boolean = value.lowercase() in ALL
}

object SubmissionStatus {
    const val DRAFT = "draft"
    const val SUBMITTED = "submitted"
    const val LATE = "late"
    const val GRADED = "graded"
    const val RETURNED = "returned"
    val ALL = listOf(DRAFT, SUBMITTED, LATE, GRADED, RETURNED)
    fun isValid(value: String): Boolean = value.lowercase() in ALL
}

object AnnouncementAudience {
    const val ALL = "all"
    const val STUDENTS = "students"
    const val FACULTY = "faculty"
    const val COURSE = "course"
    val VALUES = listOf(ALL, STUDENTS, FACULTY, COURSE)
    fun isValid(value: String): Boolean = value.lowercase() in VALUES
}

object AnnouncementStatus {
    const val DRAFT = "draft"
    const val PUBLISHED = "published"
    val ALL = listOf(DRAFT, PUBLISHED)
    fun isValid(value: String): Boolean = value.lowercase() in ALL
}

object SyncStatus {
    const val SYNCED = "SYNCED"
    const val LOCAL_ONLY = "LOCAL_ONLY"
    const val PENDING_UPLOAD = "PENDING_UPLOAD"
    const val SYNC_FAILED = "SYNC_FAILED"
}

sealed interface LmsResult<out T> {
    data class Success<T>(val data: T) : LmsResult<T>
    data class Failure(
        val message: String,
        val code: LmsErrorCode = LmsErrorCode.UNKNOWN,
        val cause: Throwable? = null
    ) : LmsResult<Nothing>
}

enum class LmsErrorCode {
    VALIDATION,
    UNAUTHORIZED,
    NOT_FOUND,
    CONFLICT,
    NETWORK,
    DATABASE,
    UNSUPPORTED,
    UNKNOWN
}

data class PageResult<T>(
    val items: List<T>,
    val page: Int,
    val pageSize: Int,
    val hasMore: Boolean,
    val nextPage: Int? = if (hasMore) page + 1 else null
)

data class ResumeLearningItem(
    val course: CourseEntity,
    val lesson: LessonEntity?,
    val progress: Float,
    val lastAccessedAt: Long
)

data class LearningDashboardSummary(
    val enrolledCoursesCount: Int = 0,
    val inProgressCoursesCount: Int = 0,
    val completedCoursesCount: Int = 0,
    val overallProgress: Float = 0f,
    val resumeLearning: ResumeLearningItem? = null,
    val upcomingDeadlines: List<AssignmentEntity> = emptyList(),
    val recentAnnouncements: List<AnnouncementEntity> = emptyList(),
    val recentQuizAttempts: List<QuizAttemptEntity> = emptyList()
)

data class SyncReport(
    val moduleName: String,
    val itemsSynced: Int,
    val isComplete: Boolean,
    val errorMessage: String? = null
)

object HttpsUrlValidator {
    fun validateOptional(rawUrl: String?, fieldName: String = "URL"): LmsResult<String?> {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return LmsResult.Success(null)
        return when (val r = validateRequired(trimmed, fieldName)) {
            is LmsResult.Success -> LmsResult.Success(r.data)
            is LmsResult.Failure -> r
        }
    }

    fun validateRequired(rawUrl: String, fieldName: String = "URL"): LmsResult<String> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return LmsResult.Failure("$fieldName cannot be empty.", LmsErrorCode.VALIDATION)
        }
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase()
            if (scheme != "https") {
                return LmsResult.Failure(
                    "$fieldName must use HTTPS (rejecting '$scheme' or unsafe schemes).",
                    LmsErrorCode.VALIDATION
                )
            }
            if (uri.host.isNullOrBlank()) {
                return LmsResult.Failure("$fieldName must include a valid host.", LmsErrorCode.VALIDATION)
            }
            LmsResult.Success(trimmed)
        } catch (e: Exception) {
            LmsResult.Failure("$fieldName is not a valid HTTPS URL.", LmsErrorCode.VALIDATION, e)
        }
    }
}
