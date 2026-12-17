package com.example.learnhub

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.files.FileTransferDirection
import com.example.learnhub.files.FileTransferEntity
import com.example.learnhub.files.FileTransferScope
import com.example.learnhub.files.FileTransferStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Migration15To16Test {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        LearnHubDatabase::class.java
    )

    @Test
    fun migrate15To16_preservesExistingDataAndCreatesFileTransfersTable() {
        val dbName = "migration_15_16_test.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(dbName)

        try {
            helper.createDatabase(dbName, 15).apply {
                execSQL(
                    """
                    INSERT INTO `courses` (`id`, `title`, `instructor`, `description`, `duration`, `category`, `createdAt`, `isArchived`, `archivedAt`, `syncSource`, `status`, `thumbnailUrl`, `instructorId`, `enrollmentType`, `updatedAt`)
                    VALUES ('c-v15-1', 'Storage Readiness', 'Prof. Rao', 'Preserve data', '3 Weeks', 'PDM', NULL, 0, NULL, 'SUPABASE', 'published', NULL, 'owner-15', 'open', 1700000000000)
                    """.trimIndent()
                )
                execSQL(
                    """
                    INSERT INTO `sync_operations` (`id`, `ownerUserId`, `ownerEmail`, `entityType`, `entityId`, `operationType`, `payloadJson`, `idempotencyKey`, `status`, `retryCount`, `maxRetries`, `nextAttemptAt`, `lastErrorMessage`, `baseUpdatedAt`, `conflictServerJson`, `createdAt`, `updatedAt`)
                    VALUES ('op-v15-1', 'owner-15', 'owner@example.com', 'COURSE', 'c-v15-1', 'UPDATE', '{}', 'idem-v15-1', 'PENDING', 0, 5, 0, NULL, NULL, NULL, 1700000000000, 1700000000000)
                    """.trimIndent()
                )
                close()
            }

            val migrated = helper.runMigrationsAndValidate(
                dbName,
                16,
                true,
                LearnHubDatabase.MIGRATION_15_16
            )
            migrated.query("SELECT title, category FROM courses WHERE id = 'c-v15-1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Storage Readiness", c.getString(0))
                assertEquals("PDM", c.getString(1))
            }
            migrated.query("SELECT id, ownerUserId FROM sync_operations WHERE id = 'op-v15-1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("op-v15-1", c.getString(0))
                assertEquals("owner-15", c.getString(1))
            }
            migrated.query("SELECT COUNT(*) FROM file_transfers").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0L, c.getLong(0))
            }
            migrated.query("PRAGMA foreign_key_check").use { c ->
                assertFalse("Foreign key violation after v15->v16", c.moveToFirst())
            }
            migrated.close()

            val roomDb = Room.databaseBuilder(context, LearnHubDatabase::class.java, dbName)
                .addMigrations(LearnHubDatabase.MIGRATION_15_16)
                .build()
            try {
                runBlocking {
                    assertEquals(1, roomDb.courseDao().getAllCoursesOnce().size)
                    assertEquals(1, roomDb.syncOperationDao().getAllForOwnerOnce("owner-15").size)

                    val transfer = FileTransferEntity(
                        id = "ft-v16-1",
                        ownerUserId = "owner-15",
                        ownerEmail = "owner@example.com",
                        scopeType = FileTransferScope.COURSE_RESOURCE,
                        courseId = "c-v15-1",
                        targetEntityId = "lesson-1",
                        linkedRecordId = "res-1",
                        direction = FileTransferDirection.UPLOAD,
                        localFilePath = "/data/user/0/com.example.learnhub/files/staged.pdf",
                        originalFileName = "staged.pdf",
                        mimeType = "application/pdf",
                        fileExtension = "pdf",
                        fileSizeBytes = 2048L,
                        status = FileTransferStatus.QUEUED,
                        createdAt = 1700000001000L,
                        updatedAt = 1700000001000L
                    )
                    roomDb.fileTransferDao().upsert(transfer)
                    val loaded = roomDb.fileTransferDao().getByIdOnce("ft-v16-1")
                    assertEquals("staged.pdf", loaded?.originalFileName)
                    assertEquals(FileTransferStatus.QUEUED, loaded?.status)
                }
            } finally {
                roomDb.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }
}
