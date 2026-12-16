package com.example.learnhub.sync

import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.time.OffsetDateTime
import kotlin.math.min

data class RetryDecision(
    val category: String,
    val isRetryable: Boolean,
    val sanitizedMessage: String
)

object BackoffCalculator {
    const val BASE_DELAY_MS = 15_000L
    const val MAX_DELAY_MS = 15 * 60_000L // 15 minutes

    /** Bounded exponential backoff: 15s, 30s, 60s, 120s, 240s... capped at 15 min. */
    fun nextDelayMs(retryCount: Int): Long {
        val safeAttempt = retryCount.coerceAtLeast(1).coerceAtMost(10)
        val multiplier = 1L shl (safeAttempt - 1)
        val raw = BASE_DELAY_MS * multiplier
        return min(raw, MAX_DELAY_MS)
    }

    fun nextAttemptTimestampMs(nowMs: Long, retryCount: Int): Long =
        nowMs + nextDelayMs(retryCount)
}

object SyncPayloadSanitizer {
    private val SENSITIVE_PATTERNS = listOf(
        Regex("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]+"),
        Regex("(?i)(access_token|refresh_token|password|api[_-]?key|service_role|authorization|cookie|otp)([\"'\\s:=]+)[^\\s\"',}]+"),
        Regex("(?im)^\\s*(url|headers)\\s*:.*$"),
        Regex("(?i)https?://[^\\s\"',)\\]]+")
    )

    fun sanitizeErrorMessage(raw: String?, maxLen: Int = 240): String {
        val initial = raw?.trim().orEmpty().ifEmpty { "Sync error" }
        var cleaned = initial
        for (pattern in SENSITIVE_PATTERNS) {
            cleaned = pattern.replace(cleaned) { match ->
                when {
                    match.value.trimStart().startsWith("url", ignoreCase = true) && match.groupValues.size >= 2 -> ""
                    match.value.trimStart().startsWith("headers", ignoreCase = true) && match.groupValues.size >= 2 -> ""
                    match.groupValues.size >= 3 -> "${match.groupValues[1]}${match.groupValues[2]}[REDACTED]"
                    match.groupValues.size == 2 -> "${match.groupValues[1]}[REDACTED]"
                    else -> "[REDACTED_URL]"
                }
            }
        }
        cleaned = cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { "Sync error" }
        return if (cleaned.length > maxLen) cleaned.take(maxLen) + "…" else cleaned
    }
}

object RetryClassifier {

    fun classify(throwable: Throwable): RetryDecision {
        val msg = SyncPayloadSanitizer.sanitizeErrorMessage(throwable.message)
        return when (throwable) {
            is SecurityException -> RetryDecision(
                category = SyncErrorCategory.PERMISSION_DENIED,
                isRetryable = false,
                sanitizedMessage = msg
            )
            is IllegalArgumentException -> RetryDecision(
                category = SyncErrorCategory.VALIDATION,
                isRetryable = false,
                sanitizedMessage = msg
            )
            is SocketTimeoutException, is UnknownHostException, is ConnectException, is HttpRequestException, is IOException ->
                RetryDecision(
                    category = SyncErrorCategory.TRANSIENT_NETWORK,
                    isRetryable = true,
                    sanitizedMessage = msg
                )
            is PostgrestRestException -> classifyPostgrest(throwable.statusCode, throwable.code, throwable.error.ifBlank { msg })
            is RestException -> classifyHttp(throwable.statusCode, throwable.error.ifBlank { msg })
            else -> {
                val lower = msg.lowercase()
                when {
                    "42501" in lower || "permission denied" in lower || "not authorized" in lower ->
                        RetryDecision(SyncErrorCategory.PERMISSION_DENIED, false, msg)
                    "23505" in lower || "duplicate key" in lower ->
                        RetryDecision(SyncErrorCategory.DUPLICATE, false, msg)
                    "timeout" in lower || "unable to resolve host" in lower || "connection" in lower || "network" in lower ->
                        RetryDecision(SyncErrorCategory.TRANSIENT_NETWORK, true, msg)
                    else -> RetryDecision(SyncErrorCategory.UNKNOWN, false, msg)
                }
            }
        }
    }

    fun classifyPostgrest(statusCode: Int, sqlState: String?, rawMessage: String): RetryDecision {
        val msg = SyncPayloadSanitizer.sanitizeErrorMessage(rawMessage)
        val code = sqlState.orEmpty().uppercase()
        return when {
            code == "42501" || statusCode == 403 ->
                RetryDecision(SyncErrorCategory.PERMISSION_DENIED, false, msg)
            statusCode == 401 ->
                RetryDecision(SyncErrorCategory.AUTH_REQUIRED, false, msg)
            code == "23505" ->
                RetryDecision(SyncErrorCategory.DUPLICATE, false, msg)
            code == "P0002" || statusCode == 404 ->
                RetryDecision(SyncErrorCategory.NOT_FOUND, false, msg)
            code == "22P02" || code == "22000" || code == "23514" || code == "23503" || statusCode == 400 || statusCode == 422 ->
                RetryDecision(SyncErrorCategory.VALIDATION, false, msg)
            code == "40001" || code == "40P01" || code == "57P03" || code.startsWith("08") ->
                RetryDecision(SyncErrorCategory.TRANSIENT_SERVER, true, msg)
            statusCode == 409 ->
                RetryDecision(SyncErrorCategory.CONFLICT, false, msg)
            statusCode == 408 || statusCode == 429 || statusCode in 500..599 ->
                RetryDecision(SyncErrorCategory.TRANSIENT_SERVER, true, msg)
            else -> classifyHttp(statusCode, msg)
        }
    }

