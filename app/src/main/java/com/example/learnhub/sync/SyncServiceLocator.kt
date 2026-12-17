package com.example.learnhub.sync

import android.content.Context
import androidx.core.content.edit
import com.example.learnhub.SupabaseClientProvider
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.PostgrestCourseRemoteDataSource
import com.example.learnhub.data.phase3.PostgrestLmsRemoteDataSource
import com.example.learnhub.files.FileTransferManager
import com.example.learnhub.files.FileTransferSchedulerImpl
import com.example.learnhub.files.HttpStorageFileGateway
import com.example.learnhub.files.StorageContractConfig
import com.example.learnhub.files.StorageFileGateway
import com.example.learnhub.files.SupabaseStorageContractConfig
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

    @Volatile
    private var _fileTransferManager: FileTransferManager? = null

    val storageContractConfig: StorageContractConfig = SupabaseStorageContractConfig()

    val storageGateway: StorageFileGateway by lazy {
        HttpStorageFileGateway(contractConfig = storageContractConfig)
    }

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
                scheduler = SyncSchedulerImpl(ctx),
                accountScopeStore = SharedPreferencesAccountScopeStore(ctx)
            ).also { _syncEngine = it }
        }

    val fileTransferManager: FileTransferManager
        get() = _fileTransferManager ?: synchronized(this) {
            val ctx = requireNotNull(appContext) {
                "SyncServiceLocator.initialize(context) must be called before accessing fileTransferManager."
            }
            _fileTransferManager ?: FileTransferManager(
                database = LearnHubDatabase.getDatabase(ctx),
                storageGateway = storageGateway,
                contractConfig = storageContractConfig,
                sessionProvider = sessionProvider,
                syncEnqueuer = syncEngine,
                scheduler = FileTransferSchedulerImpl(ctx)
            ).also { _fileTransferManager = it }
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

private class SharedPreferencesAccountScopeStore(context: Context) : AccountScopeStore {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    override fun lastActiveUserId(): String? =
        prefs.getString(KEY_LAST_ACTIVE_USER_ID, null)?.trim()?.takeIf { it.isNotEmpty() }

    override fun setLastActiveUserId(userId: String?) {
        val clean = userId?.trim()?.takeIf { it.isNotEmpty() }
        prefs.edit {
            if (clean == null) {
                remove(KEY_LAST_ACTIVE_USER_ID)
            } else {
                putString(KEY_LAST_ACTIVE_USER_ID, clean)
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "learnhub_account_scope"
        private const val KEY_LAST_ACTIVE_USER_ID = "last_active_user_id"
    }
}
