package com.example.learnhub

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.LegacyCourseProgressEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Migration8To9Test {

    private val testDbName = "migration_8_9_test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        LearnHubDatabase::class.java,
    )

    @Test
    fun migrate8To9_preservesAllRecordsAndLegacyCourseProgress_linkedToCourseUuids() {
        helper.createDatabase(testDbName, 8).apply {
            execSQL(
                """
                INSERT INTO `courses` (`title`, `instructor`, `description`, `duration`, `category`, `progress`)
                VALUES ('Android Development', 'Dr. A', 'Build Android apps', '8 Weeks', 'Mobile', 0.4)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO `courses` (`title`, `instructor`, `description`, `duration`, `category`, `progress`)
                VALUES ('Kotlin Basics', 'Prof. B', 'Learn Kotlin', '4 Weeks', 'Language', 0.9)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO `courses` (`title`, `instructor`, `description`, `duration`, `category`, `progress`)
                VALUES ('SQL Fundamentals', 'Prof. C', 'Learn SQL', '3 Weeks', 'Database', 0.0)
                """.trimIndent()
            )

            execSQL(
                """
                INSERT INTO `users` (`id`, `name`, `email`, `phone`, `bio`, `role`)
                VALUES (1, 'Student One', 'student1@learnhub.com', '1234567890', 'Bio', 'Student')
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO `enrollments` (`userEmail`, `courseTitle`, `progress`, `enrolledAt`)
                VALUES ('student1@learnhub.com', 'Android Development', 0.25, 1700000000100)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO `lesson_progress` (`courseTitle`, `lessonId`, `lessonTitle`, `completed`)
                VALUES ('Android Development', 1, 'Intro', 1)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO `quiz_results` (`id`, `courseTitle`, `userEmail`, `totalQuestions`, `correctAnswers`, `incorrectAnswers`, `unanswered`, `percentage`, `attemptDate`)
                VALUES (1, 'Android Development', 'student1@learnhub.com', 5, 4, 1, 0, 80.0, 1700000000200)
                """.trimIndent()
            )

            execSQL(
                """
                INSERT INTO `announcements` (`id`, `title`, `message`, `courseTitle`, `date`, `isRead`)
                VALUES (1, 'Android Update', 'Lesson 2 live', 'Android Development', 1700000001000, 0)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO `announcements` (`id`, `title`, `message`, `courseTitle`, `date`, `isRead`)
                VALUES (2, 'Welcome', 'General notice', '', 1700000002000, 1)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO `announcements` (`id`, `title`, `message`, `courseTitle`, `date`, `isRead`)
                VALUES (3, 'Retired Course Notice', 'Old course notice', 'Removed Course', 1700000003000, 0)
                """.trimIndent()
            )

            close()
        }

        val migratedDb = helper.runMigrationsAndValidate(
            testDbName,
            9,
            true,
            LearnHubDatabase.MIGRATION_8_9
        )

        val coursesByTitle = mutableMapOf<String, MigratedCourseRow>()
        migratedDb.query(
            "SELECT id, title, instructor, description, duration, category, createdAt, isArchived, archivedAt, syncSource FROM courses"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val row = MigratedCourseRow(
                    id = cursor.getString(0),
                    title = cursor.getString(1),
                    instructor = cursor.getString(2),
                    description = cursor.getString(3),
                    duration = cursor.getString(4),
                    category = cursor.getString(5),
                    createdAt = if (cursor.isNull(6)) null else cursor.getString(6),
                    isArchived = cursor.getInt(7),
                    archivedAt = if (cursor.isNull(8)) null else cursor.getLong(8),
                    syncSource = cursor.getString(9)
                )
                coursesByTitle[row.title] = row
            }
        }

        assertEquals(3, coursesByTitle.size)
        val uuidRegex = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

        val androidCourse = coursesByTitle["Android Development"]
        val kotlinCourse = coursesByTitle["Kotlin Basics"]
        val sqlCourse = coursesByTitle["SQL Fundamentals"]
        assertNotNull(androidCourse)
        assertNotNull(kotlinCourse)
        assertNotNull(sqlCourse)
        assertTrue(uuidRegex.matches(androidCourse!!.id))
        assertTrue(uuidRegex.matches(kotlinCourse!!.id))
        assertTrue(uuidRegex.matches(sqlCourse!!.id))
        assertEquals(3, setOf(androidCourse.id, kotlinCourse.id, sqlCourse.id).size)
        assertEquals("Dr. A", androidCourse.instructor)
        assertNull(androidCourse.createdAt)
        assertEquals(0, androidCourse.isArchived)
        assertNull(androidCourse.archivedAt)
        assertEquals("LEGACY_LOCAL", androidCourse.syncSource)

        val legacyProgressByCourseId = mutableMapOf<String, MigratedLegacyProgressRow>()
        migratedDb.query(
            "SELECT courseId, sourceCourseTitle, legacyProgress, claimedByUserEmail, resolutionStatus, resolvedAt FROM legacy_course_progress"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val row = MigratedLegacyProgressRow(
                    courseId = cursor.getString(0),
                    sourceCourseTitle = cursor.getString(1),
                    legacyProgress = cursor.getFloat(2),
                    claimedByUserEmail = if (cursor.isNull(3)) null else cursor.getString(3),
                    resolutionStatus = cursor.getString(4),
                    resolvedAt = if (cursor.isNull(5)) null else cursor.getLong(5)
                )
                legacyProgressByCourseId[row.courseId] = row
            }
        }

        assertEquals(3, legacyProgressByCourseId.size)

        val androidLegacy = legacyProgressByCourseId[androidCourse.id]
        assertNotNull(androidLegacy)
        assertEquals("Android Development", androidLegacy!!.sourceCourseTitle)
        assertEquals(0.4f, androidLegacy.legacyProgress, 0.0001f)
        assertNull(androidLegacy.claimedByUserEmail)
        assertEquals("PENDING", androidLegacy.resolutionStatus)
        assertNull(androidLegacy.resolvedAt)

        val kotlinLegacy = legacyProgressByCourseId[kotlinCourse.id]
        assertNotNull(kotlinLegacy)
        assertEquals("Kotlin Basics", kotlinLegacy!!.sourceCourseTitle)
        assertEquals(0.9f, kotlinLegacy.legacyProgress, 0.0001f)
        assertNull(kotlinLegacy.claimedByUserEmail)
        assertEquals("PENDING", kotlinLegacy.resolutionStatus)
        assertNull(kotlinLegacy.resolvedAt)

        val sqlLegacy = legacyProgressByCourseId[sqlCourse.id]
        assertNotNull(sqlLegacy)
        assertEquals("SQL Fundamentals", sqlLegacy!!.sourceCourseTitle)
        assertEquals(0.0f, sqlLegacy.legacyProgress, 0.0001f)
        assertNull(sqlLegacy.claimedByUserEmail)
        assertEquals("PENDING", sqlLegacy.resolutionStatus)
        assertNull(sqlLegacy.resolvedAt)

        migratedDb.query("SELECT COUNT(*), progress FROM enrollments").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
            assertEquals(0.25f, cursor.getFloat(1), 0.0001f)
        }
        migratedDb.query("SELECT COUNT(*) FROM lesson_progress").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
        migratedDb.query("SELECT COUNT(*) FROM quiz_results").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
        migratedDb.query("SELECT COUNT(*) FROM users").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }

        val announcementsById = mutableMapOf<Int, Pair<String?, String>>()
        migratedDb.query("SELECT id, courseId, courseTitle FROM announcements ORDER BY id ASC").use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getInt(0)
                val courseId = if (cursor.isNull(1)) null else cursor.getString(1)
                val courseTitle = cursor.getString(2)
                announcementsById[id] = courseId to courseTitle
            }
        }

        assertEquals(3, announcementsById.size)
        assertEquals(androidCourse.id, announcementsById[1]?.first)
        assertEquals("Android Development", announcementsById[1]?.second)
        assertNull(announcementsById[2]?.first)
        assertEquals("", announcementsById[2]?.second)
        assertNull(announcementsById[3]?.first)
        assertEquals("Removed Course", announcementsById[3]?.second)

        migratedDb.close()
    }

    @Test
    fun courseDaoAndLegacyProgressDao_preserveUnassignedLegacyProgress_andSupportManualReconciliation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java).build()
        try {
            val courseDao = db.courseDao()
            val legacyProgressDao = db.legacyCourseProgressDao()

            val active = CourseEntity(
                id = "course-active-1",
                title = "Active Course",
                instructor = "Inst",
                description = "Desc",
                duration = "2 Weeks",
                category = "General"
            )
            val archived = CourseEntity(
                id = "course-archived-1",
                title = "Archived Course",
                instructor = "Inst",
                description = "Desc",
                duration = "3 Weeks",
                category = "General",
                isArchived = true,
                archivedAt = 1700000000000L
            )
            courseDao.insertCourse(active)
            courseDao.insertCourse(archived)

            legacyProgressDao.insert(
                LegacyCourseProgressEntity(
                    courseId = "course-active-1",
                    sourceCourseTitle = "Active Course",
                    legacyProgress = 0.4f
                )
            )
            legacyProgressDao.insert(
                LegacyCourseProgressEntity(
                    courseId = "course-archived-1",
                    sourceCourseTitle = "Archived Course",
                    legacyProgress = 0.9f
                )
            )

            val pending = legacyProgressDao.getPendingLegacyCourseProgress().first()
            assertEquals(2, pending.size)
            assertTrue(pending.all { it.claimedByUserEmail == null && it.resolutionStatus == "PENDING" })

            val byCourse = legacyProgressDao.getByCourseId("course-active-1")
            assertNotNull(byCourse)
            assertEquals(0.4f, byCourse!!.legacyProgress, 0.0001f)

            val updatedRows = legacyProgressDao.markClaimed(
                id = byCourse.id,
                userEmail = "student@learnhub.com",
                resolvedAt = 1700000009000L
            )
            assertEquals(1, updatedRows)
            assertEquals(1, legacyProgressDao.getPendingLegacyCourseProgress().first().size)

            val activeList = courseDao.getAllCourses().first()
            assertEquals(listOf("course-active-1"), activeList.map { it.id })

            val managementList = courseDao.getAllCoursesForManagement().first()
            assertEquals(2, managementList.size)

            courseDao.archiveCourse("course-active-1", 1700000005000L)
            assertTrue(courseDao.getAllCourses().first().isEmpty())

            courseDao.restoreCourse("course-archived-1")
            val restoredActiveList = courseDao.getAllCourses().first()
            assertEquals(listOf("course-archived-1"), restoredActiveList.map { it.id })
            assertFalse(restoredActiveList.first().isArchived)
            assertNull(restoredActiveList.first().archivedAt)
        } finally {
            db.close()
        }
    }

    @Test
    fun migrateEmptyDatabase8To12_andRepeatedStartupSucceeds() = runBlocking {
        val emptyDbName = "migration_empty_8_12_test.db"
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase(emptyDbName)

        try {
            helper.createDatabase(emptyDbName, 8).close()

            val migratedDb = helper.runMigrationsAndValidate(
                emptyDbName,
                12,
                true,
                LearnHubDatabase.MIGRATION_8_9,
                LearnHubDatabase.MIGRATION_9_10,
                LearnHubDatabase.MIGRATION_10_11,
                LearnHubDatabase.MIGRATION_11_12
            )
            migratedDb.query("PRAGMA foreign_key_check").use { cursor ->
                assertFalse(cursor.moveToFirst())
            }
            migratedDb.close()

            // Repeated Room database open/startup after migration
            repeat(2) {
                val roomDb = Room.databaseBuilder(
                    context,
                    LearnHubDatabase::class.java,
                    emptyDbName
                ).addMigrations(
                    LearnHubDatabase.MIGRATION_8_9,
                    LearnHubDatabase.MIGRATION_9_10,
                    LearnHubDatabase.MIGRATION_10_11,
                    LearnHubDatabase.MIGRATION_11_12,
                    LearnHubDatabase.MIGRATION_12_13,
                    LearnHubDatabase.MIGRATION_13_14,
                    LearnHubDatabase.MIGRATION_14_15,
                    LearnHubDatabase.MIGRATION_15_16
                ).build()
                try {
                    assertTrue(roomDb.courseDao().getAllCourses().first().isEmpty())
                } finally {
                    roomDb.close()
                }
            }
        } finally {
            context.deleteDatabase(emptyDbName)
        }
    }

    @Test
    fun migratePopulatedDatabase8To12_preservesZeroAndNonZeroProgressAndRepeatedStartup() = runBlocking {
        val fullChainDbName = "migration_full_8_12_test.db"
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase(fullChainDbName)

        try {
            helper.createDatabase(fullChainDbName, 8).apply {
                execSQL(
                    """
                    INSERT INTO `courses` (`title`, `instructor`, `description`, `duration`, `category`, `progress`)
                    VALUES ('Zero Progress Course', 'Inst Z', 'Desc Z', '2 Weeks', 'Gen', 0.0)
                    """.trimIndent()
                )
                execSQL(
                    """
                    INSERT INTO `courses` (`title`, `instructor`, `description`, `duration`, `category`, `progress`)
                    VALUES ('Half Progress Course', 'Inst H', 'Desc H', '4 Weeks', 'Gen', 0.5)
                    """.trimIndent()
                )
                execSQL(
                    """
                    INSERT INTO `users` (`id`, `name`, `email`, `phone`, `bio`, `role`)
                    VALUES (1, 'Learner One', 'learner1@learnhub.com', '', '', 'Student')
                    """.trimIndent()
                )
                execSQL(
                    """
                    INSERT INTO `enrollments` (`userEmail`, `courseTitle`, `progress`, `enrolledAt`)
                    VALUES ('learner1@learnhub.com', 'Half Progress Course', 0.5, 1700000000100)
                    """.trimIndent()
                )
                close()
            }

            val validated = helper.runMigrationsAndValidate(
                fullChainDbName,
                12,
                true,
                LearnHubDatabase.MIGRATION_8_9,
                LearnHubDatabase.MIGRATION_9_10,
                LearnHubDatabase.MIGRATION_10_11,
                LearnHubDatabase.MIGRATION_11_12
            )
            validated.query("PRAGMA foreign_key_check").use { cursor ->
                assertFalse(cursor.moveToFirst())
            }
            validated.close()

            repeat(2) {
                val roomDb = Room.databaseBuilder(
                    context,
                    LearnHubDatabase::class.java,
                    fullChainDbName
                ).addMigrations(
                    LearnHubDatabase.MIGRATION_8_9,
                    LearnHubDatabase.MIGRATION_9_10,
                    LearnHubDatabase.MIGRATION_10_11,
                    LearnHubDatabase.MIGRATION_11_12,
                    LearnHubDatabase.MIGRATION_12_13,
                    LearnHubDatabase.MIGRATION_13_14,
                    LearnHubDatabase.MIGRATION_14_15,
                    LearnHubDatabase.MIGRATION_15_16
                ).build()
                try {
                    val courses = roomDb.courseDao().getAllCourses().first()
                    assertEquals(2, courses.size)
                    val legacyRows = roomDb.legacyCourseProgressDao().getAllLegacyCourseProgress().first()
                    assertEquals(2, legacyRows.size)
                    assertTrue(legacyRows.all { it.claimedByUserEmail == null && it.resolutionStatus == "PENDING" })
                    val enrollments = roomDb.enrollmentDao().getEnrollmentsForUser("learner1@learnhub.com").first()
                    assertEquals(1, enrollments.size)
                    assertEquals(0.5f, enrollments.first().progress, 0.0001f)
                } finally {
                    roomDb.close()
                }
            }
        } finally {
            context.deleteDatabase(fullChainDbName)
        }
    }

    private data class MigratedCourseRow(
        val id: String,
        val title: String,
        val instructor: String,
        val description: String,
        val duration: String,
        val category: String,
        val createdAt: String?,
        val isArchived: Int,
        val archivedAt: Long?,
        val syncSource: String
    )

    private data class MigratedLegacyProgressRow(
        val courseId: String,
        val sourceCourseTitle: String,
        val legacyProgress: Float,
        val claimedByUserEmail: String?,
        val resolutionStatus: String,
        val resolvedAt: Long?
    )
}