    private fun classifyHttp(statusCode: Int, rawMessage: String): RetryDecision {
        val msg = SyncPayloadSanitizer.sanitizeErrorMessage(rawMessage)
        return when (statusCode) {
            401 -> RetryDecision(SyncErrorCategory.AUTH_REQUIRED, false, msg)
            403 -> RetryDecision(SyncErrorCategory.PERMISSION_DENIED, false, msg)
            404 -> RetryDecision(SyncErrorCategory.NOT_FOUND, false, msg)
            409 -> RetryDecision(SyncErrorCategory.CONFLICT, false, msg)
            400, 422 -> RetryDecision(SyncErrorCategory.VALIDATION, false, msg)
            408, 429, in 500..599 -> RetryDecision(SyncErrorCategory.TRANSIENT_SERVER, true, msg)
            else -> RetryDecision(SyncErrorCategory.UNKNOWN, false, msg)
        }
    }
}

sealed interface ConflictOutcome<out T> {
    data class ProceedLocal(val reason: String) : ConflictOutcome<Nothing>
    data class UseServer<T>(val value: T, val reason: String) : ConflictOutcome<T>
    data class Merged<T>(val value: T, val reason: String) : ConflictOutcome<T>
    data class UnresolvedConflict<T>(val serverSnapshot: T, val reason: String) : ConflictOutcome<T>
}

object ConflictResolver {

    fun parseIsoToEpochMs(iso: String?): Long? {
        if (iso.isNullOrBlank()) return null
        val trimmed = iso.trim()
        return try {
            OffsetDateTime.parse(trimmed).toInstant().toEpochMilli()
        } catch (_: Exception) {
            try {
                Instant.parse(trimmed).toEpochMilli()
            } catch (_: Exception) {
                null
            }
        }
    }

    /**
     * Optimistic timestamp check for mutable shared content (Courses, Sections, Lessons, Quizzes, Assignments, Announcements).
     * Never silently overwrites remote changes — including when version metadata is missing or invalid.
     */
    fun <T> checkOptimisticTimestamp(
        baseLocalUpdatedAtMs: Long?,
        remoteUpdatedAtMs: Long?,
        remoteSnapshot: T,
        entityLabel: String
    ): ConflictOutcome<T> {
        if (baseLocalUpdatedAtMs == null || baseLocalUpdatedAtMs <= 0L) {
            return ConflictOutcome.UnresolvedConflict(
                serverSnapshot = remoteSnapshot,
                reason = "$entityLabel cannot be overwritten safely because local base version timestamp is missing."
            )
        }
        if (remoteUpdatedAtMs == null || remoteUpdatedAtMs <= 0L) {
            return ConflictOutcome.UnresolvedConflict(
                serverSnapshot = remoteSnapshot,
                reason = "$entityLabel cannot be overwritten safely because server version timestamp is missing."
            )
        }
        // 1-second tolerance for clock skew / Postgres timestamp formatting
        return if (remoteUpdatedAtMs > baseLocalUpdatedAtMs + 1_000L) {
            ConflictOutcome.UnresolvedConflict(
                serverSnapshot = remoteSnapshot,
                reason = "$entityLabel was updated on the server after your local edit."
            )
        } else {
            ConflictOutcome.ProceedLocal("Local edit is based on the latest known version.")
        }
    }

    /** Monotonic merge for student lesson progress so completion is never accidentally lost across devices. */
    fun mergeLessonProgress(
        localCompleted: Boolean,
        localCompletedAtMs: Long?,
        localLastAccessedMs: Long,
        remoteCompleted: Boolean,
        remoteCompletedAtMs: Long?,
        remoteLastAccessedMs: Long
    ): MergedLessonProgress {
        val mergedCompleted = localCompleted || remoteCompleted
        val mergedCompletedAt = if (mergedCompleted) {
            listOfNotNull(localCompletedAtMs, remoteCompletedAtMs).minOrNull()
        } else {
            null
        }
        val mergedLastAccessed = maxOf(localLastAccessedMs, remoteLastAccessedMs)
        return MergedLessonProgress(
            completed = mergedCompleted,
            completedAtMs = mergedCompletedAt,
            lastAccessedAtMs = mergedLastAccessed
        )
    }

    /** Server is always authoritative for authorization-sensitive fields (enrollment status, grades, quiz results). */
    fun resolveAuthoritativeServerField(entityType: String): String =
        "Server authority applied for $entityType authorization-sensitive fields."
}

data class MergedLessonProgress(
    val completed: Boolean,
    val completedAtMs: Long?,
    val lastAccessedAtMs: Long
)
