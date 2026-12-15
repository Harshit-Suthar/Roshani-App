package com.example.learnhub

import android.util.Log
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.CourseInput
import com.example.learnhub.data.CoursePhase3Input
import com.example.learnhub.data.CourseRemoteDataSource
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.LessonProgressEntity
import com.example.learnhub.data.SupabaseCourse
import com.example.learnhub.data.phase3.CourseSectionEntity
import com.example.learnhub.data.phase3.LessonEntity
import com.example.learnhub.data.phase3.LmsRemoteDataSource
import com.example.learnhub.lms.EnrollCourseRpcResult
import com.example.learnhub.lms.SubmitQuizAttemptRpcResult
import com.example.learnhub.lms.SupabaseAnnouncementDto
import com.example.learnhub.lms.SupabaseAssignmentDto
import com.example.learnhub.lms.SupabaseAssignmentSubmissionDto
import com.example.learnhub.lms.SupabaseCourseSectionDto
import com.example.learnhub.lms.SupabaseEnrollmentDto
import com.example.learnhub.lms.SupabaseLessonDto
import com.example.learnhub.lms.SupabaseLessonProgressDto
import com.example.learnhub.lms.SupabaseLessonResourceDto
import com.example.learnhub.lms.SupabaseQuizDto
import com.example.learnhub.lms.SupabaseStudentQuizOptionDto
import com.example.learnhub.lms.SupabaseStudentQuizQuestionDto
import com.example.learnhub.lms.SupabaseSubmissionInsertDto
import com.example.learnhub.lms.SyncStatus
import com.example.learnhub.sync.AssignmentSubmissionSyncPayload
import com.example.learnhub.sync.CloudSyncWorker
import com.example.learnhub.sync.QuizAttemptSubmitPayload
import com.example.learnhub.sync.SyncEngine
import com.example.learnhub.sync.SyncErrorCategory
import com.example.learnhub.sync.SyncOpStatus
import com.example.learnhub.sync.SyncOpType
import com.example.learnhub.sync.SyncSessionProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class PhaseBSyncInstrumentedTest {

    private lateinit var db: LearnHubDatabase
    private lateinit var courseRemote: FakeCourseRemote
    private lateinit var lmsRemote: FakeLmsRemote
    private lateinit var session: MutableSession
    private lateinit var engine: SyncEngine
    private var fakeNowMs = 1_700_000_000_000L

    private val userA = "aaaaaaaa-aaaa-4aaa-8aaa-111111111111"
    private val emailA = "alice@roshani.edu"
    private val userB = "bbbbbbbb-bbbb-4bbb-8bbb-222222222222"
    private val emailB = "bob@roshani.edu"

    @Before
    fun setup() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(ctx, LearnHubDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        courseRemote = FakeCourseRemote()
        lmsRemote = FakeLmsRemote()
        session = MutableSession(userA, emailA)
        fakeNowMs = 1_700_000_000_000L
        engine = SyncEngine(
            database = db,
            courseRemote = courseRemote,
            lmsRemote = lmsRemote,
            sessionProvider = session,
            scheduler = null,
            clockMs = { fakeNowMs }
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun offlineQueue_coalescesEdits_recoversStuckProcessing_andSyncsWhenOnline() = runBlocking {
        val course = CourseEntity(
            id = "c-sync-1", title = "Draft 1", instructor = "Alice", description = "Desc",
            duration = "4 Weeks", category = "CS", status = "draft", instructorId = userA, updatedAt = fakeNowMs
        )
        db.courseDao().insertCourse(course)

        // Multiple offline edits coalesce into a single CREATE operation
        engine.enqueueCourseUpsert(userA, emailA, course, isCreate = true)
        engine.enqueueCourseUpsert(userA, emailA, course.copy(title = "Final Title", status = "published"), isCreate = false)
        assertEquals(1, db.syncOperationDao().getAllForOwnerOnce(userA).size)
        val pendingOp = db.syncOperationDao().getAllForOwnerOnce(userA).single()
        assertEquals(SyncOpType.CREATE, pendingOp.operationType)

        // Simulate process crash while in PROCESSING
        assertEquals(1, db.syncOperationDao().claimOperation(pendingOp.id, userA, fakeNowMs))
        assertEquals(SyncOpStatus.PROCESSING, db.syncOperationDao().getByIdOnce(pendingOp.id)?.status)

        // Reconnect: engine recovers stuck PROCESSING and syncs cleanly
        val res = engine.processPendingOperations(expectedOwnerUserId = userA)
        assertEquals(1, res.executed)
        assertEquals(1, res.succeeded)
        assertEquals(SyncOpStatus.SYNCED, db.syncOperationDao().getByIdOnce(pendingOp.id)?.status)
        assertEquals("Final Title", courseRemote.courses["c-sync-1"]?.title)
    }

    @Test
    fun retryClassification_transientRetriesWithBackoff_andPermanentFailsWithoutLoop() = runBlocking {
        val course1 = CourseEntity(id = "c-retry", title = "Retry Me", instructor = "A", description = "D", duration = "2 Weeks", category = "Cat", updatedAt = fakeNowMs)
        val course2 = CourseEntity(id = "c-perm", title = "Forbidden", instructor = "A", description = "D", duration = "2 Weeks", category = "Cat", updatedAt = fakeNowMs)
        db.courseDao().insertCourse(course1)
        db.courseDao().insertCourse(course2)

        courseRemote.upsertFailures["c-retry"] = IOException("network timeout")
        courseRemote.upsertFailures["c-perm"] = SecurityException("RLS 42501 permission denied")

        val op1 = engine.enqueueCourseUpsert(userA, emailA, course1, isCreate = true)
        val op2 = engine.enqueueCourseUpsert(userA, emailA, course2, isCreate = true)

        val run1 = engine.processPendingOperations(userA)
        assertEquals(2, run1.executed)
        assertEquals(1, run1.retried)
        assertEquals(1, run1.failedPermanent)

        val retryState = db.syncOperationDao().getByIdOnce(op1.id)!!
        assertEquals(SyncOpStatus.RETRY_SCHEDULED, retryState.status)
        assertEquals(1, retryState.retryCount)
        assertTrue(retryState.nextAttemptAt > fakeNowMs)

        val permState = db.syncOperationDao().getByIdOnce(op2.id)!!
        assertEquals(SyncOpStatus.FAILED_PERMANENT, permState.status)
        assertEquals(SyncErrorCategory.PERMISSION_DENIED, permState.lastErrorCategory)
        // Local record is preserved after server rejection!
        assertNotNull(db.courseDao().getCourseByIdOnce("c-perm"))

        // Advance clock past backoff & restore network -> op1 succeeds, op2 is NOT retried
        courseRemote.upsertFailures.remove("c-retry")
        fakeNowMs = retryState.nextAttemptAt + 1_000L
        val run2 = engine.processPendingOperations(userA)
        assertEquals(1, run2.executed)
        assertEquals(1, run2.succeeded)
        assertEquals(SyncOpStatus.SYNCED, db.syncOperationDao().getByIdOnce(op1.id)?.status)
        assertEquals(SyncOpStatus.FAILED_PERMANENT, db.syncOperationDao().getByIdOnce(op2.id)?.status)
    }

    @Test
    fun accountIsolation_logoutPauses_andUserBNeverExecutesUserAQueue() = runBlocking {
        val course = CourseEntity(id = "c-alice", title = "Alice Private", instructor = "Alice", description = "Desc", duration = "3 Weeks", category = "CS", updatedAt = fakeNowMs)
        db.courseDao().insertCourse(course)
        val opA = engine.enqueueCourseUpsert(userA, emailA, course, isCreate = true)

        // User A logs out -> sync pauses
        session.clear()
        val paused = engine.processPendingOperations()
        assertTrue(paused.pausedForAuth)
        assertEquals(SyncOpStatus.PENDING, db.syncOperationDao().getByIdOnce(opA.id)?.status)

        // User B signs in -> User A's op is NOT executed under User B
        session.set(userB, emailB)
        val mismatch = engine.processPendingOperations(expectedOwnerUserId = userA)
        assertTrue(mismatch.pausedForAccountMismatch)
        val runB = engine.processPendingOperations(expectedOwnerUserId = userB)
        assertEquals(0, runB.executed)
        assertFalse(courseRemote.courses.containsKey("c-alice"))
        assertEquals(SyncOpStatus.PENDING, db.syncOperationDao().getByIdOnce(opA.id)?.status)

        // User A signs back in -> drains own queue cleanly
        session.set(userA, emailA)
        val runA = engine.processPendingOperations(expectedOwnerUserId = userA)
        assertEquals(1, runA.succeeded)
        assertTrue(courseRemote.courses.containsKey("c-alice"))
    }

    @Test
    fun conflictDetection_preservesServerSnapshot_andUseServerResolutionWorks() = runBlocking {
        val baseTime = 1_700_000_000_000L
        val localCourse = CourseEntity(id = "c-conflict", title = "Local Edit", instructor = "Alice", description = "D", duration = "4 Weeks", category = "CS", updatedAt = baseTime)
        db.courseDao().insertCourse(localCourse)
        // Remote version is newer than baseTime
        courseRemote.courses["c-conflict"] = SupabaseCourse(
            id = "c-conflict",
            title = "Server Newer Title",
            instructor = "Admin",
            description = "Server desc",
            duration = "4 Weeks",
            category = "CS",
            updatedAt = Instant.ofEpochMilli(baseTime + 30_000L).toString()
        )

        val op = engine.enqueueCourseUpsert(userA, emailA, localCourse, isCreate = false, baseUpdatedAt = baseTime)
        val run = engine.processPendingOperations(userA)
        assertEquals(1, run.conflicted)

        val stored = db.syncOperationDao().getByIdOnce(op.id)!!
        assertEquals(SyncOpStatus.CONFLICT, stored.status)
        assertNotNull(stored.conflictServerJson)
        // Remote was NOT overwritten silently!
        assertEquals("Server Newer Title", courseRemote.courses["c-conflict"]?.title)

        // Resolve conflict by accepting server snapshot
        assertTrue(engine.resolveConflictUseServer(op.id, userA))
        assertEquals(SyncOpStatus.SYNCED, db.syncOperationDao().getByIdOnce(op.id)?.status)
        assertEquals("Server Newer Title", db.courseDao().getCourseByIdOnce("c-conflict")?.title)
    }

    @Test
    fun idempotentQuizAndSubmissionRetries_neverDuplicate() = runBlocking {
        val course = CourseEntity(id = "c-quiz", title = "Quiz Course", instructor = "A", description = "D", duration = "2 Weeks", category = "CS")
        db.courseDao().insertCourse(course)
        val quiz = com.example.learnhub.data.phase3.QuizEntity(id = "q-1", courseId = "c-quiz", title = "Q1", instructions = "I", passingPercentage = 60f, maxAttempts = 1, isPublished = true)
        db.quizDao().upsertQuiz(quiz)
        val assignment = com.example.learnhub.data.phase3.AssignmentEntity(id = "a-1", courseId = "c-quiz", title = "A1", description = "D", maxScore = 100, isPublished = true)
        db.assignmentDao().upsertAssignment(assignment)

        // Duplicate idempotency key in queue deduplicates cleanly
        val quizPayload = QuizAttemptSubmitPayload("att-1", "q-1", "c-quiz", "req-quiz-1", mapOf("qq1" to "qo1"))
        val qOp1 = engine.enqueueQuizAttemptSubmit(userA, emailA, quizPayload)
        val qOp2 = engine.enqueueQuizAttemptSubmit(userA, emailA, quizPayload)
        assertEquals(qOp1.id, qOp2.id)

        val run1 = engine.processPendingOperations(userA)
        assertEquals(1, run1.succeeded)
        assertEquals(listOf("req-quiz-1"), lmsRemote.seenQuizReqIds)

        // Assignment submission hitting Postgres 23505 (duplicate client_request_id) is treated as SYNCED
        lmsRemote.throwDuplicateOnSubmission = true
        val subOp = engine.enqueueAssignmentSubmission(
            userA, emailA,
            AssignmentSubmissionSyncPayload("sub-1", "a-1", "c-quiz", "req-sub-1", submissionText = "My answer")
        )
        val run2 = engine.processPendingOperations(userA)
        assertEquals(1, run2.succeeded)
        assertEquals(SyncOpStatus.SYNCED, db.syncOperationDao().getByIdOnce(subOp.id)?.status)
    }

    @Test
    fun pullCloudState_skipsUnresolvedLocalEdits_andMergesProgressMonotonically() = runBlocking {
        // Local course with unresolved edit must NOT be clobbered by pull
        val localDirty = CourseEntity(id = "c-dirty", title = "My Pending Title", instructor = "Alice", description = "D", duration = "3 Weeks", category = "CS", updatedAt = fakeNowMs)
        db.courseDao().insertCourse(localDirty)
        engine.enqueueCourseUpsert(userA, emailA, localDirty, isCreate = false)
        courseRemote.courses["c-dirty"] = SupabaseCourse(id = "c-dirty", title = "Old Remote Title", instructor = "Alice", description = "D", duration = "3 Weeks", category = "CS")

        // Lesson progress: local completed=true, remote completed=false -> monotonic merge keeps true!
        val section = CourseSectionEntity(id = "sec-1", courseId = "c-dirty", title = "S1")
        val lesson = LessonEntity(id = "les-1", courseId = "c-dirty", sectionId = "sec-1", legacyLessonNumber = 1, title = "L1")
        db.courseSectionDao().upsertSection(section)
        db.lessonDao().upsertLesson(lesson)
        db.lessonProgressDao().markLessonCompletedInternal(
            LessonProgressEntity(userEmail = emailA, courseId = "c-dirty", lessonId = 1, lessonTitle = "L1", completed = true, userId = userA, lessonUuid = "les-1", lastAccessedAt = 1_000L, completedAt = 900L)
        )
        lmsRemote.remoteProgress += SupabaseLessonProgressDto(
            userId = userA, courseId = "c-dirty", lessonId = "les-1",
            completed = false, completedAt = null,
            lastAccessedAt = Instant.ofEpochMilli(5_000L).toString()
        )

        val pull = engine.pullCloudStateForUser(userA, emailA)
        assertTrue(pull.isComplete)
        assertEquals("My Pending Title", db.courseDao().getCourseByIdOnce("c-dirty")?.title)

        val merged = db.lessonProgressDao().getProgressByLessonUuidOnce(emailA, "c-dirty", "les-1")!!
        assertTrue(merged.completed)
        assertEquals(900L, merged.completedAt)
        assertEquals(5_000L, merged.lastAccessedAt)
        assertEquals(SyncStatus.SYNCED, merged.syncStatus)
    }

    @Test
    fun missingVersionMetadata_flagsConflict_andManualRetryResetsQueue() = runBlocking {
        val baseTime = 1_700_000_000_000L
        val localCourse = CourseEntity(
            id = "c-missing-ts", title = "Local Safe Edit", instructor = "Alice",
            description = "D", duration = "4 Weeks", category = "CS", updatedAt = baseTime
        )
        db.courseDao().insertCourse(localCourse)
        // Remote exists with missing updatedAt -> must NOT silently overwrite!
        courseRemote.courses["c-missing-ts"] = SupabaseCourse(
            id = "c-missing-ts", title = "Remote No Timestamp", instructor = "Admin",
            description = "D", duration = "4 Weeks", category = "CS", updatedAt = null
        )

        val op = engine.enqueueCourseUpsert(userA, emailA, localCourse, isCreate = false, baseUpdatedAt = baseTime)
        val run = engine.processPendingOperations(userA)
        assertEquals(1, run.conflicted)
        assertEquals(SyncOpStatus.CONFLICT, db.syncOperationDao().getByIdOnce(op.id)?.status)
        assertEquals("Remote No Timestamp", courseRemote.courses["c-missing-ts"]?.title)

        // Reviewed local retry resets operation back to PENDING with retryCount = 0
        assertTrue(engine.resolveConflictRetryLocal(op.id, userA))
        val reset = db.syncOperationDao().getByIdOnce(op.id)!!
        assertEquals(SyncOpStatus.PENDING, reset.status)
        assertEquals(0, reset.retryCount)
    }

    @Test
    fun workManager_enqueuesConnectedUniqueSyncWorker() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val config = Configuration.Builder()
            .setMinimumLoggingLevel(Log.DEBUG)
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(ctx, config)
        val wm = WorkManager.getInstance(ctx)

        val request = OneTimeWorkRequestBuilder<CloudSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniqueWork(CloudSyncWorker.UNIQUE_ONE_TIME_WORK, ExistingWorkPolicy.KEEP, request).result.get()

        val infos = wm.getWorkInfosForUniqueWork(CloudSyncWorker.UNIQUE_ONE_TIME_WORK).get()
        assertEquals(1, infos.size)
        assertEquals(WorkInfo.State.ENQUEUED, infos.first().state)
    }

    private class MutableSession(private var uid: String?, private var email: String?) : SyncSessionProvider {
        override fun currentUserId(): String? = uid
        override fun currentUserEmail(): String? = email
        override fun isAuthenticated(): Boolean = uid != null
        fun clear() { uid = null; email = null }
        fun set(newUid: String, newEmail: String) { uid = newUid; email = newEmail }
    }

    private class FakeCourseRemote : CourseRemoteDataSource {
        val courses = linkedMapOf<String, SupabaseCourse>()
        val upsertFailures = mutableMapOf<String, Throwable>()
        override suspend fun fetchRange(from: Long, to: Long): List<SupabaseCourse> = courses.values.toList()
        override suspend fun getCourseById(id: String): SupabaseCourse? = courses[id]
        override suspend fun findCoursesByTitle(title: String): List<SupabaseCourse> = courses.values.filter { it.title == title }
        override suspend fun createCourse(input: CourseInput, id: String?): SupabaseCourse = throw UnsupportedOperationException()
        override suspend fun updateCourse(id: String, input: CourseInput): SupabaseCourse? = throw UnsupportedOperationException()
        override suspend fun deleteCourse(id: String): Boolean = courses.remove(id) != null
        override suspend fun upsertCoursePhase3(id: String, input: CoursePhase3Input): SupabaseCourse {
            upsertFailures[id]?.let { throw it }
            return SupabaseCourse(
                id = id, title = input.title, instructor = input.instructor, description = input.description,
                duration = input.duration, category = input.category, status = input.status,
                thumbnailUrl = input.thumbnailUrl, instructorId = input.instructorId, enrollmentType = input.enrollmentType,
                updatedAt = Instant.now().toString()
            ).also { courses[id] = it }
        }
        override suspend fun updateCoursePhase3(id: String, input: CoursePhase3Input): SupabaseCourse? = upsertCoursePhase3(id, input)
    }

    private class FakeLmsRemote : LmsRemoteDataSource {
        val seenQuizReqIds = mutableListOf<String>()
        val remoteProgress = mutableListOf<SupabaseLessonProgressDto>()
        var throwDuplicateOnSubmission = false
        override suspend fun fetchSections(courseId: String): List<SupabaseCourseSectionDto> = emptyList()
        override suspend fun fetchLessons(courseId: String): List<SupabaseLessonDto> = emptyList()
        override suspend fun fetchResources(courseId: String): List<SupabaseLessonResourceDto> = emptyList()
        override suspend fun enrollInCourse(courseId: String): EnrollCourseRpcResult = EnrollCourseRpcResult("e1", "active")
        override suspend fun fetchMyEnrollments(userId: String): List<SupabaseEnrollmentDto> = emptyList()
        override suspend fun fetchMyLessonProgress(userId: String): List<SupabaseLessonProgressDto> = remoteProgress.toList()
        override suspend fun fetchQuizzes(courseId: String): List<SupabaseQuizDto> = emptyList()
        override suspend fun fetchStudentQuestions(quizId: String): List<SupabaseStudentQuizQuestionDto> = emptyList()
        override suspend fun fetchStudentOptions(quizQuestionIds: List<String>): List<SupabaseStudentQuizOptionDto> = emptyList()
        override suspend fun submitQuizAttempt(quizId: String, answers: Map<String, String>): SubmitQuizAttemptRpcResult =
            SubmitQuizAttemptRpcResult("att-srv-1", 1, 1, 0, 0, 1, 1, 100f, true, Instant.now().toString())
        override suspend fun submitQuizAttemptIdempotent(quizId: String, answers: Map<String, String>, clientRequestId: String): SubmitQuizAttemptRpcResult {
            seenQuizReqIds += clientRequestId
            return SubmitQuizAttemptRpcResult("att-srv-1", 1, 1, 0, 0, 1, 1, 100f, true, Instant.now().toString())
        }
        override suspend fun fetchAssignments(courseId: String): List<SupabaseAssignmentDto> = emptyList()
        override suspend fun fetchSubmissions(assignmentId: String): List<SupabaseAssignmentSubmissionDto> = emptyList()
        override suspend fun insertSubmission(dto: SupabaseSubmissionInsertDto): SupabaseAssignmentSubmissionDto {
            if (throwDuplicateOnSubmission) {
                throw IllegalStateException("duplicate key value violates unique constraint (23505)")
            }
            return SupabaseAssignmentSubmissionDto(
                id = "sub-srv-1", assignmentId = dto.assignmentId, courseId = dto.courseId,
                userId = dto.userId, submissionText = dto.submissionText, status = dto.status,
                submittedAt = Instant.now().toString()
            )
        }
        override suspend fun gradeSubmission(submissionId: String, score: Int, feedback: String, status: String): Boolean = true
        override suspend fun fetchAnnouncements(limit: Long, offset: Long): List<SupabaseAnnouncementDto> = emptyList()
    }
}
