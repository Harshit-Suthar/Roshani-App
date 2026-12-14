package com.example.learnhub

import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.EnrollmentEntity
import com.example.learnhub.data.phase3.LessonEntity
import com.example.learnhub.lms.AnnouncementAudience
import com.example.learnhub.lms.AnnouncementStatus
import com.example.learnhub.lms.CourseStatus
import com.example.learnhub.lms.EnrollmentStatus
import com.example.learnhub.lms.EnrollmentType
import com.example.learnhub.lms.HttpsUrlValidator
import com.example.learnhub.lms.LessonType
import com.example.learnhub.lms.LmsAuthorization
import com.example.learnhub.lms.LmsErrorCode
import com.example.learnhub.lms.LmsResult
import com.example.learnhub.lms.QuestionType
import com.example.learnhub.lms.ResourceType
import com.example.learnhub.lms.SubmissionStatus
import com.example.learnhub.lms.SupabaseStudentQuizOptionDto
import com.example.learnhub.lms.SupabaseStudentQuizQuestionDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests covering Phase 3 Core LMS domain rules, authorization mirroring Supabase RLS,
 * HTTPS URL validation, quiz confidentiality DTOs, and enum/status contracts.
 */
class Phase3CoreLearningTest {

    private val courseOwnedByFacultyA = CourseEntity(
        id = "11111111-1111-1111-1111-111111111111",
        title = "Android Foundations",
        instructor = "Dr. A",
        description = "Intro to Android",
        duration = "6 Weeks",
        category = "Mobile",
        status = CourseStatus.PUBLISHED,
        instructorId = "faculty-a-uuid",
        enrollmentType = EnrollmentType.OPEN
    )

    private val approvalCourse = courseOwnedByFacultyA.copy(
        id = "22222222-2222-2222-2222-222222222222",
        enrollmentType = EnrollmentType.APPROVAL_REQUIRED
    )

    private val restrictedCourse = courseOwnedByFacultyA.copy(
        id = "33333333-3333-3333-3333-333333333333",
        enrollmentType = EnrollmentType.RESTRICTED
    )

    private val draftCourse = courseOwnedByFacultyA.copy(
        id = "44444444-4444-4444-4444-444444444444",
        status = CourseStatus.DRAFT
    )

    @Test
    fun courseManagement_enforcesAdminAndOwningFacultyOnly() {
        assertTrue(LmsAuthorization.canCreateCourse("Admin"))
        assertTrue(LmsAuthorization.canCreateCourse("Faculty"))
        assertTrue(LmsAuthorization.canCreateCourse("Instructor"))
        assertFalse(LmsAuthorization.canCreateCourse("Student"))

        assertTrue(LmsAuthorization.canManageCourse("Admin", "admin-uuid", "admin@test.com", courseOwnedByFacultyA))
        assertTrue(LmsAuthorization.canManageCourse("Faculty", "faculty-a-uuid", "a@test.com", courseOwnedByFacultyA))
        assertFalse(LmsAuthorization.canManageCourse("Faculty", "faculty-b-uuid", "b@test.com", courseOwnedByFacultyA))
        assertFalse(LmsAuthorization.canManageCourse("Student", "faculty-a-uuid", "s@test.com", courseOwnedByFacultyA))
    }

    @Test
    fun enrollment_respectsOpenApprovalRestrictedDraftAndDuplicateRules() {
        val openRes = LmsAuthorization.canEnroll(courseOwnedByFacultyA, null)
        assertEquals(LmsResult.Success(EnrollmentStatus.ACTIVE), openRes)

        val approvalRes = LmsAuthorization.canEnroll(approvalCourse, null)
        assertEquals(LmsResult.Success(EnrollmentStatus.PENDING), approvalRes)

        val restrictedRes = LmsAuthorization.canEnroll(restrictedCourse, null)
        assertTrue(restrictedRes is LmsResult.Failure && restrictedRes.code == LmsErrorCode.UNAUTHORIZED)

        val draftRes = LmsAuthorization.canEnroll(draftCourse, null)
        assertTrue(draftRes is LmsResult.Failure && draftRes.code == LmsErrorCode.VALIDATION)

        val duplicateActive = LmsAuthorization.canEnroll(
            courseOwnedByFacultyA,
            EnrollmentEntity(userEmail = "s@test.com", courseId = courseOwnedByFacultyA.id, status = EnrollmentStatus.ACTIVE)
        )
        assertTrue(duplicateActive is LmsResult.Failure && duplicateActive.code == LmsErrorCode.CONFLICT)

        // Cancelled enrollment may re-enroll
        val reEnroll = LmsAuthorization.canEnroll(
            courseOwnedByFacultyA,
            EnrollmentEntity(userEmail = "s@test.com", courseId = courseOwnedByFacultyA.id, status = EnrollmentStatus.CANCELLED)
        )
        assertEquals(LmsResult.Success(EnrollmentStatus.ACTIVE), reEnroll)
    }

