package com.example.learnhub.observability

import android.util.Log
import com.example.learnhub.BuildConfig
import java.util.concurrent.ConcurrentLinkedQueue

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
    @Volatile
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
 * Production-ready CrashReporter implementation.
 * Provides thread-safe sanitized breadcrumb buffering, exception recording,
 * reflection-based Firebase Crashlytics dispatch when available, and strict privacy consent checks.
 */
class ProductionCrashReporter : CrashReporter {

    @Volatile
    private var collectionEnabled = false

    private val breadcrumbBuffer = ConcurrentLinkedQueue<String>()
    private val recordedExceptions = ConcurrentLinkedQueue<Throwable>()

    private val firebaseCrashlyticsInstance: Any? by lazy {
        try {
            val clazz = Class.forName("com.google.firebase.crashlytics.FirebaseCrashlytics")
            val method = clazz.getMethod("getInstance")
            method.invoke(null)
        } catch (_: Throwable) {
            null
        }
    }

    override fun setCollectionEnabled(enabled: Boolean) {
        collectionEnabled = enabled
        if (!enabled) {
            breadcrumbBuffer.clear()
            recordedExceptions.clear()
        }
        dispatchConsentToFirebase(enabled)
    }

    override fun log(message: String) {
        if (!collectionEnabled) return
        val sanitized = LearnHubLogger.sanitize(message)
        breadcrumbBuffer.add(sanitized)
        while (breadcrumbBuffer.size > MAX_BREADCRUMBS) {
            breadcrumbBuffer.poll()
        }
        dispatchLogToFirebase(sanitized)
    }

    override fun recordException(throwable: Throwable) {
        if (!collectionEnabled) return
        val sanitizedThrowable = sanitizeThrowable(throwable)
        recordedExceptions.add(sanitizedThrowable)
        while (recordedExceptions.size > MAX_EXCEPTIONS) {
            recordedExceptions.poll()
        }
        dispatchExceptionToFirebase(sanitizedThrowable)
    }

    fun getBreadcrumbs(): List<String> = breadcrumbBuffer.toList()

    fun getRecordedExceptions(): List<Throwable> = recordedExceptions.toList()

    fun isConsentEnabled(): Boolean = collectionEnabled

    private fun dispatchConsentToFirebase(enabled: Boolean) {
        val instance = firebaseCrashlyticsInstance ?: return
        try {
            val method = instance.javaClass.getMethod("setCrashlyticsCollectionEnabled", Boolean::class.javaPrimitiveType)
            method.invoke(instance, enabled)
        } catch (_: Throwable) {
            // Ignore reflection failures when Firebase SDK is not linked
        }
    }

    private fun dispatchLogToFirebase(message: String) {
        val instance = firebaseCrashlyticsInstance ?: return
        try {
            val method = instance.javaClass.getMethod("log", String::class.java)
            method.invoke(instance, message)
        } catch (_: Throwable) {
            // Ignore reflection failures
        }
    }

    private fun dispatchExceptionToFirebase(throwable: Throwable) {
        val instance = firebaseCrashlyticsInstance ?: return
        try {
            val method = instance.javaClass.getMethod("recordException", Throwable::class.java)
            method.invoke(instance, throwable)
        } catch (_: Throwable) {
            // Ignore reflection failures
        }
    }

    private fun sanitizeThrowable(throwable: Throwable): Throwable {
        val sanitizedMessage = throwable.message?.let { LearnHubLogger.sanitize(it) }
        val wrapper = RuntimeException(sanitizedMessage, throwable.cause)
        wrapper.stackTrace = throwable.stackTrace
        return wrapper
    }

    companion object {
        private const val MAX_BREADCRUMBS = 50
        private const val MAX_EXCEPTIONS = 20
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

    var crashReporter: CrashReporter = ProductionCrashReporter()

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
            .replace(Regex("(?i)eyJ[A-Za-z0-9_-]{20,}\\.[A-Za-z0-9_-]{20,}\\.[A-Za-z0-9_-]{20,}"), "[REDACTED_JWT]")
    }
}
