package com.example.learnhub

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.learnhub.admin.data.AdminSettingsCacheEntity
import com.example.learnhub.admin.data.BatchCacheEntity
import com.example.learnhub.admin.data.CourseCategoryCacheEntity
import com.example.learnhub.admin.data.FacultyCourseAssignmentCacheEntity
import com.example.learnhub.admin.data.ManagementAlertCacheEntity
import com.example.learnhub.data.LearnHubDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    fun migrate12To13_preservesExistingData_andCreatesPhase4CacheTables() {
        helper.createDatabase(testDbName, 12).apply {
            execSQL(
                """
                INSERT INTO `users` (`id`, `name`, `email`, `phone`, `bio`, `role`, `supabaseUserId`)
                VALUES
                  (1, 'Admin One', 'admin1@roshani.edu', '111', 'Admin bio', 'Admin', 'uuid-admin-1'),
                  (2, 'Faculty One', 'faculty1@roshani.edu', '222', 'Faculty bio', 'Faculty', 'uuid-faculty-1'),
                  (3, 'Student One', 'student1@roshani.edu', '333', 'Student bio', 'Student', 'uuid-student-1')
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO `courses` (`id`, `title`, `instructor`, `description`, `duration`, `category`, `createdAt`, `isArchived`, `archivedAt`, `syncSource`)
                VALUES ('course-12', 'Android Security', 'Faculty One', 'Secure coding', '6 Weeks', 'Mobile', '2026-01-01T00:00:00Z', 0, NULL, 'SUPABASE')
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO `enrollments` (`userEmail`, `courseId`, `progress`, `enrolledAt`)
                VALUES ('student1@roshani.edu', 'course-12', 0.65, 1700000000000)
                """.trimIndent()
            )
            close()
        }

        val migratedDb = helper.runMigrationsAndValidate(
            testDbName,
            13,
            true,
            LearnHubDatabase.MIGRATION_12_13
        )

        migratedDb.query("SELECT id, role, accountStatus, lastUpdatedAt FROM users ORDER BY id ASC").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Admin", cursor.getString(1))
            assertEquals("ACTIVE", cursor.getString(2))
            assertTrue(cursor.moveToNext())
            assertEquals("Faculty", cursor.getString(1))
            assertEquals("ACTIVE", cursor.getString(2))
            assertTrue(cursor.moveToNext())
            assertEquals("Student", cursor.getString(1))
            assertEquals("ACTIVE", cursor.getString(2))
        }

        migratedDb.query("SELECT COUNT(*) FROM enrollments WHERE courseId = 'course-12'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }

        migratedDb.query("PRAGMA foreign_key_check").use { cursor ->
            assertFalse("Unexpected foreign key violation after 12->13 migration", cursor.moveToFirst())
        }
        migratedDb.close()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val roomDb = Room.databaseBuilder(context, LearnHubDatabase::class.java, testDbName)
            .addMigrations(LearnHubDatabase.MIGRATION_12_13)
            .build()

        runBlocking {
            val userDao = roomDb.userDao()
            userDao.updateUserAccountStatusBySupabaseId("uuid-student-1", "SUSPENDED")
            val updatedStudent = userDao.getUserBySupabaseIdOnce("uuid-student-1")
            assertEquals("SUSPENDED", updatedStudent?.accountStatus)

            val facultyUsers = userDao.getUsersByRoles(listOf("Faculty", "Instructor")).first()
            assertEquals(1, facultyUsers.size)
            assertEquals("uuid-faculty-1", facultyUsers.first().supabaseUserId)

            val cacheDao = roomDb.phase4CacheDao()
            cacheDao.replaceFacultyAssignments(
                listOf(
                    FacultyCourseAssignmentCacheEntity(
                        id = "fa-1",
                        facultyUserId = "uuid-faculty-1",
                        facultyName = "Faculty One",
                        facultyRole = "Faculty",
                        courseId = "course-12",
                        courseTitle = "Android Security",
                        courseCategory = "Mobile",
                        assignmentRole = "PRIMARY",
                        isActive = true,
                        assignedAt = "2026-12-01T00:00:00Z"
                    )
                )
            )
            assertEquals(1, cacheDao.getActiveFacultyAssignmentsOnce().size)

            cacheDao.replaceBatches(
                listOf(
                    BatchCacheEntity(
                        id = "batch-1",
                        name = "Mobile Cohort",
                        code = "MOB-2026",
                        courseId = "course-12",
                        courseTitle = "Android Security",
                        academicTerm = "2026-2027",
                        status = "ACTIVE",
                        maxCapacity = 40,
                        studentCount = 1,
                        facultyCount = 1
                    )
                )
            )
            assertEquals(1, cacheDao.getBatchesOnce().size)

            cacheDao.replaceCategories(
                listOf(CourseCategoryCacheEntity(id = "cat-1", name = "Mobile", description = "Android", isActive = true, sortOrder = 0))
            )
            assertEquals(1, cacheDao.getCategoriesOnce().size)

            cacheDao.upsertSettings(AdminSettingsCacheEntity(organizationName = "Roshani LMS", defaultMaxBatchSize = 55))
            assertNotNull(cacheDao.getSettingsOnce())
            assertEquals(55, cacheDao.getSettingsOnce()?.defaultMaxBatchSize)

            cacheDao.replaceAlerts(
                listOf(
                    ManagementAlertCacheEntity(
                        id = "alert-1",
                        title = "Cohort Ready",
                        message = "Batch active",
                        alertType = "BATCH",
                        severity = "INFO",
                        targetRole = "Faculty",
                        isRead = false,
                        createdAt = "2026-12-10T00:00:00Z"
                    )
                )
            )
            cacheDao.markAlertRead("alert-1")
            assertTrue(cacheDao.getAlertsOnce().first().isRead)
        }

        roomDb.close()
    }
}
