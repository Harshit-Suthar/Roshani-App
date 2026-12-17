package com.example.learnhub

import android.app.Application
import com.example.learnhub.observability.LearnHubLogger
import com.example.learnhub.sync.SyncServiceLocator

class LearnHubApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        setupGlobalExceptionHandler()
        SupabaseClientProvider.initialize(this)
        SyncServiceLocator.initialize(this)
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
