package com.example.learnhub.lms

import com.example.learnhub.auth.AuthRoles
import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.EnrollmentEntity
import com.example.learnhub.data.phase3.LessonEntity

/**
 * Centralized client-side RBAC & ownership guards mirroring Supabase Phase 3 RLS.
 * Note: Client checks improve UX; Supabase RLS & SECURITY DEFINER RPCs remain the
 * authoritative enforcement boundary for production data.
 */
object LmsAuthorization {

    fun canCreateCourse(actorRole: String?): Boolean {
        return AuthRoles.isAdmin(actorRole) || AuthRoles.isFacultyOrInstructor(actorRole)
    }

    fun canManageCourse(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        course: CourseEntity
    ): Boolean {
        if (AuthRoles.isAdmin(actorRole)) return true
        if (!AuthRoles.isFacultyOrInstructor(actorRole)) return false

        val courseInstructorId = course.instructorId?.trim()
        if (!courseInstructorId.isNullOrEmpty() && !actorUserId.isNullOrBlank()) {
            return courseInstructorId.equals(actorUserId.trim(), ignoreCase = true)
        }
        // Fallback for local/legacy courses without instructorId assigned yet
        if (courseInstructorId.isNullOrEmpty() && !actorEmail.isNullOrBlank()) {
            return course.instructor.trim().equals(actorEmail.trim(), ignoreCase = true)
        }
        return false
    }

    fun canManageCurriculum(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        course: CourseEntity
    ): Boolean = canManageCourse(actorRole, actorUserId, actorEmail, course)

    fun canEnroll(course: CourseEntity, existingEnrollment: EnrollmentEntity?): LmsResult<String> {
        if (course.isArchived || !course.status.equals(CourseStatus.PUBLISHED, ignoreCase = true)) {
            return LmsResult.Failure("This course is not published for enrollment.", LmsErrorCode.VALIDATION)
        }
        if (existingEnrollment != null && existingEnrollment.status in setOf(
                EnrollmentStatus.ACTIVE,
                EnrollmentStatus.COMPLETED,
                EnrollmentStatus.PENDING
            )
        ) {
            return LmsResult.Failure(
                "You already have a ${existingEnrollment.status} enrollment for this course.",
                LmsErrorCode.CONFLICT
            )
        }
        return when (course.enrollmentType.lowercase()) {
            EnrollmentType.OPEN -> LmsResult.Success(EnrollmentStatus.ACTIVE)
            EnrollmentType.APPROVAL_REQUIRED -> LmsResult.Success(EnrollmentStatus.PENDING)
            EnrollmentType.RESTRICTED -> LmsResult.Failure(
                "Enrollment in this course is restricted to invited or admin-enrolled learners.",
                LmsErrorCode.UNAUTHORIZED
            )
            else -> LmsResult.Failure("Unsupported enrollment type.", LmsErrorCode.VALIDATION)
        }
    }

    fun canApproveEnrollment(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        course: CourseEntity
    ): Boolean = canManageCourse(actorRole, actorUserId, actorEmail, course)

    fun canAccessLesson(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        course: CourseEntity,
        lesson: LessonEntity,
        enrollment: EnrollmentEntity?
    ): Boolean {
        if (canManageCourse(actorRole, actorUserId, actorEmail, course)) return true
        if (!lesson.isPublished) return false
        if (lesson.isPreview) return true
        return enrollment != null && enrollment.status in EnrollmentStatus.ACTIVE_LIKE
    }

    fun canManageQuiz(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        course: CourseEntity
    ): Boolean = canManageCourse(actorRole, actorUserId, actorEmail, course)

    fun canGradeSubmission(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        course: CourseEntity
    ): Boolean = canManageCourse(actorRole, actorUserId, actorEmail, course)

    fun canCreateAnnouncement(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        targetAudience: String,
        course: CourseEntity?
    ): Boolean {
        if (AuthRoles.isAdmin(actorRole)) return true
        if (!AuthRoles.isFacultyOrInstructor(actorRole)) return false
        // Faculty may create course-scoped announcements for courses they manage
        if (targetAudience.equals(AnnouncementAudience.COURSE, ignoreCase = true) && course != null) {
            return canManageCourse(actorRole, actorUserId, actorEmail, course)
        }
        return false
    }

    fun canManageAnnouncement(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        announcement: AnnouncementEntity,
        course: CourseEntity?
    ): Boolean {
        if (AuthRoles.isAdmin(actorRole)) return true
        if (course != null && announcement.courseId == course.id) {
            return canManageCourse(actorRole, actorUserId, actorEmail, course)
        }
        return false
    }

    fun canViewAnnouncement(
        actorRole: String?,
        actorUserId: String?,
        enrolledCourseIds: Set<String>,
        managedCourseIds: Set<String>,
        announcement: AnnouncementEntity
    ): Boolean {
        if (AuthRoles.isAdmin(actorRole)) return true
        if (!actorUserId.isNullOrBlank() && announcement.createdByUserId == actorUserId) return true
        if (!announcement.status.equals(AnnouncementStatus.PUBLISHED, ignoreCase = true)) return false

        return when (announcement.targetAudience.lowercase()) {
            AnnouncementAudience.ALL -> announcement.courseId == null || announcement.courseId in enrolledCourseIds || announcement.courseId in managedCourseIds
            AnnouncementAudience.STUDENTS -> AuthRoles.isStudent(actorRole)
            AnnouncementAudience.FACULTY -> AuthRoles.isStaff(actorRole)
            AnnouncementAudience.COURSE -> announcement.courseId != null && (announcement.courseId in enrolledCourseIds || announcement.courseId in managedCourseIds)
            else -> false
        }
    }
}
