package com.example.learnhub

import android.app.Application

class LearnHubApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        SupabaseClientProvider.initialize(this)
    }
}
