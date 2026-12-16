package com.example.learnhub

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.learnhub.data.CourseCatalogue
import com.example.learnhub.data.CourseCatalogueCategory
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.EnrollmentEntity
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.LegacyCourseProgressEntity
import com.example.learnhub.data.LessonProgressEntity
import com.example.learnhub.data.QuizResultEntity
import com.example.learnhub.data.UserEntity
import com.example.learnhub.ui.theme.LearnHubTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MigrationRuntimeFixesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: LearnHubDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(
            context,
            LearnHubDatabase::class.java
        ).build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun duplicateCourseTitles_resolveAndReuseSelectedCourseUuid_andCatalogueUsesCourseIds() = runBlocking {
        val courseDao = database.courseDao()
        val enrollmentDao = database.enrollmentDao()
        val lessonProgressDao = database.lessonProgressDao()
        val quizResultDao = database.quizResultDao()

        val id1 = "course-dup-1"
        val id2 = "course-dup-2"
        val userEmail = "student@learnhub.com"

        courseDao.insertCourse(
            CourseEntity(
                id = id1,
                title = "Android Development",
                instructor = "Dr. First",
                description = "First copy",
                duration = "8 Weeks",
                category = "Mobile"
            )
        )
        courseDao.insertCourse(
            CourseEntity(
                id = id2,
                title = "Android Development",
                instructor = "Dr. Second",
                description = "Second copy",
                duration = "8 Weeks",
                category = "Mobile"
            )
        )
        enrollmentDao.insertEnrollment(
            EnrollmentEntity(
                userEmail = userEmail,
                courseId = id2,
                progress = 0.25f
            )
        )

        val userEnrollments = enrollmentDao.getEnrollmentsForUser(userEmail).first()
        val allCourses = courseDao.getAllCoursesForManagement().first()

        // Resolving without ID prefers the user's enrolled course UUID (id2)
        val resolvedId = resolveSelectedCourseId(
            course = Course(
                title = "Android Development",
                instructor = "Dr. Second"
            ),
            userEnrollments = userEnrollments,
            allCourses = allCourses
        )
        assertEquals(id2, resolvedId)

        // Passing resolvedId into resolveOrInsertCourseId reuses id2 instead of picking id1 by title
        val reusedId = resolveOrInsertCourseId(
            courseDao = courseDao,
            course = Course(
                id = resolvedId,
                title = "Android Development",
                instructor = "Dr. Second",
                description = "Second copy",
                duration = "8 Weeks",
                category = "Mobile"
            )
        )
        assertEquals(id2, reusedId)

        lessonProgressDao.markLessonCompleted(
            LessonProgressEntity(
                userEmail = userEmail,
                courseId = reusedId,
                lessonId = 1,
                lessonTitle = "Intro",
                completed = true
            )
        )
        quizResultDao.insertQuizResult(
            QuizResultEntity(
                courseId = reusedId,
                courseTitle = "Android Development",
                userEmail = userEmail,
                totalQuestions = 5,
                correctAnswers = 5,
                incorrectAnswers = 0,
                unanswered = 0,
                percentage = 100f
            )
        )

        assertTrue(lessonProgressDao.getCompletedLessonIds(userEmail, id1).first().isEmpty())
        assertEquals(listOf(1), lessonProgressDao.getCompletedLessonIds(userEmail, id2).first())
        assertTrue(quizResultDao.getResultsForCourse(id1, userEmail).first().isEmpty())
        assertEquals(1, quizResultDao.getResultsForCourse(id2, userEmail).first().size)

        // Verify CourseCatalogueScreen checks enrolledCourseIds (not course titles)
        val uiCourses = allCourses.map {
            Course(
                id = it.id,
                title = it.title,
                instructor = it.instructor,
                description = it.description,
                duration = it.duration,
                category = it.category
            )
        }
        var clickedCourse: Course? = null

        composeRule.setContent {
            LearnHubTheme {
                CourseCatalogueScreen(
                    courses = uiCourses,
                    enrolledCourseIds = setOf(id2),
                    onCourseSelected = { clickedCourse = it },
                    onBack = {}
                )
            }
        }

        // Only one of the two identically titled courses is marked Enrolled
        composeRule.onAllNodesWithContentDescription("Enrolled").assertCountEquals(1)
        composeRule.onNodeWithText("8 Weeks • Dr. Second").assertIsDisplayed().performClick()
        assertEquals(id2, clickedCourse?.id)
    }

    @Test
    fun seedSampleDataIfNeeded_seedsCatalogueCoursesAndPreservesPreexistingCourseLinks() = runBlocking {
        val prefsName = "test_seeding_${UUID.randomUUID()}"
        try {
            val courseDao = database.courseDao()
            val announcementDao = database.announcementDao()

            // Pre-existing legacy course should be preserved untouched while seeding all 65 catalogue courses
            val legacyAndroidId = "legacy-android-uuid-001"
            courseDao.insertCourse(
                CourseEntity(
                    id = legacyAndroidId,
                    title = "Android Development",
                    instructor = "John Smith",
                    description = "Existing legacy course",
                    duration = "8 Weeks",
                    category = "Mobile"
                )
            )

            val report = seedSampleDataIfNeeded(
                context = context,
                courseDao = courseDao,
                announcementDao = announcementDao,
                preferencesName = prefsName
            )

            assertEquals(CourseCatalogue.allCourses.size, report.insertedCount)
            assertEquals(0, report.conflicts.size)

            val courses = courseDao.getAllCourses().first()
            assertEquals(66, courses.size)
            assertEquals(30, courses.count { CourseCatalogueCategory.PDM.matches(it.category) })
            assertEquals(30, courses.count { CourseCatalogueCategory.AEC.matches(it.category) })
            assertEquals(5, courses.count { CourseCatalogueCategory.PRO.matches(it.category) })

            val androidCourse = courseDao.getCourseByTitleOnce("Android Development")
            assertNotNull(androidCourse)
            assertEquals(legacyAndroidId, androidCourse!!.id)

            val announcements = announcementDao.getAllAnnouncements().first()
            assertEquals(3, announcements.size)

            val byTitle = announcements.associateBy { it.title }
            assertNull(byTitle["Welcome to Roshani Technologies"]?.courseId)
            assertEquals(legacyAndroidId, byTitle["New Android Lesson Available"]?.courseId)
            assertEquals(legacyAndroidId, byTitle["Quiz Reminder"]?.courseId)
        } finally {
            context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test
    fun mixedCaseAndWhitespaceEmails_areNormalizedConsistentlyAcrossDaos() = runBlocking {
        val courseDao = database.courseDao()
        val userDao = database.userDao()
        val enrollmentDao = database.enrollmentDao()
        val lessonProgressDao = database.lessonProgressDao()
        val quizResultDao = database.quizResultDao()
        val legacyProgressDao = database.legacyCourseProgressDao()

        val courseId = "course-email-norm-1"
        courseDao.insertCourse(
            CourseEntity(
                id = courseId,
                title = "Email Normalization",
                instructor = "Prof. Norm",
                description = "Desc",
                duration = "3 Weeks",
                category = "Testing"
            )
        )

        userDao.insertUser(
            UserEntity(
                name = "Mixed User",
                email = "  Mixed.Student@LearnHub.COM  ",
                role = "Student",
                supabaseUserId = "uuid-mixed-student"
            )
        )
        val fetchedUser = userDao.getUserBySupabaseIdOnce("uuid-mixed-student")
        assertNotNull(fetchedUser)
        assertEquals("mixed.student@learnhub.com", fetchedUser!!.email)
        assertEquals("uuid-mixed-student", fetchedUser.supabaseUserId)

        enrollmentDao.insertEnrollment(
            EnrollmentEntity(
                userEmail = "  Mixed.Student@LearnHub.COM ",
                courseId = courseId,
                progress = 0.1f
            )
        )
        assertTrue(enrollmentDao.isEnrolledOnce("MIXED.STUDENT@LEARNHUB.COM", courseId))

        enrollmentDao.updateEnrollmentProgress(
            userEmail = "mixed.student@learnhub.com ",
            courseId = courseId,
            newProgress = 0.5f
        )
        val enrollments = enrollmentDao.getEnrollmentsForUser("MIXED.STUDENT@learnhub.com").first()
        assertEquals(1, enrollments.size)
        assertEquals("mixed.student@learnhub.com", enrollments.first().userEmail)
        assertEquals(0.5f, enrollments.first().progress, 0.0001f)

        // Marking the same lesson with different email casing must replace, not duplicate PK rows
        lessonProgressDao.markLessonCompleted(
            LessonProgressEntity(
                userEmail = "Mixed.Student@LearnHub.COM",
                courseId = courseId,
                lessonId = 1,
                lessonTitle = "Lesson 1",
                completed = true
            )
        )
        lessonProgressDao.markLessonCompleted(
            LessonProgressEntity(
                userEmail = "  mixed.student@learnhub.com ",
                courseId = courseId,
                lessonId = 1,
                lessonTitle = "Lesson 1 Updated",
                completed = true
            )
        )
        database.openHelper.readableDatabase.query("SELECT COUNT(*), userEmail FROM lesson_progress").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
            assertEquals("mixed.student@learnhub.com", cursor.getString(1))
        }
        assertEquals(listOf(1), lessonProgressDao.getCompletedLessonIds("MIXED.STUDENT@LEARNHUB.COM", courseId).first())

        quizResultDao.insertQuizResult(
            QuizResultEntity(
                courseId = courseId,
                courseTitle = "Email Normalization",
                userEmail = "  Mixed.Student@LearnHub.COM ",
                totalQuestions = 5,
                correctAnswers = 4,
                incorrectAnswers = 1,
                unanswered = 0,
                percentage = 80f
            )
        )
        val quizResults = quizResultDao.getResultsForCourse(courseId, "mixed.student@learnhub.com").first()
        assertEquals(1, quizResults.size)
        assertEquals("mixed.student@learnhub.com", quizResults.first().userEmail)

        legacyProgressDao.insert(
            LegacyCourseProgressEntity(
                courseId = courseId,
                sourceCourseTitle = "Email Normalization",
                legacyProgress = 0.7f
            )
        )
        val pendingId = legacyProgressDao.getByCourseId(courseId)!!.id
        legacyProgressDao.markClaimed(pendingId, "  Claimer@LearnHub.COM ")
        assertEquals("claimer@learnhub.com", legacyProgressDao.getByCourseId(courseId)?.claimedByUserEmail)
    }

    @Test
    fun preExistingMixedCaseSingleRecords_areUpdatedInPlaceWithoutDuplicates() = runBlocking {
        val courseDao = database.courseDao()
        val enrollmentDao = database.enrollmentDao()
        val lessonProgressDao = database.lessonProgressDao()

        val courseId = "course-legacy-single-1"
        courseDao.insertCourse(
            CourseEntity(
                id = courseId,
                title = "Legacy Single Case Course",
                instructor = "Prof. S",
                description = "Desc",
                duration = "4 Weeks",
                category = "Testing"
            )
        )

        val writableDb = database.openHelper.writableDatabase
        // Simulate pre-existing unnormalized rows already stored in Room
        writableDb.execSQL(
            """
            INSERT INTO `enrollments` (`userEmail`, `courseId`, `progress`, `enrolledAt`, `status`, `syncStatus`, `updatedAt`)
            VALUES ('  Legacy.Student@LearnHub.COM ', ?, 0.35, 1000, 'active', 'SYNCED', 0)
            """.trimIndent(),
            arrayOf(courseId)
        )
        writableDb.execSQL(
            """
            INSERT INTO `lesson_progress` (`userEmail`, `courseId`, `lessonId`, `lessonTitle`, `completed`, `lastAccessedAt`, `syncStatus`)
            VALUES ('  Legacy.Student@LearnHub.COM ', ?, 1, 'Legacy Lesson Title', 1, 0, 'SYNCED')
            """.trimIndent(),
            arrayOf(courseId)
        )

        // Writing with normalized/mixed-case email updates existing row instead of duplicating
        enrollmentDao.insertEnrollment(
            EnrollmentEntity(
                userEmail = "legacy.student@learnhub.com",
                courseId = courseId,
                progress = 0.0f
            )
        )
        database.openHelper.readableDatabase.query(
            "SELECT userEmail, progress FROM enrollments WHERE courseId = ?",
            arrayOf(courseId)
        ).use { cursor ->
            assertEquals(1, cursor.count)
            assertTrue(cursor.moveToFirst())
            assertEquals("legacy.student@learnhub.com", cursor.getString(0))
            assertEquals(0.35f, cursor.getFloat(1), 0.0001f)
        }

        enrollmentDao.insertEnrollment(
            EnrollmentEntity(
                userEmail = "LEGACY.STUDENT@learnhub.com",
                courseId = courseId,
                progress = 0.65f
            )
        )
        database.openHelper.readableDatabase.query(
            "SELECT userEmail, progress FROM enrollments WHERE courseId = ?",
            arrayOf(courseId)
        ).use { cursor ->
            assertEquals(1, cursor.count)
            assertTrue(cursor.moveToFirst())
            assertEquals("legacy.student@learnhub.com", cursor.getString(0))
            assertEquals(0.65f, cursor.getFloat(1), 0.0001f)
        }

        lessonProgressDao.markLessonCompleted(
            LessonProgressEntity(
                userEmail = "legacy.student@learnhub.com",
                courseId = courseId,
                lessonId = 1,
                lessonTitle = "Updated Lesson Title",
                completed = true
            )
        )
        database.openHelper.readableDatabase.query(
            "SELECT userEmail, lessonTitle, completed FROM lesson_progress WHERE courseId = ? AND lessonId = 1",
            arrayOf(courseId)
        ).use { cursor ->
            assertEquals(1, cursor.count)
            assertTrue(cursor.moveToFirst())
            assertEquals("legacy.student@learnhub.com", cursor.getString(0))
            assertEquals("Updated Lesson Title", cursor.getString(1))
            assertEquals(1, cursor.getInt(2))
        }
        assertEquals(1, lessonProgressDao.getCompletedCount("LEGACY.STUDENT@LEARNHUB.COM", courseId).first())
    }

    @Test
    fun multipleLegacyMixedCaseMatches_areHandledDeterministicallyWithoutDeletingProgress() = runBlocking {
        val courseDao = database.courseDao()
        val enrollmentDao = database.enrollmentDao()
        val lessonProgressDao = database.lessonProgressDao()

        val courseId = "course-legacy-multi-1"
        courseDao.insertCourse(
            CourseEntity(
                id = courseId,
                title = "Legacy Multi Match Course",
                instructor = "Prof. M",
                description = "Desc",
                duration = "5 Weeks",
                category = "Testing"
            )
        )

        val writableDb = database.openHelper.writableDatabase
        // Two pre-existing unnormalized enrollment rows with different progress values
        writableDb.execSQL(
            """
            INSERT INTO `enrollments` (`userEmail`, `courseId`, `progress`, `enrolledAt`, `status`, `syncStatus`, `updatedAt`)
            VALUES
                ('Legacy.Dup@LearnHub.COM', ?, 0.25, 1000, 'active', 'SYNCED', 0),
                ('  legacy.dup@learnhub.com ', ?, 0.70, 2000, 'active', 'SYNCED', 0)
            """.trimIndent(),
            arrayOf(courseId, courseId)
        )
        // Two pre-existing unnormalized lesson_progress rows for the same lessonId
        writableDb.execSQL(
            """
            INSERT INTO `lesson_progress` (`userEmail`, `courseId`, `lessonId`, `lessonTitle`, `completed`, `lastAccessedAt`, `syncStatus`)
            VALUES
                ('Legacy.Dup@LearnHub.COM', ?, 1, 'Title A', 1, 0, 'SYNCED'),
                ('  legacy.dup@learnhub.com ', ?, 1, 'Title B', 0, 0, 'SYNCED')
            """.trimIndent(),
            arrayOf(courseId, courseId)
        )

        // First write picks the deterministic highest-progress row and normalizes it without deleting the other
        enrollmentDao.insertEnrollment(
            EnrollmentEntity(
                userEmail = "legacy.dup@learnhub.com",
                courseId = courseId,
                progress = 0.10f
            )
        )
        val enrollmentRowsAfterFirst = mutableMapOf<String, Float>()
        database.openHelper.readableDatabase.query(
            "SELECT userEmail, progress FROM enrollments WHERE courseId = ?",
            arrayOf(courseId)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                enrollmentRowsAfterFirst[cursor.getString(0)] = cursor.getFloat(1)
            }
        }
        assertEquals(2, enrollmentRowsAfterFirst.size)
        assertEquals(0.70f, enrollmentRowsAfterFirst["legacy.dup@learnhub.com"]!!, 0.0001f)
        assertEquals(0.25f, enrollmentRowsAfterFirst["Legacy.Dup@LearnHub.COM"]!!, 0.0001f)

        // Subsequent write deterministically updates the normalized row and preserves both rows
        enrollmentDao.insertEnrollment(
            EnrollmentEntity(
                userEmail = "LEGACY.DUP@LEARNHUB.COM",
                courseId = courseId,
                progress = 0.85f
            )
        )
        val enrollmentRowsAfterSecond = mutableMapOf<String, Float>()
        database.openHelper.readableDatabase.query(
            "SELECT userEmail, progress FROM enrollments WHERE courseId = ?",
            arrayOf(courseId)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                enrollmentRowsAfterSecond[cursor.getString(0)] = cursor.getFloat(1)
            }
        }
        assertEquals(2, enrollmentRowsAfterSecond.size)
        assertEquals(0.85f, enrollmentRowsAfterSecond["legacy.dup@learnhub.com"]!!, 0.0001f)
        assertEquals(0.25f, enrollmentRowsAfterSecond["Legacy.Dup@LearnHub.COM"]!!, 0.0001f)

        // Lesson progress write updates deterministically without deleting either legacy row or duplicating a 3rd
        lessonProgressDao.markLessonCompleted(
            LessonProgressEntity(
                userEmail = "  LEGACY.DUP@learnhub.com ",
                courseId = courseId,
                lessonId = 1,
                lessonTitle = "Merged Title",
                completed = true
            )
        )
        val lessonRows = mutableMapOf<String, Pair<String, Int>>()
        database.openHelper.readableDatabase.query(
            "SELECT userEmail, lessonTitle, completed FROM lesson_progress WHERE courseId = ? AND lessonId = 1",
            arrayOf(courseId)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                lessonRows[cursor.getString(0)] = cursor.getString(1) to cursor.getInt(2)
            }
        }
        assertEquals(2, lessonRows.size)
        assertEquals("Merged Title" to 1, lessonRows["legacy.dup@learnhub.com"])
        assertEquals("Title B" to 0, lessonRows["  legacy.dup@learnhub.com "])
        assertEquals(listOf(1), lessonProgressDao.getCompletedLessonIds("legacy.dup@learnhub.com", courseId).first())
        assertEquals(1, lessonProgressDao.getCompletedCount("LEGACY.DUP@LEARNHUB.COM", courseId).first())
    }

    @Test
    fun catalogue_whenRoomInitiallyHasNoActiveCourses_showsLoadingOrEmpty_thenRealUuidEnrollmentStatus() {
        var coursesState by mutableStateOf<List<Course>>(emptyList())
        var isLoadingState by mutableStateOf(true)
        var enrolledIdsState by mutableStateOf<Set<String>>(emptySet())
        var clickedCourse: Course? = null

        composeRule.setContent {
            LearnHubTheme {
                CourseCatalogueScreen(
                    courses = coursesState,
                    enrolledCourseIds = enrolledIdsState,
                    isLoading = isLoadingState,
                    onCourseSelected = { clickedCourse = it },
                    onBack = {}
                )
            }
        }

        // While Room is seeding and has no active courses, show loading and never fallback sampleCourses
        composeRule.onNodeWithText("Loading courses...").assertIsDisplayed()
        composeRule.onAllNodesWithText("Advanced Engineering Drawing Technology").assertCountEquals(0)
        composeRule.onAllNodesWithContentDescription("Enrolled").assertCountEquals(0)

        // When Room has 0 active courses after initialization (e.g., all archived), show empty state
        composeRule.runOnIdle {
            isLoadingState = false
        }
        composeRule.onNodeWithText("No courses found.").assertIsDisplayed()
        composeRule.onAllNodesWithText("Advanced Engineering Drawing Technology").assertCountEquals(0)

        // Seed Room catalogue courses, enroll in the real alphabetically-first PDM UUID, and verify catalogue renders real UUIDs
        val prefsName = "test_catalogue_empty_${UUID.randomUUID()}"
        val seededCourses: List<Course>
        val firstPdmUuid: String
        try {
            runBlocking {
                val courseDao = database.courseDao()
                val announcementDao = database.announcementDao()
                val enrollmentDao = database.enrollmentDao()

                seedSampleDataIfNeeded(
                    context = context,
                    courseDao = courseDao,
                    announcementDao = announcementDao,
                    preferencesName = prefsName
                )

                val roomCourses = courseDao.getAllCourses().first()
                assertEquals(65, roomCourses.size)
                assertTrue(roomCourses.all { it.id.isNotBlank() })

                firstPdmUuid = roomCourses.first { it.title == "Advanced Engineering Drawing Technology" }.id
                enrollmentDao.insertEnrollment(
                    EnrollmentEntity(
                        userEmail = "student@learnhub.com",
                        courseId = firstPdmUuid
                    )
                )

                seededCourses = roomCourses.map { entity ->
                    Course(
                        id = entity.id,
                        title = entity.title,
                        instructor = entity.instructor,
                        description = entity.description,
                        duration = entity.duration,
                        category = entity.category
                    )
                }
            }
        } finally {
            context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        }

        composeRule.runOnIdle {
            coursesState = seededCourses
            enrolledIdsState = setOf(firstPdmUuid)
        }

        composeRule.onNodeWithText("Advanced Engineering Drawing Technology").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Enrolled").assertCountEquals(1)
        composeRule.onNodeWithText("Advanced Engineering Drawing Technology").performClick()
        assertEquals(firstPdmUuid, clickedCourse?.id)
    }
}
