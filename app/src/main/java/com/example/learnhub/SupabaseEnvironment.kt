package com.example.learnhub

import java.net.URI

/**
 * Fail-closed environment validation for Supabase client configuration.
 *
 * Ensures staging builds can NEVER accidentally connect to the production project
 * (`kwglzrrtjukqjdwzcprn`) and prevents backend secret keys (`sb_secret_*`) from
 * ever being accepted by the Android client.
 */
object SupabaseEnvironment {

    const val PRODUCTION_PROJECT_REF = "kwglzrrtjukqjdwzcprn"
    const val ENV_PRODUCTION = "production"
    const val ENV_STAGING = "staging"
    const val ENV_LOCAL = "local"

    private const val SUPABASE_HOST_SUFFIX = ".supabase.co"
    private const val FORBIDDEN_SECRET_KEY_PREFIX = "sb_secret_"

    fun extractProjectRefFromUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        val host = runCatching { URI(trimmed).host?.lowercase() }.getOrNull() ?: return null
        if (!host.endsWith(SUPABASE_HOST_SUFFIX)) return null
        val candidate = host.removeSuffix(SUPABASE_HOST_SUFFIX)
        return candidate.takeIf { it.isNotBlank() && '.' !in it }
    }

    /**
     * Validates a Supabase client configuration, throwing [IllegalStateException]
     * if required values are missing, unsafe, or violate environment separation.
     */
    fun validateClientConfig(
        appEnv: String,
        projectRef: String,
        supabaseUrl: String,
        publishableKey: String
    ) {
        val env = appEnv.trim().lowercase()
        val ref = projectRef.trim()
        val url = supabaseUrl.trim()
        val key = publishableKey.trim()

        if (url.isEmpty()) {
            throw IllegalStateException(
                "SUPABASE_URL is missing for environment '$env'. Set it in the environment-specific .env file."
            )
        }
        if (key.isEmpty()) {
            throw IllegalStateException(
                "SUPABASE_PUBLISHABLE_KEY is missing for environment '$env'. Set it in the environment-specific .env file."
            )
        }
        if (key.startsWith(FORBIDDEN_SECRET_KEY_PREFIX, ignoreCase = true)) {
            throw IllegalStateException(
                "Refusing to initialize Android Supabase client with a secret key prefix ('$FORBIDDEN_SECRET_KEY_PREFIX'). Use only the public anon/publishable key."
            )
        }

        if (env == ENV_STAGING) {
            if (ref.isEmpty()) {
                throw IllegalStateException(
                    "Staging build refused: SUPABASE_PROJECT_REF is missing. Configure it in .env.staging."
                )
            }
            if (ref.equals(PRODUCTION_PROJECT_REF, ignoreCase = true) ||
                url.contains(PRODUCTION_PROJECT_REF, ignoreCase = true)
            ) {
                throw IllegalStateException(
                    "CRITICAL SAFETY BLOCK: Staging build refused to connect to production project '$PRODUCTION_PROJECT_REF'."
                )
            }
            val parsedUri = runCatching { URI(url) }.getOrNull()
                ?: throw IllegalStateException(
                    "Staging build refused: SUPABASE_URL is not a valid URI."
                )
            if (!parsedUri.scheme.equals("https", ignoreCase = true)) {
                throw IllegalStateException(
                    "Staging build refused: SUPABASE_URL must use HTTPS."
                )
            }
            val urlRef = extractProjectRefFromUrl(url)
                ?: throw IllegalStateException(
                    "Staging build refused: SUPABASE_URL must target https://<staging-ref>.supabase.co."
                )
            if (!urlRef.equals(ref, ignoreCase = true)) {
                throw IllegalStateException(
                    "Staging build refused: SUPABASE_PROJECT_REF ('$ref') does not match SUPABASE_URL host ref ('$urlRef')."
                )
            }
        }
    }

    fun validateConfiguredClient() {
        validateClientConfig(
            appEnv = BuildConfig.APP_ENV,
            projectRef = BuildConfig.SUPABASE_PROJECT_REF,
            supabaseUrl = BuildConfig.SUPABASE_URL,
            publishableKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY
        )
    }

    fun isStaging(): Boolean = BuildConfig.APP_ENV.equals(ENV_STAGING, ignoreCase = true)
}
