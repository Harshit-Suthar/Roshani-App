package com.example.learnhub

import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.postgrest.Postgrest

object SupabaseClientProvider {

    private val supabaseUrl: String
        get() = BuildConfig.SUPABASE_URL.trim().also {
            require(it.isNotEmpty()) {
                "SUPABASE_URL is missing. Set it in the root .env file."
            }
        }

    private val supabasePublishableKey: String
        get() = BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim().also {
            require(it.isNotEmpty()) {
                "SUPABASE_PUBLISHABLE_KEY is missing. Set it in the root .env file."
            }
        }

    val client by lazy {

        createSupabaseClient(
            supabaseUrl = supabaseUrl,
            supabaseKey = supabasePublishableKey
        ) {
            install(Auth)
            install(Postgrest)
        }
    }
}
