package com.example.learnhub

import com.example.learnhub.data.CourseDao
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.EnrollmentDao
import com.example.learnhub.data.EnrollmentEntity
import com.example.learnhub.data.phase3.AssignmentDao
import com.example.learnhub.data.phase3.AssignmentEntity
import com.example.learnhub.data.phase3.AssignmentSubmissionEntity
import com.example.learnhub.lms.AssignmentRepository
import com.example.learnhub.lms.EnrollmentStatus
import com.example.learnhub.lms.LmsErrorCode
import com.example.learnhub.lms.LmsResult
import com.example.learnhub.lms.SubmissionStatus
import com.example.learnhub.lms.SyncStatus
import com.example.learnhub.sync.AnnouncementSyncPayload
import com.example.learnhub.sync.AssignmentSubmissionSyncPayload
import com.example.learnhub.sync.EnrollmentSyncPayload
import com.example.learnhub.sync.GradeSubmissionSyncPayload
import com.example.learnhub.sync.LessonProgressSyncPayload
import com.example.learnhub.sync.LessonResourceSyncPayload
import com.example.learnhub.sync.LmsSyncEnqueuer
import com.example.learnhub.sync.QuizAttemptSubmitPayload
import com.example.learnhub.sync.QuizQuestionSyncPayload
import com.example.learnhub.sync.SyncEntityType
import com.example.learnhub.sync.SyncOpType
import com.example.learnhub.sync.SyncOperationEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhaseB42DefectRemediationTest {

    // ---- B4.1-04: resolveBackDestination ----

    @Test
    fun resolveBackDestination_rootScreensExitApp() {
        assertNull(resolveBackDestination("login"))
        assertNull(resolveBackDestination("dashboard"))
        assertNull(resolveBackDestination("unknownRoute"))
    }

    @Test
    fun resolveBackDestination_authSubScreensReturnToLogin() {
        assertEquals("login", resolveBackDestination("otpVerification"))
        assertEquals("login", resolveBackDestination("register"))
    }

    @Test
    fun resolveBackDestination_topLevelDashboardChildrenReturnToDashboard() {
        val children = listOf(
            "catalogue", "learning", "profile", "notifications",
            "userManagement", "courseManagement", "lmsAnnouncements",
            "legacyReconciliation", "adminWorkspace", "facultyWorkspace",
            "quizResult"
        )
        children.forEach { route ->
            assertEquals("Route $route should return to dashboard", "dashboard", resolveBackDestination(route))
        }
    }

    @Test
    fun resolveBackDestination_nestedScreensReturnToParent() {
        assertEquals("notifications", resolveBackDestination("createAnnouncement"))
        assertEquals("catalogue", resolveBackDestination("details"))
        assertEquals("details", resolveBackDestination("lessons"))
        assertEquals("lessons", resolveBackDestination("video"))
        assertEquals("lessons", resolveBackDestination("quiz"))
        assertEquals("lessons", resolveBackDestination("quizHistory"))
        assertEquals("courseManagement", resolveBackDestination("curriculumManagement"))
    }

    @Test
    fun resolveBackDestination_phase3ScreensHonorReturnScreenAndPreventSelfLoop() {
        assertEquals("lessons", resolveBackDestination("assignments", phase3ReturnScreen = "lessons"))
        assertEquals("courseManagement", resolveBackDestination("assignments", phase3ReturnScreen = "courseManagement"))
        assertEquals("dashboard", resolveBackDestination("assignments", phase3ReturnScreen = "assignments"))
        assertEquals("dashboard", resolveBackDestination("enhancedLessonViewer", phase3ReturnScreen = ""))
        assertEquals("courseManagement", resolveBackDestination("enrollmentManagement", phase3ReturnScreen = "courseManagement"))
        assertEquals("lessons", resolveBackDestination("dynamicQuiz", phase3ReturnScreen = "lessons"))
        assertEquals("courseManagement", resolveBackDestination("quizManagement", phase3ReturnScreen = "courseManagement"))
    }

    // ---- B4.1-07: Assignment resubmission updates existing row instead of duplicating ----

    @Test
    fun submitAssignment_resubmitSyncedSubmission_updatesExistingRowAndEnqueuesUpdate() = runBlocking {
        val course = CourseEntity(id = "course-1", title = "Sec 101", instructor = "Prof", description = "Desc", duration = "4w", category = "Security")
        val assignment = AssignmentEntity(id = "asg-1", courseId = "course-1", title = "Lab 1", description = "Do lab", isPublished = true)
        val enrollment = EnrollmentEntity(userEmail = "student@test.edu", courseId = "course-1", status = EnrollmentStatus.ACTIVE)
        val existingSynced = AssignmentSubmissionEntity(
            id = "server-sub-uuid",
            assignmentId = "asg-1",
            courseId = "course-1",
            userEmail = "student@test.edu",
            userId = "uid-1",
            submissionText = "Initial draft",
            status = SubmissionStatus.SUBMITTED,
            submittedAt = 1000L,
            updatedAt = 1000L,
            syncStatus = SyncStatus.SYNCED
        )

        val courseDao = SimpleCourseDao(course)
        val enrollmentDao = SimpleEnrollmentDao(enrollment)
        val assignmentDao = SimpleAssignmentDao(assignment, existingSynced)
        val enqueuer = RecordingSubmissionEnqueuer()
        val repo = AssignmentRepository(courseDao, assignmentDao, enrollmentDao, enqueuer)

        val result = repo.submitAssignment(
            userEmail = "student@test.edu",
            userId = "uid-1",
            assignmentId = "asg-1",
            submissionText = "Updated submission v2",
            attachmentUrl = "https://example.edu/v2.pdf",
            attachmentName = "v2.pdf"
        )

        assertTrue(result is LmsResult.Success)
        val updated = (result as LmsResult.Success).data
        assertEquals("server-sub-uuid", updated.id)
        assertEquals(1000L, updated.submittedAt)
        assertEquals("Updated submission v2", updated.submissionText)
        assertEquals("https://example.edu/v2.pdf", updated.attachmentUrl)
        assertEquals(SyncStatus.PENDING_UPLOAD, updated.syncStatus)
        assertEquals(1, assignmentDao.submissionCount())

        assertEquals(1, enqueuer.calls.size)
        val call = enqueuer.calls.single()
        assertEquals(false, call.isCreate)
        assertEquals("server-sub-uuid", call.payload.localSubmissionId)
        assertEquals("Updated submission v2", call.payload.submissionText)
    }

    @Test
    fun submitAssignment_initialThenResubmit_createsOnlyOneRow() = runBlocking {
        val course = CourseEntity(id = "course-1", title = "Sec 101", instructor = "Prof", description = "Desc", duration = "4w", category = "Security")
        val assignment = AssignmentEntity(id = "asg-1", courseId = "course-1", title = "Lab 1", description = "Do lab", isPublished = true)
        val enrollment = EnrollmentEntity(userEmail = "student@test.edu", courseId = "course-1", status = EnrollmentStatus.ACTIVE)

        val assignmentDao = SimpleAssignmentDao(assignment)
        val enqueuer = RecordingSubmissionEnqueuer()
        val repo = AssignmentRepository(SimpleCourseDao(course), assignmentDao, SimpleEnrollmentDao(enrollment), enqueuer)

        val first = repo.submitAssignment("student@test.edu", "uid-1", "asg-1", "Attempt 1")
        assertTrue(first is LmsResult.Success)
        val firstId = (first as LmsResult.Success).data.id

        val second = repo.submitAssignment("student@test.edu", "uid-1", "asg-1", "Attempt 2")
        assertTrue(second is LmsResult.Success)
        val secondSub = (second as LmsResult.Success).data

        assertEquals(firstId, secondSub.id)
        assertEquals("Attempt 2", secondSub.submissionText)
        assertEquals(1, assignmentDao.submissionCount())
        assertEquals(2, enqueuer.calls.size)
        assertEquals(true, enqueuer.calls[0].isCreate)
        assertEquals(false, enqueuer.calls[1].isCreate)
        assertEquals(firstId, enqueuer.calls[1].payload.clientRequestId)
    }

    @Test
    fun submitAssignment_gradedSubmissionCannotBeResubmitted() = runBlocking {
        val course = CourseEntity(id = "course-1", title = "Sec 101", instructor = "Prof", description = "Desc", duration = "4w", category = "Security")
        val assignment = AssignmentEntity(id = "asg-1", courseId = "course-1", title = "Lab 1", description = "Do lab", isPublished = true)
        val enrollment = EnrollmentEntity(userEmail = "student@test.edu", courseId = "course-1", status = EnrollmentStatus.ACTIVE)
        val graded = AssignmentSubmissionEntity(
            id = "sub-graded",
            assignmentId = "asg-1",
            courseId = "course-1",
            userEmail = "student@test.edu",
            userId = "uid-1",
            submissionText = "Final",
            status = SubmissionStatus.GRADED,
            score = 95,
            syncStatus = SyncStatus.SYNCED
        )

        val assignmentDao = SimpleAssignmentDao(assignment, graded)
        val enqueuer = RecordingSubmissionEnqueuer()
        val repo = AssignmentRepository(SimpleCourseDao(course), assignmentDao, SimpleEnrollmentDao(enrollment), enqueuer)

        val res = repo.submitAssignment("student@test.edu", "uid-1", "asg-1", "Should fail")
        assertTrue(res is LmsResult.Failure)
        assertEquals(LmsErrorCode.VALIDATION, (res as LmsResult.Failure).code)
        assertTrue(enqueuer.calls.isEmpty())
        assertEquals("Final", assignmentDao.getSubmissionByIdOnce("sub-graded")?.submissionText)
    }

    // ---- Lightweight Fakes ----

    private data class RecordedCall(
        val payload: AssignmentSubmissionSyncPayload,
        val isCreate: Boolean
    )

    private class RecordingSubmissionEnqueuer : LmsSyncEnqueuer {
        val calls = mutableListOf<RecordedCall>()

        private fun stub(ownerUserId: String, entityId: String, opType: String) = SyncOperationEntity(
            ownerUserId = ownerUserId,
            entityType = SyncEntityType.ASSIGNMENT_SUBMISSION,
            entityId = entityId,
            operationType = opType,
            payloadJson = "{}",
            idempotencyKey = "$entityId:${calls.size}"
        )

        override suspend fun enqueueAssignmentSubmission(
            ownerUserId: String,
            ownerEmail: String,
            payload: AssignmentSubmissionSyncPayload,
            isCreate: Boolean
        ): SyncOperationEntity {
            calls += RecordedCall(payload, isCreate)
            return stub(ownerUserId, payload.localSubmissionId, if (isCreate) SyncOpType.CREATE else SyncOpType.UPDATE)
        }

        override suspend fun enqueueCourseUpsert(ownerUserId: String, ownerEmail: String, course: CourseEntity, isCreate: Boolean, baseUpdatedAt: Long?) = error("unused")
        override suspend fun enqueueCourseDelete(ownerUserId: String, ownerEmail: String, courseId: String) = error("unused")
        override suspend fun enqueueSectionUpsert(ownerUserId: String, ownerEmail: String, section: com.example.learnhub.data.phase3.CourseSectionEntity, isCreate: Boolean, baseUpdatedAt: Long?) = error("unused")
        override suspend fun enqueueSectionDelete(ownerUserId: String, ownerEmail: String, sectionId: String) = error("unused")
        override suspend fun enqueueLessonUpsert(ownerUserId: String, ownerEmail: String, lesson: com.example.learnhub.data.phase3.LessonEntity, isCreate: Boolean, baseUpdatedAt: Long?) = error("unused")
        override suspend fun enqueueLessonDelete(ownerUserId: String, ownerEmail: String, lessonId: String) = error("unused")
        override suspend fun enqueueResourceUpsert(ownerUserId: String, ownerEmail: String, resource: LessonResourceSyncPayload) = error("unused")
        override suspend fun enqueueResourceDelete(ownerUserId: String, ownerEmail: String, resourceId: String) = error("unused")
        override suspend fun enqueueEnrollmentAction(ownerUserId: String, ownerEmail: String, payload: EnrollmentSyncPayload) = error("unused")
        override suspend fun enqueueLessonProgress(ownerUserId: String, ownerEmail: String, payload: LessonProgressSyncPayload) = error("unused")
        override suspend fun enqueueQuizUpsert(ownerUserId: String, ownerEmail: String, quiz: com.example.learnhub.data.phase3.QuizEntity, isCreate: Boolean, baseUpdatedAt: Long?) = error("unused")
        override suspend fun enqueueQuizQuestionUpsert(ownerUserId: String, ownerEmail: String, payload: QuizQuestionSyncPayload) = error("unused")
        override suspend fun enqueueQuizQuestionDelete(ownerUserId: String, ownerEmail: String, questionId: String) = error("unused")
        override suspend fun enqueueQuizAttemptSubmit(ownerUserId: String, ownerEmail: String, payload: QuizAttemptSubmitPayload) = error("unused")
        override suspend fun enqueueAssignmentUpsert(ownerUserId: String, ownerEmail: String, assignment: AssignmentEntity, isCreate: Boolean, baseUpdatedAt: Long?) = error("unused")
        override suspend fun enqueueGradeSubmission(ownerUserId: String, ownerEmail: String, payload: GradeSubmissionSyncPayload) = error("unused")
        override suspend fun enqueueAnnouncementUpsert(ownerUserId: String, ownerEmail: String, payload: AnnouncementSyncPayload, isCreate: Boolean, baseUpdatedAt: Long?) = error("unused")
        override suspend fun enqueueAnnouncementDelete(ownerUserId: String, ownerEmail: String, remoteId: String) = error("unused")
    }

    private class SimpleCourseDao(course: CourseEntity) : CourseDao {
        private val map = linkedMapOf(course.id to course)
        override suspend fun insertCourse(course: CourseEntity) { map[course.id] = course }
        override suspend fun insertCourseIfNotExists(course: CourseEntity) { map.putIfAbsent(course.id, course) }
        override suspend fun updateCloudCourseMetadata(courseId: String, title: String, instructor: String, description: String, duration: String, category: String, createdAt: String?, syncSource: String, status: String?, thumbnailUrl: String?, instructorId: String?, enrollmentType: String?, updatedAt: Long?): Int = 0
        override suspend fun getAllCoursesOnce(): List<CourseEntity> = map.values.toList()
        override fun getAllCourses(): Flow<List<CourseEntity>> = flowOf(map.values.toList())
        override suspend fun getCourseByIdOnce(courseId: String): CourseEntity? = map[courseId]
        override suspend fun getCourseByTitleOnce(title: String): CourseEntity? = map.values.firstOrNull { it.title == title }
        override suspend fun countCoursesByTitle(title: String): Int = map.values.count { it.title == title }
        override suspend fun deleteCourse(course: CourseEntity) { map.remove(course.id) }
        override fun getAllCoursesForManagement(): Flow<List<CourseEntity>> = flowOf(map.values.toList())
        override suspend fun archiveCourse(courseId: String, archivedAt: Long, updatedAt: Long?) {}
        override suspend fun restoreCourse(courseId: String, updatedAt: Long?) {}
        override suspend fun updateCourseDetailsById(courseId: String, title: String, instructor: String, description: String, duration: String, category: String, updatedAt: Long) {}
        override suspend fun deleteLessonProgressForCourse(courseId: String) {}
        override suspend fun deleteQuizResultsForCourse(courseId: String) {}
        override suspend fun deleteEnrollmentsForCourse(courseId: String) {}
        override suspend fun clearAnnouncementCourseIds(courseId: String) {}
        override suspend fun countCourseDeletionBlockers(courseId: String): Int = 0
        override suspend fun deleteCourseById(courseId: String) { map.remove(courseId) }
        override suspend fun updateCourseMetadataV13(courseId: String, title: String, instructor: String, description: String, duration: String, category: String, status: String, thumbnailUrl: String?, instructorId: String?, enrollmentType: String, updatedAt: Long) {}
        override suspend fun updateCourseStatus(courseId: String, status: String, updatedAt: Long) {}
        override fun observeCategories(publishedOnly: Boolean): Flow<List<String>> = flowOf(map.values.map { it.category }.distinct())
        override suspend fun searchCoursesPaged(query: String, category: String?, status: String?, includeArchived: Boolean, limit: Int, offset: Int): List<CourseEntity> = map.values.toList()
        override suspend fun countCoursesMatching(query: String, category: String?, status: String?, includeArchived: Boolean): Int = map.size
    }

    private class SimpleEnrollmentDao(enrollment: EnrollmentEntity) : EnrollmentDao {
        private val map = linkedMapOf((enrollment.userEmail to enrollment.courseId) to enrollment)
        override suspend fun insertEnrollmentInternal(enrollment: EnrollmentEntity) { map[enrollment.userEmail to enrollment.courseId] = enrollment }
        override suspend fun getEnrollmentsForUserAndCourseOnce(userEmail: String, courseId: String): List<EnrollmentEntity> = listOfNotNull(map[userEmail to courseId])
        override suspend fun updateEnrollmentRecord(existingUserEmail: String, courseId: String, newUserEmail: String, newProgress: Float) {}
        override fun getEnrollmentsForUser(userEmail: String): Flow<List<EnrollmentEntity>> = flowOf(map.values.toList())
        override fun getEnrolledCourseIds(userEmail: String): Flow<List<String>> = flowOf(map.values.map { it.courseId })
        override fun isEnrolled(userEmail: String, courseId: String): Flow<Boolean> = flowOf(map.containsKey(userEmail to courseId))
        override suspend fun isEnrolledOnce(userEmail: String, courseId: String): Boolean = map.containsKey(userEmail to courseId)
        override suspend fun updateEnrollmentProgress(userEmail: String, courseId: String, newProgress: Float) {}
        override suspend fun deleteEnrollmentsForCourse(courseId: String) {}
        override suspend fun getEnrollmentOnce(userEmail: String, courseId: String): EnrollmentEntity? = map[userEmail to courseId]
        override fun observeEnrollmentsForCourse(courseId: String, status: String?): Flow<List<EnrollmentEntity>> = flowOf(map.values.toList())
        override suspend fun getAllEnrollmentsPaged(status: String?, limit: Int, offset: Int): List<EnrollmentEntity> = map.values.toList()
        override suspend fun updateEnrollmentStatus(userEmail: String, courseId: String, status: String, updatedAt: Long, syncStatus: String): Int = 1
        override suspend fun updateLastAccessedLesson(userEmail: String, courseId: String, lastLessonId: String?, accessedAt: Long, syncStatus: String): Int = 1
        override suspend fun updateEnrollmentProgressV13(userEmail: String, courseId: String, newProgress: Float, updatedAt: Long, syncStatus: String): Int = 1
        override fun observeActiveEnrollmentsForUser(userEmail: String): Flow<List<EnrollmentEntity>> = flowOf(map.values.toList())
        override suspend fun updateEnrollmentSyncStatus(userEmail: String, courseId: String, syncStatus: String, updatedAt: Long) {}
    }

    private class SimpleAssignmentDao(
        assignment: AssignmentEntity,
        initialSubmission: AssignmentSubmissionEntity? = null
    ) : AssignmentDao {
        private val assignments = linkedMapOf(assignment.id to assignment)
        private val submissions = linkedMapOf<String, AssignmentSubmissionEntity>().apply {
            initialSubmission?.let { put(it.id, it) }
        }
        fun submissionCount(): Int = submissions.size
        override suspend fun upsertAssignment(assignment: AssignmentEntity) { assignments[assignment.id] = assignment }
        override suspend fun upsertAssignments(assignments: List<AssignmentEntity>) { assignments.forEach { this.assignments[it.id] = it } }
        override suspend fun upsertSubmission(submission: AssignmentSubmissionEntity) { submissions[submission.id] = submission }
        override suspend fun upsertSubmissions(submissions: List<AssignmentSubmissionEntity>) { submissions.forEach { this.submissions[it.id] = it } }
        override fun observeAssignmentsForCourse(courseId: String): Flow<List<AssignmentEntity>> = flowOf(assignments.values.toList())
        override fun observePublishedAssignmentsForCourse(courseId: String): Flow<List<AssignmentEntity>> = flowOf(assignments.values.toList())
        override suspend fun searchAssignmentsPaged(courseId: String?, query: String, publishedOnly: Boolean, limit: Int, offset: Int): List<AssignmentEntity> = assignments.values.toList()
        override fun observeUpcomingDeadlinesForUser(userEmail: String, fromTimeMs: Long, limit: Int): Flow<List<AssignmentEntity>> = flowOf(emptyList())
        override suspend fun getAssignmentByIdOnce(assignmentId: String): AssignmentEntity? = assignments[assignmentId]
        override suspend fun deleteAssignmentById(assignmentId: String) { assignments.remove(assignmentId) }
        override fun observeSubmissionsForAssignmentAndUser(assignmentId: String, userEmail: String): Flow<List<AssignmentSubmissionEntity>> = flowOf(submissions.values.toList())
        override fun observeAllSubmissionsForAssignment(assignmentId: String): Flow<List<AssignmentSubmissionEntity>> = flowOf(submissions.values.toList())
        override fun observeSubmissionsForUser(userEmail: String): Flow<List<AssignmentSubmissionEntity>> = flowOf(submissions.values.toList())
        override suspend fun getSubmissionByIdOnce(submissionId: String): AssignmentSubmissionEntity? = submissions[submissionId]
        override suspend fun getLatestSubmissionForAssignmentAndUserOnce(assignmentId: String, userEmail: String): AssignmentSubmissionEntity? =
            submissions.values
                .filter { it.assignmentId == assignmentId && it.userEmail.equals(userEmail.trim(), ignoreCase = true) }
                .maxWithOrNull(compareBy<AssignmentSubmissionEntity> { it.updatedAt }.thenBy { it.submittedAt })
        override suspend fun updateSyncStatus(assignmentId: String, syncStatus: String) {}
        override suspend fun updateSubmissionSyncStatus(submissionId: String, userEmail: String, syncStatus: String) {}
        override suspend fun deleteSubmissionById(submissionId: String) { submissions.remove(submissionId) }
        override suspend fun gradeSubmission(submissionId: String, score: Int, feedback: String, status: String, gradedByUserId: String?, gradedAt: Long, syncStatus: String): Int = 1
    }
}
