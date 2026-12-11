package com.example.learnhub

import com.example.learnhub.data.SupabaseCourse
import com.example.learnhub.data.SupabaseCourseRepository
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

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
}
