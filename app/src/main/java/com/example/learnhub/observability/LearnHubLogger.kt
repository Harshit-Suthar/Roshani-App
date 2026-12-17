package com.example.learnhub.observability

import android.util.Log
import com.example.learnhub.BuildConfig

/**
 * Release-safe structured logger and error reporter for LearnHub.
 * Prevents PII / token leakage in release builds while providing structured logging
 * and non-fatal crash recording.
 */
object LearnHubLogger {

    private const val DEFAULT_TAG = "LearnHub"

    @Volatile
    var isDebugMode: Boolean = BuildConfig.DEBUG || BuildConfig.APP_ENV != "production"

    fun d(tag: String = DEFAULT_TAG, message: String) {
        if (isDebugMode) {
            runCatching { Log.d(tag, sanitize(message)) }
        }
    }

    fun i(tag: String = DEFAULT_TAG, message: String) {
        if (isDebugMode) {
            runCatching { Log.i(tag, sanitize(message)) }
        }
    }

    fun w(tag: String = DEFAULT_TAG, message: String, throwable: Throwable? = null) {
        val cleanMsg = sanitize(message)
        runCatching {
            if (throwable != null) {
                Log.w(tag, cleanMsg, throwable)
            } else {
                Log.w(tag, cleanMsg)
            }
        }
    }

    fun e(tag: String = DEFAULT_TAG, message: String, throwable: Throwable? = null) {
        val cleanMsg = sanitize(message)
        runCatching {
            if (throwable != null) {
                Log.e(tag, cleanMsg, throwable)
            } else {
                Log.e(tag, cleanMsg)
            }
        }
        reportNonFatal(cleanMsg, throwable)
    }

    /**
     * Reports a non-fatal exception to observability backends.
     */
    fun reportNonFatal(message: String, throwable: Throwable? = null) {
        // Plug-in point for Crashlytics / Sentry / Analytics
        if (isDebugMode) {
            runCatching { Log.d(DEFAULT_TAG, "[Observability Non-Fatal]: $message", throwable) }
        }
    }

    /**
     * Sanitizes log messages to strip bearer tokens, passwords, and sensitive keys.
     */
    fun sanitize(raw: String): String {
        return raw
            .replace(Regex("(?i)bearer\\s+[A-Za-z0-9._-]+"), "Bearer [REDACTED]")
            .replace(Regex("(?i)password=([^&\\s]+)"), "password=[REDACTED]")
            .replace(Regex("(?i)access_token=([^&\\s]+)"), "access_token=[REDACTED]")
            .replace(Regex("(?i)sb_secret_[A-Za-z0-9_-]+"), "sb_secret_[REDACTED]")
    }
}
