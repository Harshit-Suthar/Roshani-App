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

    suspend fun updateCurrentUserProfile(
        fullName: String,
        phone: String,
        bio: String
    ) {
        val currentUser = supabase.auth.currentUserOrNull()
            ?: throw IllegalStateException(
                "No authenticated Supabase user found."
            )

        val updatedRows = supabase
            .from("profiles")
            .update(
                {
                    set("full_name", fullName.trim())
                    set("phone", phone.trim())
                    set("bio", bio.trim())
                }
            ) {
                select()
                filter {
                    eq("id", currentUser.id)
                }
            }
            .decodeList<SupabaseProfile>()

        if (updatedRows.isEmpty()) {
            throw IllegalStateException(
                "No profile row was updated in Supabase (0 rows affected). Check the UPDATE RLS policy on public.profiles."
            )
        }
    }
}
