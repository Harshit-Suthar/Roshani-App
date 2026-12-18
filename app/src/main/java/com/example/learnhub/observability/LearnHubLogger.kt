package com.example.learnhub.observability

import android.util.Log
import com.example.learnhub.BuildConfig

/**
 * Interface for Crashlytics / Crash Reporting backends.
 */
interface CrashReporter {
    fun recordException(throwable: Throwable)
    fun log(message: String)
    fun setCollectionEnabled(enabled: Boolean)
}

/**
 * Safe fallback CrashReporter that acts as a no-op when google-services.json is absent.
 */
class SafeCrashReporter : CrashReporter {
    private var collectionEnabled = false

    override fun recordException(throwable: Throwable) {
        if (!collectionEnabled) return
        // Safe fallback - when Firebase Crashlytics SDK is attached, calls FirebaseCrashlytics.getInstance().recordException(...)
    }

    override fun log(message: String) {
        if (!collectionEnabled) return
        val sanitized = LearnHubLogger.sanitize(message)
        // Safe fallback - calls FirebaseCrashlytics.getInstance().log(sanitized)
    }

    override fun setCollectionEnabled(enabled: Boolean) {
        collectionEnabled = enabled
    }
}

/**
 * Release-safe structured logger and error reporter for LearnHub.
 * Prevents PII / token leakage in release builds while providing structured logging
 * and non-fatal crash recording.
 */
object LearnHubLogger {

    private const val DEFAULT_TAG = "LearnHub"

    @Volatile
    var isDebugMode: Boolean = BuildConfig.DEBUG || BuildConfig.APP_ENV != "production"

    var crashReporter: CrashReporter = SafeCrashReporter()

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
     * Reports a non-fatal exception to observability backends with PII sanitization.
     */
    fun reportNonFatal(message: String, throwable: Throwable? = null) {
        val cleanMsg = sanitize(message)
        if (isDebugMode) {
            runCatching { Log.d(DEFAULT_TAG, "[Observability Non-Fatal]: $cleanMsg", throwable) }
        }
        crashReporter.log(cleanMsg)
        if (throwable != null) {
            crashReporter.recordException(throwable)
        }
    }

    /**
     * Updates Crashlytics collection state based on user privacy consent.
     */
    fun setCrashlyticsConsent(consentGiven: Boolean) {
        crashReporter.setCollectionEnabled(consentGiven)
        i("Observability", "Crashlytics collection consent set to: $consentGiven")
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
