package com.example.learnhub

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.sync.SyncEntityType
import com.example.learnhub.sync.SyncOpStatus
import com.example.learnhub.sync.SyncOpType
import com.example.learnhub.sync.SyncOperationEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Migration14To15Test {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        LearnHubDatabase::class.java
    )

    @Test
    fun migrate14To15_preservesExistingDataAndCreatesSyncOperationsTable() {
        val dbName = "migration_14_15_test.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(dbName)

        try {
            helper.createDatabase(dbName, 14).apply {
                execSQL(
                    """
                    INSERT INTO `courses` (`id`, `title`, `instructor`, `description`, `duration`, `category`, `createdAt`, `isArchived`, `archivedAt`, `syncSource`, `status`, `thumbnailUrl`, `instructorId`, `enrollmentType`, `updatedAt`)
                    VALUES ('c-v14-1', 'Offline First Sync', 'Dr. Harshit', 'Durable queues', '4 Weeks', 'Architecture', NULL, 0, NULL, 'SUPABASE', 'published', NULL, 'owner-14', 'open', 1700000000000)
                    """.trimIndent()
                )
                execSQL(
                    """
                    INSERT INTO `batches_cache` (`id`, `name`, `code`, `courseId`, `courseTitle`, `academicTerm`, `status`, `maxCapacity`, `studentCount`, `facultyCount`, `cachedAt`)
                    VALUES ('batch-14', 'Cohort A', 'SYNC-101', 'c-v14-1', 'Offline First Sync', '2026', 'active', 50, 10, 1, 1700000000000)
                    """.trimIndent()
                )
                close()
            }

            val migrated = helper.runMigrationsAndValidate(
                dbName,
                15,
                true,
                LearnHubDatabase.MIGRATION_14_15
            )
            migrated.query("SELECT title, status FROM courses WHERE id = 'c-v14-1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Offline First Sync", c.getString(0))
                assertEquals("published", c.getString(1))
            }
            migrated.query("SELECT COUNT(*) FROM sync_operations").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0L, c.getLong(0))
            }
            migrated.query("PRAGMA foreign_key_check").use { c ->
                assertFalse("Foreign key violation after v14->v15", c.moveToFirst())
            }
            migrated.close()

            val roomDb = Room.databaseBuilder(context, LearnHubDatabase::class.java, dbName)
                .addMigrations(
                    LearnHubDatabase.MIGRATION_14_15,
                    LearnHubDatabase.MIGRATION_15_16
                )
                .build()
            try {
                runBlocking {
                    assertEquals(1, roomDb.courseDao().getAllCoursesOnce().size)
                    assertEquals(1, roomDb.phase4CacheDao().getBatchesOnce().size)

                    val saved = roomDb.syncOperationDao().enqueueOrCoalesce(
                        SyncOperationEntity(
                            ownerUserId = "owner-14",
                            ownerEmail = "owner@roshani.edu",
                            entityType = SyncEntityType.COURSE,
                            entityId = "c-v14-1",
                            operationType = SyncOpType.UPDATE,
                            payloadJson = """{"id":"c-v14-1"}""",
                            idempotencyKey = "k-v15-1"
                        ),
                        allowCoalesce = true
                    )
                    assertEquals(SyncOpStatus.PENDING, saved.status)
                    assertEquals(1, roomDb.syncOperationDao().getReadyOperationsForOwner("owner-14").size)
                }
            } finally {
                roomDb.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migrate12To15_fullChainPreservesRowsAndValidatesSchema() {
        val dbName = "migration_12_15_chain_test.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(dbName)

        try {
            helper.createDatabase(dbName, 12).apply {
                execSQL(
                    """
                    INSERT INTO `users` (`id`, `name`, `email`, `phone`, `bio`, `role`, `supabaseUserId`)
                    VALUES (1, 'Learner', 'learner@roshani.edu', '', '', 'Student', 'stu-uuid-12')
                    """.trimIndent()
                )
                execSQL(
                    """
                    INSERT INTO `courses` (`id`, `title`, `instructor`, `description`, `duration`, `category`, `createdAt`, `isArchived`, `archivedAt`, `syncSource`)
                    VALUES ('c-chain-15', 'Android Core', 'Prof. Z', 'Core skills', '5 Weeks', 'Android', NULL, 0, NULL, 'LEGACY_LOCAL')
                    """.trimIndent()
                )
                close()
            }

            val migrated = helper.runMigrationsAndValidate(
                dbName,
                15,
                true,
                LearnHubDatabase.MIGRATION_12_13,
                LearnHubDatabase.MIGRATION_13_14,
                LearnHubDatabase.MIGRATION_14_15
            )
            migrated.query("PRAGMA foreign_key_check").use { c ->
                assertFalse(c.moveToFirst())
            }
            migrated.close()

            val roomDb = Room.databaseBuilder(context, LearnHubDatabase::class.java, dbName)
                .addMigrations(
                    LearnHubDatabase.MIGRATION_12_13,
                    LearnHubDatabase.MIGRATION_13_14,
                    LearnHubDatabase.MIGRATION_14_15,
                    LearnHubDatabase.MIGRATION_15_16
                )
                .build()
            try {
                runBlocking {
                    assertEquals(1, roomDb.courseDao().getAllCourses().first().size)
                    assertEquals(1, roomDb.userDao().getAllUsers().first().size)
                    assertEquals(0, roomDb.syncOperationDao().countRunnableForOwner("stu-uuid-12"))
                }
            } finally {
                roomDb.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }
}
