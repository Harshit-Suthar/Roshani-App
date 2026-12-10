package com.example.learnhub.data

import com.example.learnhub.SupabaseClientProvider
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from

class SupabaseProfileRepository {

    private val supabase = SupabaseClientProvider.client

    suspend fun getCurrentUserProfile(): SupabaseProfile {

        // Get the currently authenticated Supabase user
        val currentUser = supabase.auth.currentUserOrNull()
            ?: throw IllegalStateException(
                "No authenticated Supabase user found."
            )

        // Retrieve the user's profile using their authentication UUID
        return supabase
            .from("profiles")
            .select {
                filter {
                    eq("id", currentUser.id)
                }
            }
            .decodeSingle<SupabaseProfile>()
    }
}
