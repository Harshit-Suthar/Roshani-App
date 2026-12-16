package com.example.learnhub

import com.example.learnhub.data.CourseCatalogue
import com.example.learnhub.data.CourseCatalogueCategory
import com.example.learnhub.data.CourseCatalogueSeeder
import com.example.learnhub.data.CourseDao
import com.example.learnhub.data.CourseEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

class CourseCatalogueUnitTest {

    @Test
    fun catalogueCountsAndIntegrity_matchSingleSourceOfTruth() {
        assertEquals(30, CourseCatalogue.pdmCourses.size)
        assertEquals(30, CourseCatalogue.aecCourses.size)
        assertEquals(5, CourseCatalogue.proCourses.size)
        assertEquals(65, CourseCatalogue.allCourses.size)

        // All 65 UUIDs must be unique, valid RFC UUID strings
        val ids = CourseCatalogue.allCourses.map { it.id }
        assertEquals(65, ids.distinct().size)
        ids.forEach { UUID.fromString(it) }

        // Zero duplicates by (category, title)
        val catTitlePairs = CourseCatalogue.allCourses.map { it.category.id to it.title }
        assertEquals(65, catTitlePairs.distinct().size)

        // Zero empty descriptions or titles
        assertTrue(CourseCatalogue.allCourses.none { it.title.isBlank() })
        assertTrue(CourseCatalogue.allCourses.none { it.description.isBlank() })

        // Verify Autodesk Infraworks appears in both PDM and AEC with distinct UUIDs & descriptions
        val pdmInfra = CourseCatalogue.pdmCourses.single { it.title == "Autodesk Infraworks" }
        val aecInfra = CourseCatalogue.aecCourses.single { it.title == "Autodesk Infraworks" }
        assertNotEquals(pdmInfra.id, aecInfra.id)
        assertNotEquals(pdmInfra.description, aecInfra.description)

        // Verify Code Yodha & Entrance Test - NATA | NID | UCEED exact assignments
        assertEquals(CourseCatalogueCategory.PRO, CourseCatalogue.allCourses.single { it.title == "Code Yodha" }.category)
        assertEquals(CourseCatalogueCategory.AEC, CourseCatalogue.allCourses.single { it.title == "Entrance Test - NATA | NID | UCEED" }.category)
    }

    @Test
    fun sqlMigration_matchesKotlinDeterministicUuidsAndTitles() {
        val candidates = listOf(
            File("supabase/migrations/20261219000001_phase_c_course_catalogue.sql"),
            File("../supabase/migrations/20261219000001_phase_c_course_catalogue.sql")
        )
        val sqlFile = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate 20261219000001_phase_c_course_catalogue.sql from ${File(".").absolutePath}")

        val sql = sqlFile.readText(Charsets.UTF_8)
        for (entry in CourseCatalogue.allCourses) {
            assertTrue(
                "Missing deterministic UUID ${entry.id} for ${entry.category.id}:${entry.title} in SQL migration",
                sql.contains("'${entry.id}'::uuid")
            )
            val escapedTitle = entry.title.replace("'", "''")
            assertTrue(
                "Missing course '$escapedTitle' in SQL migration",
                sql.contains("'$escapedTitle'")
            )
        }
    }

    @Test
    fun seeder_isIdempotent_andPreservesExistingCoursesAndConflicts() = runBlocking {
        val dao = InMemoryCatalogueCourseDao()

        // First seed inserts all 65 courses
        val first = CourseCatalogueSeeder.seedCatalogueIfNeeded(dao)
        assertEquals(65, first.insertedCount)
        assertEquals(0, first.existingMatchedCount)
        assertEquals(0, first.conflicts.size)
        assertEquals(65, dao.getAllCoursesOnce().size)

        // Second seed inserts 0 duplicates and matches all 65
        val second = CourseCatalogueSeeder.seedCatalogueIfNeeded(dao)
        assertEquals(0, second.insertedCount)
        assertEquals(65, second.existingMatchedCount)
        assertEquals(0, second.conflicts.size)
        assertEquals(65, dao.getAllCoursesOnce().size)

        // Pre-existing legacy or manually created courses remain untouched
        val manualCourse = CourseEntity(
            id = UUID.randomUUID().toString(),
            title = "Custom Workshop",
            instructor = "Admin",
            description = "Custom local course",
            duration = "2 Weeks",
            category = "Custom"
        )
        dao.insertCourse(manualCourse)

        // Conflicting edit to a catalogue course is reported and NOT overwritten
        val firstCat = CourseCatalogue.pdmCourses.first()
        dao.updateCourseDetailsById(
            courseId = firstCat.id,
            title = firstCat.title,
            instructor = "Custom Instructor",
            description = "Admin edited description",
            duration = "10 Weeks",
            category = firstCat.category.id
        )

        val third = CourseCatalogueSeeder.seedCatalogueIfNeeded(dao)
        assertEquals(0, third.insertedCount)
        assertEquals(64, third.existingMatchedCount)
        assertEquals(1, third.conflicts.size)
        assertEquals(firstCat.id, third.conflicts.single().existingCourseId)
        assertEquals("Admin edited description", dao.getCourseByIdOnce(firstCat.id)!!.description)
        assertEquals(66, dao.getAllCoursesOnce().size)
    }

