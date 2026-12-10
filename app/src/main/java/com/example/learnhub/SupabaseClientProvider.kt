package com.example.learnhub

import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.postgrest.Postgrest

object SupabaseClientProvider {

    private const val SUPABASE_URL =
        "https://kwglzrrtjukqjdwzcprn.supabase.co"

    private const val SUPABASE_PUBLISHABLE_KEY =
        "sb_publishable_UOVqxF9MvDqXgtW8Qi02pg_AwR79EvP"

    val client by lazy {

        createSupabaseClient(
            supabaseUrl = SUPABASE_URL,
            supabaseKey = SUPABASE_PUBLISHABLE_KEY
        ) {
            install(Auth)
            install(Postgrest)
        }
    }
}
