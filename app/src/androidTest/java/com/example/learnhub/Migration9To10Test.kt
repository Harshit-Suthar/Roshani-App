package com.example.learnhub

import android.database.sqlite.SQLiteConstraintException
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.learnhub.data.LearnHubDatabase
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Migration9To10Test {

    private val testDbName = "migration_9_10_test.db"
    private val e2eDbName = "migration_8_9_10_e2e_test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        LearnHubDatabase::class.java
    )

    @Test
    fun migrate9To10_handlesDuplicateTitlesUnmatchedTitlesNonZeroProgressAndForeignKeys() {
        helper.createDatabase(testDbName, 9).apply {
            // Courses: 1 unique, 2 sharing the same title, 1 unused, 1 for SET NULL check
            execSQL(
                """
                INSERT INTO `courses` (`id`, `title`, `instructor`, `description`, `duration`, `category`, `createdAt`, `isArchived`, `archivedAt`, `syncSource`)
                VALUES
                    ('c-android', 'Android Development', 'Dr. A', 'Build Android apps', '8 Weeks', 'Mobile', NULL, 0, NULL, 'LEGACY_LOCAL'),
                    ('c-shared-1', 'Shared Course', 'Prof. B1', 'First shared course', '4 Weeks', 'General', NULL, 0, NULL, 'LEGACY_LOCAL'),
                    ('c-shared-2', 'Shared Course', 'Prof. B2', 'Second shared course', '5 Weeks', 'General', NULL, 0, NULL, 'LEGACY_LOCAL'),
                    ('c-unused', 'Unused Course', 'Prof. U', 'No dependents', '2 Weeks', 'Misc', NULL, 0, NULL, 'LEGACY_LOCAL'),
                    ('c-ann-only', 'Announcement Only Course', 'Prof. N', 'Only announcement ref', '3 Weeks', 'Misc', NULL, 0, NULL, 'LEGACY_LOCAL')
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
                INSERT INTO `legacy_course_progress` (`id`, `courseId`, `sourceCourseTitle`, `legacyProgress`, `claimedByUserEmail`, `resolutionStatus`, `resolvedAt`)
                VALUES
                    (1, 'c-android', 'Android Development', 0.4, NULL, 'PENDING', NULL),
                    (2, 'c-shared-1', 'Shared Course', 0.9, NULL, 'PENDING', NULL)
                """.trimIndent()
            )

            // Enrollments: 2 unique non-zero, 1 duplicate title, 1 orphan
            execSQL(
                """
                INSERT INTO `enrollments` (`userEmail`, `courseTitle`, `progress`, `enrolledAt`)
                VALUES
                    ('student1@learnhub.com', 'Android Development', 0.4, 1700000000100),
                    ('student2@learnhub.com', 'Android Development', 0.75, 1700000000150),
                    ('student1@learnhub.com', 'Shared Course', 0.6, 1700000000200),
                    ('student1@learnhub.com', 'Deleted Course', 0.25, 1700000000300)
                """.trimIndent()
            )

            // Lesson progress: unique, duplicate title, unmatched
            execSQL(
                """
                INSERT INTO `lesson_progress` (`courseTitle`, `lessonId`, `lessonTitle`, `completed`)
                VALUES
                    ('Android Development', 1, 'Intro', 1),
                    ('Shared Course', 2, 'Shared Lesson', 1),
                    ('Deleted Course', 3, 'Orphan Lesson', 0)
                """.trimIndent()
            )

            // Quiz results with explicit IDs: unique, duplicate title, unmatched
            execSQL(
                """
                INSERT INTO `quiz_results` (`id`, `courseTitle`, `userEmail`, `totalQuestions`, `correctAnswers`, `incorrectAnswers`, `unanswered`, `percentage`, `attemptDate`)
                VALUES
                    (10, 'Android Development', 'student1@learnhub.com', 5, 4, 1, 0, 80.0, 1700000001100),
                    (20, 'Shared Course', 'student1@learnhub.com', 5, 3, 2, 0, 60.0, 1700000001200),
                    (30, 'Deleted Course', 'student1@learnhub.com', 5, 2, 3, 0, 40.0, 1700000001300)
                """.trimIndent()
            )

            // Announcements: pre-linked, unlinked unique, duplicate title, stale deleted id, general
            execSQL(
                """
                INSERT INTO `announcements` (`id`, `title`, `message`, `courseId`, `courseTitle`, `date`, `isRead`)
                VALUES
                    (1, 'Linked Notice', 'Msg 1', 'c-android', 'Android Development', 1700000002100, 0),
                    (2, 'Title-Only Notice', 'Msg 2', NULL, 'Android Development', 1700000002200, 1),
                    (3, 'Ambiguous Notice', 'Msg 3', NULL, 'Shared Course', 1700000002300, 0),
                    (4, 'Stale ID Notice', 'Msg 4', 'stale-deleted-id', 'Deleted Course', 1700000002400, 0),
                    (5, 'General Notice', 'Msg 5', NULL, '', 1700000002500, 1),
                    (6, 'Ann Only Notice', 'Msg 6', 'c-ann-only', 'Announcement Only Course', 1700000002600, 0)
                """.trimIndent()
            )

            close()
        }

        val db = helper.runMigrationsAndValidate(
            testDbName,
            10,
            true,
            LearnHubDatabase.MIGRATION_9_10
        )

        // Verify courses, users, legacy_course_progress counts preserved
        assertEquals(5, queryInt(db, "SELECT COUNT(*) FROM courses"))
        assertEquals(1, queryInt(db, "SELECT COUNT(*) FROM users"))
        assertEquals(2, queryInt(db, "SELECT COUNT(*) FROM legacy_course_progress"))

        // Verify migrated enrollments (2 unique)
        val migratedEnrollments = mutableMapOf<String, Pair<String, Float>>()
        db.query("SELECT userEmail, courseId, progress, enrolledAt FROM enrollments").use { cursor ->
            while (cursor.moveToNext()) {
                val email = cursor.getString(0)
                val courseId = cursor.getString(1)
                val progress = cursor.getFloat(2)
                migratedEnrollments[email] = courseId to progress
            }
        }
        assertEquals(2, migratedEnrollments.size)
        assertEquals("c-android", migratedEnrollments["student1@learnhub.com"]?.first)
        assertEquals(0.4f, migratedEnrollments["student1@learnhub.com"]!!.second, 0.0001f)
        assertEquals("c-android", migratedEnrollments["student2@learnhub.com"]?.first)
        assertEquals(0.75f, migratedEnrollments["student2@learnhub.com"]!!.second, 0.0001f)

        // Verify unresolved enrollments (1 duplicate, 1 orphan)
        val unresolvedEnrollments = mutableMapOf<String, UnresolvedEnrollmentRow>()
        db.query(
            """
            SELECT sourceCourseTitle, userEmail, sourceCourseId, candidateCourseIds, progress, enrolledAt, resolutionReason, resolvedCourseId, resolutionStatus
            FROM legacy_unresolved_enrollments
            """.trimIndent()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val row = UnresolvedEnrollmentRow(
                    sourceCourseTitle = cursor.getString(0),
                    userEmail = cursor.getString(1),
                    sourceCourseId = if (cursor.isNull(2)) null else cursor.getString(2),
                    candidateCourseIds = if (cursor.isNull(3)) null else cursor.getString(3),
                    progress = cursor.getFloat(4),
                    enrolledAt = cursor.getLong(5),
                    resolutionReason = cursor.getString(6),
                    resolvedCourseId = if (cursor.isNull(7)) null else cursor.getString(7),
                    resolutionStatus = cursor.getString(8)
                )
                unresolvedEnrollments[row.sourceCourseTitle] = row
            }
        }
        assertEquals(2, unresolvedEnrollments.size)

        val sharedEnrollment = unresolvedEnrollments["Shared Course"]
        assertNotNull(sharedEnrollment)
        assertEquals("AMBIGUOUS_TITLE", sharedEnrollment!!.resolutionReason)
        assertEquals(0.6f, sharedEnrollment.progress, 0.0001f)
        assertNull(sharedEnrollment.sourceCourseId)
        assertNull(sharedEnrollment.resolvedCourseId)
        assertEquals("PENDING", sharedEnrollment.resolutionStatus)
        val enrollmentCandidates = parseJsonStringSet(sharedEnrollment.candidateCourseIds)
        assertEquals(setOf("c-shared-1", "c-shared-2"), enrollmentCandidates)

        val orphanEnrollment = unresolvedEnrollments["Deleted Course"]
        assertNotNull(orphanEnrollment)
        assertEquals("ORPHAN_NO_COURSE", orphanEnrollment!!.resolutionReason)
        assertEquals(0.25f, orphanEnrollment.progress, 0.0001f)
        assertNull(orphanEnrollment.candidateCourseIds)
        assertEquals("PENDING", orphanEnrollment.resolutionStatus)

        // Verify lesson_progress is empty (unassigned legacy rows must NOT be assigned to any user)
        assertEquals(0, queryInt(db, "SELECT COUNT(*) FROM lesson_progress"))

        // Verify all 3 v9 lesson_progress rows preserved in legacy_unresolved_lesson_progress
        val unresolvedLessons = mutableMapOf<Int, UnresolvedLessonRow>()
        db.query(
            """
            SELECT lessonId, sourceCourseTitle, sourceCourseId, candidateCourseIds, lessonTitle, completed, resolutionReason, claimedByUserEmail, resolvedCourseId, resolutionStatus
            FROM legacy_unresolved_lesson_progress
            """.trimIndent()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val row = UnresolvedLessonRow(
                    lessonId = cursor.getInt(0),
                    sourceCourseTitle = cursor.getString(1),
                    sourceCourseId = if (cursor.isNull(2)) null else cursor.getString(2),
                    candidateCourseIds = if (cursor.isNull(3)) null else cursor.getString(3),
                    lessonTitle = cursor.getString(4),
                    completed = cursor.getInt(5),
                    resolutionReason = cursor.getString(6),
                    claimedByUserEmail = if (cursor.isNull(7)) null else cursor.getString(7),
                    resolvedCourseId = if (cursor.isNull(8)) null else cursor.getString(8),
                    resolutionStatus = cursor.getString(9)
                )
                unresolvedLessons[row.lessonId] = row
            }
        }
        assertEquals(3, unresolvedLessons.size)

        val lesson1 = unresolvedLessons[1]!!
        assertEquals("UNASSIGNED_USER", lesson1.resolutionReason)
        assertEquals("c-android", lesson1.sourceCourseId)
        assertEquals("c-android", lesson1.resolvedCourseId)
        assertNull(lesson1.claimedByUserEmail)
        assertEquals(1, lesson1.completed)
        assertEquals("PENDING", lesson1.resolutionStatus)

        val lesson2 = unresolvedLessons[2]!!
        assertEquals("AMBIGUOUS_TITLE", lesson2.resolutionReason)
        assertNull(lesson2.sourceCourseId)
        assertNull(lesson2.resolvedCourseId)
        assertNull(lesson2.claimedByUserEmail)
        assertEquals(setOf("c-shared-1", "c-shared-2"), parseJsonStringSet(lesson2.candidateCourseIds))

        val lesson3 = unresolvedLessons[3]!!
        assertEquals("ORPHAN_NO_COURSE", lesson3.resolutionReason)
        assertNull(lesson3.sourceCourseId)
        assertNull(lesson3.candidateCourseIds)
        assertNull(lesson3.claimedByUserEmail)
        assertEquals(0, lesson3.completed)

        // Verify all 3 quiz_results preserved with original IDs and historical courseTitle
        val quizRows = mutableMapOf<Int, Pair<String?, String>>()
        db.query("SELECT id, courseId, courseTitle FROM quiz_results").use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getInt(0)
                val courseId = if (cursor.isNull(1)) null else cursor.getString(1)
                val title = cursor.getString(2)
                quizRows[id] = courseId to title
            }
        }
        assertEquals(3, quizRows.size)
        assertEquals("c-android" to "Android Development", quizRows[10])
        assertEquals(null to "Shared Course", quizRows[20])
        assertEquals(null to "Deleted Course", quizRows[30])

        // Verify all 6 announcements preserved with original IDs and historical courseTitle
        val announcementRows = mutableMapOf<Int, Pair<String?, String>>()
        db.query("SELECT id, courseId, courseTitle FROM announcements").use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getInt(0)
                val courseId = if (cursor.isNull(1)) null else cursor.getString(1)
                val title = cursor.getString(2)
                announcementRows[id] = courseId to title
            }
        }
        assertEquals(6, announcementRows.size)
        assertEquals("c-android" to "Android Development", announcementRows[1])
        assertEquals("c-android" to "Android Development", announcementRows[2])
        assertEquals(null to "Shared Course", announcementRows[3])
        assertEquals(null to "Deleted Course", announcementRows[4])
        assertEquals(null to "", announcementRows[5])
        assertEquals("c-ann-only" to "Announcement Only Course", announcementRows[6])

        // Verify PRAGMA foreign_key_check is clean
        db.query("PRAGMA foreign_key_check").use { cursor ->
            assertFalse(cursor.moveToFirst())
        }

        // Verify FK enforcement at runtime
        db.execSQL("PRAGMA foreign_keys = ON")

        // ON DELETE RESTRICT rejects deleting course with enrollments/quiz_results
        try {
            db.execSQL("DELETE FROM courses WHERE id = 'c-android'")
            fail("Expected SQLiteConstraintException when deleting course referenced by enrollments/quiz_results")
        } catch (_: SQLiteConstraintException) {
            // Expected
        }

        // ON DELETE SET NULL clears announcement.courseId while keeping historical announcement row
        db.execSQL("DELETE FROM courses WHERE id = 'c-ann-only'")
        db.query("SELECT courseId, courseTitle FROM announcements WHERE id = 6").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertTrue(cursor.isNull(0))
            assertEquals("Announcement Only Course", cursor.getString(1))
        }

        // Unreferenced course deletes cleanly
        db.execSQL("DELETE FROM courses WHERE id = 'c-unused'")
        assertEquals(3, queryInt(db, "SELECT COUNT(*) FROM courses"))

        db.close()
    }

    @Test
    fun migrate8To9To10_endToEnd_preservesAllDataAndEnforcesForeignKeys() {
        helper.createDatabase(e2eDbName, 8).apply {
            execSQL(
                """
                INSERT INTO `courses` (`title`, `instructor`, `description`, `duration`, `category`, `progress`)
                VALUES
                    ('Android Development', 'Dr. A', 'Build Android apps', '8 Weeks', 'Mobile', 0.4),
                    ('Kotlin Basics', 'Prof. B', 'Learn Kotlin', '4 Weeks', 'Language', 0.9)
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
                VALUES ('student1@learnhub.com', 'Android Development', 0.55, 1700000000100)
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
                VALUES (7, 'Android Development', 'student1@learnhub.com', 5, 5, 0, 0, 100.0, 1700000000200)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO `announcements` (`id`, `title`, `message`, `courseTitle`, `date`, `isRead`)
                VALUES
                    (11, 'Android Update', 'Msg 11', 'Android Development', 1700000001000, 0),
                    (12, 'Old Course Notice', 'Msg 12', 'Removed Course', 1700000002000, 1)
                """.trimIndent()
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            e2eDbName,
            10,
            true,
            LearnHubDatabase.MIGRATION_8_9,
            LearnHubDatabase.MIGRATION_9_10
        )

        assertEquals(2, queryInt(db, "SELECT COUNT(*) FROM courses"))
        assertEquals(2, queryInt(db, "SELECT COUNT(*) FROM legacy_course_progress"))
        assertEquals(1, queryInt(db, "SELECT COUNT(*) FROM users"))
        assertEquals(1, queryInt(db, "SELECT COUNT(*) FROM enrollments"))
        assertEquals(0, queryInt(db, "SELECT COUNT(*) FROM legacy_unresolved_enrollments"))
        assertEquals(0, queryInt(db, "SELECT COUNT(*) FROM lesson_progress"))
        assertEquals(1, queryInt(db, "SELECT COUNT(*) FROM legacy_unresolved_lesson_progress"))
        assertEquals(1, queryInt(db, "SELECT COUNT(*) FROM quiz_results"))
        assertEquals(2, queryInt(db, "SELECT COUNT(*) FROM announcements"))

        var androidCourseId: String? = null
        db.query("SELECT id FROM courses WHERE title = 'Android Development'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            androidCourseId = cursor.getString(0)
        }
        assertNotNull(androidCourseId)

        db.query("SELECT courseId, progress FROM enrollments WHERE userEmail = 'student1@learnhub.com'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(androidCourseId, cursor.getString(0))
            assertEquals(0.55f, cursor.getFloat(1), 0.0001f)
        }

        db.query("SELECT id, courseId, courseTitle FROM quiz_results WHERE id = 7").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(androidCourseId, cursor.getString(1))
            assertEquals("Android Development", cursor.getString(2))
        }

        db.query("SELECT sourceCourseId, claimedByUserEmail, resolutionReason FROM legacy_unresolved_lesson_progress").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(androidCourseId, cursor.getString(0))
            assertTrue(cursor.isNull(1))
            assertEquals("UNASSIGNED_USER", cursor.getString(2))
        }

        db.query("SELECT courseId, courseTitle FROM announcements WHERE id = 11").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(androidCourseId, cursor.getString(0))
            assertEquals("Android Development", cursor.getString(1))
        }

        db.query("SELECT courseId, courseTitle FROM announcements WHERE id = 12").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertTrue(cursor.isNull(0))
            assertEquals("Removed Course", cursor.getString(1))
        }

        db.query("PRAGMA foreign_key_check").use { cursor ->
            assertFalse(cursor.moveToFirst())
        }

        db.close()
    }

    @Test
    fun migrate9To10_doesNotReassignStaleAnnouncementCourseId_andEscapesCandidateIdsJson() {
        val edgeDbName = "migration_9_10_edge_test.db"
        val escapedId1 = """course\with"quote-1"""
        val escapedId2 = """course\with"quote-2"""

        helper.createDatabase(edgeDbName, 9).apply {
            execSQL(
                """
                INSERT INTO `courses` (`id`, `title`, `instructor`, `description`, `duration`, `category`, `createdAt`, `isArchived`, `archivedAt`, `syncSource`)
                VALUES
                    ('c-current-android', 'Android Development', 'Dr. Current', 'Current Android course', '8 Weeks', 'Mobile', NULL, 0, NULL, 'LEGACY_LOCAL'),
                    (?, 'Escaped JSON Course', 'Prof. E1', 'Desc 1', '4 Weeks', 'Misc', NULL, 0, NULL, 'LEGACY_LOCAL'),
                    (?, 'Escaped JSON Course', 'Prof. E2', 'Desc 2', '4 Weeks', 'Misc', NULL, 0, NULL, 'LEGACY_LOCAL')
                """.trimIndent(),
                arrayOf(escapedId1, escapedId2)
            )

            execSQL(
                """
                INSERT INTO `enrollments` (`userEmail`, `courseTitle`, `progress`, `enrolledAt`)
                VALUES ('student1@learnhub.com', 'Escaped JSON Course', 0.35, 1700000000100)
                """.trimIndent()
            )

            execSQL(
                """
                INSERT INTO `lesson_progress` (`courseTitle`, `lessonId`, `lessonTitle`, `completed`)
                VALUES ('Escaped JSON Course', 1, 'Escaped Lesson', 1)
                """.trimIndent()
            )

            // Announcement 101 has a stale non-null courseId whose courseTitle matches c-current-android
            // Announcement 102 has a null courseId whose courseTitle matches c-current-android
            execSQL(
                """
                INSERT INTO `announcements` (`id`, `title`, `message`, `courseId`, `courseTitle`, `date`, `isRead`)
                VALUES
                    (101, 'Stale Non-Null Notice', 'Should remain null', 'stale-deleted-android-id', 'Android Development', 1700000003100, 0),
                    (102, 'Unlinked Title Notice', 'Should link to unique title', NULL, 'Android Development', 1700000003200, 0)
                """.trimIndent()
            )

            close()
        }

        val db = helper.runMigrationsAndValidate(
            edgeDbName,
            10,
            true,
            LearnHubDatabase.MIGRATION_9_10
        )

        // Stale non-null courseId must become NULL even though courseTitle matches a single existing course
        db.query("SELECT id, courseId, courseTitle FROM announcements WHERE id = 101").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertTrue(cursor.isNull(1))
            assertEquals("Android Development", cursor.getString(2))
        }

        // Null courseId with unique matching title links cleanly
        db.query("SELECT id, courseId, courseTitle FROM announcements WHERE id = 102").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("c-current-android", cursor.getString(1))
            assertEquals("Android Development", cursor.getString(2))
        }

        // Backslash and quote characters inside candidateCourseIds must produce valid JSON arrays
        db.query("SELECT candidateCourseIds, resolutionReason FROM legacy_unresolved_enrollments").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("AMBIGUOUS_TITLE", cursor.getString(1))
            assertEquals(setOf(escapedId1, escapedId2), parseJsonStringSet(cursor.getString(0)))
        }

        db.query("SELECT candidateCourseIds, resolutionReason, claimedByUserEmail FROM legacy_unresolved_lesson_progress").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("AMBIGUOUS_TITLE", cursor.getString(1))
            assertTrue(cursor.isNull(2))
            assertEquals(setOf(escapedId1, escapedId2), parseJsonStringSet(cursor.getString(0)))
        }

        db.query("PRAGMA foreign_key_check").use { cursor ->
            assertFalse(cursor.moveToFirst())
        }

        db.close()
    }

    private fun queryInt(db: androidx.sqlite.db.SupportSQLiteDatabase, sql: String): Int {
        return db.query(sql).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    private fun parseJsonStringSet(json: String?): Set<String> {
        assertNotNull(json)
        val array = JSONArray(json)
        return buildSet {
            for (i in 0 until array.length()) {
                add(array.getString(i))
            }
        }
    }

    private data class UnresolvedEnrollmentRow(
        val sourceCourseTitle: String,
        val userEmail: String,
        val sourceCourseId: String?,
        val candidateCourseIds: String?,
        val progress: Float,
        val enrolledAt: Long,
        val resolutionReason: String,
        val resolvedCourseId: String?,
        val resolutionStatus: String
    )

    private data class UnresolvedLessonRow(
        val lessonId: Int,
        val sourceCourseTitle: String,
        val sourceCourseId: String?,
        val candidateCourseIds: String?,
        val lessonTitle: String,
        val completed: Int,
        val resolutionReason: String,
        val claimedByUserEmail: String?,
        val resolvedCourseId: String?,
        val resolutionStatus: String
    )
}
