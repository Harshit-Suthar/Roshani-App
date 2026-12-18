package com.example.learnhub.observability

import android.content.Context
import android.content.SharedPreferences

/**
 * Privacy-first, opt-in event analytics & crash collection manager for LearnHub.
 * Defaults to OFF (false) until explicit user opt-in consent is recorded.
 */
object AnalyticsManager {

    private const val PREFS_NAME = "learnhub_privacy_prefs"
    private const val KEY_ANALYTICS_CONSENT = "analytics_opt_in_consent"

    @Volatile
    var isAnalyticsEnabled: Boolean = false
        private set

    fun initialize(context: Context) {
        val prefs = getPrefs(context)
        isAnalyticsEnabled = prefs.getBoolean(KEY_ANALYTICS_CONSENT, false)
        LearnHubLogger.setCrashlyticsConsent(isAnalyticsEnabled)
        LearnHubLogger.i("Analytics", "Initialized analytics & crashlytics consent state: isEnabled=$isAnalyticsEnabled")
    }

    fun setConsent(context: Context, consentGiven: Boolean) {
        isAnalyticsEnabled = consentGiven
        getPrefs(context).edit().putBoolean(KEY_ANALYTICS_CONSENT, consentGiven).apply()
        LearnHubLogger.setCrashlyticsConsent(consentGiven)
        LearnHubLogger.i("Analytics", "User analytics & crashlytics consent updated: consentGiven=$consentGiven")
    }

    fun hasUserConsented(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_ANALYTICS_CONSENT, false)
    }

    fun logEvent(eventName: String, params: Map<String, String> = emptyMap()) {
        if (!isAnalyticsEnabled) return
        val sanitizedParams = params.mapValues { (_, value) -> LearnHubLogger.sanitize(value) }
        LearnHubLogger.i("Analytics", "Event: $eventName | Params: $sanitizedParams")
    }

    fun logLoginSuccess(role: String) {
        logEvent("user_login_success", mapOf("role" to role))
    }

    fun logCourseEnrollment(courseId: String) {
        logEvent("course_enrollment", mapOf("course_id" to courseId))
    }

    fun logAssignmentSubmission(assignmentId: String, status: String) {
        logEvent("assignment_submission", mapOf("assignment_id" to assignmentId, "status" to status))
    }

    private fun getPrefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
}
