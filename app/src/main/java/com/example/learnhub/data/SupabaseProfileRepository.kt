package com.example.learnhub.data

import com.example.learnhub.SupabaseClientProvider
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SupabaseProfileRepository {

    private val supabase
        get() = SupabaseClientProvider.client

    suspend fun getCurrentUserProfile(): SupabaseProfile = withContext(Dispatchers.IO) {

        // Get the currently authenticated Supabase user
        val currentUser = supabase.auth.currentUserOrNull()
            ?: throw IllegalStateException(
                "No authenticated Supabase user found."
            )
        val userId = currentUser.id.trim()
        require(userId.isNotEmpty()) {
            "Authenticated Supabase user UUID is missing."
        }

        // Retrieve the user's profile using their authentication UUID
        supabase
            .from("profiles")
            .select {
                filter {
                    eq("id", userId)
                }
            }
            .decodeSingle<SupabaseProfile>()
    }

    suspend fun updateCurrentUserProfile(
        fullName: String,
        phone: String,
        bio: String
    ) = withContext(Dispatchers.IO) {
        val trimmedName = fullName.trim()
        require(trimmedName.isNotEmpty()) {
            "Full name cannot be blank."
        }
        val currentUser = supabase.auth.currentUserOrNull()
            ?: throw IllegalStateException(
                "No authenticated Supabase user found."
            )
        val userId = currentUser.id.trim()
        require(userId.isNotEmpty()) {
            "Authenticated Supabase user UUID is missing."
        }

        val updatedRows = supabase
            .from("profiles")
            .update(
                {
                    set("full_name", trimmedName)
                    set("phone", phone.trim())
                    set("bio", bio.trim())
                }
            ) {
                select()
                filter {
                    eq("id", userId)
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
