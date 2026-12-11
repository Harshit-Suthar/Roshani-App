package com.example.learnhub.auth

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

data class BruteForcePolicy(
    val maxFailedAttempts: Int = DEFAULT_MAX_FAILED_ATTEMPTS,
    val lockoutDurationMs: Long = DEFAULT_LOCKOUT_DURATION_MS,
    val attemptWindowMs: Long = DEFAULT_ATTEMPT_WINDOW_MS
) {
    init {
        require(maxFailedAttempts > 0) { "maxFailedAttempts must be > 0" }
        require(lockoutDurationMs > 0) { "lockoutDurationMs must be > 0" }
        require(attemptWindowMs > 0) { "attemptWindowMs must be > 0" }
    }

    companion object {
        const val DEFAULT_MAX_FAILED_ATTEMPTS = 5
        const val DEFAULT_LOCKOUT_DURATION_MS = 15L * 60_000L // 15 minutes
        const val DEFAULT_ATTEMPT_WINDOW_MS = 15L * 60_000L
    }
}

@Serializable
data class BruteForceRecord(
    val failedAttempts: Int = 0,
    val firstFailedAtMs: Long = 0L,
    val lastFailedAtMs: Long = 0L,
    val lockedUntilMs: Long = 0L,
    val lockoutCount: Int = 0
)

sealed interface LockoutCheckResult {
    data class Allowed(
        val failedAttempts: Int,
        val remainingAttempts: Int
    ) : LockoutCheckResult

    data class Locked(
        val remainingMs: Long,
        val lockedUntilEpochMs: Long,
        val failedAttempts: Int
    ) : LockoutCheckResult {
        val remainingSeconds: Long
            get() = ((remainingMs + 999L) / 1000L).coerceAtLeast(1L)

        fun formatUserMessage(): String {
            val mins = remainingSeconds / 60L
            val secs = remainingSeconds % 60L
            return if (mins > 0) {
                "Too many failed attempts. Account locked for ${mins}m ${secs}s."
            } else {
                "Too many failed attempts. Account locked for ${secs}s."
            }
        }
    }
}

class BruteForceLockoutManager(
    private val storage: KeyValueStorage,
    val policy: BruteForcePolicy = BruteForcePolicy(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val json: Json = Json { ignoreUnknownKeys = true }
) {

    fun check(action: String, email: String): LockoutCheckResult {
        val key = storageKey(action, email)
        val record = readRecord(key) ?: return LockoutCheckResult.Allowed(
            failedAttempts = 0,
            remainingAttempts = policy.maxFailedAttempts
        )
        val now = clock()

        if (record.lockedUntilMs > now) {
            return LockoutCheckResult.Locked(
                remainingMs = record.lockedUntilMs - now,
                lockedUntilEpochMs = record.lockedUntilMs,
                failedAttempts = record.failedAttempts
            )
        }

        // Lockout expired or attempt window elapsed -> reset stored counters cleanly
        val lockoutExpired = record.lockedUntilMs in 1..now
        val windowExpired = record.lastFailedAtMs > 0L && (now - record.lastFailedAtMs) > policy.attemptWindowMs
        if (lockoutExpired || windowExpired) {
            storage.remove(key)
            return LockoutCheckResult.Allowed(
                failedAttempts = 0,
                remainingAttempts = policy.maxFailedAttempts
            )
        }

        return LockoutCheckResult.Allowed(
            failedAttempts = record.failedAttempts,
            remainingAttempts = (policy.maxFailedAttempts - record.failedAttempts).coerceAtLeast(0)
        )
    }

    fun recordFailure(action: String, email: String): LockoutCheckResult {
        val current = check(action, email)
        if (current is LockoutCheckResult.Locked) {
            return current
        }

        val key = storageKey(action, email)
        val now = clock()
        val existing = readRecord(key)
        val baseFailures = if (current is LockoutCheckResult.Allowed) current.failedAttempts else 0
        val nextFailures = baseFailures + 1
        val shouldLock = nextFailures >= policy.maxFailedAttempts
        val lockedUntil = if (shouldLock) now + policy.lockoutDurationMs else 0L

        val nextRecord = BruteForceRecord(
            failedAttempts = nextFailures,
            firstFailedAtMs = if (baseFailures == 0 || existing == null) now else existing.firstFailedAtMs,
            lastFailedAtMs = now,
            lockedUntilMs = lockedUntil,
            lockoutCount = if (shouldLock) (existing?.lockoutCount ?: 0) + 1 else (existing?.lockoutCount ?: 0)
        )
        storage.putString(key, json.encodeToString(BruteForceRecord.serializer(), nextRecord))

        return if (shouldLock) {
            LockoutCheckResult.Locked(
                remainingMs = policy.lockoutDurationMs,
                lockedUntilEpochMs = lockedUntil,
                failedAttempts = nextFailures
            )
        } else {
            LockoutCheckResult.Allowed(
                failedAttempts = nextFailures,
                remainingAttempts = (policy.maxFailedAttempts - nextFailures).coerceAtLeast(0)
            )
        }
    }

    fun recordSuccess(action: String, email: String) {
        storage.remove(storageKey(action, email))
    }

    private fun readRecord(key: String): BruteForceRecord? {
        val raw = storage.getString(key) ?: return null
        return runCatching {
            json.decodeFromString(BruteForceRecord.serializer(), raw)
        }.getOrNull()
    }

    private fun storageKey(action: String, email: String): String {
        val normalizedEmail = email.trim().lowercase()
        val normalizedAction = action.trim().lowercase()
        return "bf_lockout_${normalizedAction}_$normalizedEmail"
    }
}
