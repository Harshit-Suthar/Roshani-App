package com.example.learnhub.observability

/**
 * Opt-in, privacy-compliant event analytics manager for LearnHub.
 */
object AnalyticsManager {

    @Volatile
    var isAnalyticsEnabled: Boolean = true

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
}
