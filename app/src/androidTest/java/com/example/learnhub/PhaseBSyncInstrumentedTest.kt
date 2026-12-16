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
import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.data.EnrollmentEntity
import com.example.learnhub.data.phase3.AssignmentEntity
import com.example.learnhub.data.phase3.AssignmentSubmissionEntity
import com.example.learnhub.data.phase3.LessonResourceEntity
import com.example.learnhub.data.phase3.QuizAttemptEntity
import com.example.learnhub.data.phase3.QuizEntity
import com.example.learnhub.data.phase3.QuizQuestionEntity
import com.example.learnhub.lms.SupabaseQuizOptionWriteDto
import com.example.learnhub.lms.SupabaseQuizQuestionWriteDto
import com.example.learnhub.sync.AnnouncementSyncPayload
import com.example.learnhub.sync.AssignmentSubmissionSyncPayload
import com.example.learnhub.sync.CloudSyncWorker
import com.example.learnhub.sync.LessonResourceSyncPayload
import com.example.learnhub.sync.QuizAttemptSubmitPayload
import com.example.learnhub.sync.QuizOptionSyncPayload
import com.example.learnhub.sync.QuizQuestionSyncPayload
import com.example.learnhub.sync.SyncEngine
import com.example.learnhub.sync.SyncEntityType
import com.example.learnhub.sync.SyncErrorCategory
import com.example.learnhub.sync.SyncOpStatus
import com.example.learnhub.sync.SyncOpType
import com.example.learnhub.sync.SyncScheduler
import com.example.learnhub.sync.SyncSessionProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test
    fun b104_atomicQuizOptionsRpc_passesScope_handlesFailureAndRetry() = runBlocking {
        val course = CourseEntity(id = "c-b104", title = "Quiz RPC", instructor = "A", description = "D", duration = "2 Weeks", category = "CS", updatedAt = fakeNowMs)
        db.courseDao().insertCourse(course)
        val quiz = QuizEntity(id = "q-b104", courseId = "c-b104", title = "Q", instructions = "I", isPublished = true, updatedAt = fakeNowMs)
        db.quizDao().upsertQuiz(quiz)
        val question = QuizQuestionEntity(id = "qq-b104", quizId = "q-b104", courseId = "c-b104", questionText = "2+2?", syncStatus = SyncStatus.PENDING_UPLOAD, updatedAt = fakeNowMs)
        db.quizDao().upsertQuestion(question)

        val payload = QuizQuestionSyncPayload(
            id = "qq-b104",
            quizId = "q-b104",
            courseId = "c-b104",
            questionText = "2+2?",
            options = listOf(
                QuizOptionSyncPayload("opt-1", "qq-b104", "c-b104", "4", true, 0),
                QuizOptionSyncPayload("opt-2", "qq-b104", "c-b104", "5", false, 1)
            )
        )

        // When atomic RPC returns false -> op fails permanently and question is marked SYNC_FAILED
        lmsRemote.replaceQuizOptionsResult = false
        val op = engine.enqueueQuizQuestionUpsert(userA, emailA, payload)
        val failRun = engine.processPendingOperations(userA)
        assertEquals(1, failRun.failedPermanent)
        assertEquals(SyncOpStatus.FAILED_PERMANENT, db.syncOperationDao().getByIdOnce(op.id)?.status)
        assertEquals(SyncStatus.SYNC_FAILED, db.quizDao().getQuestionsForQuizOnce("q-b104").single().syncStatus)

        // Manual retry after transient recovery -> passes exact quizId/courseId/options and marks question SYNCED
        lmsRemote.replaceQuizOptionsResult = true
        assertTrue(engine.resolveConflictRetryLocal(op.id, userA))
        val okRun = engine.processPendingOperations(userA)
        assertEquals(1, okRun.succeeded)
        assertEquals(SyncOpStatus.SYNCED, db.syncOperationDao().getByIdOnce(op.id)?.status)
        assertEquals(SyncStatus.SYNCED, db.quizDao().getQuestionsForQuizOnce("q-b104").single().syncStatus)
        assertEquals(
            listOf("qq-b104:q-b104:c-b104:2", "qq-b104:q-b104:c-b104:2"),
            lmsRemote.replaceQuizOptionsCalls
        )
    }

    @Test
    fun b105_offlineCreateDeleteCoalescing_handlesAllEdgeCasesAndOwnerIsolation() = runBlocking {
        val countingScheduler = CountingScheduler()
        val localEngine = SyncEngine(
            database = db,
            courseRemote = courseRemote,
            lmsRemote = lmsRemote,
            sessionProvider = session,
            scheduler = countingScheduler,
            clockMs = { fakeNowMs }
        )
        val c1 = CourseEntity(id = "c-cancel", title = "Temp", instructor = "A", description = "D", duration = "1W", category = "CS", updatedAt = fakeNowMs)
        val c2 = CourseEntity(id = "c-upd-del", title = "Temp2", instructor = "A", description = "D", duration = "1W", category = "CS", updatedAt = fakeNowMs)
        val c3 = CourseEntity(id = "c-attempted", title = "Temp3", instructor = "A", description = "D", duration = "1W", category = "CS", updatedAt = fakeNowMs)
        val c4 = CourseEntity(id = "c-inflight", title = "Temp4", instructor = "A", description = "D", duration = "1W", category = "CS", updatedAt = fakeNowMs)
        val c5 = CourseEntity(id = "c-upd-upd", title = "Orig", instructor = "A", description = "D", duration = "1W", category = "CS", updatedAt = fakeNowMs)

        // 1. CREATE (never attempted) + DELETE -> cancels outright, zero rows, no extra scheduleImmediate()
        localEngine.enqueueCourseUpsert(userA, emailA, c1, isCreate = true)
        val schedBeforeCancel = countingScheduler.immediateCount
        val cancelled1 = localEngine.enqueueCourseDelete(userA, emailA, c1.id)
        assertEquals(SyncOpStatus.CANCELLED, cancelled1.status)
        assertEquals(schedBeforeCancel, countingScheduler.immediateCount)
        assertTrue(db.syncOperationDao().getAllForOwnerOnce(userA).none { it.entityId == c1.id })

        // 2. CREATE + UPDATE + DELETE (never attempted) -> cancels outright, zero rows
        localEngine.enqueueCourseUpsert(userA, emailA, c2, isCreate = true)
        localEngine.enqueueCourseUpsert(userA, emailA, c2.copy(title = "Edited", updatedAt = fakeNowMs + 100L), isCreate = false)
        val cancelled2 = localEngine.enqueueCourseDelete(userA, emailA, c2.id)
        assertEquals(SyncOpStatus.CANCELLED, cancelled2.status)
        assertTrue(db.syncOperationDao().getAllForOwnerOnce(userA).none { it.entityId == c2.id })

        // 3. Cross-user isolation: User B deleting same entityId does NOT cancel User A's pending CREATE
        localEngine.enqueueCourseUpsert(userA, emailA, c1, isCreate = true)
        val userBDel = localEngine.enqueueCourseDelete(userB, emailB, c1.id)
        assertEquals(SyncOpStatus.PENDING, userBDel.status)
        assertEquals(1, db.syncOperationDao().getAllForOwnerOnce(userA).count { it.entityId == c1.id && it.operationType == SyncOpType.CREATE })

        // 4. Already-attempted CREATE (RETRY_SCHEDULED) + DELETE -> converts to DELETE safely
        val op3 = localEngine.enqueueCourseUpsert(userA, emailA, c3, isCreate = true)
        db.syncOperationDao().markRetryScheduled(op3.id, userA, 1, fakeNowMs + 5_000L, SyncErrorCategory.TRANSIENT_NETWORK, "timeout", fakeNowMs)
        val del3 = localEngine.enqueueCourseDelete(userA, emailA, c3.id)
        assertEquals(SyncOpType.DELETE, del3.operationType)
        assertEquals(SyncOpStatus.PENDING, del3.status)

        // 5. In-flight PROCESSING CREATE + DELETE -> keeps PROCESSING CREATE and queues separate DELETE
        val op4 = localEngine.enqueueCourseUpsert(userA, emailA, c4, isCreate = true)
        assertEquals(1, db.syncOperationDao().claimOperation(op4.id, userA, fakeNowMs))
        val del4 = localEngine.enqueueCourseDelete(userA, emailA, c4.id)
        assertEquals(SyncOpType.DELETE, del4.operationType)
        assertEquals(SyncOpStatus.PENDING, del4.status)
        assertEquals(2, db.syncOperationDao().getAllForOwnerOnce(userA).count { it.entityId == c4.id })

        // 6. UPDATE + UPDATE preserves original baseUpdatedAt; UPDATE + DELETE replaces with DELETE
        localEngine.enqueueCourseUpsert(userA, emailA, c5.copy(title = "Edit 1", updatedAt = fakeNowMs + 10L), isCreate = false, baseUpdatedAt = fakeNowMs)
        val coalescedUpd = localEngine.enqueueCourseUpsert(userA, emailA, c5.copy(title = "Edit 2", updatedAt = fakeNowMs + 20L), isCreate = false, baseUpdatedAt = fakeNowMs + 10L)
        assertEquals(SyncOpType.UPDATE, coalescedUpd.operationType)
        assertEquals(fakeNowMs, coalescedUpd.baseUpdatedAt)
        val updThenDel = localEngine.enqueueCourseDelete(userA, emailA, c5.id)
        assertEquals(SyncOpType.DELETE, updThenDel.operationType)
        assertEquals(SyncOpStatus.PENDING, updThenDel.status)
    }

    @Test
    fun b106_courseDaoMutations_updateRoomTimestampConsistently_andPreserveNullServerTimestamp() = runBlocking {
        val t0 = 1_700_000_000_000L
        val t1 = t0 + 10_000L
        val t2 = t0 + 20_000L
        val t3 = t0 + 30_000L
        val course = CourseEntity(id = "c-ts", title = "V1", instructor = "A", description = "D", duration = "2W", category = "CS", updatedAt = t0)
        db.courseDao().insertCourse(course)

        db.courseDao().updateCourseDetailsById("c-ts", "V2", "A", "D", "2W", "CS", updatedAt = t1)
        assertEquals(t1, db.courseDao().getCourseByIdOnce("c-ts")?.updatedAt)

        db.courseDao().archiveCourse("c-ts", archivedAt = t2, updatedAt = t2)
        val archived = db.courseDao().getCourseByIdOnce("c-ts")!!
        assertTrue(archived.isArchived)
        assertEquals(t2, archived.archivedAt)
        assertEquals(t2, archived.updatedAt)

        // Passing updatedAt = null preserves existing timestamp (no fabricated server clock)
        db.courseDao().restoreCourse("c-ts", updatedAt = null)
        val restoredKeepTs = db.courseDao().getCourseByIdOnce("c-ts")!!
        assertFalse(restoredKeepTs.isArchived)
        assertEquals(t2, restoredKeepTs.updatedAt)

        db.courseDao().restoreCourse("c-ts", updatedAt = t3)
        assertEquals(t3, db.courseDao().getCourseByIdOnce("c-ts")?.updatedAt)

        // Chained enqueue uses prior Room updatedAt as baseUpdatedAt
        val op = engine.enqueueCourseUpsert(userA, emailA, restoredKeepTs.copy(updatedAt = t3), isCreate = false, baseUpdatedAt = t2)
        assertEquals(t2, op.baseUpdatedAt)
    }

    @Test
    fun b109_markEntitySyncFailed_updatesAllSupportedEntities_andRespectsOwnershipAndRetryability() = runBlocking {
        val course = CourseEntity(id = "c-b109", title = "Course", instructor = "A", description = "D", duration = "2W", category = "CS", updatedAt = fakeNowMs)
        val section = CourseSectionEntity(id = "sec-b109", courseId = "c-b109", title = "S1", syncStatus = SyncStatus.PENDING_UPLOAD, updatedAt = fakeNowMs)
        val lesson = LessonEntity(id = "les-b109", courseId = "c-b109", sectionId = "sec-b109", legacyLessonNumber = 1, title = "L1", syncStatus = SyncStatus.PENDING_UPLOAD, updatedAt = fakeNowMs)
        val resource = LessonResourceEntity(id = "res-b109", lessonId = "les-b109", courseId = "c-b109", title = "R1", url = "https://example.com/r", syncStatus = SyncStatus.PENDING_UPLOAD, updatedAt = fakeNowMs)
        val quiz = QuizEntity(id = "quiz-b109", courseId = "c-b109", title = "Q1", instructions = "I", syncStatus = SyncStatus.PENDING_UPLOAD, updatedAt = fakeNowMs)
        val question = QuizQuestionEntity(id = "qq-b109", quizId = "quiz-b109", courseId = "c-b109", questionText = "Q?", syncStatus = SyncStatus.PENDING_UPLOAD, updatedAt = fakeNowMs)
        val attempt = QuizAttemptEntity(id = "att-b109", quizId = "quiz-b109", courseId = "c-b109", userEmail = emailA, userId = userA, syncStatus = SyncStatus.PENDING_UPLOAD)
        val assignment = AssignmentEntity(id = "asg-b109", courseId = "c-b109", title = "A1", description = "D", syncStatus = SyncStatus.PENDING_UPLOAD, updatedAt = fakeNowMs)
        val subA = AssignmentSubmissionEntity(id = "sub-b109", assignmentId = "asg-b109", courseId = "c-b109", userEmail = emailA, userId = userA, submissionText = "A", syncStatus = SyncStatus.PENDING_UPLOAD)
        val enrollment = EnrollmentEntity(userEmail = emailA, courseId = "c-b109", userId = userA, status = "pending", syncStatus = SyncStatus.PENDING_UPLOAD, updatedAt = fakeNowMs)
        val progress = LessonProgressEntity(userEmail = emailA, courseId = "c-b109", lessonId = 1, lessonTitle = "L1", completed = true, userId = userA, lessonUuid = "les-b109", syncStatus = SyncStatus.PENDING_UPLOAD)
        val ann = AnnouncementEntity(title = "Ann", message = "Msg", remoteId = "ann-b109", courseId = "c-b109", courseTitle = "Course", date = fakeNowMs, isRead = false, syncStatus = SyncStatus.PENDING_UPLOAD)

        db.courseDao().insertCourse(course)
        db.courseSectionDao().upsertSection(section)
        db.lessonDao().upsertLesson(lesson)
        db.lessonResourceDao().upsertResource(resource)
        db.quizDao().upsertQuiz(quiz)
        db.quizDao().upsertQuestion(question)
        db.quizDao().upsertAttempt(attempt)
        db.assignmentDao().upsertAssignment(assignment)
        db.assignmentDao().upsertSubmission(subA)
        db.enrollmentDao().insertEnrollmentInternal(enrollment)
        db.lessonProgressDao().markLessonCompletedInternal(progress)
        db.announcementDao().insertAnnouncement(ann)

        // Force permanent failures across entity types
        lmsRemote.permanentFailure = SecurityException("42501 permission denied")

        engine.enqueueSectionUpsert(userA, emailA, section, isCreate = true)
        engine.enqueueLessonUpsert(userA, emailA, lesson, isCreate = true)
        engine.enqueueResourceUpsert(userA, emailA, LessonResourceSyncPayload("res-b109", "les-b109", "c-b109", "R1", "link", "https://example.com/r"))
        engine.enqueueQuizUpsert(userA, emailA, quiz, isCreate = true)
        engine.enqueueQuizQuestionUpsert(userA, emailA, QuizQuestionSyncPayload("qq-b109", "quiz-b109", "c-b109", "Q?"))
        engine.enqueueQuizAttemptSubmit(userA, emailA, QuizAttemptSubmitPayload("att-b109", "quiz-b109", "c-b109", "req-att-b109", emptyMap()))
        engine.enqueueAssignmentUpsert(userA, emailA, assignment, isCreate = true)
        engine.enqueueAssignmentSubmission(userA, emailA, AssignmentSubmissionSyncPayload("sub-b109", "asg-b109", "c-b109", "req-sub-b109", "A"))
        engine.enqueueEnrollmentAction(userA, emailA, com.example.learnhub.sync.EnrollmentSyncPayload("c-b109", userA, emailA, "REQUEST"))
        engine.enqueueLessonProgress(userA, emailA, com.example.learnhub.sync.LessonProgressSyncPayload("c-b109", "les-b109", "L1", true, fakeNowMs, fakeNowMs))
        engine.enqueueAnnouncementUpsert(userA, emailA, AnnouncementSyncPayload(0, "ann-b109", "c-b109", "Ann", "Msg"), isCreate = true)

        val run = engine.processPendingOperations(userA)
        assertEquals(11, run.failedPermanent)

        assertEquals(SyncStatus.SYNC_FAILED, db.courseSectionDao().getSectionByIdOnce("sec-b109")?.syncStatus)
        assertEquals(SyncStatus.SYNC_FAILED, db.lessonDao().getLessonByIdOnce("les-b109")?.syncStatus)
        assertEquals(SyncStatus.SYNC_FAILED, db.lessonResourceDao().getResourcesForLessonOnce("les-b109").single().syncStatus)
        assertEquals(SyncStatus.SYNC_FAILED, db.quizDao().getQuizByIdOnce("quiz-b109")?.syncStatus)
        assertEquals(SyncStatus.SYNC_FAILED, db.quizDao().getQuestionsForQuizOnce("quiz-b109").single().syncStatus)
        assertEquals(SyncStatus.SYNC_FAILED, db.quizDao().getAttemptsForUserOnce(emailA).single().syncStatus)
        assertEquals(SyncStatus.SYNC_FAILED, db.assignmentDao().getAssignmentByIdOnce("asg-b109")?.syncStatus)
        assertEquals(SyncStatus.SYNC_FAILED, db.assignmentDao().getSubmissionByIdOnce("sub-b109")?.syncStatus)
        assertEquals(SyncStatus.SYNC_FAILED, db.enrollmentDao().getEnrollmentOnce(emailA, "c-b109")?.syncStatus)
        assertEquals(SyncStatus.SYNC_FAILED, db.lessonProgressDao().getProgressByLessonUuidOnce(emailA, "c-b109", "les-b109")?.syncStatus)
        assertEquals(SyncStatus.SYNC_FAILED, db.announcementDao().getByRemoteIdOnce("ann-b109")?.syncStatus)

        // Ownership isolation: User B's submission status query must NOT alter User A's row
        db.assignmentDao().updateSubmissionSyncStatus("sub-b109", emailB, SyncStatus.SYNCED)
        assertEquals(SyncStatus.SYNC_FAILED, db.assignmentDao().getSubmissionByIdOnce("sub-b109")?.syncStatus)
        db.assignmentDao().updateSubmissionSyncStatus("sub-b109", emailA, SyncStatus.SYNCED)
        assertEquals(SyncStatus.SYNCED, db.assignmentDao().getSubmissionByIdOnce("sub-b109")?.syncStatus)

        // Transient retryable error must NOT mark entity SYNC_FAILED
        db.courseSectionDao().upsertSection(section.copy(id = "sec-retry", syncStatus = SyncStatus.PENDING_UPLOAD))
        lmsRemote.permanentFailure = IOException("transient timeout")
        engine.enqueueSectionUpsert(userA, emailA, section.copy(id = "sec-retry"), isCreate = true)
        val retryRun = engine.processPendingOperations(userA)
        assertEquals(1, retryRun.retried)
        assertEquals(SyncStatus.PENDING_UPLOAD, db.courseSectionDao().getSectionByIdOnce("sec-retry")?.syncStatus)
    }

    @Test
    fun b402_submissionSync_replacesProvisionalLocalIdWithoutDuplicate() = runBlocking {
        val course = CourseEntity(
            id = "c-b402", title = "Course B402", instructor = "A", description = "D",
            duration = "2W", category = "CS", updatedAt = fakeNowMs
        )
        val assignment = AssignmentEntity(
            id = "asg-b402", courseId = "c-b402", title = "A B402", description = "D",
            syncStatus = SyncStatus.SYNCED, updatedAt = fakeNowMs
        )
        val localSub = AssignmentSubmissionEntity(
            id = "sub-local-provisional-b402",
            assignmentId = "asg-b402",
            courseId = "c-b402",
            userEmail = emailA,
            userId = userA,
            submissionText = "My offline submission",
            status = "submitted",
            submittedAt = fakeNowMs,
            updatedAt = fakeNowMs,
            syncStatus = SyncStatus.PENDING_UPLOAD
        )
        db.courseDao().insertCourse(course)
        db.assignmentDao().upsertAssignment(assignment)
        db.assignmentDao().upsertSubmission(localSub)

        engine.enqueueAssignmentSubmission(
            userA,
            emailA,
            AssignmentSubmissionSyncPayload(
                localSubmissionId = localSub.id,
                assignmentId = assignment.id,
                courseId = course.id,
                clientRequestId = "req-b402-1",
                submissionText = localSub.submissionText
            )
        )

        val run = engine.processPendingOperations(userA)
        assertEquals(1, run.succeeded)

        // Provisional local row must be removed; server row ("sub-srv-1") must be the sole row
        assertNull(db.assignmentDao().getSubmissionByIdOnce(localSub.id))
        val synced = db.assignmentDao().getSubmissionByIdOnce("sub-srv-1")
        assertNotNull(synced)
        assertEquals(SyncStatus.SYNCED, synced?.syncStatus)
        assertEquals("My offline submission", synced?.submissionText)
        assertEquals(0, db.syncOperationDao().countRunnableForOwner(userA))
    }

    @Test
    fun b403_clearAccountScopedCachesOnSignOut_clearsPhase4CachesAndSyncedAnnouncements_preservesPendingAndQueue() = runBlocking {
        val cacheDao = db.phase4CacheDao()
        cacheDao.insertFacultyAssignments(
            listOf(
                com.example.learnhub.admin.data.FacultyCourseAssignmentCacheEntity(
                    id = "fca-1", facultyUserId = userA, facultyName = "Fac", facultyRole = "Faculty",
                    courseId = "c-1", courseTitle = "Course", courseCategory = "CS"
                )
            )
        )
        cacheDao.insertBatches(
            listOf(
                com.example.learnhub.admin.data.BatchCacheEntity(
                    id = "batch-1", name = "Batch 1", code = "B1", courseId = "c-1",
                    courseTitle = "Course", academicTerm = "2026"
                )
            )
        )
        cacheDao.insertBatchMemberships(
            listOf(
                com.example.learnhub.admin.data.BatchMembershipCacheEntity(
                    id = "bm-1", batchId = "batch-1", userId = userA, memberRole = "STUDENT"
                )
            )
        )
        cacheDao.insertCategories(
            listOf(
                com.example.learnhub.admin.data.CourseCategoryCacheEntity(
                    id = "cat-1", name = "Security"
                )
            )
        )
        cacheDao.upsertSettings(
            com.example.learnhub.admin.data.AdminSettingsCacheEntity(
                organizationName = "Test Org"
            )
        )
        cacheDao.insertAuditLogs(
            listOf(
                com.example.learnhub.admin.data.AuditLogCacheEntity(
                    id = "log-1", eventType = "TEST", status = "OK", createdAt = "2026-12-15T00:00:00Z"
                )
            )
        )
        cacheDao.insertAlerts(
            listOf(
                com.example.learnhub.admin.data.ManagementAlertCacheEntity(
                    id = "alert-1", title = "Alert", message = "Msg", alertType = "INFO",
                    severity = "LOW", createdAt = "2026-12-15T00:00:00Z"
                )
            )
        )

        db.announcementDao().insertAnnouncement(
            AnnouncementEntity(
                title = "Synced remote announcement", message = "From User A",
                remoteId = "ann-synced-b403", syncStatus = SyncStatus.SYNCED
            )
        )
        db.announcementDao().insertAnnouncement(
            AnnouncementEntity(
                title = "Pending offline announcement", message = "Unsynced draft",
                remoteId = "ann-pending-b403", syncStatus = SyncStatus.PENDING_UPLOAD
            )
        )
        engine.enqueueAnnouncementUpsert(
            userA, emailA,
            AnnouncementSyncPayload(0, "ann-pending-b403", null, "Pending offline announcement", "Unsynced draft"),
            isCreate = true
        )

        engine.clearAccountScopedCachesOnSignOut()

        assertTrue(cacheDao.getActiveFacultyAssignmentsOnce().isEmpty())
        assertTrue(cacheDao.getBatchesOnce().isEmpty())
        assertTrue(cacheDao.getBatchMembersOnce("batch-1").isEmpty())
        assertTrue(cacheDao.getCategoriesOnce().isEmpty())
        assertNull(cacheDao.getSettingsOnce())
        assertTrue(cacheDao.getAuditLogsOnce().isEmpty())
        assertTrue(cacheDao.getAlertsOnce().isEmpty())

        assertNull(db.announcementDao().getByRemoteIdOnce("ann-synced-b403"))
        assertNotNull(db.announcementDao().getByRemoteIdOnce("ann-pending-b403"))
        assertEquals(1, db.syncOperationDao().countRunnableForOwner(userA))
    }

    @Test
    fun b41_pullCourseContentPopulatesAllModulesAndSkipsUnresolvedLocalEdits() = runBlocking {
        val courseId = "course-b41-content"
        db.courseDao().upsertCloudCourses(
            listOf(
                CourseEntity(
                    id = courseId, title = "Cloud Content Course", instructor = "Staff",
                    description = "Desc", duration = "1h", category = "CS", status = "published"
                )
            )
        )
        // Seed a local pending section edit that must NOT be overwritten
        val pendingSection = CourseSectionEntity(
            id = "sec-pending-local", courseId = courseId,
            title = "Local Pending Title", sortOrder = 0, isPublished = true,
            syncStatus = SyncStatus.PENDING_UPLOAD
        )
        db.courseSectionDao().upsertSection(pendingSection)
        engine.enqueueSectionUpsert(userA, emailA, pendingSection, isCreate = false, baseUpdatedAt = 1000L)

        lmsRemote.remoteSections += listOf(
            SupabaseCourseSectionDto("sec-pending-local", courseId, "Server Stale Title", "", 0, true),
            SupabaseCourseSectionDto("sec-cloud-1", courseId, "Module 1: Setup", "Intro", 1, true)
        )
        lmsRemote.remoteLessons += listOf(
            SupabaseLessonDto("les-cloud-1", courseId, "sec-cloud-1", 1, "Lesson 1: Arch", "Desc", "text", "Body", null, "10 min", 0, true, false)
        )
        lmsRemote.remoteResources += listOf(
            SupabaseLessonResourceDto("res-cloud-1", "les-cloud-1", courseId, "Guide PDF", "link", "https://example.com/guide", null, 0)
        )
        lmsRemote.remoteQuizzes += listOf(
            SupabaseQuizDto("quiz-cloud-1", courseId, "les-cloud-1", "Quick Quiz", "Pick one", 60f, 3, true)
        )
        lmsRemote.remoteQuestions += listOf(
            SupabaseStudentQuizQuestionDto("q-cloud-1", "quiz-cloud-1", courseId, "Which DB?", "multiple_choice", 1, 0)
        )
        lmsRemote.remoteOptions += listOf(
            SupabaseStudentQuizOptionDto("opt-cloud-1", "q-cloud-1", courseId, "Room", 0),
            SupabaseStudentQuizOptionDto("opt-cloud-2", "q-cloud-1", courseId, "Flat file", 1)
        )
        lmsRemote.remoteAssignments += listOf(
            SupabaseAssignmentDto("asg-cloud-1", courseId, "les-cloud-1", "Summary", "Write summary", null, 100, true)
        )

        val ok = engine.pullCourseContent(courseId, userA)
        assertTrue(ok)

        // Unresolved local section preserved; remote section, lesson, resource, quiz, question, options, assignment synced
        assertEquals("Local Pending Title", db.courseSectionDao().getSectionByIdOnce("sec-pending-local")?.title)
        assertEquals("Module 1: Setup", db.courseSectionDao().getSectionByIdOnce("sec-cloud-1")?.title)
        assertEquals("Lesson 1: Arch", db.lessonDao().getLessonByIdOnce("les-cloud-1")?.title)
        assertEquals(1, db.lessonResourceDao().getResourcesForLessonOnce("les-cloud-1").size)
        assertEquals("Quick Quiz", db.quizDao().getQuizByIdOnce("quiz-cloud-1")?.title)
        assertEquals(1, db.quizDao().getQuestionsForQuizOnce("quiz-cloud-1").size)
        val syncedOptions = db.quizDao().getOptionsForQuestionOnce("q-cloud-1")
        assertEquals(2, syncedOptions.size)
        assertTrue(syncedOptions.all { it.isCorrect == null })
        assertEquals("Summary", db.assignmentDao().getAssignmentByIdOnce("asg-cloud-1")?.title)
    }

    private class CountingScheduler : SyncScheduler {
        var immediateCount = 0
        override fun scheduleImmediate() { immediateCount++ }
        override fun schedulePeriodic() {}
        override fun cancelAll() {}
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
        val remoteSections = mutableListOf<SupabaseCourseSectionDto>()
        val remoteLessons = mutableListOf<SupabaseLessonDto>()
        val remoteResources = mutableListOf<SupabaseLessonResourceDto>()
        val remoteQuizzes = mutableListOf<SupabaseQuizDto>()
        val remoteQuestions = mutableListOf<SupabaseStudentQuizQuestionDto>()
        val remoteOptions = mutableListOf<SupabaseStudentQuizOptionDto>()
        val remoteAssignments = mutableListOf<SupabaseAssignmentDto>()
        val replaceQuizOptionsCalls = mutableListOf<String>()
        var replaceQuizOptionsResult = true
        var throwDuplicateOnSubmission = false
        var permanentFailure: Throwable? = null

        private fun maybeFail() {
            permanentFailure?.let { throw it }
        }

        override suspend fun fetchSections(courseId: String): List<SupabaseCourseSectionDto> = remoteSections.filter { it.courseId == courseId }
        override suspend fun upsertSection(dto: com.example.learnhub.lms.SupabaseCourseSectionWriteDto): SupabaseCourseSectionDto {
            maybeFail()
            return SupabaseCourseSectionDto(dto.id, dto.courseId, dto.title, dto.description, dto.sortOrder, dto.isPublished, Instant.now().toString(), Instant.now().toString())
        }
        override suspend fun fetchLessons(courseId: String): List<SupabaseLessonDto> = remoteLessons.filter { it.courseId == courseId }
        override suspend fun upsertLesson(dto: com.example.learnhub.lms.SupabaseLessonWriteDto): SupabaseLessonDto {
            maybeFail()
            return SupabaseLessonDto(dto.id, dto.courseId, dto.sectionId, dto.legacyLessonNumber, dto.title, dto.description, dto.lessonType, dto.content, dto.mediaUrl, dto.duration, dto.sortOrder, dto.isPublished, dto.isPreview, Instant.now().toString(), Instant.now().toString())
        }
        override suspend fun fetchResources(courseId: String): List<SupabaseLessonResourceDto> = remoteResources.filter { it.courseId == courseId }
        override suspend fun upsertResource(dto: com.example.learnhub.lms.SupabaseLessonResourceWriteDto): SupabaseLessonResourceDto {
            maybeFail()
            return SupabaseLessonResourceDto(dto.id, dto.lessonId, dto.courseId, dto.title, dto.resourceType, dto.url, dto.mimeType, dto.sortOrder)
        }
        override suspend fun enrollInCourse(courseId: String): EnrollCourseRpcResult {
            maybeFail()
            return EnrollCourseRpcResult("e1", "active")
        }
        override suspend fun fetchMyEnrollments(userId: String): List<SupabaseEnrollmentDto> = emptyList()
        override suspend fun fetchMyLessonProgress(userId: String): List<SupabaseLessonProgressDto> = remoteProgress.toList()
        override suspend fun upsertLessonProgress(dto: SupabaseLessonProgressDto): SupabaseLessonProgressDto {
            maybeFail()
            return dto
        }
        override suspend fun fetchQuizzes(courseId: String): List<SupabaseQuizDto> = remoteQuizzes.filter { it.courseId == courseId }
        override suspend fun upsertQuiz(dto: com.example.learnhub.lms.SupabaseQuizWriteDto): SupabaseQuizDto {
            maybeFail()
            return SupabaseQuizDto(dto.id, dto.courseId, dto.lessonId, dto.title, dto.instructions, dto.passingPercentage, dto.maxAttempts, dto.isPublished, dto.availableFrom, dto.availableUntil, dto.createdBy, Instant.now().toString(), Instant.now().toString())
        }
        override suspend fun fetchStudentQuestions(quizId: String): List<SupabaseStudentQuizQuestionDto> = remoteQuestions.filter { it.quizId == quizId }
        override suspend fun fetchStudentOptions(quizQuestionIds: List<String>): List<SupabaseStudentQuizOptionDto> = remoteOptions.filter { it.questionId in quizQuestionIds }
        override suspend fun upsertQuizQuestion(dto: SupabaseQuizQuestionWriteDto): SupabaseStudentQuizQuestionDto {
            maybeFail()
            return SupabaseStudentQuizQuestionDto(dto.id, dto.quizId, dto.courseId, dto.questionText, dto.questionType, dto.points, dto.sortOrder)
        }
        override suspend fun replaceQuizOptions(
            questionId: String,
            quizId: String,
            courseId: String,
            options: List<SupabaseQuizOptionWriteDto>
        ): Boolean {
            maybeFail()
            replaceQuizOptionsCalls += "$questionId:$quizId:$courseId:${options.size}"
            return replaceQuizOptionsResult
        }
        override suspend fun submitQuizAttempt(quizId: String, answers: Map<String, String>): SubmitQuizAttemptRpcResult {
            maybeFail()
            return SubmitQuizAttemptRpcResult("att-srv-1", 1, 1, 0, 0, 1, 1, 100f, true, Instant.now().toString())
        }
        override suspend fun submitQuizAttemptIdempotent(quizId: String, answers: Map<String, String>, clientRequestId: String): SubmitQuizAttemptRpcResult {
            maybeFail()
            seenQuizReqIds += clientRequestId
            return SubmitQuizAttemptRpcResult("att-srv-1", 1, 1, 0, 0, 1, 1, 100f, true, Instant.now().toString())
        }
        override suspend fun fetchAssignments(courseId: String): List<SupabaseAssignmentDto> = remoteAssignments.filter { it.courseId == courseId }
        override suspend fun upsertAssignment(dto: com.example.learnhub.lms.SupabaseAssignmentWriteDto): SupabaseAssignmentDto {
            maybeFail()
            return SupabaseAssignmentDto(dto.id, dto.courseId, dto.lessonId, dto.title, dto.description, dto.dueAt, dto.maxScore, dto.isPublished, dto.createdBy, Instant.now().toString(), Instant.now().toString())
        }
        override suspend fun fetchSubmissions(assignmentId: String): List<SupabaseAssignmentSubmissionDto> = emptyList()
        override suspend fun insertSubmission(dto: SupabaseSubmissionInsertDto): SupabaseAssignmentSubmissionDto {
            maybeFail()
            if (throwDuplicateOnSubmission) {
                throw IllegalStateException("duplicate key value violates unique constraint (23505)")
            }
            return SupabaseAssignmentSubmissionDto(
                id = "sub-srv-1", assignmentId = dto.assignmentId, courseId = dto.courseId,
                userId = dto.userId, submissionText = dto.submissionText, status = dto.status,
                submittedAt = Instant.now().toString()
            )
        }
        override suspend fun gradeSubmission(submissionId: String, score: Int, feedback: String, status: String): Boolean {
            maybeFail()
            return true
        }
        override suspend fun fetchAnnouncements(limit: Long, offset: Long): List<SupabaseAnnouncementDto> = emptyList()
        override suspend fun upsertAnnouncement(dto: com.example.learnhub.lms.SupabaseAnnouncementWriteDto): SupabaseAnnouncementDto {
            maybeFail()
            return SupabaseAnnouncementDto(dto.id, dto.courseId, dto.title, dto.message, dto.targetAudience, dto.status, dto.createdBy, dto.publishedAt, Instant.now().toString(), Instant.now().toString())
        }
    }
}
