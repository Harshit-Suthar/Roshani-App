package com.example.learnhub

import com.example.learnhub.data.AnnouncementDao
import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.data.CourseDao
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.EnrollmentDao
import com.example.learnhub.data.EnrollmentEntity
import com.example.learnhub.data.LessonProgressDao
import com.example.learnhub.data.LessonProgressEntity
import com.example.learnhub.data.phase3.AssignmentDao
import com.example.learnhub.data.phase3.AssignmentEntity
import com.example.learnhub.data.phase3.AssignmentSubmissionEntity
import com.example.learnhub.data.phase3.CourseSectionDao
import com.example.learnhub.data.phase3.CourseSectionEntity
import com.example.learnhub.data.phase3.LessonDao
import com.example.learnhub.data.phase3.LessonEntity
import com.example.learnhub.data.phase3.LessonResourceDao
import com.example.learnhub.data.phase3.LessonResourceEntity
import com.example.learnhub.data.phase3.LmsRemoteDataSource
import com.example.learnhub.data.phase3.QuizAnswerEntity
import com.example.learnhub.data.phase3.QuizAttemptEntity
import com.example.learnhub.data.phase3.QuizDao
import com.example.learnhub.data.phase3.QuizEntity
import com.example.learnhub.data.phase3.QuizOptionEntity
import com.example.learnhub.data.phase3.QuizQuestionEntity
import com.example.learnhub.lms.AnnouncementAudience
import com.example.learnhub.lms.AnnouncementRepository
import com.example.learnhub.lms.AssignmentRepository
import com.example.learnhub.lms.CourseCatalogRepository
import com.example.learnhub.lms.CurriculumRepository
import com.example.learnhub.lms.EnrollCourseRpcResult
import com.example.learnhub.lms.EnrollmentRepository
import com.example.learnhub.lms.EnrollmentStatus
import com.example.learnhub.lms.LmsResult
import com.example.learnhub.lms.QuizRepository
import com.example.learnhub.lms.ResourceType
import com.example.learnhub.lms.SubmissionStatus
import com.example.learnhub.lms.SubmitQuizAttemptRpcResult
import com.example.learnhub.lms.SupabaseAnnouncementDto
import com.example.learnhub.lms.SupabaseAssignmentDto
import com.example.learnhub.lms.SupabaseAssignmentSubmissionDto
import com.example.learnhub.lms.SupabaseCourseSectionDto
import com.example.learnhub.lms.SupabaseEnrollmentDto
import com.example.learnhub.lms.SupabaseLessonDto
import com.example.learnhub.lms.SupabaseLessonResourceDto
import com.example.learnhub.lms.SupabaseQuizDto
import com.example.learnhub.lms.SupabaseStudentQuizOptionDto
import com.example.learnhub.lms.SupabaseStudentQuizQuestionDto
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PhaseBRepositorySyncTest {

    private val facultyId = "11111111-1111-4111-8111-111111111111"
    private val facultyEmail = "faculty@roshani.edu"
    private val studentId = "22222222-2222-4222-8222-222222222222"
    private val studentEmail = "student@roshani.edu"
    private val courseId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"

    @Test
    fun allSevenModules_enqueueDurableSyncOpsWithCorrectOwnershipAndRejectUnauthorized() = runBlocking {
        val enqueuer = RecordingSyncEnqueuer()
        val courseDao = FakeCourseDao(
            CourseEntity(
                id = courseId,
                title = "Compose Architecture",
                instructor = "Dr. A",
                description = "Learn Compose",
                duration = "6 Weeks",
                category = "Android",
                status = "published",
                instructorId = facultyId,
                enrollmentType = "open",
                updatedAt = 1_000L
            )
        )
        val sectionDao = FakeSectionDao()
        val lessonDao = FakeLessonDao()
        val resourceDao = FakeResourceDao()
        val progressDao = FakeProgressDao()
        val enrollmentDao = FakeEnrollmentDao()
        val quizDao = FakeQuizDao()
        val assignmentDao = FakeAssignmentDao()
        val announcementDao = FakeAnnouncementDao()

        val failingRemote = object : LmsRemoteDataSource {
            override suspend fun fetchSections(courseId: String): List<SupabaseCourseSectionDto> = emptyList()
            override suspend fun fetchLessons(courseId: String): List<SupabaseLessonDto> = emptyList()
            override suspend fun fetchResources(courseId: String): List<SupabaseLessonResourceDto> = emptyList()
            override suspend fun enrollInCourse(courseId: String): EnrollCourseRpcResult = throw IOException("offline")
            override suspend fun fetchMyEnrollments(userId: String): List<SupabaseEnrollmentDto> = emptyList()
            override suspend fun fetchQuizzes(courseId: String): List<SupabaseQuizDto> = emptyList()
            override suspend fun fetchStudentQuestions(quizId: String): List<SupabaseStudentQuizQuestionDto> = emptyList()
            override suspend fun fetchStudentOptions(quizQuestionIds: List<String>): List<SupabaseStudentQuizOptionDto> = emptyList()
            override suspend fun submitQuizAttempt(quizId: String, answers: Map<String, String>): SubmitQuizAttemptRpcResult =
                throw IOException("offline")
            override suspend fun fetchAssignments(courseId: String): List<SupabaseAssignmentDto> = emptyList()
            override suspend fun fetchSubmissions(assignmentId: String): List<SupabaseAssignmentSubmissionDto> = emptyList()
            override suspend fun gradeSubmission(submissionId: String, score: Int, feedback: String, status: String): Boolean = false
            override suspend fun fetchAnnouncements(limit: Long, offset: Long): List<SupabaseAnnouncementDto> = emptyList()
        }

        // Module A: Courses
        val catalogRepo = CourseCatalogRepository(courseDao, enqueuer)
        val deniedCourse = catalogRepo.setCourseStatus("Student", studentId, studentEmail, courseId, "archived")
        assertTrue(deniedCourse is LmsResult.Failure)
        assertTrue(enqueuer.ops.isEmpty())

        val okCourse = catalogRepo.updateCourseMetadata(
            actorRole = "Faculty",
            actorUserId = facultyId,
            actorEmail = facultyEmail,
            courseId = courseId,
            title = "Compose Architecture v2",
            instructor = "Dr. A",
            description = "Updated description",
            duration = "8 Weeks",
            category = "Android",
            status = "published",
            thumbnailUrl = "https://example.com/c.png",
            enrollmentType = "open"
        )
        assertTrue(okCourse is LmsResult.Success)
        assertEquals(SyncEntityType.COURSE, enqueuer.ops.last().entityType)
        assertEquals(facultyId, enqueuer.ops.last().ownerUserId)
        assertEquals(1_000L, enqueuer.ops.last().baseUpdatedAt)

        // Module B: Curriculum
        val curriculumRepo = CurriculumRepository(courseDao, sectionDao, lessonDao, resourceDao, progressDao, enrollmentDao, failingRemote, enqueuer)
        val sec = (curriculumRepo.saveSection("Faculty", facultyId, facultyEmail, courseId, title = "Week 1") as LmsResult.Success).data
        assertEquals(SyncStatus.PENDING_UPLOAD, sec.syncStatus)
        assertEquals(SyncEntityType.COURSE_SECTION, enqueuer.ops.last().entityType)

        val les = (curriculumRepo.saveLesson("Faculty", facultyId, facultyEmail, courseId, sec.id, title = "Intro") as LmsResult.Success).data
        assertEquals(SyncStatus.PENDING_UPLOAD, les.syncStatus)
        assertEquals(SyncEntityType.LESSON, enqueuer.ops.last().entityType)

        val res = (curriculumRepo.addResource("Faculty", facultyId, facultyEmail, courseId, les.id, "Docs", ResourceType.LINK, "https://example.com/doc") as LmsResult.Success).data
        assertEquals(SyncStatus.PENDING_UPLOAD, res.syncStatus)
        assertEquals(SyncEntityType.LESSON_RESOURCE, enqueuer.ops.last().entityType)

        // Module C: Enrollments (offline fallback queues RPC_ENROLL)
        val enrollmentRepo = EnrollmentRepository(courseDao, enrollmentDao, failingRemote, enqueuer)
        val enrolled = (enrollmentRepo.enrollUser(studentEmail, studentId, courseId, tryRemote = true) as LmsResult.Success).data
        assertEquals(SyncStatus.PENDING_UPLOAD, enrolled.syncStatus)
        assertEquals(SyncEntityType.ENROLLMENT, enqueuer.ops.last().entityType)
        assertEquals(SyncOpType.RPC_ENROLL, enqueuer.ops.last().operationType)
        assertEquals(studentId, enqueuer.ops.last().ownerUserId)

        // Module D: Lesson Progress
        curriculumRepo.setLessonCompletion(studentEmail, studentId, courseId, les, true)
        assertEquals(SyncEntityType.LESSON_PROGRESS, enqueuer.ops.last().entityType)
        assertEquals(studentId, enqueuer.ops.last().ownerUserId)

        // Module E: Quizzes (authoring + offline idempotent submit fails closed without fabricating score)
        val quizRepo = QuizRepository(courseDao, quizDao, enrollmentDao, failingRemote, enqueuer)
        val quiz = (quizRepo.saveQuiz("Faculty", facultyId, facultyEmail, courseId, title = "Quiz 1", instructions = "Do it", passingPercentage = 60f, maxAttempts = 2, isPublished = true) as LmsResult.Success).data
        assertEquals(SyncStatus.PENDING_UPLOAD, quiz.syncStatus)
        // Mark quiz synced so student path tries server grading
        quizDao.upsertQuiz(quiz.copy(syncStatus = SyncStatus.SYNCED))
        val offlineQuizSubmit = quizRepo.submitQuizAttempt(studentEmail, studentId, "Student", quiz.id, mapOf("q1" to "o1"), preferServerGrading = true)
        assertTrue(offlineQuizSubmit is LmsResult.Failure)
        assertEquals(SyncEntityType.QUIZ_ATTEMPT, enqueuer.ops.last().entityType)
        assertEquals(SyncOpType.RPC_SUBMIT_QUIZ, enqueuer.ops.last().operationType)
        assertTrue(enqueuer.ops.last().idempotencyKey.startsWith("quiz_attempt:"))

        // Module F: Assignments & Submissions
        val assignmentRepo = AssignmentRepository(courseDao, assignmentDao, enrollmentDao, enqueuer)
        val assignment = (assignmentRepo.saveAssignment("Faculty", facultyId, facultyEmail, courseId, title = "Lab 1", description = "Build app", dueAt = null, maxScore = 100, isPublished = true) as LmsResult.Success).data
        assertEquals(SyncStatus.PENDING_UPLOAD, assignment.syncStatus)

        val submission = (assignmentRepo.submitAssignment(studentEmail, studentId, assignment.id, "https://github.com/student/lab1") as LmsResult.Success).data
        assertEquals(SyncStatus.PENDING_UPLOAD, submission.syncStatus)
        assertEquals(SyncEntityType.ASSIGNMENT_SUBMISSION, enqueuer.ops.last().entityType)
        assertTrue(enqueuer.ops.last().idempotencyKey.startsWith("submission:"))

        val gradeRes = assignmentRepo.gradeSubmission("Faculty", facultyId, facultyEmail, submission.id, 92, "Great work", SubmissionStatus.GRADED)
        assertTrue(gradeRes is LmsResult.Success)
        assertEquals(SyncOpType.RPC_GRADE_SUBMISSION, enqueuer.ops.last().operationType)

        // Module G: Announcements (generates stable remoteId UUID)
        val announcementRepo = AnnouncementRepository(courseDao, announcementDao, enqueuer)
        val annRes = announcementRepo.createAnnouncement("Faculty", facultyId, facultyEmail, "Notice", "Exam next week", AnnouncementAudience.COURSE, courseId)
        assertTrue(annRes is LmsResult.Success)
        assertEquals(SyncEntityType.ANNOUNCEMENT, enqueuer.ops.last().entityType)
        val storedAnn = announcementDao.rows.single()
        assertNotNull(storedAnn.remoteId)
        assertEquals(storedAnn.remoteId, enqueuer.ops.last().entityId)
        assertEquals(SyncStatus.PENDING_UPLOAD, storedAnn.syncStatus)

        // Unauthorized announcement rejected with zero new ops
        val countBefore = enqueuer.ops.size
        val deniedAnn = announcementRepo.createAnnouncement("Student", studentId, studentEmail, "Spam", "Bad", AnnouncementAudience.ALL, null)
        assertTrue(deniedAnn is LmsResult.Failure)
        assertEquals(countBefore, enqueuer.ops.size)
    }

    @Test
    fun enrollmentStaffApproval_enqueuesWithStaffOwnerAndTargetUserId() = runBlocking {
        val enqueuer = RecordingSyncEnqueuer()
        val courseDao = FakeCourseDao(
            CourseEntity(
                id = courseId, title = "Kotlin", instructor = "Dr. A", description = "Desc",
                duration = "4 Weeks", category = "Lang", instructorId = facultyId, enrollmentType = "approval_required"
            )
        )
        val enrollmentDao = FakeEnrollmentDao()
        enrollmentDao.insertEnrollmentInternal(
            EnrollmentEntity(userEmail = studentEmail, courseId = courseId, userId = studentId, status = EnrollmentStatus.PENDING)
        )
        val repo = EnrollmentRepository(courseDao, enrollmentDao, null, enqueuer)
        val res = repo.updateEnrollmentStatusAsStaff("Faculty", facultyId, facultyEmail, studentEmail, courseId, EnrollmentStatus.ACTIVE)
        assertTrue(res is LmsResult.Success)
        val op = enqueuer.ops.single()
        assertEquals(facultyId, op.ownerUserId)
        assertEquals(SyncEntityType.ENROLLMENT, op.entityType)
        assertTrue(op.payloadJson.contains(studentId))
    }

    private class RecordingSyncEnqueuer : LmsSyncEnqueuer {
        val ops = mutableListOf<SyncOperationEntity>()
        private fun record(
            ownerUserId: String,
            ownerEmail: String,
            entityType: String,
            entityId: String,
            operationType: String,
            payloadJson: String = "{}",
            idempotencyKey: String = "${entityType}:${entityId}:${ops.size}",
            baseUpdatedAt: Long? = null
        ): SyncOperationEntity = SyncOperationEntity(
            ownerUserId = ownerUserId,
            ownerEmail = ownerEmail,
            entityType = entityType,
            entityId = entityId,
            operationType = operationType,
            payloadJson = payloadJson,
            idempotencyKey = idempotencyKey,
            baseUpdatedAt = baseUpdatedAt
        ).also { ops += it }

        override suspend fun enqueueCourseUpsert(ownerUserId: String, ownerEmail: String, course: CourseEntity, isCreate: Boolean, baseUpdatedAt: Long?) =
            record(ownerUserId, ownerEmail, SyncEntityType.COURSE, course.id, if (isCreate) SyncOpType.CREATE else SyncOpType.UPDATE, baseUpdatedAt = baseUpdatedAt)
        override suspend fun enqueueCourseDelete(ownerUserId: String, ownerEmail: String, courseId: String) =
            record(ownerUserId, ownerEmail, SyncEntityType.COURSE, courseId, SyncOpType.DELETE)
        override suspend fun enqueueSectionUpsert(ownerUserId: String, ownerEmail: String, section: CourseSectionEntity, isCreate: Boolean, baseUpdatedAt: Long?) =
            record(ownerUserId, ownerEmail, SyncEntityType.COURSE_SECTION, section.id, if (isCreate) SyncOpType.CREATE else SyncOpType.UPDATE, baseUpdatedAt = baseUpdatedAt)
        override suspend fun enqueueSectionDelete(ownerUserId: String, ownerEmail: String, sectionId: String) =
            record(ownerUserId, ownerEmail, SyncEntityType.COURSE_SECTION, sectionId, SyncOpType.DELETE)
        override suspend fun enqueueLessonUpsert(ownerUserId: String, ownerEmail: String, lesson: LessonEntity, isCreate: Boolean, baseUpdatedAt: Long?) =
            record(ownerUserId, ownerEmail, SyncEntityType.LESSON, lesson.id, if (isCreate) SyncOpType.CREATE else SyncOpType.UPDATE, baseUpdatedAt = baseUpdatedAt)
        override suspend fun enqueueLessonDelete(ownerUserId: String, ownerEmail: String, lessonId: String) =
            record(ownerUserId, ownerEmail, SyncEntityType.LESSON, lessonId, SyncOpType.DELETE)
        override suspend fun enqueueResourceUpsert(ownerUserId: String, ownerEmail: String, resource: LessonResourceSyncPayload) =
            record(ownerUserId, ownerEmail, SyncEntityType.LESSON_RESOURCE, resource.id, SyncOpType.CREATE)
        override suspend fun enqueueResourceDelete(ownerUserId: String, ownerEmail: String, resourceId: String) =
            record(ownerUserId, ownerEmail, SyncEntityType.LESSON_RESOURCE, resourceId, SyncOpType.DELETE)
        override suspend fun enqueueEnrollmentAction(ownerUserId: String, ownerEmail: String, payload: EnrollmentSyncPayload) =
            record(ownerUserId, ownerEmail, SyncEntityType.ENROLLMENT, payload.courseId, if (payload.action == "REQUEST") SyncOpType.RPC_ENROLL else SyncOpType.UPDATE, payloadJson = payload.toString())
        override suspend fun enqueueLessonProgress(ownerUserId: String, ownerEmail: String, payload: LessonProgressSyncPayload) =
            record(ownerUserId, ownerEmail, SyncEntityType.LESSON_PROGRESS, "${payload.courseId}:${payload.lessonUuid}", SyncOpType.UPDATE)
        override suspend fun enqueueQuizUpsert(ownerUserId: String, ownerEmail: String, quiz: QuizEntity, isCreate: Boolean, baseUpdatedAt: Long?) =
            record(ownerUserId, ownerEmail, SyncEntityType.QUIZ, quiz.id, if (isCreate) SyncOpType.CREATE else SyncOpType.UPDATE, baseUpdatedAt = baseUpdatedAt)
        override suspend fun enqueueQuizQuestionUpsert(ownerUserId: String, ownerEmail: String, payload: QuizQuestionSyncPayload) =
            record(ownerUserId, ownerEmail, SyncEntityType.QUIZ_QUESTION, payload.id, SyncOpType.UPDATE)
        override suspend fun enqueueQuizQuestionDelete(ownerUserId: String, ownerEmail: String, questionId: String) =
            record(ownerUserId, ownerEmail, SyncEntityType.QUIZ_QUESTION, questionId, SyncOpType.DELETE)
        override suspend fun enqueueQuizAttemptSubmit(ownerUserId: String, ownerEmail: String, payload: QuizAttemptSubmitPayload) =
            record(ownerUserId, ownerEmail, SyncEntityType.QUIZ_ATTEMPT, payload.localAttemptId, SyncOpType.RPC_SUBMIT_QUIZ, idempotencyKey = "quiz_attempt:${payload.clientRequestId}")
        override suspend fun enqueueAssignmentUpsert(ownerUserId: String, ownerEmail: String, assignment: AssignmentEntity, isCreate: Boolean, baseUpdatedAt: Long?) =
            record(ownerUserId, ownerEmail, SyncEntityType.ASSIGNMENT, assignment.id, if (isCreate) SyncOpType.CREATE else SyncOpType.UPDATE, baseUpdatedAt = baseUpdatedAt)
        override suspend fun enqueueAssignmentSubmission(ownerUserId: String, ownerEmail: String, payload: AssignmentSubmissionSyncPayload, isCreate: Boolean) =
            record(ownerUserId, ownerEmail, SyncEntityType.ASSIGNMENT_SUBMISSION, payload.localSubmissionId, if (isCreate) SyncOpType.CREATE else SyncOpType.UPDATE, idempotencyKey = if (isCreate) "submission:${payload.clientRequestId}" else "submission_update:${payload.localSubmissionId}")
        override suspend fun enqueueGradeSubmission(ownerUserId: String, ownerEmail: String, payload: GradeSubmissionSyncPayload) =
            record(ownerUserId, ownerEmail, SyncEntityType.ASSIGNMENT_SUBMISSION, payload.submissionId, SyncOpType.RPC_GRADE_SUBMISSION)
        override suspend fun enqueueAnnouncementUpsert(ownerUserId: String, ownerEmail: String, payload: AnnouncementSyncPayload, isCreate: Boolean, baseUpdatedAt: Long?) =
            record(ownerUserId, ownerEmail, SyncEntityType.ANNOUNCEMENT, payload.remoteId, if (isCreate) SyncOpType.CREATE else SyncOpType.UPDATE, baseUpdatedAt = baseUpdatedAt)
        override suspend fun enqueueAnnouncementDelete(ownerUserId: String, ownerEmail: String, remoteId: String) =
            record(ownerUserId, ownerEmail, SyncEntityType.ANNOUNCEMENT, remoteId, SyncOpType.DELETE)
    }

    private class FakeCourseDao(initial: CourseEntity) : CourseDao {
        private val map = linkedMapOf(initial.id to initial)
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
        override suspend fun archiveCourse(courseId: String, archivedAt: Long, updatedAt: Long?) { map[courseId]?.let { map[courseId] = it.copy(isArchived = true, archivedAt = archivedAt, updatedAt = updatedAt ?: it.updatedAt) } }
        override suspend fun restoreCourse(courseId: String, updatedAt: Long?) { map[courseId]?.let { map[courseId] = it.copy(isArchived = false, archivedAt = null, updatedAt = updatedAt ?: it.updatedAt) } }
        override suspend fun updateCourseDetailsById(courseId: String, title: String, instructor: String, description: String, duration: String, category: String, updatedAt: Long) { map[courseId]?.let { map[courseId] = it.copy(title = title, instructor = instructor, description = description, duration = duration, category = category, updatedAt = updatedAt) } }
        override suspend fun deleteLessonProgressForCourse(courseId: String) {}
        override suspend fun deleteQuizResultsForCourse(courseId: String) {}
        override suspend fun deleteEnrollmentsForCourse(courseId: String) {}
        override suspend fun clearAnnouncementCourseIds(courseId: String) {}
        override suspend fun countCourseDeletionBlockers(courseId: String): Int = 0
        override suspend fun deleteCourseById(courseId: String) { map.remove(courseId) }
        override suspend fun updateCourseMetadataV13(courseId: String, title: String, instructor: String, description: String, duration: String, category: String, status: String, thumbnailUrl: String?, instructorId: String?, enrollmentType: String, updatedAt: Long) {
            map[courseId]?.let { map[courseId] = it.copy(title = title, instructor = instructor, description = description, duration = duration, category = category, status = status, thumbnailUrl = thumbnailUrl, instructorId = instructorId, enrollmentType = enrollmentType, updatedAt = updatedAt) }
        }
        override suspend fun updateCourseStatus(courseId: String, status: String, updatedAt: Long) {
            map[courseId]?.let { map[courseId] = it.copy(status = status, updatedAt = updatedAt) }
        }
        override fun observeCategories(publishedOnly: Boolean): Flow<List<String>> = flowOf(map.values.map { it.category }.distinct())
        override suspend fun searchCoursesPaged(query: String, category: String?, status: String?, includeArchived: Boolean, limit: Int, offset: Int): List<CourseEntity> = map.values.toList()
        override suspend fun countCoursesMatching(query: String, category: String?, status: String?, includeArchived: Boolean): Int = map.size
    }

    private class FakeSectionDao : CourseSectionDao {
        private val map = linkedMapOf<String, CourseSectionEntity>()
        override suspend fun upsertSection(section: CourseSectionEntity) { map[section.id] = section }
        override suspend fun upsertSections(sections: List<CourseSectionEntity>) { sections.forEach { map[it.id] = it } }
        override suspend fun updateSection(section: CourseSectionEntity) { map[section.id] = section }
        override fun observeSectionsForCourse(courseId: String): Flow<List<CourseSectionEntity>> = flowOf(map.values.toList())
        override fun observePublishedSectionsForCourse(courseId: String): Flow<List<CourseSectionEntity>> = flowOf(map.values.filter { it.isPublished })
        override suspend fun getSectionsForCourseOnce(courseId: String): List<CourseSectionEntity> = map.values.filter { it.courseId == courseId }
        override suspend fun getSectionByIdOnce(sectionId: String): CourseSectionEntity? = map[sectionId]
        override suspend fun updateSortOrder(sectionId: String, sortOrder: Int, updatedAt: Long) {}
        override suspend fun updateSyncStatus(sectionId: String, syncStatus: String) { map[sectionId]?.let { map[sectionId] = it.copy(syncStatus = syncStatus) } }
        override suspend fun deleteSectionById(sectionId: String) { map.remove(sectionId) }
    }

    private class FakeLessonDao : LessonDao {
        private val map = linkedMapOf<String, LessonEntity>()
        override suspend fun upsertLesson(lesson: LessonEntity) { map[lesson.id] = lesson }
        override suspend fun upsertLessons(lessons: List<LessonEntity>) { lessons.forEach { map[it.id] = it } }
        override suspend fun updateLesson(lesson: LessonEntity) { map[lesson.id] = lesson }
        override fun observeLessonsForCourse(courseId: String): Flow<List<LessonEntity>> = flowOf(map.values.toList())
        override fun observePublishedLessonsForCourse(courseId: String): Flow<List<LessonEntity>> = flowOf(map.values.filter { it.isPublished })
        override fun observeLessonsForSection(sectionId: String): Flow<List<LessonEntity>> = flowOf(map.values.filter { it.sectionId == sectionId })
        override suspend fun getOrderedLessonsForCourseOnce(courseId: String): List<LessonEntity> = map.values.filter { it.courseId == courseId }
        override suspend fun getPublishedOrderedLessonsForCourseOnce(courseId: String): List<LessonEntity> = map.values.filter { it.courseId == courseId && it.isPublished }
        override suspend fun getLessonByIdOnce(lessonId: String): LessonEntity? = map[lessonId]
        override suspend fun countPublishedLessonsForCourse(courseId: String): Int = map.values.count { it.courseId == courseId && it.isPublished }
        override fun observePublishedLessonCountForCourse(courseId: String): Flow<Int> = flowOf(map.size)
        override suspend fun searchLessonsPaged(courseId: String, query: String, lessonType: String?, publishedOnly: Boolean, limit: Int, offset: Int): List<LessonEntity> = map.values.toList()
        override suspend fun updateSortOrder(lessonId: String, sortOrder: Int, updatedAt: Long) {}
        override suspend fun updateSyncStatus(lessonId: String, syncStatus: String) { map[lessonId]?.let { map[lessonId] = it.copy(syncStatus = syncStatus) } }
        override suspend fun deleteLessonById(lessonId: String) { map.remove(lessonId) }
    }

    private class FakeResourceDao : LessonResourceDao {
        private val map = linkedMapOf<String, LessonResourceEntity>()
        override suspend fun upsertResource(resource: LessonResourceEntity) { map[resource.id] = resource }
        override suspend fun upsertResources(resources: List<LessonResourceEntity>) { resources.forEach { map[it.id] = it } }
        override fun observeResourcesForLesson(lessonId: String): Flow<List<LessonResourceEntity>> = flowOf(map.values.toList())
        override fun observeResourcesForCourse(courseId: String): Flow<List<LessonResourceEntity>> = flowOf(map.values.toList())
        override suspend fun getResourcesForLessonOnce(lessonId: String): List<LessonResourceEntity> = map.values.filter { it.lessonId == lessonId }
        override suspend fun updateSyncStatus(resourceId: String, syncStatus: String) { map[resourceId]?.let { map[resourceId] = it.copy(syncStatus = syncStatus) } }
        override suspend fun deleteResourceById(resourceId: String) { map.remove(resourceId) }
    }

    private class FakeProgressDao : LessonProgressDao {
        private val rows = mutableListOf<LessonProgressEntity>()
        override suspend fun markLessonCompletedInternal(progress: LessonProgressEntity) {
            rows.removeAll { it.userEmail == progress.userEmail && it.courseId == progress.courseId && it.lessonUuid == progress.lessonUuid }
            rows += progress
        }
        override suspend fun getLessonProgressForUserCourseAndLessonOnce(userEmail: String, courseId: String, lessonId: Int): List<LessonProgressEntity> = rows
        override suspend fun updateLessonProgressRecord(existingUserEmail: String, courseId: String, lessonId: Int, newUserEmail: String, lessonTitle: String, completed: Boolean) {}
        override fun getCompletedLessonIds(userEmail: String, courseId: String): Flow<List<Int>> = flowOf(emptyList())
        override suspend fun markLessonIncomplete(userEmail: String, courseId: String, lessonId: Int) {}
        override fun getCompletedCount(userEmail: String, courseId: String): Flow<Int> = flowOf(rows.count { it.completed })
        override suspend fun countCompletedDistinctOnce(userEmail: String, courseId: String): Int = rows.count { it.userEmail == userEmail && it.courseId == courseId && it.completed }
        override fun observeCompletedLessonUuids(userEmail: String, courseId: String): Flow<List<String>> = flowOf(emptyList())
        override suspend fun getProgressByLessonUuidOnce(userEmail: String, courseId: String, lessonUuid: String): LessonProgressEntity? = rows.firstOrNull { it.userEmail == userEmail && it.courseId == courseId && it.lessonUuid == lessonUuid }
        override suspend fun getMostRecentLessonForCourseOnce(userEmail: String, courseId: String): LessonProgressEntity? = null
        override suspend fun getMostRecentLessonForUserOnce(userEmail: String): LessonProgressEntity? = null
        override suspend fun getAllProgressForUserOnce(userEmail: String): List<LessonProgressEntity> = rows.filter { it.userEmail == userEmail }
        override suspend fun updateSyncStatusByLessonUuid(userEmail: String, courseId: String, lessonUuid: String, syncStatus: String) {}
    }

    private class FakeEnrollmentDao : EnrollmentDao {
        private val map = linkedMapOf<Pair<String, String>, EnrollmentEntity>()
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
        override suspend fun updateEnrollmentStatus(userEmail: String, courseId: String, status: String, updatedAt: Long, syncStatus: String): Int {
            val e = map[userEmail to courseId] ?: return 0
            map[userEmail to courseId] = e.copy(status = status, updatedAt = updatedAt, syncStatus = syncStatus)
            return 1
        }
        override suspend fun updateLastAccessedLesson(userEmail: String, courseId: String, lastLessonId: String?, accessedAt: Long, syncStatus: String): Int = 1
        override suspend fun updateEnrollmentProgressV13(userEmail: String, courseId: String, newProgress: Float, updatedAt: Long, syncStatus: String): Int = 1
        override fun observeActiveEnrollmentsForUser(userEmail: String): Flow<List<EnrollmentEntity>> = flowOf(map.values.toList())
        override suspend fun updateEnrollmentSyncStatus(userEmail: String, courseId: String, syncStatus: String, updatedAt: Long) {}
    }

    private class FakeQuizDao : QuizDao {
        private val quizzes = linkedMapOf<String, QuizEntity>()
        override suspend fun upsertQuiz(quiz: QuizEntity) { quizzes[quiz.id] = quiz }
        override suspend fun upsertQuizzes(quizzes: List<QuizEntity>) { quizzes.forEach { this.quizzes[it.id] = it } }
        override suspend fun upsertQuestion(question: QuizQuestionEntity) {}
        override suspend fun upsertQuestions(questions: List<QuizQuestionEntity>) {}
        override suspend fun upsertOption(option: QuizOptionEntity) {}
        override suspend fun upsertOptions(options: List<QuizOptionEntity>) {}
        override suspend fun upsertAttempt(attempt: QuizAttemptEntity) {}
        override suspend fun upsertAnswers(answers: List<QuizAnswerEntity>) {}
        override fun observeQuizzesForCourse(courseId: String): Flow<List<QuizEntity>> = flowOf(quizzes.values.toList())
        override fun observePublishedQuizzesForCourse(courseId: String): Flow<List<QuizEntity>> = flowOf(quizzes.values.toList())
        override suspend fun getQuizByIdOnce(quizId: String): QuizEntity? = quizzes[quizId]
        override suspend fun searchQuizzesPaged(courseId: String?, query: String, publishedOnly: Boolean, limit: Int, offset: Int): List<QuizEntity> = quizzes.values.toList()
        override fun observeQuestionsForQuiz(quizId: String): Flow<List<QuizQuestionEntity>> = flowOf(emptyList())
        override suspend fun getQuestionsForQuizOnce(quizId: String): List<QuizQuestionEntity> = emptyList()
        override suspend fun getOptionsForQuestionOnce(questionId: String): List<QuizOptionEntity> = emptyList()
        override suspend fun getOptionsForQuizOnce(quizId: String): List<QuizOptionEntity> = emptyList()
        override suspend fun deleteOptionsForQuestion(questionId: String) {}
        override suspend fun updateSyncStatus(quizId: String, syncStatus: String) { quizzes[quizId]?.let { quizzes[quizId] = it.copy(syncStatus = syncStatus) } }
        override suspend fun updateQuestionSyncStatus(questionId: String, syncStatus: String) {}
        override suspend fun updateAttemptSyncStatus(attemptId: String, userEmail: String, syncStatus: String) {}
        override suspend fun deleteQuestionById(questionId: String) {}
        override suspend fun deleteQuizById(quizId: String) { quizzes.remove(quizId) }
        override fun observeAttemptsForQuizAndUser(quizId: String, userEmail: String): Flow<List<QuizAttemptEntity>> = flowOf(emptyList())
        override fun observeRecentAttemptsForUser(userEmail: String, limit: Int): Flow<List<QuizAttemptEntity>> = flowOf(emptyList())
        override suspend fun getAttemptsForUserOnce(userEmail: String): List<QuizAttemptEntity> = emptyList()
        override suspend fun countSubmittedAttempts(quizId: String, userEmail: String): Int = 0
        override suspend fun getAnswersForAttemptOnce(attemptId: String): List<QuizAnswerEntity> = emptyList()
    }

    private class FakeAssignmentDao : AssignmentDao {
        private val assignments = linkedMapOf<String, AssignmentEntity>()
        private val submissions = linkedMapOf<String, AssignmentSubmissionEntity>()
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
        override suspend fun updateSyncStatus(assignmentId: String, syncStatus: String) { assignments[assignmentId]?.let { assignments[assignmentId] = it.copy(syncStatus = syncStatus) } }
        override suspend fun updateSubmissionSyncStatus(submissionId: String, userEmail: String, syncStatus: String) {
            submissions[submissionId]?.let {
                if (it.userEmail.equals(userEmail, ignoreCase = true)) {
                    submissions[submissionId] = it.copy(syncStatus = syncStatus)
                }
            }
        }
        override suspend fun deleteSubmissionById(submissionId: String) {
            submissions.remove(submissionId)
        }
        override suspend fun gradeSubmission(submissionId: String, score: Int, feedback: String, status: String, gradedByUserId: String?, gradedAt: Long, syncStatus: String): Int = 1
    }

    private class FakeAnnouncementDao : AnnouncementDao {
        val rows = mutableListOf<AnnouncementEntity>()
        private var nextId = 1
        override suspend fun insertAnnouncement(announcement: AnnouncementEntity) { insertAnnouncementReturningId(announcement) }
        override suspend fun insertAnnouncementReturningId(announcement: AnnouncementEntity): Long {
            val id = nextId++
            rows += announcement.copy(id = id)
            return id.toLong()
        }
        override fun getAllAnnouncements(): Flow<List<AnnouncementEntity>> = flowOf(rows.toList())
        override fun getUnreadAnnouncements(): Flow<List<AnnouncementEntity>> = flowOf(rows.filter { !it.isRead })
        override suspend fun markAsRead(announcementId: Int) {}
        override suspend fun markAllAsRead() {}
        override suspend fun deleteAnnouncement(announcementId: Int) { rows.removeAll { it.id == announcementId } }
        override fun getUnreadCount(): Flow<Int> = flowOf(rows.count { !it.isRead })
        override suspend fun getAnnouncementByIdOnce(announcementId: Int): AnnouncementEntity? = rows.firstOrNull { it.id == announcementId }
        override suspend fun updateAnnouncementDetails(id: Int, title: String, message: String, courseId: String?, courseTitle: String, targetAudience: String, status: String, publishedAt: Long?, updatedAt: Long, syncStatus: String): Int = 1
        override suspend fun searchAnnouncementsPaged(query: String, audience: String?, courseId: String?, publishedOnly: Boolean, limit: Int, offset: Int): List<AnnouncementEntity> = rows.toList()
        override fun observeRecentPublishedAnnouncements(limit: Int): Flow<List<AnnouncementEntity>> = flowOf(rows.toList())
        override suspend fun getByRemoteIdOnce(remoteId: String): AnnouncementEntity? = rows.firstOrNull { it.remoteId == remoteId }
        override suspend fun setRemoteIdAndSyncStatus(id: Int, remoteId: String, syncStatus: String) {}
        override suspend fun updateSyncStatusByRemoteId(remoteId: String, syncStatus: String) {}
        override suspend fun deleteByRemoteId(remoteId: String) { rows.removeAll { it.remoteId == remoteId } }
        override suspend fun deleteSyncedAnnouncements() { rows.removeAll { it.syncStatus == "SYNCED" } }
    }
}
