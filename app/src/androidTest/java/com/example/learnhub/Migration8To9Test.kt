package com.example.learnhub

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.LearnHubDatabase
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
        LearnHubDatabase::class.java
    )

    @Test
    fun migrate8To9_preservesCoursesAndAnnouncements_generatesUuids_andValidatesSchema() {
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

        assertEquals(2, coursesByTitle.size)
        val uuidRegex = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

        val androidCourse = coursesByTitle["Android Development"]
        val kotlinCourse = coursesByTitle["Kotlin Basics"]
        assertNotNull(androidCourse)
        assertNotNull(kotlinCourse)
        assertTrue(uuidRegex.matches(androidCourse!!.id))
        assertTrue(uuidRegex.matches(kotlinCourse!!.id))
        assertTrue(androidCourse.id != kotlinCourse.id)
        assertEquals("Dr. A", androidCourse.instructor)
        assertEquals("Build Android apps", androidCourse.description)
        assertEquals("8 Weeks", androidCourse.duration)
        assertEquals("Mobile", androidCourse.category)
        assertNull(androidCourse.createdAt)
        assertEquals(0, androidCourse.isArchived)
        assertNull(androidCourse.archivedAt)
        assertEquals("LEGACY_LOCAL", androidCourse.syncSource)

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
    fun courseDao_excludesArchivedFromActiveCourses_andAllowsRestore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java).build()
        try {
            val courseDao = db.courseDao()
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
}
