package com.example.learnhub.data

import com.example.learnhub.SupabaseClientProvider
import io.github.jan.supabase.postgrest.from

class SupabaseCourseRepository {

    private val supabase
        get() = SupabaseClientProvider.client

    suspend fun getAllCourses(): List<SupabaseCourse> {
        return supabase
            .from("courses")
            .select()
            .decodeList<SupabaseCourse>()
    }

    suspend fun getCourseById(id: String): SupabaseCourse? {
        val trimmedId = id.trim()
        require(trimmedId.isNotEmpty()) {
            "Course id cannot be blank."
        }

        return supabase
            .from("courses")
            .select {
                filter {
                    eq("id", trimmedId)
                }
                limit(1)
            }
            .decodeSingleOrNull<SupabaseCourse>()
    }
}
