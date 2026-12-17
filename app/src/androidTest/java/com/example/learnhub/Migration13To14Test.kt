package com.example.learnhub

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.learnhub.admin.data.BatchCacheEntity
import com.example.learnhub.admin.data.CourseCategoryCacheEntity
import com.example.learnhub.admin.data.FacultyCourseAssignmentCacheEntity
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.phase3contract.RoomPhase3AssignmentOversightAdapter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Migration13To14Test {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        LearnHubDatabase::class.java
    )

    @Test
    fun migrate13To14_preservesPhase3AndCoreRowsAndCreatesPhase4Tables() {
        val dbName = "migration_13_14_test.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(dbName)

        try {
            helper.createDatabase(dbName, 13).apply {
                execSQL(
                    """
                    INSERT INTO `users` (`id`, `name`, `email`, `phone`, `bio`, `role`, `supabaseUserId`)
                    VALUES (1, 'Dr. Meera', 'meera@roshani.edu', '9999999999', 'Faculty Lead', 'Faculty', 'faculty-uuid-13')
                    """.trimIndent()
                )
                execSQL(
                    """
                    INSERT INTO `courses` (`id`, `title`, `instructor`, `description`, `duration`, `category`, `createdAt`, `isArchived`, `archivedAt`, `syncSource`, `status`, `thumbnailUrl`, `instructorId`, `enrollmentType`, `updatedAt`)
                    VALUES ('c-v13-1', 'Jetpack Compose Mastery', 'Dr. Meera', 'UI Architecture', '8 Weeks', 'Android', NULL, 0, NULL, 'CLOUD', 'published', 'https://example.com/thumb.png', 'faculty-uuid-13', 'open', 1700000000000)
                    """.trimIndent()
                )
                execSQL(
                    """
                    INSERT INTO `course_sections` (`id`, `courseId`, `title`, `description`, `sortOrder`, `isPublished`, `createdAt`, `updatedAt`, `syncStatus`)
                    VALUES ('sec-v13-1', 'c-v13-1', 'Week 1', 'Foundations', 0, 1, 1700000000000, 1700000000000, 'SYNCED')
                    """.trimIndent()
                )
                execSQL(
                    """
                    INSERT INTO `lessons` (`id`, `courseId`, `sectionId`, `legacyLessonNumber`, `title`, `description`, `lessonType`, `content`, `mediaUrl`, `duration`, `sortOrder`, `isPublished`, `isPreview`, `createdAt`, `updatedAt`, `syncStatus`)
                    VALUES ('les-v13-1', 'c-v13-1', 'sec-v13-1', 1, 'State & Recomposition', 'Deep dive', 'text', 'Body text', NULL, '15 min', 0, 1, 1, 1700000000000, 1700000000000, 'SYNCED')
                    """.trimIndent()
                )
                execSQL(
                    """
                    INSERT INTO `enrollments` (`userEmail`, `courseId`, `progress`, `enrolledAt`, `userId`, `status`, `lastAccessedAt`, `lastLessonId`, `completedAt`, `syncStatus`, `updatedAt`)
                    VALUES ('student@roshani.edu', 'c-v13-1', 0.4, 1700000000100, 'student-uuid-13', 'active', 1700000000200, 'les-v13-1', NULL, 'SYNCED', 1700000000200)
                    """.trimIndent()
                )
                execSQL(
                    """
                    INSERT INTO `assignments` (`id`, `courseId`, `lessonId`, `title`, `description`, `dueAt`, `maxScore`, `isPublished`, `createdByUserId`, `createdAt`, `updatedAt`, `syncStatus`)
                    VALUES ('asg-v13-1', 'c-v13-1', 'les-v13-1', 'Build Custom Layout', 'Submit repo', 1800000000000, 100, 1, 'faculty-uuid-13', 1700000000000, 1700000000000, 'SYNCED')
                    """.trimIndent()
                )
                execSQL(
                    """
                    INSERT INTO `announcements` (`id`, `title`, `message`, `courseId`, `courseTitle`, `date`, `isRead`, `targetAudience`, `status`, `createdByUserId`, `publishedAt`, `updatedAt`, `remoteId`, `syncStatus`)
                    VALUES (1, 'Course Kickoff', 'Welcome aboard', 'c-v13-1', 'Jetpack Compose Mastery', 1700000000300, 0, 'course', 'published', 'faculty-uuid-13', 1700000000300, 1700000000300, 'rem-1', 'SYNCED')
                    """.trimIndent()
                )
                close()
            }

            val db = helper.runMigrationsAndValidate(
                dbName,
                14,
                true,
                LearnHubDatabase.MIGRATION_13_14
            )

            db.query("SELECT name, role, accountStatus, lastUpdatedAt FROM users WHERE supabaseUserId = 'faculty-uuid-13'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Dr. Meera", c.getString(0))
                assertEquals("Faculty", c.getString(1))
                assertEquals("ACTIVE", c.getString(2))
                assertEquals(0L, c.getLong(3))
            }

            db.query("SELECT title, status, instructorId FROM courses WHERE id = 'c-v13-1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Jetpack Compose Mastery", c.getString(0))
                assertEquals("published", c.getString(1))
                assertEquals("faculty-uuid-13", c.getString(2))
            }

            db.query("SELECT title FROM assignments WHERE id = 'asg-v13-1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Build Custom Layout", c.getString(0))
            }

            val phase4Tables = listOf(
                "faculty_course_assignments_cache",
                "batches_cache",
                "batch_memberships_cache",
                "course_categories_cache",
                "admin_settings_cache",
                "audit_logs_cache",
                "management_alerts_cache"
            )
            phase4Tables.forEach { table ->
                db.query("SELECT COUNT(*) FROM `$table`").use { c ->
                    assertTrue("Expected Phase 4 table $table to exist", c.moveToFirst())
                    assertEquals(0L, c.getLong(0))
                }
            }

            db.query("PRAGMA foreign_key_check").use { c ->
                assertFalse("Foreign key violation after v13->v14 migration", c.moveToFirst())
            }

            db.close()

            val roomDb = Room.databaseBuilder(
                context,
                LearnHubDatabase::class.java,
                dbName
            ).addMigrations(
                LearnHubDatabase.MIGRATION_13_14,
                LearnHubDatabase.MIGRATION_14_15,
                LearnHubDatabase.MIGRATION_15_16
            ).build()

            try {
                runBlocking {
                    // Phase 3 DAOs remain intact
                    val sections = roomDb.courseSectionDao().getSectionsForCourseOnce("c-v13-1")
                    assertEquals(1, sections.size)
                    val lessons = roomDb.lessonDao().getOrderedLessonsForCourseOnce("c-v13-1")
                    assertEquals(1, lessons.size)
                    val assignments = roomDb.assignmentDao().searchAssignmentsPaged(courseId = "c-v13-1")
                    assertEquals(1, assignments.size)

                    // Connected Phase 3 Assignment adapter reads real migrated assignment rows
                    val snapResult = RoomPhase3AssignmentOversightAdapter(roomDb.assignmentDao())
                        .fetchAssignmentSummaries(setOf("c-v13-1"))
                    assertTrue(snapResult.isSuccess)
                    val snap = snapResult.getOrThrow()
                    assertTrue(snap.isPhase3ModuleConnected)
                    assertEquals(1, snap.items.size)
                    assertEquals("Build Custom Layout", snap.items.first().title)

                    // Phase 4 cache DAO and UserDao updates work cleanly
                    val cacheDao = roomDb.phase4CacheDao()
                    cacheDao.replaceFacultyAssignments(
                        listOf(
                            FacultyCourseAssignmentCacheEntity(
                                id = "fca-1",
                                facultyUserId = "faculty-uuid-13",
                                facultyName = "Dr. Meera",
                                facultyRole = "Faculty",
                                courseId = "c-v13-1",
                                courseTitle = "Jetpack Compose Mastery",
                                courseCategory = "Android"
                            )
                        )
                    )
                    cacheDao.replaceBatches(
                        listOf(
                            BatchCacheEntity(
                                id = "batch-1",
                                name = "Compose Cohort",
                                code = "CMP-101",
                                courseId = "c-v13-1",
                                courseTitle = "Jetpack Compose Mastery",
                                academicTerm = "2026-2027"
                            )
                        )
                    )
                    cacheDao.replaceCategories(
                        listOf(
                            CourseCategoryCacheEntity(
                                id = "cat-1",
                                name = "Android",
                                description = "Mobile Engineering",
                                sortOrder = 1
                            )
                        )
                    )

                    assertEquals(1, cacheDao.getActiveFacultyAssignmentsOnce().size)
                    assertEquals(1, cacheDao.getBatchesOnce().size)
                    assertEquals(1, cacheDao.getCategoriesOnce().size)

                    roomDb.userDao().updateUserAccountStatusBySupabaseId("faculty-uuid-13", "SUSPENDED", 1700000009999L)
                    val updatedUser = roomDb.userDao().getUserBySupabaseIdOnce("faculty-uuid-13")
                    assertEquals("SUSPENDED", updatedUser?.accountStatus)
                    assertEquals(1700000009999L, updatedUser?.lastUpdatedAt)
                }
            } finally {
                roomDb.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migrate12To14_fullChainPreservesRowsAndPassesForeignKeyCheck() {
        val dbName = "migration_12_14_chain_test.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(dbName)

        try {
            helper.createDatabase(dbName, 12).apply {
                execSQL(
                    """
                    INSERT INTO `users` (`id`, `name`, `email`, `phone`, `bio`, `role`, `supabaseUserId`)
                    VALUES (1, 'Admin One', 'admin@roshani.edu', '', '', 'Admin', 'admin-uuid-12')
                    """.trimIndent()
                )
                execSQL(
                    """
                    INSERT INTO `courses` (`id`, `title`, `instructor`, `description`, `duration`, `category`, `createdAt`, `isArchived`, `archivedAt`, `syncSource`)
                    VALUES ('c-v12-chain', 'Kotlin Multiplatform', 'Prof. K', 'Cross-platform', '6 Weeks', 'Mobile', NULL, 0, NULL, 'LEGACY_LOCAL')
                    """.trimIndent()
                )
                execSQL(
                    """
                    INSERT INTO `enrollments` (`userEmail`, `courseId`, `progress`, `enrolledAt`)
                    VALUES ('learner@roshani.edu', 'c-v12-chain', 0.25, 1700000000000)
                    """.trimIndent()
                )
                execSQL(
                    """
                    INSERT INTO `announcements` (`id`, `title`, `message`, `courseId`, `courseTitle`, `date`, `isRead`)
                    VALUES (1, 'Chain Notice', 'Preserved across v12->v14', 'c-v12-chain', 'Kotlin Multiplatform', 1700000000100, 0)
                    """.trimIndent()
                )
                close()
            }

            val db = helper.runMigrationsAndValidate(
                dbName,
                14,
                true,
                LearnHubDatabase.MIGRATION_12_13,
                LearnHubDatabase.MIGRATION_13_14
            )

            db.query("SELECT accountStatus FROM users WHERE supabaseUserId = 'admin-uuid-12'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("ACTIVE", c.getString(0))
            }
            db.query("SELECT status, enrollmentType FROM courses WHERE id = 'c-v12-chain'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("published", c.getString(0))
                assertEquals("open", c.getString(1))
            }
            db.query("SELECT status, progress FROM enrollments WHERE courseId = 'c-v12-chain'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("active", c.getString(0))
                assertEquals(0.25f, c.getFloat(1), 0.0001f)
            }
            db.query("PRAGMA foreign_key_check").use { c ->
                assertFalse(c.moveToFirst())
            }
            db.close()

            val roomDb = Room.databaseBuilder(
                context,
                LearnHubDatabase::class.java,
                dbName
            ).addMigrations(
                LearnHubDatabase.MIGRATION_12_13,
                LearnHubDatabase.MIGRATION_13_14,
                LearnHubDatabase.MIGRATION_14_15,
                LearnHubDatabase.MIGRATION_15_16
            ).build()

            try {
                runBlocking {
                    assertEquals(1, roomDb.courseDao().getAllCourses().first().size)
                    assertEquals(1, roomDb.userDao().getAllUsers().first().size)
                    assertEquals(0, roomDb.phase4CacheDao().getBatchesOnce().size)
                }
            } finally {
                roomDb.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }
}
