package com.example.learnhub

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.learnhub.data.LearnHubDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Migration12To13Test {

    private val testDbName = "migration_12_13_test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        LearnHubDatabase::class.java
    )

    @Test
    fun migrate12To13_preservesAllExistingRowsAndCreatesPhase3Tables() {
        helper.createDatabase(testDbName, 12).apply {
            execSQL(
                """
                INSERT INTO `courses` (`id`, `title`, `instructor`, `description`, `duration`, `category`, `createdAt`, `isArchived`, `archivedAt`, `syncSource`)
                VALUES ('c-v12-1', 'Existing Android Course', 'Prof. A', 'Keep intact', '6 Weeks', 'Mobile', NULL, 0, NULL, 'LEGACY_LOCAL')
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO `enrollments` (`userEmail`, `courseId`, `progress`, `enrolledAt`)
                VALUES ('student@learnhub.com', 'c-v12-1', 0.5, 1700000000000)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO `lesson_progress` (`userEmail`, `courseId`, `lessonId`, `lessonTitle`, `completed`)
                VALUES ('student@learnhub.com', 'c-v12-1', 1, 'Intro', 1)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO `announcements` (`id`, `title`, `message`, `courseId`, `courseTitle`, `date`, `isRead`)
                VALUES (1, 'Welcome', 'Hello class', 'c-v12-1', 'Existing Android Course', 1700000001000, 0)
                """.trimIndent()
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            testDbName,
            13,
            true,
            LearnHubDatabase.MIGRATION_12_13
        )

        db.query("SELECT title, status, enrollmentType FROM courses WHERE id = 'c-v12-1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Existing Android Course", c.getString(0))
            assertEquals("published", c.getString(1))
            assertEquals("open", c.getString(2))
        }

        db.query("SELECT userEmail, status, progress, syncStatus FROM enrollments WHERE courseId = 'c-v12-1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("student@learnhub.com", c.getString(0))
            assertEquals("active", c.getString(1))
            assertEquals(0.5f, c.getFloat(2), 0.0001f)
            assertEquals("SYNCED", c.getString(3))
        }

        db.query("SELECT title, targetAudience, status FROM announcements WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Welcome", c.getString(0))
            assertEquals("all", c.getString(1))
            assertEquals("published", c.getString(2))
        }

        // Verify all new Phase 3 tables exist and are queryable
        val newTables = listOf(
            "course_sections",
            "lessons",
            "lesson_resources",
            "quizzes",
            "quiz_questions",
            "quiz_options",
            "quiz_attempts",
            "quiz_answers",
            "assignments",
            "assignment_submissions"
        )
        newTables.forEach { table ->
            db.query("SELECT COUNT(*) FROM `$table`").use { c ->
                assertTrue("Expected table $table to exist", c.moveToFirst())
                assertEquals(0L, c.getLong(0))
            }
        }

        db.query("PRAGMA foreign_key_check").use { c ->
            assertFalse("Foreign key violation after v12->v13 migration", c.moveToFirst())
        }

        db.close()

        // Verify Room opens the migrated v13 database cleanly without destructive fallback and existing DAOs work
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val roomDb = Room.databaseBuilder(
            context,
            LearnHubDatabase::class.java,
            testDbName
        ).addMigrations(
            LearnHubDatabase.MIGRATION_12_13,
            LearnHubDatabase.MIGRATION_13_14,
            LearnHubDatabase.MIGRATION_14_15,
            LearnHubDatabase.MIGRATION_15_16
        ).build()

        try {
            runBlocking {
                val courses = roomDb.courseDao().getAllCourses().first()
                assertEquals(1, courses.size)
                assertEquals("Existing Android Course", courses.first().title)
                assertEquals("published", courses.first().status)

                val enrollments = roomDb.enrollmentDao()
                    .observeActiveEnrollmentsForUser("student@learnhub.com").first()
                assertEquals(1, enrollments.size)
                assertEquals("c-v12-1", enrollments.first().courseId)
                assertEquals("active", enrollments.first().status)

                val progressRows = roomDb.lessonProgressDao()
                    .getLessonProgressForUserCourseAndLessonOnce("student@learnhub.com", "c-v12-1", 1)
                assertEquals(1, progressRows.size)
                assertTrue(progressRows.first().completed)

                val announcements = roomDb.announcementDao()
                    .observeRecentPublishedAnnouncements(5).first()
                assertEquals(1, announcements.size)
                assertEquals("Welcome", announcements.first().title)
            }
        } finally {
            roomDb.close()
        }
    }
}