    @Test
    fun lessonAccess_enforcesPreviewDraftAndEnrollmentIsolation() {
        val publishedLesson = LessonEntity(
            id = "lesson-pub",
            courseId = courseOwnedByFacultyA.id,
            sectionId = "sec-1",
            title = "Core Lesson",
            lessonType = LessonType.VIDEO,
            isPublished = true,
            isPreview = false
        )
        val previewLesson = publishedLesson.copy(id = "lesson-prev", isPreview = true)
        val draftLesson = publishedLesson.copy(id = "lesson-draft", isPublished = false)

        val activeEnrollment = EnrollmentEntity(userEmail = "s@test.com", courseId = courseOwnedByFacultyA.id, status = EnrollmentStatus.ACTIVE)
        val pendingEnrollment = activeEnrollment.copy(status = EnrollmentStatus.PENDING)

        assertFalse(LmsAuthorization.canAccessLesson("Student", "s-1", "s@test.com", courseOwnedByFacultyA, publishedLesson, null))
        assertFalse(LmsAuthorization.canAccessLesson("Student", "s-1", "s@test.com", courseOwnedByFacultyA, publishedLesson, pendingEnrollment))
        assertTrue(LmsAuthorization.canAccessLesson("Student", "s-1", "s@test.com", courseOwnedByFacultyA, publishedLesson, activeEnrollment))
        assertTrue(LmsAuthorization.canAccessLesson("Student", "s-1", "s@test.com", courseOwnedByFacultyA, previewLesson, null))
        assertFalse(LmsAuthorization.canAccessLesson("Student", "s-1", "s@test.com", courseOwnedByFacultyA, draftLesson, activeEnrollment))
        assertTrue(LmsAuthorization.canAccessLesson("Faculty", "faculty-a-uuid", "a@test.com", courseOwnedByFacultyA, draftLesson, null))
    }

    @Test
    fun httpsUrlValidator_acceptsHttpsAndRejectsUnsafeSchemes() {
        val optionalEmpty = HttpsUrlValidator.validateOptional("   ")
        assertTrue(optionalEmpty is LmsResult.Success && optionalEmpty.data == null)

        val valid = HttpsUrlValidator.validateRequired("https://developer.android.com/docs")
        assertEquals(LmsResult.Success("https://developer.android.com/docs"), valid)

        val unsafeUrls = listOf(
            "http://example.com/file.pdf",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "content://media/external/file",
            "ftp://example.com/video.mp4",
            "not-a-url"
        )
        unsafeUrls.forEach { bad ->
            val res = HttpsUrlValidator.validateRequired(bad)
            assertTrue("Expected failure for $bad", res is LmsResult.Failure && res.code == LmsErrorCode.VALIDATION)
        }
    }

    @Test
    fun studentQuizDtos_neverExposeAnswerKeyOrExplanationFields() {
        val json = Json { ignoreUnknownKeys = true }
        val optionJson = json.encodeToString(
            SupabaseStudentQuizOptionDto.serializer(),
            SupabaseStudentQuizOptionDto(id = "o1", questionId = "q1", courseId = "c1", optionText = "Option A", sortOrder = 0)
        )
        assertFalse(optionJson.contains("is_correct"))
        assertFalse(optionJson.contains("isCorrect"))

        val questionJson = json.encodeToString(
            SupabaseStudentQuizQuestionDto.serializer(),
            SupabaseStudentQuizQuestionDto(id = "q1", quizId = "qz1", courseId = "c1", questionText = "Q?", questionType = QuestionType.MULTIPLE_CHOICE, points = 2, sortOrder = 0)
        )
        assertFalse(questionJson.contains("explanation"))
    }

