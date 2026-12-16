package com.example.learnhub

import com.example.learnhub.sync.BackoffCalculator
import com.example.learnhub.sync.ConflictOutcome
import com.example.learnhub.sync.ConflictResolver
import com.example.learnhub.sync.RetryClassifier
import com.example.learnhub.sync.SyncErrorCategory
import com.example.learnhub.sync.SyncPayloadSanitizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class PhaseBSyncPoliciesAndQueueTest {

    @Test
    fun backoffCalculator_growsExponentiallyAndCapsAt15Minutes() {
        assertEquals(15_000L, BackoffCalculator.nextDelayMs(1))
        assertEquals(30_000L, BackoffCalculator.nextDelayMs(2))
        assertEquals(60_000L, BackoffCalculator.nextDelayMs(3))
        assertEquals(120_000L, BackoffCalculator.nextDelayMs(4))
        assertEquals(240_000L, BackoffCalculator.nextDelayMs(5))
        assertEquals(BackoffCalculator.MAX_DELAY_MS, BackoffCalculator.nextDelayMs(10))
        assertEquals(BackoffCalculator.MAX_DELAY_MS, BackoffCalculator.nextDelayMs(99))
        assertEquals(1_015_000L, BackoffCalculator.nextAttemptTimestampMs(1_000_000L, 1))
    }

    @Test
    fun sanitizer_redactsTokensPasswordsKeysAndTruncates() {
        val raw = "HTTP failed Authorization: Bearer eyJhbGciOi.abc.def access_token=secret123 " +
            "refresh_token=\"rt_999\" api_key=sk_live_456 password=myPass otp=123456 cookie=sid=xyz"
        val cleaned = SyncPayloadSanitizer.sanitizeErrorMessage(raw, maxLen = 400)
        assertFalse(cleaned.contains("eyJhbGciOi"))
        assertFalse(cleaned.contains("secret123"))
        assertFalse(cleaned.contains("rt_999"))
        assertFalse(cleaned.contains("sk_live_456"))
        assertFalse(cleaned.contains("myPass"))
        assertFalse(cleaned.contains("123456"))
        assertFalse(cleaned.contains("sid=xyz"))
        assertTrue(cleaned.contains("[REDACTED]"))

        val longMsg = "x".repeat(300)
        val truncated = SyncPayloadSanitizer.sanitizeErrorMessage(longMsg, maxLen = 50)
        assertEquals(51, truncated.length)
        assertTrue(truncated.endsWith("…"))

        val postgrestMsg = "42501 permission denied for table courses\n" +
            "URL: https://example.supabase.co/rest/v1/courses?select=*\n" +
            "Headers: [Authorization=[Bearer sb_publishable_secret123]]"
        val cleanedPg = SyncPayloadSanitizer.sanitizeErrorMessage(postgrestMsg, maxLen = 240)
        assertTrue(cleanedPg.contains("42501 permission denied for table courses"))
        assertFalse(cleanedPg.contains("example.supabase.co"))
        assertFalse(cleanedPg.contains("Authorization"))
        assertFalse(cleanedPg.contains("sb_publishable_secret123"))
    }

    @Test
    fun retryClassifier_distinguishesTransientFromPermanentErrors() {
        assertTrue(RetryClassifier.classify(SocketTimeoutException("timeout")).isRetryable)
        assertTrue(RetryClassifier.classify(UnknownHostException("offline")).isRetryable)
        assertTrue(RetryClassifier.classify(IOException("reset")).isRetryable)

        val sec = RetryClassifier.classify(SecurityException("denied"))
        assertFalse(sec.isRetryable)
        assertEquals(SyncErrorCategory.PERMISSION_DENIED, sec.category)

        val valErr = RetryClassifier.classify(IllegalArgumentException("bad input"))
        assertFalse(valErr.isRetryable)
        assertEquals(SyncErrorCategory.VALIDATION, valErr.category)

        val rls = RetryClassifier.classifyPostgrest(403, "42501", "new row violates RLS")
        assertFalse(rls.isRetryable)
        assertEquals(SyncErrorCategory.PERMISSION_DENIED, rls.category)

        val unauth = RetryClassifier.classifyPostgrest(401, null, "JWT expired")
        assertFalse(unauth.isRetryable)
        assertEquals(SyncErrorCategory.AUTH_REQUIRED, unauth.category)

        val dup = RetryClassifier.classifyPostgrest(409, "23505", "duplicate key")
        assertFalse(dup.isRetryable)
        assertEquals(SyncErrorCategory.DUPLICATE, dup.category)

        val notFound = RetryClassifier.classifyPostgrest(404, "P0002", "not found")
        assertFalse(notFound.isRetryable)
        assertEquals(SyncErrorCategory.NOT_FOUND, notFound.category)

        val badReq = RetryClassifier.classifyPostgrest(400, "22P02", "invalid uuid")
        assertFalse(badReq.isRetryable)
        assertEquals(SyncErrorCategory.VALIDATION, badReq.category)

        val server503 = RetryClassifier.classifyPostgrest(503, null, "service unavailable")
        assertTrue(server503.isRetryable)
        assertEquals(SyncErrorCategory.TRANSIENT_SERVER, server503.category)

        val rate429 = RetryClassifier.classifyPostgrest(429, null, "too many requests")
        assertTrue(rate429.isRetryable)
        assertEquals(SyncErrorCategory.TRANSIENT_SERVER, rate429.category)

        val deadlock = RetryClassifier.classifyPostgrest(500, "40P01", "deadlock detected")
        assertTrue(deadlock.isRetryable)
        assertEquals(SyncErrorCategory.TRANSIENT_SERVER, deadlock.category)
    }

    @Test
    fun conflictResolver_detectsNewerRemoteVersionWithSkewTolerance() {
        val conflict = ConflictResolver.checkOptimisticTimestamp(
            baseLocalUpdatedAtMs = 1_700_000_000_000L,
            remoteUpdatedAtMs = 1_700_000_005_000L,
            remoteSnapshot = "server-v2",
            entityLabel = "Course 'Kotlin'"
        )
        assertTrue(conflict is ConflictOutcome.UnresolvedConflict)
        assertEquals("server-v2", (conflict as ConflictOutcome.UnresolvedConflict).serverSnapshot)

        val withinSkew = ConflictResolver.checkOptimisticTimestamp(
            baseLocalUpdatedAtMs = 1_700_000_000_000L,
            remoteUpdatedAtMs = 1_700_000_000_800L,
            remoteSnapshot = "server-v1",
            entityLabel = "Course 'Kotlin'"
        )
        assertTrue(withinSkew is ConflictOutcome.ProceedLocal)

        val noBase = ConflictResolver.checkOptimisticTimestamp(
            baseLocalUpdatedAtMs = null,
            remoteUpdatedAtMs = 1_700_000_005_000L,
            remoteSnapshot = "server-v2",
            entityLabel = "Course 'Kotlin'"
        )
        assertTrue(noBase is ConflictOutcome.UnresolvedConflict)

        val zeroBase = ConflictResolver.checkOptimisticTimestamp(
            baseLocalUpdatedAtMs = 0L,
            remoteUpdatedAtMs = 1_700_000_005_000L,
            remoteSnapshot = "server-v2",
            entityLabel = "Course 'Kotlin'"
        )
        assertTrue(zeroBase is ConflictOutcome.UnresolvedConflict)

        val noRemoteTs = ConflictResolver.checkOptimisticTimestamp(
            baseLocalUpdatedAtMs = 1_700_000_000_000L,
            remoteUpdatedAtMs = null,
            remoteSnapshot = "server-v2",
            entityLabel = "Course 'Kotlin'"
        )
        assertTrue(noRemoteTs is ConflictOutcome.UnresolvedConflict)
    }

    @Test
    fun conflictResolver_mergesLessonProgressMonotonically() {
        val merged = ConflictResolver.mergeLessonProgress(
            localCompleted = true,
            localCompletedAtMs = 2_000L,
            localLastAccessedMs = 5_000L,
            remoteCompleted = false,
            remoteCompletedAtMs = null,
            remoteLastAccessedMs = 8_000L
        )
        assertTrue(merged.completed)
        assertEquals(2_000L, merged.completedAtMs)
        assertEquals(8_000L, merged.lastAccessedAtMs)

        val bothCompleted = ConflictResolver.mergeLessonProgress(
            localCompleted = true,
            localCompletedAtMs = 9_000L,
            localLastAccessedMs = 9_500L,
            remoteCompleted = true,
            remoteCompletedAtMs = 3_000L,
            remoteLastAccessedMs = 4_000L
        )
        assertTrue(bothCompleted.completed)
        assertEquals(3_000L, bothCompleted.completedAtMs)
        assertEquals(9_500L, bothCompleted.lastAccessedAtMs)

        val neither = ConflictResolver.mergeLessonProgress(
            localCompleted = false,
            localCompletedAtMs = null,
            localLastAccessedMs = 1_000L,
            remoteCompleted = false,
            remoteCompletedAtMs = null,
            remoteLastAccessedMs = 2_000L
        )
        assertFalse(neither.completed)
        assertNull(neither.completedAtMs)
        assertEquals(2_000L, neither.lastAccessedAtMs)
    }

    @Test
    fun parseIsoToEpochMs_handlesUtcZAndPostgresOffsetTimestamps() {
        val zMs = ConflictResolver.parseIsoToEpochMs("2026-12-15T12:00:00Z")
        val plusZeroMs = ConflictResolver.parseIsoToEpochMs("2026-12-15T12:00:00+00:00")
        val microOffsetMs = ConflictResolver.parseIsoToEpochMs("2026-12-15T12:00:00.123456+00:00")
        val istOffsetMs = ConflictResolver.parseIsoToEpochMs("2026-12-15T17:30:00+05:30")

        assertEquals(zMs, plusZeroMs)
        assertEquals(zMs, istOffsetMs)
        assertEquals(microOffsetMs, zMs?.plus(123L))
        assertNull(ConflictResolver.parseIsoToEpochMs(""))
        assertNull(ConflictResolver.parseIsoToEpochMs("not-a-timestamp"))
    }
}
