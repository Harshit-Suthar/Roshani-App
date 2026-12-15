package com.example.learnhub

import android.app.Application
import com.example.learnhub.sync.SyncServiceLocator

class LearnHubApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        SupabaseClientProvider.initialize(this)
        SyncServiceLocator.initialize(this)
    }
}