    @Test
    fun announcementAuthorization_andVisibilityScoping() {
        assertTrue(LmsAuthorization.canCreateAnnouncement("Admin", "adm", "a@t.com", AnnouncementAudience.ALL, null))
        assertFalse(LmsAuthorization.canCreateAnnouncement("Faculty", "faculty-a-uuid", "fa@t.com", AnnouncementAudience.ALL, null))
        assertTrue(LmsAuthorization.canCreateAnnouncement("Faculty", "faculty-a-uuid", "fa@t.com", AnnouncementAudience.COURSE, courseOwnedByFacultyA))
        assertFalse(LmsAuthorization.canCreateAnnouncement("Faculty", "faculty-b-uuid", "fb@t.com", AnnouncementAudience.COURSE, courseOwnedByFacultyA))
        assertFalse(LmsAuthorization.canCreateAnnouncement("Student", "s-1", "s@t.com", AnnouncementAudience.COURSE, courseOwnedByFacultyA))

        val globalAll = AnnouncementEntity(title = "Hi", message = "All", targetAudience = AnnouncementAudience.ALL, status = AnnouncementStatus.PUBLISHED)
        val facultyOnly = globalAll.copy(targetAudience = AnnouncementAudience.FACULTY)
        val courseNotice = globalAll.copy(courseId = courseOwnedByFacultyA.id, targetAudience = AnnouncementAudience.COURSE)
        val draftNotice = courseNotice.copy(status = AnnouncementStatus.DRAFT)

        assertTrue(LmsAuthorization.canViewAnnouncement("Student", "s1", emptySet(), emptySet(), globalAll))
        assertFalse(LmsAuthorization.canViewAnnouncement("Student", "s1", emptySet(), emptySet(), facultyOnly))
        assertTrue(LmsAuthorization.canViewAnnouncement("Faculty", "f1", emptySet(), emptySet(), facultyOnly))
        assertFalse(LmsAuthorization.canViewAnnouncement("Student", "s1", emptySet(), emptySet(), courseNotice))
        assertTrue(LmsAuthorization.canViewAnnouncement("Student", "s1", setOf(courseOwnedByFacultyA.id), emptySet(), courseNotice))
        assertFalse(LmsAuthorization.canViewAnnouncement("Student", "s1", setOf(courseOwnedByFacultyA.id), emptySet(), draftNotice))
        assertTrue(LmsAuthorization.canViewAnnouncement("Admin", "adm", emptySet(), emptySet(), draftNotice))
    }

    @Test
    fun phase3DomainConstants_validateSupportedValues() {
        assertTrue(CourseStatus.isValid("published"))
        assertFalse(CourseStatus.isValid("deleted"))
        assertTrue(EnrollmentType.isValid("approval_required"))
        assertTrue(LessonType.isValid("document"))
        assertTrue(ResourceType.isValid("pdf"))
        assertTrue(QuestionType.isValid("true_false"))
        assertTrue(SubmissionStatus.isValid("graded"))
        assertTrue(AnnouncementAudience.isValid("course"))
        assertNull(HttpsUrlValidator.validateOptional(null).let { (it as LmsResult.Success).data })
    }

    @Test
    fun securityAuthorization_preventsUnauthorizedGradingAndCrossStudentAccess() {
        // Assignment grading / course management restricted strictly to Admin or owning Faculty
        assertTrue(LmsAuthorization.canManageCourse("Admin", "admin-id", "admin@test.com", courseOwnedByFacultyA))
        assertTrue(LmsAuthorization.canManageCourse("Faculty", "faculty-a-uuid", "a@test.com", courseOwnedByFacultyA))
        assertFalse(LmsAuthorization.canManageCourse("Faculty", "faculty-b-uuid", "b@test.com", courseOwnedByFacultyA))
        assertFalse(LmsAuthorization.canManageCourse("Student", "student-1", "s1@test.com", courseOwnedByFacultyA))
        assertFalse(LmsAuthorization.canManageCourse("Student", "student-2", "s2@test.com", courseOwnedByFacultyA))
        assertFalse(LmsAuthorization.canManageCourse(null, null, null, courseOwnedByFacultyA))

        // Draft/unpublished course blocks direct student enrollment
        assertTrue(LmsAuthorization.canEnroll(draftCourse, null) is LmsResult.Failure)

        // Rejected enrollment cannot silently re-enroll without admin/course policy check (approval_required -> pending)
        val rejectedOnApproval = EnrollmentEntity(
            userEmail = "s1@test.com",
            courseId = approvalCourse.id,
            status = EnrollmentStatus.REJECTED
        )
        assertEquals(LmsResult.Success(EnrollmentStatus.PENDING), LmsAuthorization.canEnroll(approvalCourse, rejectedOnApproval))
    }
}