    private class InMemoryCatalogueCourseDao : CourseDao {
        private val store = LinkedHashMap<String, CourseEntity>()
        private val state = MutableStateFlow<List<CourseEntity>>(emptyList())

        private fun emit() {
            state.value = store.values.toList()
        }

        override suspend fun insertCourse(course: CourseEntity) {
            store[course.id] = course
            emit()
        }

        override suspend fun insertCourseIfNotExists(course: CourseEntity) {
            if (!store.containsKey(course.id)) {
                store[course.id] = course
                emit()
            }
        }

        override suspend fun updateCloudCourseMetadata(
            courseId: String,
            title: String,
            instructor: String,
            description: String,
            duration: String,
            category: String,
            createdAt: String?,
            syncSource: String,
            status: String?,
            thumbnailUrl: String?,
            instructorId: String?,
            enrollmentType: String?,
            updatedAt: Long?
        ): Int {
            val existing = store[courseId] ?: return 0
            store[courseId] = existing.copy(
                title = title,
                instructor = instructor,
                description = description,
                duration = duration,
                category = category,
                createdAt = createdAt,
                syncSource = syncSource,
                status = status ?: existing.status,
                thumbnailUrl = thumbnailUrl,
                instructorId = instructorId ?: existing.instructorId,
                enrollmentType = enrollmentType ?: existing.enrollmentType,
                updatedAt = updatedAt ?: existing.updatedAt
            )
            emit()
            return 1
        }

        override suspend fun getAllCoursesOnce(): List<CourseEntity> = store.values.toList()

        override fun getAllCourses(): Flow<List<CourseEntity>> =
            state.map { list -> list.filter { !it.isArchived }.sortedBy { it.title } }

        override suspend fun getCourseByIdOnce(courseId: String): CourseEntity? = store[courseId]

        override suspend fun getCourseByTitleOnce(title: String): CourseEntity? =
            store.values.filter { it.title == title }.sortedWith(compareBy({ it.isArchived }, { it.id })).firstOrNull()

        override suspend fun countCoursesByTitle(title: String): Int =
            store.values.count { it.title == title }

        override suspend fun deleteCourse(course: CourseEntity) {
            store.remove(course.id)
            emit()
        }

        override fun getAllCoursesForManagement(): Flow<List<CourseEntity>> =
            state.map { list -> list.sortedWith(compareBy({ it.isArchived }, { it.title })) }

        override suspend fun archiveCourse(courseId: String, archivedAt: Long, updatedAt: Long?) {}
        override suspend fun restoreCourse(courseId: String, updatedAt: Long?) {}

        override suspend fun updateCourseDetailsById(
            courseId: String,
            title: String,
            instructor: String,
            description: String,
            duration: String,
            category: String,
            updatedAt: Long
        ) {
            val existing = store[courseId] ?: return
            store[courseId] = existing.copy(
                title = title,
                instructor = instructor,
                description = description,
                duration = duration,
                category = category,
                updatedAt = updatedAt
            )
            emit()
        }

        override suspend fun deleteLessonProgressForCourse(courseId: String) {}
        override suspend fun deleteQuizResultsForCourse(courseId: String) {}
        override suspend fun deleteEnrollmentsForCourse(courseId: String) {}
        override suspend fun clearAnnouncementCourseIds(courseId: String) {}
        override suspend fun countCourseDeletionBlockers(courseId: String): Int = 0
        override suspend fun deleteCourseById(courseId: String) {
            store.remove(courseId)
            emit()
        }

        override suspend fun updateCourseMetadataV13(
            courseId: String,
            title: String,
            instructor: String,
            description: String,
            duration: String,
            category: String,
            status: String,
            thumbnailUrl: String?,
            instructorId: String?,
            enrollmentType: String,
            updatedAt: Long
        ) {}

        override suspend fun updateCourseStatus(courseId: String, status: String, updatedAt: Long) {}
        override fun observeCategories(publishedOnly: Boolean): Flow<List<String>> =
            state.map { list -> list.filter { !it.isArchived }.map { it.category }.distinct().sorted() }

        override suspend fun searchCoursesPaged(
            query: String,
            category: String?,
            status: String?,
            includeArchived: Boolean,
            limit: Int,
            offset: Int
        ): List<CourseEntity> = emptyList()

        override suspend fun countCoursesMatching(
            query: String,
            category: String?,
            status: String?,
            includeArchived: Boolean
        ): Int = 0
    }
}
