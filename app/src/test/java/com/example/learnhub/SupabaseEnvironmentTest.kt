package com.example.learnhub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SupabaseEnvironmentTest {

    @Test
    fun extractProjectRefFromUrl_parsesStandardSupabaseHost() {
        assertEquals(
            "abcd1234efgh5678",
            SupabaseEnvironment.extractProjectRefFromUrl("https://abcd1234efgh5678.supabase.co")
        )
        assertEquals(
            "abcd1234efgh5678",
            SupabaseEnvironment.extractProjectRefFromUrl("https://ABCD1234EFGH5678.supabase.co/rest/v1")
        )
        assertNull(SupabaseEnvironment.extractProjectRefFromUrl("http://10.0.2.2:54321"))
        assertNull(SupabaseEnvironment.extractProjectRefFromUrl("https://nested.sub.supabase.co"))
        assertNull(SupabaseEnvironment.extractProjectRefFromUrl(""))
    }

    @Test
    fun staging_acceptsValidNonProductionHttpsConfig() {
        SupabaseEnvironment.validateClientConfig(
            appEnv = SupabaseEnvironment.ENV_STAGING,
            projectRef = "stg1234567890abcd",
            supabaseUrl = "https://stg1234567890abcd.supabase.co",
            publishableKey = "sb_publishable_test_key_placeholder"
        )
    }

    @Test
    fun staging_refusesProductionProjectRefOrUrl() {
        val refError = assertThrows(IllegalStateException::class.java) {
            SupabaseEnvironment.validateClientConfig(
                appEnv = SupabaseEnvironment.ENV_STAGING,
                projectRef = SupabaseEnvironment.PRODUCTION_PROJECT_REF,
                supabaseUrl = "https://stg1234567890abcd.supabase.co",
                publishableKey = "sb_publishable_test_key_placeholder"
            )
        }
        assert(refError.message!!.contains("CRITICAL SAFETY BLOCK"))

        val urlError = assertThrows(IllegalStateException::class.java) {
            SupabaseEnvironment.validateClientConfig(
                appEnv = SupabaseEnvironment.ENV_STAGING,
                projectRef = "stg1234567890abcd",
                supabaseUrl = "https://${SupabaseEnvironment.PRODUCTION_PROJECT_REF}.supabase.co",
                publishableKey = "sb_publishable_test_key_placeholder"
            )
        }
        assert(urlError.message!!.contains("CRITICAL SAFETY BLOCK"))
    }

    @Test
    fun staging_refusesBlankRefHttpAndMismatchedHost() {
        assertThrows(IllegalStateException::class.java) {
            SupabaseEnvironment.validateClientConfig(
                appEnv = SupabaseEnvironment.ENV_STAGING,
                projectRef = "",
                supabaseUrl = "https://stg1234567890abcd.supabase.co",
                publishableKey = "sb_publishable_test_key_placeholder"
            )
        }
        assertThrows(IllegalStateException::class.java) {
            SupabaseEnvironment.validateClientConfig(
                appEnv = SupabaseEnvironment.ENV_STAGING,
                projectRef = "stg1234567890abcd",
                supabaseUrl = "http://stg1234567890abcd.supabase.co",
                publishableKey = "sb_publishable_test_key_placeholder"
            )
        }
        assertThrows(IllegalStateException::class.java) {
            SupabaseEnvironment.validateClientConfig(
                appEnv = SupabaseEnvironment.ENV_STAGING,
                projectRef = "stg1234567890abcd",
                supabaseUrl = "https://other999999999999.supabase.co",
                publishableKey = "sb_publishable_test_key_placeholder"
            )
        }
    }

    @Test
    fun allEnvironments_rejectSecretKeyPrefixAndBlankValues() {
        assertThrows(IllegalStateException::class.java) {
            SupabaseEnvironment.validateClientConfig(
                appEnv = SupabaseEnvironment.ENV_PRODUCTION,
                projectRef = SupabaseEnvironment.PRODUCTION_PROJECT_REF,
                supabaseUrl = "https://${SupabaseEnvironment.PRODUCTION_PROJECT_REF}.supabase.co",
                publishableKey = "sb_secret_should_never_be_in_android"
            )
        }
        assertThrows(IllegalStateException::class.java) {
            SupabaseEnvironment.validateClientConfig(
                appEnv = SupabaseEnvironment.ENV_PRODUCTION,
                projectRef = "",
                supabaseUrl = "",
                publishableKey = "sb_publishable_test_key_placeholder"
            )
        }
        assertThrows(IllegalStateException::class.java) {
            SupabaseEnvironment.validateClientConfig(
                appEnv = SupabaseEnvironment.ENV_LOCAL,
                projectRef = "",
                supabaseUrl = "http://10.0.2.2:54321",
                publishableKey = ""
            )
        }
    }

    @Test
    fun nonStaging_allowsLocalAndProductionConfigurations() {
        SupabaseEnvironment.validateClientConfig(
            appEnv = SupabaseEnvironment.ENV_PRODUCTION,
            projectRef = SupabaseEnvironment.PRODUCTION_PROJECT_REF,
            supabaseUrl = "https://${SupabaseEnvironment.PRODUCTION_PROJECT_REF}.supabase.co",
            publishableKey = "sb_publishable_test_key_placeholder"
        )
        SupabaseEnvironment.validateClientConfig(
            appEnv = SupabaseEnvironment.ENV_LOCAL,
            projectRef = "",
            supabaseUrl = "http://10.0.2.2:54321",
            publishableKey = "anon_local_placeholder"
        )
    }
}
