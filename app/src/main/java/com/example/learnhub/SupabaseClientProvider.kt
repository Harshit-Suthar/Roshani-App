package com.example.learnhub

import android.content.Context
import com.example.learnhub.auth.EncryptedSessionManager
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.ExternalAuthAction
import io.github.jan.supabase.auth.FlowType
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest

object SupabaseClientProvider {

    const val OAUTH_REDIRECT_SCHEME = "learnhub"
    const val OAUTH_REDIRECT_HOST = "auth-callback"
    const val OAUTH_REDIRECT_URI = "$OAUTH_REDIRECT_SCHEME://$OAUTH_REDIRECT_HOST"

    @Volatile
    private var appContext: Context? = null

    @Volatile
    var encryptedSessionManager: EncryptedSessionManager? = null
        private set

    fun initialize(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
        if (encryptedSessionManager == null && appContext != null) {
            encryptedSessionManager = EncryptedSessionManager.createAndroidDefault(appContext!!)
        }
    }

    private val supabaseUrl: String
        get() = BuildConfig.SUPABASE_URL.trim().also {
            SupabaseEnvironment.validateClientConfig(
                appEnv = BuildConfig.APP_ENV,
                projectRef = BuildConfig.SUPABASE_PROJECT_REF,
                supabaseUrl = it,
                publishableKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim()
            )
        }

    private val supabasePublishableKey: String
        get() = BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim().also {
            SupabaseEnvironment.validateClientConfig(
                appEnv = BuildConfig.APP_ENV,
                projectRef = BuildConfig.SUPABASE_PROJECT_REF,
                supabaseUrl = BuildConfig.SUPABASE_URL.trim(),
                publishableKey = it
            )
        }

    val client: SupabaseClient by lazy {
        SupabaseEnvironment.validateConfiguredClient()
        val sessionMgr = encryptedSessionManager
            ?: appContext?.let { ctx ->
                EncryptedSessionManager.createAndroidDefault(ctx).also {
                    encryptedSessionManager = it
                }
            }
            ?: MemorySessionManager()

        createSupabaseClient(
            supabaseUrl = supabaseUrl,
            supabaseKey = supabasePublishableKey
        ) {
            install(Auth) {
                flowType = FlowType.PKCE
                scheme = OAUTH_REDIRECT_SCHEME
                host = OAUTH_REDIRECT_HOST
                alwaysAutoRefresh = true
                autoLoadFromStorage = true
                autoSaveToStorage = true
                defaultExternalAuthAction = ExternalAuthAction.CustomTabs()
                sessionManager = sessionMgr
            }
            install(Postgrest)
        }
    }
}
