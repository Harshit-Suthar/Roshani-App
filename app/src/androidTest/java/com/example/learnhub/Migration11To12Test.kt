package com.example.learnhub

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.CoursePageFetcher
import com.example.learnhub.data.EnrollmentEntity
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.LegacyReconciliationRepository
import com.example.learnhub.data.LegacyUnresolvedEnrollmentEntity
import com.example.learnhub.data.LegacyUnresolvedLessonProgressEntity
import com.example.learnhub.data.LessonProgressEntity
import com.example.learnhub.data.QuizResultEntity
import com.example.learnhub.data.SupabaseCourse
import com.example.learnhub.data.SupabaseCourseRepository
import com.example.learnhub.data.UserEntity
import com.example.learnhub.ui.theme.LearnHubTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class Migration11To12Test {

    private val testDbName = "migration_11_12_test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        LearnHubDatabase::class.java
    )

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun migrate11To12_preservesAllExistingUnresolvedRecords_andAddsUuidReconciliationColumns() {
        helper.createDatabase(testDbName, 11).apply {
            execSQL(
                """
                INSERT INTO `users` (`id`, `name`, `email`, `phone`, `bio`, `role`, `supabaseUserId`)
                VALUES (1, 'Alice', 'alice@learnhub.com', '', '', 'Student', 'uuid-alice')
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO `courses` (`id`, `title`, `instructor`, `description`, `duration`, `category`, `createdAt`, `isArchived`, `archivedAt`, `syncSource`)
                VALUES ('c-1', 'Shared Course', 'Prof. A', 'Desc', '4 Weeks', 'General', NULL, 0, NULL, 'LEGACY_LOCAL')
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO `legacy_unresolved_enrollments` (`id`, `userEmail`, `sourceCourseTitle`, `sourceCourseId`, `candidateCourseIds`, `progress`, `enrolledAt`, `resolutionReason`, `resolvedCourseId`, `resolutionStatus`, `resolvedAt`)
                VALUES (10, 'legacy@learnhub.com', 'Shared Course', NULL, '["c-1"]', 0.45, 1700000000100, 'AMBIGUOUS_TITLE', NULL, 'PENDING', NULL)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO `legacy_unresolved_lesson_progress` (`id`, `sourceCourseTitle`, `sourceCourseId`, `candidateCourseIds`, `lessonId`, `lessonTitle`, `completed`, `resolutionReason`, `claimedByUserEmail`, `resolvedCourseId`, `resolutionStatus`, `resolvedAt`)
                VALUES (20, 'Shared Course', 'c-1', NULL, 2, 'Intro', 1, 'UNASSIGNED_USER', NULL, 'c-1', 'PENDING', NULL)
                """.trimIndent()
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            testDbName,
            12,
            true,
            LearnHubDatabase.MIGRATION_11_12
        )

        db.query(
            """
            SELECT id, userEmail, sourceCourseTitle, progress, resolutionReason, claimedByUserEmail, claimedBySupabaseUserId, resolvedCourseId, resolutionStatus
            FROM legacy_unresolved_enrollments WHERE id = 10
            """.trimIndent()
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("legacy@learnhub.com", cursor.getString(1))
            assertEquals("Shared Course", cursor.getString(2))
            assertEquals(0.45f, cursor.getFloat(3), 0.0001f)
            assertEquals("AMBIGUOUS_TITLE", cursor.getString(4))
            assertTrue(cursor.isNull(5))
            assertTrue(cursor.isNull(6))
            assertTrue(cursor.isNull(7))
            assertEquals("PENDING", cursor.getString(8))
        }

        db.query(
            """
            SELECT id, sourceCourseTitle, lessonId, lessonTitle, completed, resolutionReason, claimedByUserEmail, claimedBySupabaseUserId, resolvedCourseId, resolutionStatus
            FROM legacy_unresolved_lesson_progress WHERE id = 20
            """.trimIndent()
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Shared Course", cursor.getString(1))
            assertEquals(2, cursor.getInt(2))
            assertEquals("Intro", cursor.getString(3))
            assertEquals(1, cursor.getInt(4))
            assertEquals("UNASSIGNED_USER", cursor.getString(5))
            assertTrue(cursor.isNull(6))
            assertTrue(cursor.isNull(7))
            assertEquals("c-1", cursor.getString(8))
            assertEquals("PENDING", cursor.getString(9))
        }

        db.query("PRAGMA foreign_key_check").use { cursor ->
            assertFalse(cursor.moveToFirst())
        }

        db.close()
    }

    @Test
    fun paginatedCloudSync_preservesExistingRoomRecords_andHandlesPartialFailureWithoutDeletingCache() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java).build()
        try {
            val courseDao = db.courseDao()
            val enrollmentDao = db.enrollmentDao()

            // Pre-existing Room courses: 1 legacy local with an enrollment (FK RESTRICT) and 1 archived cloud course
            courseDao.insertCourse(
                CourseEntity(
                    id = "legacy-local-1",
                    title = "Legacy Local Course",
                    instructor = "Local Prof",
                    description = "Keep me",
                    duration = "6 Weeks",
                    category = "Local",
                    syncSource = "LEGACY_LOCAL"
                )
            )
            enrollmentDao.insertEnrollment(
                EnrollmentEntity(
                    userEmail = "student@learnhub.com",
                    courseId = "legacy-local-1",
                    progress = 0.7f
                )
            )
            courseDao.insertCourse(
                CourseEntity(
                    id = "cloud-archived-1",
                    title = "Old Cloud Title",
                    instructor = "Cloud Prof",
                    description = "Desc",
                    duration = "4 Weeks",
                    category = "Cloud",
                    isArchived = true,
                    archivedAt = 1700000005000L,
                    syncSource = "SUPABASE"
                )
            )

            // Partial network failure: Page 0 succeeds (2 items), Page 1 throws IOException
            val partialFailingRepo = SupabaseCourseRepository(
                pageFetcher = CoursePageFetcher { from, _ ->
                    if (from == 0L) {
                        listOf(
                            SupabaseCourse(
                                id = "cloud-archived-1",
                                title = "Updated Cloud Title",
                                instructor = "Cloud Prof",
                                description = "Updated Desc",
                                duration = "5 Weeks",
                                category = "Cloud",
                                createdAt = "2026-12-11T01:00:00Z"
                            ),
                            SupabaseCourse(
                                id = "cloud-new-1",
                                title = "Cloud Course One",
                                instructor = "Inst 1",
                                description = "Desc 1",
                                duration = "3 Weeks",
                                category = "Cloud",
                                createdAt = "2026-12-11T02:00:00Z"
                            ),
                            SupabaseCourse(
                                id = "cloud-new-2",
                                title = "Cloud Course Two",
                                instructor = "Inst 2",
                                description = "Desc 2",
                                duration = "4 Weeks",
                                category = "Cloud",
                                createdAt = "2026-12-11T03:00:00Z"
                            )
                        )
                    } else {
                        throw IOException("Connection dropped on page 1")
                    }
                }
            )

            val partialResult = partialFailingRepo.syncCoursesToRoom(courseDao, pageSize = 2)
            assertFalse(partialResult.isComplete)
            assertEquals(1, partialResult.pagesFetched)
            assertEquals(2, partialResult.syncedCoursesCount)
            assertTrue(partialResult.errorMessage!!.contains("Connection dropped"))

            // Legacy local course + enrollment preserved, archived flag preserved, page 0 new course cached
            val allAfterPartial = courseDao.getAllCoursesForManagement().first()
            assertEquals(3, allAfterPartial.size)
            assertNotNull(courseDao.getCourseByIdOnce("legacy-local-1"))
            assertEquals(1, enrollmentDao.getEnrollmentsForUser("student@learnhub.com").first().size)

            val updatedArchived = courseDao.getCourseByIdOnce("cloud-archived-1")!!
            assertEquals("Updated Cloud Title", updatedArchived.title)
            assertTrue(updatedArchived.isArchived)
            assertEquals(1700000005000L, updatedArchived.archivedAt)
            assertNotNull(courseDao.getCourseByIdOnce("cloud-new-1"))

            // Complete paginated sync across 2 pages (including overlapping ID deduplication)
            val fullRepo = SupabaseCourseRepository(
                pageFetcher = CoursePageFetcher { from, _ ->
                    when (from) {
                        0L -> listOf(
                            SupabaseCourse(id = "cloud-archived-1", title = "Updated Cloud Title", instructor = "Cloud Prof", description = "Updated Desc", duration = "5 Weeks", category = "Cloud"),
                            SupabaseCourse(id = "cloud-new-1", title = "Cloud Course One", instructor = "Inst 1", description = "Desc 1", duration = "3 Weeks", category = "Cloud"),
                            SupabaseCourse(id = "cloud-new-2", title = "Cloud Course Two", instructor = "Inst 2", description = "Desc 2", duration = "4 Weeks", category = "Cloud")
                        )
                        2L -> listOf(
                            SupabaseCourse(id = "cloud-new-1", title = "Cloud Course One Overlap", instructor = "Inst 1", description = "Desc 1", duration = "3 Weeks", category = "Cloud"),
                            SupabaseCourse(id = "cloud-new-2", title = "Cloud Course Two", instructor = "Inst 2", description = "Desc 2", duration = "4 Weeks", category = "Cloud")
                        )
                        else -> emptyList()
                    }
                }
            )

            val fullResult = fullRepo.syncCoursesToRoom(courseDao, pageSize = 2)
            assertTrue(fullResult.isComplete)
            assertEquals(2, fullResult.pagesFetched)
            assertEquals(3, fullResult.syncedCoursesCount)
            assertNull(fullResult.errorMessage)
            assertEquals(4, courseDao.getAllCoursesForManagement().first().size)
            // Overlap duplicate did not overwrite page 0's cloud-new-1
            assertEquals("Cloud Course One", courseDao.getCourseByIdOnce("cloud-new-1")!!.title)
        } finally {
            db.close()
        }
    }

    @Test
    fun reconciliationWorkflow_requiresExplicitAuthUserAndCourseUuid_preservesSourceAndHandlesDuplicates() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java).build()
        try {
            val userDao = db.userDao()
            val courseDao = db.courseDao()
            val enrollmentDao = db.enrollmentDao()
            val lessonProgressDao = db.lessonProgressDao()
            val unresolvedDao = db.legacyUnresolvedDao()
            val repo = LegacyReconciliationRepository(db)

            // Users: 1 unlinked legacy user with matching email + 2 authenticated users
            userDao.insertUser(
                UserEntity(
                    name = "Unlinked Legacy User",
                    email = "legacy@learnhub.com",
                    role = "Student",
                    supabaseUserId = null
                )
            )
            userDao.insertUser(
                UserEntity(
                    name = "Auth User A",
                    email = "auth.a@learnhub.com",
                    role = "Student",
                    supabaseUserId = "uuid-auth-a"
                )
            )
            userDao.insertUser(
                UserEntity(
                    name = "Auth User B",
                    email = "legacy@learnhub.com",
                    role = "Student",
                    supabaseUserId = "uuid-auth-b"
                )
            )

            // Courses: 2 sharing "Shared Course" + 1 unique
            courseDao.insertCourse(
                CourseEntity(id = "c-shared-1", title = "Shared Course", instructor = "P1", description = "D1", duration = "4W", category = "Gen")
            )
            courseDao.insertCourse(
                CourseEntity(id = "c-shared-2", title = "Shared Course", instructor = "P2", description = "D2", duration = "5W", category = "Gen")
            )
            courseDao.insertCourse(
                CourseEntity(id = "c-unique", title = "Unique Course", instructor = "P3", description = "D3", duration = "6W", category = "Gen")
            )

            // Pre-existing enrollment & lesson progress for duplicate-merge safety checks
            enrollmentDao.insertEnrollment(
                EnrollmentEntity(userEmail = "legacy@learnhub.com", courseId = "c-unique", progress = 0.85f, enrolledAt = 1700000000000L)
            )
            lessonProgressDao.markLessonCompleted(
                LessonProgressEntity(userEmail = "auth.a@learnhub.com", courseId = "c-shared-2", lessonId = 1, lessonTitle = "Existing", completed = true)
            )

            // Unresolved records
            unresolvedDao.insertUnresolvedEnrollment(
                LegacyUnresolvedEnrollmentEntity(
                    id = 1L,
                    userEmail = "legacy@learnhub.com",
                    sourceCourseTitle = "Shared Course",
                    candidateCourseIds = """["c-shared-1","c-shared-2"]""",
                    progress = 0.65f,
                    enrolledAt = 1700000001000L,
                    resolutionReason = "AMBIGUOUS_TITLE"
                )
            )
            unresolvedDao.insertUnresolvedEnrollment(
                LegacyUnresolvedEnrollmentEntity(
                    id = 2L,
                    userEmail = "legacy@learnhub.com",
                    sourceCourseTitle = "Unique Course",
                    progress = 0.35f,
                    enrolledAt = 1700000002000L,
                    resolutionReason = "ORPHAN_NO_COURSE"
                )
            )
            unresolvedDao.insertUnresolvedEnrollment(
                LegacyUnresolvedEnrollmentEntity(
                    id = 3L,
                    userEmail = "ghost@learnhub.com",
                    sourceCourseTitle = "Deleted Forever",
                    progress = 0.15f,
                    enrolledAt = 1700000003000L,
                    resolutionReason = "ORPHAN_NO_COURSE"
                )
            )
            unresolvedDao.insertUnresolvedLessonProgress(
                LegacyUnresolvedLessonProgressEntity(
                    id = 10L,
                    sourceCourseTitle = "Shared Course",
                    candidateCourseIds = """["c-shared-1","c-shared-2"]""",
                    lessonId = 1,
                    lessonTitle = "Shared Lesson 1",
                    completed = false,
                    resolutionReason = "AMBIGUOUS_TITLE"
                )
            )

            // Reject blank/unlinked/non-existent user or course or non-candidate ambiguous course
            val invalidCalls = listOf(
                suspend { repo.reconcileUnresolvedEnrollment(1L, "", "c-shared-1") },
                suspend { repo.reconcileUnresolvedEnrollment(1L, "missing-uuid", "c-shared-1") },
                suspend { repo.reconcileUnresolvedEnrollment(1L, "uuid-auth-a", "") },
                suspend { repo.reconcileUnresolvedEnrollment(1L, "uuid-auth-a", "missing-course") },
                suspend { repo.reconcileUnresolvedEnrollment(1L, "uuid-auth-a", "c-unique") } // not in candidateCourseIds
            )
            for (call in invalidCalls) {
                try {
                    call()
                    fail("Expected IllegalArgumentException for invalid reconciliation parameters")
                } catch (_: IllegalArgumentException) {
                    // Expected
                }
            }
            assertEquals("PENDING", unresolvedDao.getUnresolvedEnrollmentByIdOnce(1L)!!.resolutionStatus)

            // Reconcile ambiguous enrollment #1 explicitly to Auth User A + c-shared-2
            val reconciled1 = repo.reconcileUnresolvedEnrollment(
                legacyId = 1L,
                selectedUserSupabaseId = "uuid-auth-a",
                selectedCourseId = "c-shared-2",
                resolvedAt = 1700009999000L
            )
            assertEquals("auth.a@learnhub.com", reconciled1.userEmail)
            assertEquals("c-shared-2", reconciled1.courseId)
            assertEquals(0.65f, reconciled1.progress, 0.0001f)

            // Verify legacy source fields preserved & resolution metadata recorded
            val legacyAfter1 = unresolvedDao.getUnresolvedEnrollmentByIdOnce(1L)!!
            assertEquals("legacy@learnhub.com", legacyAfter1.userEmail)
            assertEquals("Shared Course", legacyAfter1.sourceCourseTitle)
            assertEquals(0.65f, legacyAfter1.progress, 0.0001f)
            assertEquals("auth.a@learnhub.com", legacyAfter1.claimedByUserEmail)
            assertEquals("uuid-auth-a", legacyAfter1.claimedBySupabaseUserId)
            assertEquals("c-shared-2", legacyAfter1.resolvedCourseId)
            assertEquals("RESOLVED", legacyAfter1.resolutionStatus)
            assertEquals(1700009999000L, legacyAfter1.resolvedAt)

            // Re-reconciling already RESOLVED record must fail
            try {
                repo.reconcileUnresolvedEnrollment(1L, "uuid-auth-a", "c-shared-1")
                fail("Expected IllegalStateException on duplicate reconciliation")
            } catch (_: IllegalStateException) {
                // Expected
            }

            // Reconcile enrollment #2 into existing higher-progress enrollment (0.85f > 0.35f) safely
            val reconciled2 = repo.reconcileUnresolvedEnrollment(
                legacyId = 2L,
                selectedUserSupabaseId = "uuid-auth-b",
                selectedCourseId = "c-unique",
                resolvedAt = 1700009999100L
            )
            assertEquals(0.85f, reconciled2.progress, 0.0001f)
            assertEquals(1, enrollmentDao.getEnrollmentsForUserAndCourseOnce("legacy@learnhub.com", "c-unique").size)

            // Discard enrollment #3
            repo.discardUnresolvedEnrollment(3L, resolvedAt = 1700009999200L)
            val legacyAfter3 = unresolvedDao.getUnresolvedEnrollmentByIdOnce(3L)!!
            assertEquals("DISCARDED", legacyAfter3.resolutionStatus)
            assertEquals(1700009999200L, legacyAfter3.resolvedAt)
            assertEquals("Deleted Forever", legacyAfter3.sourceCourseTitle)

            // Reconcile lesson progress #10 (completed=false) onto existing completed=true record preserves completed=true
            val reconciledLesson = repo.reconcileUnresolvedLessonProgress(
                legacyId = 10L,
                selectedUserSupabaseId = "uuid-auth-a",
                selectedCourseId = "c-shared-2",
                resolvedAt = 1700009999300L
            )
            assertTrue(reconciledLesson.completed)
            val legacyLessonAfter = unresolvedDao.getUnresolvedLessonProgressByIdOnce(10L)!!
            assertEquals("auth.a@learnhub.com", legacyLessonAfter.claimedByUserEmail)
            assertEquals("uuid-auth-a", legacyLessonAfter.claimedBySupabaseUserId)
            assertEquals("c-shared-2", legacyLessonAfter.resolvedCourseId)
            assertEquals("RESOLVED", legacyLessonAfter.resolutionStatus)
            assertEquals(1700009999300L, legacyLessonAfter.resolvedAt)
        } finally {
            db.close()
        }
    }

    @Test
    fun legacyReconciliationScreen_requiresExplicitUserAndCourseSelection_beforeAssignEnabled() {
        var assignedArgs: Triple<Long, String, String>? = null

        val legacyEntry = LegacyUnresolvedEnrollmentEntity(
            id = 42L,
            userEmail = "legacy@learnhub.com",
            sourceCourseTitle = "Shared Course",
            candidateCourseIds = """["c-1","c-2"]""",
            progress = 0.5f,
            enrolledAt = 1700000000000L,
            resolutionReason = "AMBIGUOUS_TITLE"
        )
        val users = listOf(
            UserEntity(id = 1, name = "Unlinked", email = "legacy@learnhub.com", supabaseUserId = null),
            UserEntity(id = 2, name = "Alice Auth", email = "alice@learnhub.com", supabaseUserId = "uuid-alice")
        )
        val courses = listOf(
            CourseEntity(id = "c-1", title = "Shared Course", instructor = "Dr. First", description = "D1", duration = "4W", category = "Gen"),
            CourseEntity(id = "c-2", title = "Shared Course", instructor = "Dr. Second", description = "D2", duration = "6W", category = "Gen")
        )

        composeRule.setContent {
            LearnHubTheme {
                LegacyReconciliationScreen(
                    unresolvedEnrollments = listOf(legacyEntry),
                    unresolvedLessonProgress = emptyList(),
                    authenticatedUsers = users,
                    courses = courses,
                    onReconcileEnrollment = { id, userUuid, courseId ->
                        assignedArgs = Triple(id, userUuid, courseId)
                    },
                    onDiscardEnrollment = {},
                    onReconcileLessonProgress = { _, _, _ -> },
                    onDiscardLessonProgress = {},
                    onBack = {}
                )
            }
        }

        // Initially Assign is disabled (no default user or course selection)
        composeRule.onNodeWithText("Assign").assertIsNotEnabled()

        // Selecting user alone keeps Assign disabled
        composeRule.onNodeWithText("Select Authenticated User").performClick()
        composeRule.onNodeWithText("Alice Auth (alice@learnhub.com)").performClick()
        composeRule.onNodeWithText("Assign").assertIsNotEnabled()

        // Selecting course enables Assign and passes explicit UUIDs
        composeRule.onNodeWithText("Select Target Course").performClick()
        composeRule.onNodeWithText("Shared Course (Dr. Second) • Candidate").performClick()
        composeRule.onNodeWithText("Assign").assertIsEnabled().performClick()

        assertEquals(Triple(42L, "uuid-alice", "c-2"), assignedArgs)
    }

    @Test
    fun emptyCloudSyncAndDuplicateBatchUpsert_preserveLocalCoursesArchiveStateAndForeignKeyDependents() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java).build()
        try {
            val courseDao = db.courseDao()
            val enrollmentDao = db.enrollmentDao()
            val lessonProgressDao = db.lessonProgressDao()
            val quizResultDao = db.quizResultDao()
            val announcementDao = db.announcementDao()

            courseDao.insertCourse(
                CourseEntity(
                    id = "cloud-1",
                    title = "Original Cloud Title",
                    instructor = "Prof. Cloud",
                    description = "Original Desc",
                    duration = "4W",
                    category = "Cloud",
                    isArchived = true,
                    archivedAt = 1700000010000L,
                    syncSource = "SUPABASE"
                )
            )
            enrollmentDao.insertEnrollment(
                EnrollmentEntity(userEmail = "s@learnhub.com", courseId = "cloud-1", progress = 0.5f)
            )
            lessonProgressDao.markLessonCompleted(
                LessonProgressEntity(
                    userEmail = "s@learnhub.com",
                    courseId = "cloud-1",
                    lessonId = 1,
                    lessonTitle = "Lesson 1",
                    completed = true
                )
            )
            quizResultDao.insertQuizResult(
                QuizResultEntity(
                    userEmail = "s@learnhub.com",
                    courseId = "cloud-1",
                    courseTitle = "Original Cloud Title",
                    totalQuestions = 10,
                    correctAnswers = 9,
                    incorrectAnswers = 1,
                    unanswered = 0,
                    percentage = 90f,
                    attemptDate = 1700000020000L
                )
            )
            announcementDao.insertAnnouncement(
                AnnouncementEntity(
                    title = "Notice",
                    message = "Check quiz",
                    courseId = "cloud-1",
                    courseTitle = "Original Cloud Title",
                    date = 1700000030000L
                )
            )

            // Empty cloud response preserves all Room courses & FK dependents
            val emptyRepo = SupabaseCourseRepository(pageFetcher = CoursePageFetcher { _, _ -> emptyList() })
            val emptyResult = emptyRepo.syncCoursesToRoom(courseDao, pageSize = 5)
            assertTrue(emptyResult.isComplete)
            assertEquals(1, emptyResult.pagesFetched)
            assertEquals(0, emptyResult.syncedCoursesCount)
            assertEquals(1, courseDao.getAllCoursesForManagement().first().size)

            // Direct duplicate-ID batch upsert keeps first record deterministically and preserves archive + FK rows
            val upserted = courseDao.upsertCloudCourses(
                listOf(
                    CourseEntity(
                        id = " cloud-1 ",
                        title = "First Cloud Update",
                        instructor = "Prof. Cloud",
                        description = "Updated Desc",
                        duration = "6W",
                        category = "Cloud",
                        syncSource = "SUPABASE"
                    ),
                    CourseEntity(
                        id = "cloud-1",
                        title = "Second Duplicate Should Be Ignored",
                        instructor = "Prof. Other",
                        description = "Ignored",
                        duration = "9W",
                        category = "Cloud",
                        syncSource = "SUPABASE"
                    )
                )
            )
            assertEquals(1, upserted)
            val updatedCourse = courseDao.getCourseByIdOnce("cloud-1")!!
            assertEquals("First Cloud Update", updatedCourse.title)
            assertTrue(updatedCourse.isArchived)
            assertEquals(1700000010000L, updatedCourse.archivedAt)
            assertEquals(1, enrollmentDao.getEnrollmentsForUser("s@learnhub.com").first().size)
            assertEquals(1, lessonProgressDao.getCompletedLessonIds("s@learnhub.com", "cloud-1").first().size)
            assertEquals(1, quizResultDao.getResultsForCourse("cloud-1", "s@learnhub.com").first().size)
            assertEquals(1, announcementDao.getAllAnnouncements().first().size)
        } finally {
            db.close()
        }
    }

    @Test
    fun reconciliation_rollsBackAtomicallyOnMidTransactionFailure_andUpgradesLowerExistingProgress() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java).build()
        try {
            val userDao = db.userDao()
            val courseDao = db.courseDao()
            val enrollmentDao = db.enrollmentDao()
            val lessonProgressDao = db.lessonProgressDao()
            val unresolvedDao = db.legacyUnresolvedDao()
            val repo = LegacyReconciliationRepository(db)

            userDao.insertUser(
                UserEntity(
                    name = "Alice",
                    email = "alice@learnhub.com",
                    role = "Student",
                    supabaseUserId = "uuid-alice"
                )
            )
            courseDao.insertCourse(
                CourseEntity(
                    id = "c-1",
                    title = "Course 1",
                    instructor = "Prof",
                    description = "Desc",
                    duration = "4W",
                    category = "Gen"
                )
            )

            unresolvedDao.insertUnresolvedEnrollment(
                LegacyUnresolvedEnrollmentEntity(
                    id = 100L,
                    userEmail = "old@learnhub.com",
                    sourceCourseTitle = "Course 1",
                    progress = 0.75f,
                    enrolledAt = 1700000000000L,
                    resolutionReason = "ORPHAN_NO_COURSE"
                )
            )
            unresolvedDao.insertUnresolvedLessonProgress(
                LegacyUnresolvedLessonProgressEntity(
                    id = 200L,
                    sourceCourseTitle = "Course 1",
                    lessonId = 3,
                    lessonTitle = "Lesson 3",
                    completed = true,
                    resolutionReason = "UNASSIGNED_USER"
                )
            )

            // Force SQLite failure AFTER destination write when updating legacy status inside withTransaction
            val sqliteDb = db.openHelper.writableDatabase
            sqliteDb.execSQL(
                """
                CREATE TEMP TRIGGER fail_enrollment_reconcile_update
                BEFORE UPDATE ON legacy_unresolved_enrollments
                BEGIN
                    SELECT RAISE(ABORT, 'Simulated mid-transaction enrollment failure');
                END;
                """.trimIndent()
            )
            sqliteDb.execSQL(
                """
                CREATE TEMP TRIGGER fail_lesson_reconcile_update
                BEFORE UPDATE ON legacy_unresolved_lesson_progress
                BEGIN
                    SELECT RAISE(ABORT, 'Simulated mid-transaction lesson failure');
                END;
                """.trimIndent()
            )

            try {
                repo.reconcileUnresolvedEnrollment(100L, "uuid-alice", "c-1")
                fail("Expected mid-transaction SQLite abort for enrollment")
            } catch (_: Exception) {
                // Expected rollback
            }
            assertTrue(enrollmentDao.getEnrollmentsForUserAndCourseOnce("alice@learnhub.com", "c-1").isEmpty())
            val rolledBackEnrollment = unresolvedDao.getUnresolvedEnrollmentByIdOnce(100L)!!
            assertEquals("PENDING", rolledBackEnrollment.resolutionStatus)
            assertNull(rolledBackEnrollment.claimedBySupabaseUserId)
            assertNull(rolledBackEnrollment.resolvedCourseId)

            try {
                repo.reconcileUnresolvedLessonProgress(200L, "uuid-alice", "c-1")
                fail("Expected mid-transaction SQLite abort for lesson progress")
            } catch (_: Exception) {
                // Expected rollback
            }
            assertTrue(lessonProgressDao.getLessonProgressForUserCourseAndLessonOnce("alice@learnhub.com", "c-1", 3).isEmpty())
            val rolledBackLesson = unresolvedDao.getUnresolvedLessonProgressByIdOnce(200L)!!
            assertEquals("PENDING", rolledBackLesson.resolutionStatus)
            assertNull(rolledBackLesson.claimedBySupabaseUserId)

            // Drop fault triggers and verify reconciliation upgrades lower existing progress & incomplete lesson
            sqliteDb.execSQL("DROP TRIGGER fail_enrollment_reconcile_update")
            sqliteDb.execSQL("DROP TRIGGER fail_lesson_reconcile_update")

            enrollmentDao.insertEnrollment(
                EnrollmentEntity(userEmail = "alice@learnhub.com", courseId = "c-1", progress = 0.2f)
            )
            lessonProgressDao.markLessonCompleted(
                LessonProgressEntity(userEmail = "alice@learnhub.com", courseId = "c-1", lessonId = 3, lessonTitle = "Lesson 3", completed = false)
            )

            val upgradedEnrollment = repo.reconcileUnresolvedEnrollment(100L, "uuid-alice", "c-1")
            assertEquals(0.75f, upgradedEnrollment.progress, 0.0001f)

            val upgradedLesson = repo.reconcileUnresolvedLessonProgress(200L, "uuid-alice", "c-1")
            assertTrue(upgradedLesson.completed)

            // Duplicate lesson progress reconciliation must also be rejected
            try {
                repo.reconcileUnresolvedLessonProgress(200L, "uuid-alice", "c-1")
                fail("Expected IllegalStateException on duplicate lesson reconciliation")
            } catch (_: IllegalStateException) {
                // Expected
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun student_doesNotSeeLegacyReconciliationOnDashboard() {
        composeRule.setContent {
            LearnHubTheme {
                DashboardScreen(userRole = "Student", pendingLegacyCount = 2)
            }
        }
        composeRule.onNodeWithText("Legacy Reconciliation (2 pending)").assertDoesNotExist()
        composeRule.onNodeWithText("Legacy Reconciliation").assertDoesNotExist()
    }

    @Test
    fun student_cannotAccessLegacyReconciliation_viaNavigationRoute() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val studentDb = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java).build()
        try {
            runBlocking {
                studentDb.userDao().insertUser(
                    UserEntity(
                        name = "Student User",
                        email = "student@learnhub.com",
                        role = "Student",
                        supabaseUserId = "uuid-student-only"
                    )
                )
            }
            composeRule.setContent {
                LearnHubTheme {
                    LearnHubApp(
                        initialScreen = "legacyReconciliation",
                        initialUserEmail = "student@learnhub.com",
                        initialSupabaseUserId = "uuid-student-only",
                        requestNotificationPermission = false,
                        databaseOverride = studentDb,
                        syncCloudOnLaunch = false
                    )
                }
            }
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithText("My Dashboard").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("My Dashboard").assertIsDisplayed()
            composeRule.onNodeWithText("Legacy Reconciliation").assertDoesNotExist()
        } finally {
            studentDb.close()
        }
    }

    @Test
    fun instructor_cannotAccessLegacyReconciliation_viaNavigationRoute() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val instructorDb = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java).build()
        try {
            runBlocking {
                instructorDb.userDao().insertUser(
                    UserEntity(
                        name = "Instructor User",
                        email = "instructor@learnhub.com",
                        role = "Instructor",
                        supabaseUserId = "uuid-instructor-only"
                    )
                )
            }
            composeRule.setContent {
                LearnHubTheme {
                    LearnHubApp(
                        initialScreen = "legacyReconciliation",
                        initialUserEmail = "instructor@learnhub.com",
                        initialSupabaseUserId = "uuid-instructor-only",
                        requestNotificationPermission = false,
                        databaseOverride = instructorDb,
                        syncCloudOnLaunch = false
                    )
                }
            }
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithText("My Dashboard").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("My Dashboard").assertIsDisplayed()
            composeRule.onNodeWithText("Legacy Reconciliation").assertDoesNotExist()
        } finally {
            instructorDb.close()
        }
    }

    @Test
    fun admin_canAccessLegacyReconciliation_viaNavigationRoute() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val adminDb = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java).build()
        try {
            runBlocking {
                adminDb.userDao().insertUser(
                    UserEntity(
                        name = "Admin User",
                        email = "admin@learnhub.com",
                        role = "Admin",
                        supabaseUserId = "uuid-admin-only"
                    )
                )
            }
            composeRule.setContent {
                LearnHubTheme {
                    LearnHubApp(
                        initialScreen = "legacyReconciliation",
                        initialUserEmail = "admin@learnhub.com",
                        initialSupabaseUserId = "uuid-admin-only",
                        requestNotificationPermission = false,
                        databaseOverride = adminDb,
                        syncCloudOnLaunch = false
                    )
                }
            }
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithText("Legacy Reconciliation").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Legacy Reconciliation").assertIsDisplayed()
            // Allow background AdminWorkspaceViewModel local Room fallback queries to settle before closing DB.
            composeRule.waitForIdle()
            Thread.sleep(500)
        } finally {
            adminDb.close()
        }
    }
}
