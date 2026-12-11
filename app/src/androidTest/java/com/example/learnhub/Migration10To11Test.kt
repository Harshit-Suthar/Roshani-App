package com.example.learnhub

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.SupabaseProfile
import com.example.learnhub.data.UserEntity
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

@RunWith(AndroidJUnit4::class)
class Migration10To11Test {

    private val testDbName = "migration_10_11_test.db"
    private val e2eDbName = "migration_8_9_10_11_e2e_test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        LearnHubDatabase::class.java
    )

    @Test
    fun migrate10To11_preservesExistingUsersAndAllFields_withNullSupabaseUserId() {
        helper.createDatabase(testDbName, 10).apply {
            execSQL(
                """
                INSERT INTO `users` (`id`, `name`, `email`, `phone`, `bio`, `role`)
                VALUES
                    (1, 'Alice Legacy', 'alice@learnhub.com', '111-222-3333', 'Android learner', 'Student'),
                    (2, 'Bob Instructor', 'bob@learnhub.com', '444-555-6666', 'Kotlin mentor', 'Instructor'),
                    (5, 'Carol Admin', 'carol@learnhub.com', '', 'Platform admin', 'Admin')
                """.trimIndent()
            )

            execSQL(
                """
                INSERT INTO `courses` (`id`, `title`, `instructor`, `description`, `duration`, `category`, `createdAt`, `isArchived`, `archivedAt`, `syncSource`)
                VALUES ('c-android', 'Android Development', 'Bob Instructor', 'Build apps', '8 Weeks', 'Mobile', NULL, 0, NULL, 'LEGACY_LOCAL')
                """.trimIndent()
            )

            execSQL(
                """
                INSERT INTO `enrollments` (`userEmail`, `courseId`, `progress`, `enrolledAt`)
                VALUES ('alice@learnhub.com', 'c-android', 0.45, 1700000000100)
                """.trimIndent()
            )

            execSQL(
                """
                INSERT INTO `quiz_results` (`id`, `courseId`, `courseTitle`, `userEmail`, `totalQuestions`, `correctAnswers`, `incorrectAnswers`, `unanswered`, `percentage`, `attemptDate`)
                VALUES (10, 'c-android', 'Android Development', 'alice@learnhub.com', 5, 4, 1, 0, 80.0, 1700000000200)
                """.trimIndent()
            )

            execSQL(
                """
                INSERT INTO `announcements` (`id`, `title`, `message`, `courseId`, `courseTitle`, `date`, `isRead`)
                VALUES (1, 'Welcome', 'Hello', 'c-android', 'Android Development', 1700000000300, 0)
                """.trimIndent()
            )

            close()
        }

        val db = helper.runMigrationsAndValidate(
            testDbName,
            11,
            true,
            LearnHubDatabase.MIGRATION_10_11
        )

        val migratedUsers = mutableMapOf<Int, MigratedUserRow>()
        db.query(
            "SELECT id, name, email, phone, bio, role, supabaseUserId FROM users ORDER BY id ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getInt(0)
                migratedUsers[id] = MigratedUserRow(
                    id = id,
                    name = cursor.getString(1),
                    email = cursor.getString(2),
                    phone = cursor.getString(3),
                    bio = cursor.getString(4),
                    role = cursor.getString(5),
                    supabaseUserId = if (cursor.isNull(6)) null else cursor.getString(6)
                )
            }
        }

        assertEquals(3, migratedUsers.size)

        val alice = migratedUsers[1]!!
        assertEquals("Alice Legacy", alice.name)
        assertEquals("alice@learnhub.com", alice.email)
        assertEquals("111-222-3333", alice.phone)
        assertEquals("Android learner", alice.bio)
        assertEquals("Student", alice.role)
        assertNull(alice.supabaseUserId)

        val bob = migratedUsers[2]!!
        assertEquals("Bob Instructor", bob.name)
        assertEquals("bob@learnhub.com", bob.email)
        assertEquals("444-555-6666", bob.phone)
        assertEquals("Kotlin mentor", bob.bio)
        assertEquals("Instructor", bob.role)
        assertNull(bob.supabaseUserId)

        val carol = migratedUsers[5]!!
        assertEquals("Carol Admin", carol.name)
        assertEquals("carol@learnhub.com", carol.email)
        assertEquals("", carol.phone)
        assertEquals("Platform admin", carol.bio)
        assertEquals("Admin", carol.role)
        assertNull(carol.supabaseUserId)

        // Verify unique index exists on users.supabaseUserId
        var hasUniqueIndex = false
        db.query("PRAGMA index_list(`users`)").use { cursor ->
            while (cursor.moveToNext()) {
                val indexName = cursor.getString(1)
                val isUnique = cursor.getInt(2) == 1
                if (indexName == "index_users_supabaseUserId" && isUnique) {
                    hasUniqueIndex = true
                }
            }
        }
        assertTrue(hasUniqueIndex)

        // Verify other tables remain intact
        assertEquals(1, queryInt(db, "SELECT COUNT(*) FROM courses"))
        assertEquals(1, queryInt(db, "SELECT COUNT(*) FROM enrollments"))
        assertEquals(1, queryInt(db, "SELECT COUNT(*) FROM quiz_results"))
        assertEquals(1, queryInt(db, "SELECT COUNT(*) FROM announcements"))

        db.query("PRAGMA foreign_key_check").use { cursor ->
            assertFalse(cursor.moveToFirst())
        }

        db.close()
    }

    @Test
    fun v11Database_allowsMultipleNullSupabaseUserIds_andEnforcesUniqueNonNullUuids() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java).build()
        try {
            val userDao = db.userDao()

            // Multiple NULL (and blank -> NULL) supabaseUserId rows must be permitted
            userDao.insertUser(
                UserEntity(
                    name = "Null One",
                    email = "null1@learnhub.com",
                    supabaseUserId = null
                )
            )
            userDao.insertUser(
                UserEntity(
                    name = "Null Two",
                    email = "null2@learnhub.com",
                    supabaseUserId = null
                )
            )
            userDao.insertUser(
                UserEntity(
                    name = "Blank Normalized To Null",
                    email = "null3@learnhub.com",
                    supabaseUserId = "   "
                )
            )

            // Distinct non-null UUIDs must succeed
            userDao.insertUser(
                UserEntity(
                    name = "Uuid User A",
                    email = "usera@learnhub.com",
                    supabaseUserId = "11111111-1111-4111-8111-111111111111"
                )
            )
            userDao.insertUser(
                UserEntity(
                    name = "Uuid User B",
                    email = "userb@learnhub.com",
                    supabaseUserId = "22222222-2222-4222-8222-222222222222"
                )
            )

            val allUsers = userDao.getAllUsers().first()
            assertEquals(5, allUsers.size)
            assertEquals(3, allUsers.count { it.supabaseUserId == null })

            // Duplicate non-null supabaseUserId must fail via UNIQUE constraint
            try {
                userDao.insertUserInternal(
                    UserEntity(
                        name = "Duplicate Uuid",
                        email = "dup@learnhub.com",
                        supabaseUserId = "11111111-1111-4111-8111-111111111111"
                    )
                )
                fail("Expected SQLiteConstraintException for duplicate non-null supabaseUserId")
            } catch (_: SQLiteConstraintException) {
                // Expected
            }

            // Updating a different explicit row ID to an already-claimed UUID must also fail
            try {
                userDao.insertUser(
                    UserEntity(
                        id = allUsers.first { it.email == "null1@learnhub.com" }.id,
                        name = "Null One Hijack Attempt",
                        email = "null1@learnhub.com",
                        supabaseUserId = "11111111-1111-4111-8111-111111111111"
                    )
                )
                fail("Expected SQLiteConstraintException when assigning an existing UUID to another row")
            } catch (_: SQLiteConstraintException) {
                // Expected
            }

            assertEquals(5, userDao.getAllUsers().first().size)
        } finally {
            db.close()
        }
    }

    @Test
    fun userDaoAndProfileSync_storeAuthenticatedUuid_andNeverLinkAccountsByEmailAlone() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java).build()
        try {
            val userDao = db.userDao()

            // Pre-existing legacy unlinked Admin record with the same email
            userDao.insertUser(
                UserEntity(
                    name = "Legacy Admin",
                    email = "shared@learnhub.com",
                    phone = "999-000-1111",
                    bio = "Legacy local account",
                    role = "Admin",
                    supabaseUserId = null
                )
            )

            // Authenticated Supabase login with the SAME email must create a distinct UUID-linked record
            val synced = syncAuthenticatedUserProfile(
                userDao = userDao,
                supabaseUserId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
                email = "  SHARED@LearnHub.com ",
                cloudProfile = SupabaseProfile(
                    id = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
                    fullName = "Cloud Student",
                    phone = "555-0101",
                    bio = "Cloud bio",
                    role = "Student"
                )
            )

            assertEquals("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", synced.supabaseUserId)
            assertEquals("shared@learnhub.com", synced.email)
            assertEquals("Cloud Student", synced.name)
            assertEquals("Student", synced.role)

            var users = userDao.getAllUsers().first()
            assertEquals(2, users.size)

            val legacyUser = users.first { it.supabaseUserId == null }
            assertEquals("Legacy Admin", legacyUser.name)
            assertEquals("Admin", legacyUser.role)
            assertEquals("shared@learnhub.com", legacyUser.email)

            // Re-syncing the same UUID (even with a changed email) updates that UUID's row in place
            val resynced = syncAuthenticatedUserProfile(
                userDao = userDao,
                supabaseUserId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
                email = "new.email@learnhub.com",
                cloudProfile = SupabaseProfile(
                    id = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
                    fullName = "Cloud Student Updated",
                    phone = "555-0202",
                    bio = "Updated bio",
                    role = "Instructor"
                )
            )

            assertEquals(synced.id, resynced.id)
            assertEquals("new.email@learnhub.com", resynced.email)
            assertEquals("Cloud Student Updated", resynced.name)
            assertEquals("Instructor", resynced.role)

            // Registering another UUID with the legacy email creates a 3rd row without touching legacy or row 2
            val registered = registerLocalUserProfile(
                userDao = userDao,
                supabaseUserId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
                name = "Second Auth User",
                email = "shared@learnhub.com"
            )

            assertEquals("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", registered.supabaseUserId)
            assertEquals("Student", registered.role)

            // Inserting a NULL-UUID user with the same email also does not merge/link by email
            userDao.insertUser(
                UserEntity(
                    name = "Another Unlinked Local User",
                    email = "shared@learnhub.com",
                    supabaseUserId = null
                )
            )

            users = userDao.getAllUsers().first()
            assertEquals(4, users.size)
            assertNotNull(userDao.getUserBySupabaseIdOnce("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"))
            assertNotNull(userDao.getUserBySupabaseIdOnce("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"))
            assertEquals(2, users.count { it.supabaseUserId == null })
        } finally {
            db.close()
        }
    }

    @Test
    fun migrate8To9To10To11_endToEnd_preservesAllData() {
        helper.createDatabase(e2eDbName, 8).apply {
            execSQL(
                """
                INSERT INTO `courses` (`title`, `instructor`, `description`, `duration`, `category`, `progress`)
                VALUES ('Android Development', 'Dr. A', 'Build Android apps', '8 Weeks', 'Mobile', 0.4)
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
                VALUES (11, 'Android Update', 'Msg 11', 'Android Development', 1700000001000, 0)
                """.trimIndent()
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            e2eDbName,
            11,
            true,
            LearnHubDatabase.MIGRATION_8_9,
            LearnHubDatabase.MIGRATION_9_10,
            LearnHubDatabase.MIGRATION_10_11
        )

        assertEquals(1, queryInt(db, "SELECT COUNT(*) FROM courses"))
        assertEquals(1, queryInt(db, "SELECT COUNT(*) FROM legacy_course_progress"))
        assertEquals(1, queryInt(db, "SELECT COUNT(*) FROM users"))
        assertEquals(1, queryInt(db, "SELECT COUNT(*) FROM enrollments"))
        assertEquals(0, queryInt(db, "SELECT COUNT(*) FROM lesson_progress"))
        assertEquals(1, queryInt(db, "SELECT COUNT(*) FROM legacy_unresolved_lesson_progress"))
        assertEquals(1, queryInt(db, "SELECT COUNT(*) FROM quiz_results"))
        assertEquals(1, queryInt(db, "SELECT COUNT(*) FROM announcements"))

        db.query("SELECT id, name, email, role, supabaseUserId FROM users WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Student One", cursor.getString(1))
            assertEquals("student1@learnhub.com", cursor.getString(2))
            assertEquals("Student", cursor.getString(3))
            assertTrue(cursor.isNull(4))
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

    private data class MigratedUserRow(
        val id: Int,
        val name: String,
        val email: String,
        val phone: String,
        val bio: String,
        val role: String,
        val supabaseUserId: String?
    )
}
