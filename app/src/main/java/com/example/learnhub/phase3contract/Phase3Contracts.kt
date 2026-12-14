package com.example.learnhub.phase3contract

import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.data.CourseInput
import com.example.learnhub.data.CourseOperationResult
import com.example.learnhub.data.SupabaseCourse
import kotlinx.coroutines.flow.Flow

data class CourseSummaryContract(
    val id: String,
    val title: String,
    val instructor: String,
    val description: String,
    val duration: String,
    val category: String,
    val isArchived: Boolean,
    val syncSource: String
)

data class StudentEnrollmentSummaryContract(
    val userEmail: String,
    val courseId: String,
    val progress: Float,
    val enrolledAt: Long
)

data class LessonProgressSummaryContract(
    val userEmail: String,
    val courseId: String,
    val completedLessonsCount: Int
)

data class QuizPerformanceSummaryContract(
    val userEmail: String,
    val courseId: String,
    val attemptsCount: Int,
    val averagePercentage: Float
)

data class AssignmentOversightItem(
    val assignmentId: String,
    val courseId: String,
    val title: String,
    val submissionCount: Int,
    val gradedCount: Int
)

data class AssignmentOversightSnapshot(
    val isPhase3ModuleConnected: Boolean,
    val statusNote: String,
    val items: List<AssignmentOversightItem> = emptyList()
)

data class ManagedAnnouncementInput(
    val id: String? = null,
    val title: String,
    val message: String,
    val courseId: String? = null,
    val courseTitle: String = "",
    val batchId: String? = null,
    val audienceScope: String = "GLOBAL",
    val targetRole: String? = null,
    val isPublished: Boolean = true
)

data class ManagedAnnouncement(
    val id: String,
    val title: String,
    val message: String,
    val courseId: String?,
    val createdBy: String?,
    val createdAt: String,
    val audienceScope: String,
    val targetRole: String?,
    val batchId: String?,
    val isPublished: Boolean
)

/**
 * Contract for Course oversight & CRUD delegation to the Phase 1/3 course domain.
 */
interface CourseOversightDataSource {
    fun observeAllCourses(): Flow<List<CourseSummaryContract>>
    suspend fun getCourseById(courseId: String): CourseSummaryContract?
    suspend fun delegateCreateCourse(input: CourseInput): CourseOperationResult<SupabaseCourse>
    suspend fun delegateUpdateCourse(courseId: String, input: CourseInput): CourseOperationResult<SupabaseCourse>
    suspend fun delegateLocalArchiveCourse(courseId: String): Result<Unit>
    suspend fun delegateLocalRestoreCourse(courseId: String): Result<Unit>
}

/**
 * Contract for Enrollment oversight consumed by Phase 4 Dashboards, Student Oversight & Reports.
 */
interface EnrollmentOversightDataSource {
    fun observeEnrollmentsForCourses(courseIds: Set<String>): Flow<List<StudentEnrollmentSummaryContract>>
    suspend fun getLocalEnrollmentCountForCourse(courseId: String): Int
}

/**
 * Contract for Lesson & Quiz progress metrics consumed by Faculty & Admin Oversight.
 */
interface LearningProgressDataSource {
    fun observeQuizResults(): Flow<List<QuizPerformanceSummaryContract>>
}

/**
 * Placeholder contract for Phase 3 Assignments module. Never fabricates data when disconnected.
 */
interface AssignmentOversightDataSource {
    suspend fun fetchAssignmentSummaries(courseIds: Set<String>): Result<AssignmentOversightSnapshot>
}

/**
 * Contract for Announcement administration across Phase 1/3 announcements + Phase 4 oversight.
 */
interface AnnouncementAdministrationDataSource {
    fun observeLocalAnnouncements(): Flow<List<AnnouncementEntity>>
    suspend fun saveLocalAnnouncement(input: ManagedAnnouncementInput): Result<Unit>
}
