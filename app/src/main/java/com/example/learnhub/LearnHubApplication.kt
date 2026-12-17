package com.example.learnhub

import android.app.Application
import android.os.StrictMode
import com.example.learnhub.config.RemoteConfigManager
import com.example.learnhub.observability.AnalyticsManager
import com.example.learnhub.observability.LearnHubLogger
import com.example.learnhub.sync.SyncServiceLocator

class LearnHubApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        setupStrictMode()
        setupGlobalExceptionHandler()
        SupabaseClientProvider.initialize(this)
        SyncServiceLocator.initialize(this)
        AnalyticsManager.initialize(this)
        RemoteConfigManager.initialize(this)
    }

    private fun setupStrictMode() {
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .penaltyLog()
                    .build()
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectLeakedSqlLiteObjects()
                    .detectLeakedClosableObjects()
                    .detectActivityLeaks()
                    .penaltyLog()
                    .build()
            )
        }
    }

    private fun setupGlobalExceptionHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            LearnHubLogger.e(
                tag = "UncaughtException",
                message = "Fatal uncaught exception on thread '${thread.name}'",
                throwable = throwable
            )
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }
}
