package com.example.learnhub.sync

import android.content.Context
import com.example.learnhub.SupabaseClientProvider
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.PostgrestCourseRemoteDataSource
import com.example.learnhub.data.phase3.PostgrestLmsRemoteDataSource
import io.github.jan.supabase.auth.auth

/**
 * Process-scoped holder for the Phase B offline-first SyncEngine and WorkManager scheduler.
 * Safe to call [initialize] multiple times (idempotent).
 */
object SyncServiceLocator {

    @Volatile
    private var appContext: Context? = null

    val sessionProvider: SyncSessionProvider = object : SyncSessionProvider {
        override fun currentUserId(): String? = try {
            SupabaseClientProvider.client.auth.currentUserOrNull()?.id?.trim()?.takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            null
        }

        override fun currentUserEmail(): String? = try {
            SupabaseClientProvider.client.auth.currentUserOrNull()?.email?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            null
        }

        override fun isAuthenticated(): Boolean = currentUserId() != null
    }

    @Volatile
    private var _syncEngine: SyncEngine? = null

    val syncEngine: SyncEngine
        get() = _syncEngine ?: synchronized(this) {
            val ctx = requireNotNull(appContext) {
                "SyncServiceLocator.initialize(context) must be called before accessing syncEngine."
            }
            _syncEngine ?: SyncEngine(
                database = LearnHubDatabase.getDatabase(ctx),
                courseRemote = PostgrestCourseRemoteDataSource(),
                lmsRemote = PostgrestLmsRemoteDataSource(),
                sessionProvider = sessionProvider,
                scheduler = SyncSchedulerImpl(ctx)
            ).also { _syncEngine = it }
        }

    fun initialize(context: Context) {
        if (appContext == null) {
            synchronized(this) {
                if (appContext == null) {
                    appContext = context.applicationContext
                }
            }
        }
    }
}
