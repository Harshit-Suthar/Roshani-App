package com.example.learnhub

import com.example.learnhub.data.CoursePageFetcher
import com.example.learnhub.data.SupabaseCourse
import com.example.learnhub.data.SupabaseCourseRepository
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SupabaseCourseTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun supabaseCourse_deserializesFullDatabaseRow() {
        val rawJson = """
            {
              "id": "11111111-2222-3333-4444-555555555555",
              "title": "Android Development",
              "instructor": "John Smith",
              "description": "Build modern Android apps",
              "duration": "12 hours",
              "category": "Mobile Development",
              "created_at": "2026-12-11T04:34:25.081557+00:00"
            }
        """.trimIndent()

        val course = json.decodeFromString<SupabaseCourse>(rawJson)

        assertEquals("11111111-2222-3333-4444-555555555555", course.id)
        assertEquals("Android Development", course.title)
        assertEquals("John Smith", course.instructor)
        assertEquals("Build modern Android apps", course.description)
        assertEquals("12 hours", course.duration)
        assertEquals("Mobile Development", course.category)
        assertEquals("2026-12-11T04:34:25.081557+00:00", course.createdAt)
    }

    @Test
    fun supabaseCourse_handlesDefaultCreatedAtAndNullableField() {
        val rawJson = """
            {
              "id": "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
              "title": "Kotlin Basics",
              "instructor": "Jane Doe",
              "description": "Core Kotlin syntax",
              "duration": "6 hours",
              "category": "Programming"
            }
        """.trimIndent()

        val course = json.decodeFromString<SupabaseCourse>(rawJson)

        assertEquals("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee", course.id)
        assertEquals("Kotlin Basics", course.title)
        assertNull(course.createdAt)
    }

    @Test
    fun supabaseCourseRepository_canBeInstantiatedAndRejectsBlankId() {
        val repository = SupabaseCourseRepository()
        assertNotNull(repository)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                repository.getCourseById("   ")
            }
        }
    }

    @Test
    fun getCoursesPage_handlesBoundariesAndExactPageMultiples() = runBlocking {
        val dataset = (1..4).map { idx ->
            SupabaseCourse(id = "course-$idx", title = "Course $idx")
        }
        val repository = SupabaseCourseRepository(
            pageFetcher = CoursePageFetcher { from, to ->
                val start = from.toInt()
                if (start >= dataset.size) emptyList()
                else dataset.subList(start, minOf(to.toInt() + 1, dataset.size))
            }
        )

        val page0 = repository.getCoursesPage(page = 0, pageSize = 2)
        assertEquals(listOf("course-1", "course-2"), page0.items.map { it.id })
        assertTrue(page0.hasMore)
        assertEquals(1, page0.nextPage)

        val page1 = repository.getCoursesPage(page = 1, pageSize = 2)
        assertEquals(listOf("course-3", "course-4"), page1.items.map { it.id })
        assertFalse(page1.hasMore)
        assertNull(page1.nextPage)

        val emptyBeyond = repository.getCoursesPage(page = 2, pageSize = 2)
        assertTrue(emptyBeyond.items.isEmpty())
        assertFalse(emptyBeyond.hasMore)
        assertNull(emptyBeyond.nextPage)
    }

    @Test
    fun getAllCourses_deduplicatesOverlappingPages_andPropagatesNetworkFailures(): Unit = runBlocking {
        val calls = mutableListOf<Pair<Long, Long>>()
        val repository = SupabaseCourseRepository(
            pageFetcher = CoursePageFetcher { from, to ->
                calls += from to to
                when (from) {
                    0L -> listOf(
                        SupabaseCourse(id = "c1", title = "One"),
                        SupabaseCourse(id = "c2", title = "Two"),
                        SupabaseCourse(id = "c3", title = "Three")
                    )
                    2L -> listOf(
                        SupabaseCourse(id = "c2", title = "Two Duplicate"),
                        SupabaseCourse(id = "c3", title = "Three")
                    )
                    else -> emptyList()
                }
            }
        )

        val all = repository.getAllCourses(pageSize = 2)
        assertEquals(listOf("c1", "c2", "c3"), all.map { it.id })
        assertEquals(listOf(0L to 2L, 2L to 4L), calls)

        val failingRepo = SupabaseCourseRepository(
            pageFetcher = CoursePageFetcher { from, _ ->
                if (from == 0L) {
                    listOf(
                        SupabaseCourse(id = "c1", title = "One"),
                        SupabaseCourse(id = "c2", title = "Two"),
                        SupabaseCourse(id = "c3", title = "Three")
                    )
                } else {
                    throw IOException("Simulated page 2 failure")
                }
            }
        )

        var threwIo = false
        try {
            failingRepo.getAllCourses(pageSize = 2)
        } catch (_: IOException) {
            threwIo = true
        }
        assertTrue(threwIo)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.getCoursesPage(page = -1, pageSize = 2) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.getCoursesPage(page = 0, pageSize = 0) }
        }
    }

    @Test
    fun getAllCourses_preservesDeterministicOrderAcrossPages_andStopsOnBlankIdOrEmptyPages() = runBlocking {
        // Verify deterministic created_at ASC NULLS LAST, id ASC order is preserved across pages
        val orderedDataset = listOf(
            SupabaseCourse(id = "b-id", title = "Early B", createdAt = "2026-01-01T00:00:00Z"),
            SupabaseCourse(id = "a-id", title = "Mid A", createdAt = "2026-01-02T00:00:00Z"),
            SupabaseCourse(id = "null-1", title = "Null 1", createdAt = null),
            SupabaseCourse(id = "null-2", title = "Null 2", createdAt = null)
        )
        val orderedRepo = SupabaseCourseRepository(
            pageFetcher = CoursePageFetcher { from, to ->
                val start = from.toInt()
                if (start >= orderedDataset.size) emptyList()
                else orderedDataset.subList(start, minOf(to.toInt() + 1, orderedDataset.size))
            }
        )

        val collected = orderedRepo.getAllCourses(pageSize = 3)
        assertEquals(listOf("b-id", "a-id", "null-1", "null-2"), collected.map { it.id })

        // Verify all-blank-id page stops cleanly without infinite paging
        var pageCalls = 0
        val blankPageRepo = SupabaseCourseRepository(
            pageFetcher = CoursePageFetcher { from, _ ->
                pageCalls++
                if (from == 0L) {
                    listOf(
                        SupabaseCourse(id = "  ", title = "Blank 1"),
                        SupabaseCourse(id = "", title = "Blank 2"),
                        SupabaseCourse(id = " ", title = "Blank 3")
                    )
                } else {
                    emptyList()
                }
            }
        )
        assertTrue(blankPageRepo.getAllCourses(pageSize = 2).isEmpty())
        assertEquals(1, pageCalls)
    }
}
