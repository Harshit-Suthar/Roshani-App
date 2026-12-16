package com.example.learnhub

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.learnhub.admin.data.FacultyCourseAssignmentCacheEntity
import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.CourseInput
import com.example.learnhub.data.CoursePhase3Input
import com.example.learnhub.data.CourseRemoteDataSource
import com.example.learnhub.data.EnrollmentEntity
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.SupabaseCourse
import com.example.learnhub.data.phase3.AssignmentEntity
import com.example.learnhub.data.phase3.AssignmentSubmissionEntity
import com.example.learnhub.data.phase3.LmsRemoteDataSource
import com.example.learnhub.lms.AnnouncementRepository
import com.example.learnhub.lms.AssignmentRepository
import com.example.learnhub.lms.EnrollCourseRpcResult
import com.example.learnhub.lms.EnrollmentStatus
import com.example.learnhub.lms.SubmissionStatus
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
import com.example.learnhub.lms.SupabaseQuizOptionWriteDto
import com.example.learnhub.lms.SupabaseQuizQuestionWriteDto
import com.example.learnhub.lms.SupabaseStudentQuizOptionDto
import com.example.learnhub.lms.SupabaseStudentQuizQuestionDto
import com.example.learnhub.lms.SupabaseSubmissionInsertDto
import com.example.learnhub.lms.SyncStatus
import com.example.learnhub.sync.AnnouncementSyncPayload
import com.example.learnhub.sync.AssignmentSubmissionSyncPayload
import com.example.learnhub.sync.InMemoryAccountScopeStore
import com.example.learnhub.sync.SyncEngine
import com.example.learnhub.sync.SyncEntityType
import com.example.learnhub.sync.SyncOpStatus
import com.example.learnhub.sync.SyncOpType
import com.example.learnhub.sync.SyncOperationEntity
import com.example.learnhub.sync.SyncSessionProvider
import com.example.learnhub.ui.lms.AssignmentsScreen
import com.example.learnhub.ui.lms.LmsAnnouncementsScreen
import com.example.learnhub.ui.theme.LearnHubTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhaseB42RemediationInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: LearnHubDatabase
    private lateinit var scopeStore: InMemoryAccountScopeStore
    private lateinit var session: TestSession
    private lateinit var engine: SyncEngine
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val userA = "aaaaaaaa-aaaa-4aaa-8aaa-111111111111"
    private val emailA = "alice@roshani.edu"
    private val userB = "bbbbbbbb-bbbb-4bbb-8bbb-222222222222"

    @Before
    fun setUp() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(ctx, LearnHubDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scopeStore = InMemoryAccountScopeStore()
        session = TestSession(userA, emailA)
        engine = SyncEngine(
            database = db,
            courseRemote = NoOpCourseRemote(),
            lmsRemote = NoOpLmsRemote(),
            sessionProvider = session,
            accountScopeStore = scopeStore,
            json = json
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    // ---- B4.1-08: Account isolation on switch & offline cold launch ----

    @Test
    fun b42_08_onUserSignedIn_differentUserClearsCachesAndSyncedAnnouncements_preservesQueueAndSameUserCache() = runBlocking {
        db.phase4CacheDao().insertFacultyAssignments(
            listOf(
                FacultyCourseAssignmentCacheEntity(
                    id = "fca-a",
                    facultyUserId = userA,
                    facultyName = "Alice",
                    facultyRole = "Faculty",
                    courseId = "c-a",
                    courseTitle = "Course A",
                    courseCategory = "CS"
                )
            )
        )
        db.announcementDao().insertAnnouncement(
            AnnouncementEntity(
                title = "User A Synced Notice",
                message = "Confidential to A",
                remoteId = "ann-a-synced",
                syncStatus = SyncStatus.SYNCED
            )
        )
        db.announcementDao().insertAnnouncement(
            AnnouncementEntity(
                title = "User A Pending Draft",
                message = "Must survive",
                remoteId = "ann-a-pending",
                syncStatus = SyncStatus.PENDING_UPLOAD
            )
        )
        engine.enqueueAnnouncementUpsert(
            userA,
            emailA,
            AnnouncementSyncPayload(0, "ann-a-pending", null, "User A Pending Draft", "Must survive"),
            isCreate = true
        )

        // First sign-in as User A records active user ID and keeps User A's own cache
        engine.onUserSignedIn(userA)
        assertEquals(1, db.phase4CacheDao().getActiveFacultyAssignmentsOnce().size)
        assertEquals(2, db.announcementDao().getAllAnnouncements().first().size)

        // Re-signing in as the same User A offline preserves their cache
        engine.onUserSignedIn(userA)
        assertEquals(1, db.phase4CacheDao().getActiveFacultyAssignmentsOnce().size)
        assertEquals(2, db.announcementDao().getAllAnnouncements().first().size)

        // Switching to User B WITHOUT explicit logout wipes server-only caches & SYNCED announcements
        engine.onUserSignedIn(userB)
        assertTrue(db.phase4CacheDao().getActiveFacultyAssignmentsOnce().isEmpty())
        val remainingAnns = db.announcementDao().getAllAnnouncements().first()
        assertEquals(1, remainingAnns.size)
        assertEquals("ann-a-pending", remainingAnns.single().remoteId)
        assertEquals(1, db.syncOperationDao().getAllForOwnerOnce(userA).size)
        assertEquals(userB, scopeStore.lastActiveUserId())
    }

    @Test
    fun b42_08_lmsAnnouncementsScreen_blankUserIdFailsClosed() {
        runBlocking {
            db.announcementDao().insertAnnouncement(
                AnnouncementEntity(
                    title = "Stale Cached Notice",
                    message = "Should not show without verified identity",
                    targetAudience = "all",
                    status = "published",
                    remoteId = "ann-stale",
                    syncStatus = SyncStatus.SYNCED
                )
            )
        }
        val repo = AnnouncementRepository(db.courseDao(), db.announcementDao(), engine)

        composeRule.setContent {
            LearnHubTheme {
                LmsAnnouncementsScreen(
                    courses = emptyList(),
                    enrolledCourseIds = emptySet(),
                    announcementRepository = repo,
                    actorRole = "Admin",
                    actorUserId = "",
                    actorEmail = "",
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithText("No announcements match your filters.").assertIsDisplayed()
        composeRule.onNodeWithText("Stale Cached Notice").assertDoesNotExist()
    }

    // ---- B4.1-07: Assignment resubmission coalescing & UI ----

    @Test
    fun b42_07_offlineResubmit_coalescesIntoSingleCreateAndSyncedResubmitCoalescesUpdates() = runBlocking {
        val op1 = engine.enqueueAssignmentSubmission(
            ownerUserId = userA,
            ownerEmail = emailA,
            payload = AssignmentSubmissionSyncPayload(
                localSubmissionId = "sub-local-1",
                assignmentId = "asg-1",
                courseId = "course-1",
                clientRequestId = "sub-local-1",
                submissionText = "v1"
            ),
            isCreate = true
        )
        val op2 = engine.enqueueAssignmentSubmission(
            ownerUserId = userA,
            ownerEmail = emailA,
            payload = AssignmentSubmissionSyncPayload(
                localSubmissionId = "sub-local-1",
                assignmentId = "asg-1",
                courseId = "course-1",
                clientRequestId = "sub-local-1",
                submissionText = "v2 offline"
            ),
            isCreate = false
        )

        assertEquals(op1.id, op2.id)
        val pendingCreates = db.syncOperationDao().getAllForOwnerOnce(userA)
        assertEquals(1, pendingCreates.size)
        assertEquals(SyncOpType.CREATE, pendingCreates.single().operationType)
        assertTrue(pendingCreates.single().payloadJson.contains("v2 offline"))

        // Already-synced submission resubmitted twice offline -> single UPDATE op
        val upd1 = engine.enqueueAssignmentSubmission(
            ownerUserId = userA,
            ownerEmail = emailA,
            payload = AssignmentSubmissionSyncPayload(
                localSubmissionId = "sub-server-1",
                assignmentId = "asg-1",
                courseId = "course-1",
                clientRequestId = "sub-server-1",
                submissionText = "update 1"
            ),
            isCreate = false
        )
        val upd2 = engine.enqueueAssignmentSubmission(
            ownerUserId = userA,
            ownerEmail = emailA,
            payload = AssignmentSubmissionSyncPayload(
                localSubmissionId = "sub-server-1",
                assignmentId = "asg-1",
                courseId = "course-1",
                clientRequestId = "sub-server-1",
                submissionText = "update 2"
            ),
            isCreate = false
        )
        assertEquals(upd1.id, upd2.id)
        val updateOps = db.syncOperationDao().getAllForOwnerOnce(userA).filter { it.entityId == "sub-server-1" }
        assertEquals(1, updateOps.size)
        assertEquals(SyncOpType.UPDATE, updateOps.single().operationType)
        assertTrue(updateOps.single().payloadJson.contains("update 2"))
    }

    @Test
    fun b42_07_assignmentsScreen_existingSubmissionShowsResubmitDialogWithPrefill() {
        val course = CourseEntity(id = "course-r", title = "Cyber 101", instructor = "Prof", description = "Intro", duration = "4w", category = "Security")
        runBlocking {
            db.courseDao().insertCourse(course)
            db.enrollmentDao().insertEnrollmentInternal(
                EnrollmentEntity(userEmail = emailA, courseId = "course-r", status = EnrollmentStatus.ACTIVE)
            )
            db.assignmentDao().upsertAssignment(
                AssignmentEntity(id = "asg-r", courseId = "course-r", title = "Final Essay", description = "Write essay", isPublished = true)
            )
            db.assignmentDao().upsertSubmission(
                AssignmentSubmissionEntity(
                    id = "sub-r",
                    assignmentId = "asg-r",
                    courseId = "course-r",
                    userEmail = emailA,
                    userId = userA,
                    submissionText = "Previous essay text",
                    status = SubmissionStatus.SUBMITTED,
                    syncStatus = SyncStatus.SYNCED
                )
            )
        }
        val repo = AssignmentRepository(db.courseDao(), db.assignmentDao(), db.enrollmentDao(), engine)

        composeRule.setContent {
            LearnHubTheme {
                AssignmentsScreen(
                    course = course,
                    assignmentRepository = repo,
                    userEmail = emailA,
                    userId = userA,
                    userRole = "Student",
                    canManage = false,
                    onBack = {}
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Resubmit").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Resubmit").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Resubmit: Final Essay").assertIsDisplayed()
        composeRule.onNodeWithText("Previous essay text").assertIsDisplayed()
        composeRule.onNodeWithText("Updating your existing submitted submission.").assertIsDisplayed()
    }

    // ---- B4.1-10: Course conflict resolution UI & SyncEngine wiring ----

    @Test
    fun b42_10_courseManagementScreen_conflictBadgeComparisonAndExplicitResolutionActions() {
        val course = CourseEntity(
            id = "course-c1",
            title = "Local Title",
            instructor = "Local Prof",
            description = "Local Desc",
            duration = "6 Weeks",
            category = "Cloud"
        )
        val serverCourse = SupabaseCourse(
            id = "course-c1",
            title = "Server Title",
            instructor = "Server Prof",
            description = "Server Desc",
            duration = "8 Weeks",
            category = "Cloud",
            status = "published"
        )
        val conflictOp = SyncOperationEntity(
            id = "op-conflict-1",
            ownerUserId = userA,
            ownerEmail = emailA,
            entityType = SyncEntityType.COURSE,
            entityId = "course-c1",
            operationType = SyncOpType.UPDATE,
            payloadJson = "{}",
            idempotencyKey = "k-c1",
            status = SyncOpStatus.CONFLICT,
            lastErrorMessage = "Server modified course while offline.",
            conflictServerJson = json.encodeToString(serverCourse)
        )

        var usedServerOp: SyncOperationEntity? = null
        var retriedLocalOp: SyncOperationEntity? = null

        composeRule.setContent {
            LearnHubTheme {
                CourseManagementScreen(
                    courses = listOf(course),
                    onAddCourse = { _, _, _, _, _ -> },
                    onUpdateCourse = { _, _, _, _, _, _ -> },
                    onArchiveCourse = {},
                    onRestoreCourse = {},
                    onBack = {},
                    courseConflicts = mapOf(course.id to conflictOp),
                    onUseServerVersion = { usedServerOp = it },
                    onRetryLocalVersion = { retriedLocalOp = it }
                )
            }
        }

        composeRule.onNodeWithText("Sync Conflict").assertIsDisplayed()
        composeRule.onNodeWithText("1 course sync conflict(s) require manual resolution before changes can finish syncing.").assertIsDisplayed()
        composeRule.onNodeWithText("Resolve Conflict").performClick()

        composeRule.onNodeWithText("Resolve Course Conflict").assertIsDisplayed()
        composeRule.onNodeWithText("Your Local Version").assertIsDisplayed()
        composeRule.onNodeWithText("Title: Local Title").assertIsDisplayed()
        composeRule.onNodeWithText("Server Version").assertIsDisplayed()
        composeRule.onNodeWithText("Title: Server Title").assertIsDisplayed()

        // Keep Unresolved must NOT trigger either resolution action
        composeRule.onNodeWithText("Keep Unresolved").performClick()
        assertEquals(null, usedServerOp)
        assertEquals(null, retriedLocalOp)

        // Explicit Use Server Version
        composeRule.onNodeWithText("Resolve Conflict").performClick()
        composeRule.onNodeWithText("Use Server Version").assertIsEnabled().performClick()
        assertEquals("op-conflict-1", usedServerOp?.id)

        // Explicit Retry My Local Version
        composeRule.onNodeWithText("Retry My Local Version").assertIsEnabled().performClick()
        assertEquals("op-conflict-1", retriedLocalOp?.id)
    }

    @Test
    fun b42_10_courseManagementScreen_malformedSnapshotDisablesUseServerSafely() {
        val course = CourseEntity(id = "course-c2", title = "Local Only", instructor = "Prof", description = "Desc", duration = "4w", category = "CS")
        val conflictOp = SyncOperationEntity(
            id = "op-conflict-bad",
            ownerUserId = userA,
            ownerEmail = emailA,
            entityType = SyncEntityType.COURSE,
            entityId = "course-c2",
            operationType = SyncOpType.UPDATE,
            payloadJson = "{}",
            idempotencyKey = "k-c2",
            status = SyncOpStatus.CONFLICT,
            conflictServerJson = "{not-valid-json"
        )

        composeRule.setContent {
            LearnHubTheme {
                CourseManagementScreen(
                    courses = listOf(course),
                    onAddCourse = { _, _, _, _, _ -> },
                    onUpdateCourse = { _, _, _, _, _, _ -> },
                    onArchiveCourse = {},
                    onRestoreCourse = {},
                    onBack = {},
                    courseConflicts = mapOf(course.id to conflictOp),
                    onUseServerVersion = {},
                    onRetryLocalVersion = {}
                )
            }
        }

        composeRule.onNodeWithText("Resolve Conflict").performClick()
        composeRule.onNodeWithText("Server snapshot unavailable. You can retry your local version to re-check against the server.").assertIsDisplayed()
        composeRule.onNodeWithText("Use Server Version").assertIsNotEnabled()
        composeRule.onNodeWithText("Retry My Local Version").assertIsEnabled()
    }

    @Test
    fun b42_10_resolveConflictUseServerAndRetryLocal_persistInRoom() = runBlocking {
        val local = CourseEntity(id = "course-e2e", title = "Local Draft", instructor = "A", description = "D", duration = "2w", category = "CS")
        db.courseDao().insertCourse(local)
        val server = SupabaseCourse(id = "course-e2e", title = "Authoritative Server", instructor = "B", description = "SD", duration = "5w", category = "CS", status = "published")
        val op = SyncOperationEntity(
            id = "op-e2e",
            ownerUserId = userA,
            ownerEmail = emailA,
            entityType = SyncEntityType.COURSE,
            entityId = "course-e2e",
            operationType = SyncOpType.UPDATE,
            payloadJson = "{}",
            idempotencyKey = "k-e2e",
            status = SyncOpStatus.CONFLICT,
            conflictServerJson = json.encodeToString(server)
        )
        db.syncOperationDao().insertIfAbsent(op)

        assertTrue(engine.resolveConflictUseServer("op-e2e", userA))
        assertEquals("Authoritative Server", db.courseDao().getCourseByIdOnce("course-e2e")?.title)
        assertEquals(SyncOpStatus.SYNCED, db.syncOperationDao().getByIdOnce("op-e2e")?.status)

        val op2 = op.copy(id = "op-e2e-2", idempotencyKey = "k-e2e-2", status = SyncOpStatus.CONFLICT)
        db.syncOperationDao().insertIfAbsent(op2)
        assertFalse(engine.resolveConflictRetryLocal("op-e2e-2", userB))
        assertTrue(engine.resolveConflictRetryLocal("op-e2e-2", userA))
        val afterRetry = db.syncOperationDao().getByIdOnce("op-e2e-2")
        assertNotNull(afterRetry)
        assertEquals(SyncOpStatus.PENDING, afterRetry?.status)
    }

    // ---- Minimal Fakes ----

    private class TestSession(var uid: String?, var email: String?) : SyncSessionProvider {
        override fun currentUserId(): String? = uid
        override fun currentUserEmail(): String? = email
        override fun isAuthenticated(): Boolean = !uid.isNullOrBlank()
    }

    private class NoOpCourseRemote : CourseRemoteDataSource {
        override suspend fun fetchRange(from: Long, to: Long): List<SupabaseCourse> = emptyList()
        override suspend fun findCoursesByTitle(title: String): List<SupabaseCourse> = emptyList()
        override suspend fun getCourseById(id: String): SupabaseCourse? = null
        override suspend fun createCourse(input: CourseInput, id: String?): SupabaseCourse = error("unused")
        override suspend fun updateCourse(id: String, input: CourseInput): SupabaseCourse? = null
        override suspend fun deleteCourse(id: String): Boolean = true
        override suspend fun upsertCoursePhase3(id: String, input: CoursePhase3Input): SupabaseCourse = error("unused")
        override suspend fun updateCoursePhase3(id: String, input: CoursePhase3Input): SupabaseCourse? = null
    }

    private class NoOpLmsRemote : LmsRemoteDataSource {
        override suspend fun fetchSections(courseId: String) = emptyList<SupabaseCourseSectionDto>()
        override suspend fun upsertSection(dto: com.example.learnhub.lms.SupabaseCourseSectionWriteDto) = error("unused")
        override suspend fun deleteSection(sectionId: String): Boolean = true
        override suspend fun fetchLessons(courseId: String) = emptyList<SupabaseLessonDto>()
        override suspend fun upsertLesson(dto: com.example.learnhub.lms.SupabaseLessonWriteDto) = error("unused")
        override suspend fun deleteLesson(lessonId: String): Boolean = true
        override suspend fun fetchResources(courseId: String) = emptyList<SupabaseLessonResourceDto>()
        override suspend fun upsertResource(dto: com.example.learnhub.lms.SupabaseLessonResourceWriteDto) = error("unused")
        override suspend fun deleteResource(resourceId: String): Boolean = true
        override suspend fun enrollInCourse(courseId: String) = EnrollCourseRpcResult("e1", "active")
        override suspend fun fetchMyEnrollments(userId: String) = emptyList<SupabaseEnrollmentDto>()
        override suspend fun fetchMyLessonProgress(userId: String) = emptyList<SupabaseLessonProgressDto>()
        override suspend fun upsertLessonProgress(dto: SupabaseLessonProgressDto) = dto
        override suspend fun fetchQuizzes(courseId: String) = emptyList<SupabaseQuizDto>()
        override suspend fun upsertQuiz(dto: com.example.learnhub.lms.SupabaseQuizWriteDto) = error("unused")
        override suspend fun fetchStudentQuestions(quizId: String) = emptyList<SupabaseStudentQuizQuestionDto>()
        override suspend fun fetchStudentOptions(quizQuestionIds: List<String>) = emptyList<SupabaseStudentQuizOptionDto>()
        override suspend fun upsertQuizQuestion(dto: SupabaseQuizQuestionWriteDto) = error("unused")
        override suspend fun deleteQuizQuestion(questionId: String): Boolean = true
        override suspend fun submitQuizAttempt(quizId: String, answers: Map<String, String>) =
            SubmitQuizAttemptRpcResult("att-1", 1, 1, 0, 0, 1, 1, 100f, true, "")
        override suspend fun fetchAssignments(courseId: String) = emptyList<SupabaseAssignmentDto>()
        override suspend fun upsertAssignment(dto: com.example.learnhub.lms.SupabaseAssignmentWriteDto) = error("unused")
        override suspend fun fetchSubmissions(assignmentId: String) = emptyList<SupabaseAssignmentSubmissionDto>()
        override suspend fun insertSubmission(dto: SupabaseSubmissionInsertDto) = error("unused")
        override suspend fun gradeSubmission(submissionId: String, score: Int, feedback: String, status: String) = true
        override suspend fun fetchAnnouncements(limit: Long, offset: Long) = emptyList<SupabaseAnnouncementDto>()
        override suspend fun upsertAnnouncement(dto: com.example.learnhub.lms.SupabaseAnnouncementWriteDto) = error("unused")
    }
}
