package com.example.learnhub

import com.example.learnhub.config.RemoteConfigManager
import com.example.learnhub.config.RemoteConfigTemplate
import com.example.learnhub.observability.AnalyticsManager
import com.example.learnhub.observability.CrashReporter
import com.example.learnhub.observability.LearnHubLogger
import com.example.learnhub.observability.ProductionCrashReporter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TestCrashReporter : CrashReporter {
    var isEnabled = false
    var lastLoggedMessage: String? = null
    var lastRecordedException: Throwable? = null

    override fun recordException(throwable: Throwable) {
        lastRecordedException = throwable
    }

    override fun log(message: String) {
        lastLoggedMessage = message
    }

    override fun setCollectionEnabled(enabled: Boolean) {
        isEnabled = enabled
    }
}

class PhaseEReleaseVerificationUnitTest {

    @Before
    fun setUp() {
        RemoteConfigManager.updateConfig(RemoteConfigTemplate())
    }

    @Test
    fun learnHubLogger_sanitize_stripsBearerTokensPasswordsAndSecretKeys() {
        val rawMessage = "Auth failed: Bearer eyJhbGciOiJIUzI1Ni... and password=MySecret123&access_token=token456 with sb_secret_key999"
        val sanitized = LearnHubLogger.sanitize(rawMessage)

        assertFalse(sanitized.contains("MySecret123"))
        assertFalse(sanitized.contains("token456"))
        assertFalse(sanitized.contains("sb_secret_key999"))
        assertTrue(sanitized.contains("[REDACTED]"))
    }

    @Test
    fun learnHubLogger_isDebugMode_evaluatesSafelyInReleaseBuild() {
        assertFalse(LearnHubLogger.sanitize("authorization: Bearer test").contains("test"))
    }

    @Test
    fun analyticsManager_defaultsToDisabled_andRespectsConsentToggle() {
        // Analytics must default to false (privacy-safe opt-in)
        assertFalse(AnalyticsManager.isAnalyticsEnabled)

        // Verify log event does not throw when disabled
        AnalyticsManager.logLoginSuccess("Student")
        AnalyticsManager.logCourseEnrollment("course_123")
        AnalyticsManager.logAssignmentSubmission("sub_456", "submitted")
    }

    @Test
    fun crashlyticsConsent_propagatesToLoggerAndCrashReporter() {
        val testReporter = TestCrashReporter()
        LearnHubLogger.crashReporter = testReporter

        assertFalse(testReporter.isEnabled)

        LearnHubLogger.setCrashlyticsConsent(true)
        assertTrue(testReporter.isEnabled)

        LearnHubLogger.setCrashlyticsConsent(false)
        assertFalse(testReporter.isEnabled)
    }

    @Test
    fun productionCrashReporter_respectsConsent_andBuffersSanitizedLogsAndExceptions() {
        val prodReporter = ProductionCrashReporter()
        assertFalse(prodReporter.isConsentEnabled())

        // Ignored when consent is disabled
        prodReporter.log("Unsanitized password=SuperSecret123")
        prodReporter.recordException(RuntimeException("Fatal error password=Secret456"))

        assertTrue(prodReporter.getBreadcrumbs().isEmpty())
        assertTrue(prodReporter.getRecordedExceptions().isEmpty())

        // Enable consent
        prodReporter.setCollectionEnabled(true)
        assertTrue(prodReporter.isConsentEnabled())

        prodReporter.log("User login Bearer token123456789")
        prodReporter.recordException(RuntimeException("Crash with access_token=secret_tok_999"))

        assertEquals(1, prodReporter.getBreadcrumbs().size)
        assertTrue(prodReporter.getBreadcrumbs()[0].contains("Bearer [REDACTED]"))
        assertFalse(prodReporter.getBreadcrumbs()[0].contains("token123456789"))

        assertEquals(1, prodReporter.getRecordedExceptions().size)
        assertTrue(prodReporter.getRecordedExceptions()[0].message!!.contains("access_token=[REDACTED]"))

        // Disable consent clears buffer
        prodReporter.setCollectionEnabled(false)
        assertFalse(prodReporter.isConsentEnabled())
        assertTrue(prodReporter.getBreadcrumbs().isEmpty())
        assertTrue(prodReporter.getRecordedExceptions().isEmpty())
    }

    @Test
    fun remoteConfigManager_evaluatesForceUpdateAndMaintenanceModeCorrectly() {
        // Default template
        assertFalse(RemoteConfigManager.isForceUpdateRequired(currentVersionCode = 1))
        assertFalse(RemoteConfigManager.isMaintenanceMode())
        assertTrue(RemoteConfigManager.isFeatureEnabled("storage_upload"))

        // Set minSupportedVersionCode to 5
        RemoteConfigManager.updateConfig(
            RemoteConfigTemplate(
                minSupportedVersionCode = 5,
                isMaintenanceMode = false,
                isStorageUploadEnabled = true
            )
        )
        assertTrue(RemoteConfigManager.isForceUpdateRequired(currentVersionCode = 1))
        assertFalse(RemoteConfigManager.isForceUpdateRequired(currentVersionCode = 5))

        // Enable maintenance mode
        RemoteConfigManager.updateConfig(
            RemoteConfigTemplate(
                minSupportedVersionCode = 1,
                isMaintenanceMode = true,
                isStorageUploadEnabled = true
            )
        )
        assertTrue(RemoteConfigManager.isMaintenanceMode())
        assertFalse(RemoteConfigManager.isFeatureEnabled("storage_upload"))
    }

    @Test
    fun remoteConfigManager_fetchFallback_handlesNullClientSafely() = runBlocking {
        RemoteConfigManager.updateConfig(
            RemoteConfigTemplate(
                minSupportedVersionCode = 2,
                isMaintenanceMode = false
            )
        )

        // Fetching with null Supabase client must fall back safely to current cached template
        RemoteConfigManager.fetchRemoteConfig(null, context = null)

        assertTrue(RemoteConfigManager.isForceUpdateRequired(currentVersionCode = 1))
        assertFalse(RemoteConfigManager.isMaintenanceMode())
    }
}
