package com.example.learnhub.auth

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

data class OtpPolicy(
    val expirationMs: Long = DEFAULT_EXPIRATION_MS,
    val resendCooldownMs: Long = DEFAULT_RESEND_COOLDOWN_MS,
    val maxResends: Int = DEFAULT_MAX_RESENDS
) {
    init {
        require(expirationMs > 0L) { "expirationMs must be > 0" }
        require(resendCooldownMs > 0L) { "resendCooldownMs must be > 0" }
        require(maxResends >= 0) { "maxResends must be >= 0" }
    }

    companion object {
        const val DEFAULT_EXPIRATION_MS = 10L * 60_000L // 10 minutes
        const val DEFAULT_RESEND_COOLDOWN_MS = 60_000L // 60 seconds
        const val DEFAULT_MAX_RESENDS = 5
    }
}

@Serializable
data class OtpChallengeState(
    val email: String,
    val isSignUp: Boolean = false,
    val issuedAtMs: Long,
    val expiresAtMs: Long,
    val resendAvailableAtMs: Long,
    val resendCount: Int = 0
)

sealed interface OtpGatewaySendOutcome {
    data object Dispatched : OtpGatewaySendOutcome
    data class RateLimited(
        val retryAfterSeconds: Long,
        val message: String,
        val maxResendsReached: Boolean = false,
        val isLocked: Boolean = false
    ) : OtpGatewaySendOutcome
    data class Failure(val message: String) : OtpGatewaySendOutcome
}

sealed interface OtpGatewayVerifyOutcome {
    data class Verified(
        val userId: String,
        val email: String,
        val session: UserSession?,
        val backendTokenRecordId: String? = null
    ) : OtpGatewayVerifyOutcome
    data class InvalidCode(val message: String) : OtpGatewayVerifyOutcome
    data class Expired(val message: String) : OtpGatewayVerifyOutcome
    data class LockedOut(val remainingSeconds: Long, val message: String) : OtpGatewayVerifyOutcome
    data class Failure(val message: String) : OtpGatewayVerifyOutcome
}

interface OtpGateway {
    suspend fun sendOtp(email: String, isSignUp: Boolean): OtpGatewaySendOutcome
    suspend fun resendOtp(email: String, isSignUp: Boolean): OtpGatewaySendOutcome
    suspend fun verifyOtp(email: String, code: String, isSignUp: Boolean): OtpGatewayVerifyOutcome
}

class SupabaseOtpGateway(
    private val supabaseClientProvider: () -> SupabaseClient,
    private val backendSecurityService: BackendAuthSecurityService
) : OtpGateway {

    override suspend fun sendOtp(email: String, isSignUp: Boolean): OtpGatewaySendOutcome =
        dispatchViaBackend(email = email, isSignUp = isSignUp)

    override suspend fun resendOtp(email: String, isSignUp: Boolean): OtpGatewaySendOutcome =
        dispatchViaBackend(email = email, isSignUp = isSignUp)

    private suspend fun dispatchViaBackend(
        email: String,
        isSignUp: Boolean
    ): OtpGatewaySendOutcome = withContext(Dispatchers.IO) {
        val purpose = if (isSignUp) "signup" else "login"
        when (val result = backendSecurityService.sendEmailOtp(email = email, purpose = purpose)) {
            is BackendCallResult.Success -> OtpGatewaySendOutcome.Dispatched
            is BackendCallResult.Rejected -> {
                if (result.httpStatus == 429) {
                    val isLocked = result.code == "ACCOUNT_LOCKED"
                    val maxResendsReached = result.code == "OTP_MAX_RESENDS_EXCEEDED"
                    val retryAfter = (
                        result.retryAfterSeconds
                            ?: result.remainingLockoutSeconds
                            ?: if (isLocked) 900L else 60L
                        ).coerceAtLeast(1L)
                    OtpGatewaySendOutcome.RateLimited(
                        retryAfterSeconds = retryAfter,
                        message = result.message,
                        maxResendsReached = maxResendsReached,
                        isLocked = isLocked
                    )
                } else {
                    OtpGatewaySendOutcome.Failure(result.message)
                }
            }
            is BackendCallResult.Unavailable -> OtpGatewaySendOutcome.Failure(
                "OTP verification service unavailable: ${result.message}"
            )
        }
    }

    @OptIn(kotlin.time.ExperimentalTime::class)
    override suspend fun verifyOtp(
        email: String,
        code: String,
        isSignUp: Boolean
    ): OtpGatewayVerifyOutcome = withContext(Dispatchers.IO) {
        val type = if (isSignUp) "signup" else "email"
        when (val result = backendSecurityService.verifyEmailOtp(email = email, token = code, type = type)) {
            is BackendCallResult.Success -> {
                val payload = result.data
                if (!payload.verified || payload.userId.isBlank()) {
                    return@withContext OtpGatewayVerifyOutcome.Failure("OTP verification returned an incomplete response.")
                }
                val rawSession = payload.session?.toUserSession()
                val hydratedSession = rawSession?.let { session ->
                    if (session.user != null) {
                        session
                    } else {
                        session.copy(
                            user = UserInfo(
                                id = payload.userId,
                                aud = "authenticated",
                                email = email
                            )
                        )
                    }
                }
                if (hydratedSession != null && hydratedSession.accessToken.isNotBlank()) {
                    try {
                        supabaseClientProvider().auth.importSession(
                            session = hydratedSession,
                            autoRefresh = false
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        return@withContext OtpGatewayVerifyOutcome.Failure(
                            e.message ?: "Failed to activate verified OTP session."
                        )
                    }
                }
                OtpGatewayVerifyOutcome.Verified(
                    userId = payload.userId,
                    email = hydratedSession?.user?.email ?: email,
                    session = hydratedSession,
                    backendTokenRecordId = payload.tokenRecordId
                )
            }
            is BackendCallResult.Rejected -> {
                when {
                    result.httpStatus == 410 || result.code == "OTP_EXPIRED" ->
                        OtpGatewayVerifyOutcome.Expired(result.message)
                    result.httpStatus == 429 || result.code == "ACCOUNT_LOCKED" ->
                        OtpGatewayVerifyOutcome.LockedOut(
                            remainingSeconds = (result.remainingLockoutSeconds ?: result.retryAfterSeconds ?: 900L).coerceAtLeast(1L),
                            message = result.message
                        )
                    result.httpStatus == 401 || result.code == "INVALID_OTP" ->
                        OtpGatewayVerifyOutcome.InvalidCode(result.message)
                    else ->
                        OtpGatewayVerifyOutcome.Failure(result.message)
                }
            }
            is BackendCallResult.Unavailable ->
                OtpGatewayVerifyOutcome.Failure("OTP verification service unavailable: ${result.message}")
        }
    }
}

sealed interface OtpActionResult {
    data class Sent(
        val email: String,
        val expiresAtEpochMs: Long,
        val resendAvailableAtEpochMs: Long,
        val remainingResends: Int
    ) : OtpActionResult

    data class Verified(
        val userId: String,
        val email: String,
        val session: UserSession?,
        val backendTokenRecordId: String? = null
    ) : OtpActionResult

    data class InvalidOtp(
        val message: String,
        val remainingAttempts: Int
    ) : OtpActionResult

    data class ExpiredOtp(
        val message: String
    ) : OtpActionResult

    data class ResendRestricted(
        val message: String,
        val retryAfterSeconds: Long,
        val maxResendsReached: Boolean
    ) : OtpActionResult

    data class LockedOut(
        val remainingSeconds: Long,
        val message: String
    ) : OtpActionResult

    data class Error(
        val message: String
    ) : OtpActionResult
}

class EmailOtpManager(
    private val gateway: OtpGateway,
    private val storage: KeyValueStorage,
    private val lockoutManager: BruteForceLockoutManager,
    val policy: OtpPolicy = OtpPolicy(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val json: Json = Json { ignoreUnknownKeys = true }
) {

    fun getActiveChallenge(email: String): OtpChallengeState? {
        val normalized = email.trim().lowercase()
        val raw = storage.getString(challengeKey(normalized)) ?: return null
        return runCatching {
            json.decodeFromString(OtpChallengeState.serializer(), raw)
        }.getOrNull()
    }

    suspend fun sendOtp(
        email: String,
        isSignUp: Boolean = false,
        isResend: Boolean = false
    ): OtpActionResult {
        val normalized = email.trim().lowercase()
        if (!isValidEmailFormat(normalized)) {
            return OtpActionResult.Error("Please enter a valid email address.")
        }

        val lockout = lockoutManager.check(ACTION_OTP_VERIFY, normalized)
        if (lockout is LockoutCheckResult.Locked) {
            return OtpActionResult.LockedOut(
                remainingSeconds = lockout.remainingSeconds,
                message = lockout.formatUserMessage()
            )
        }

        val now = clock()
        val existing = getActiveChallenge(normalized)

        if (existing != null) {
            if (existing.resendAvailableAtMs > now) {
                val waitSeconds = ((existing.resendAvailableAtMs - now + 999L) / 1000L).coerceAtLeast(1L)
                return OtpActionResult.ResendRestricted(
                    message = "Please wait ${waitSeconds}s before requesting another OTP.",
                    retryAfterSeconds = waitSeconds,
                    maxResendsReached = false
                )
            }

            val notExpired = existing.expiresAtMs > now
            if (notExpired && existing.resendCount >= policy.maxResends) {
                val remainingWindowSec = ((existing.expiresAtMs - now + 999L) / 1000L).coerceAtLeast(1L)
                return OtpActionResult.ResendRestricted(
                    message = "Maximum OTP resends (${policy.maxResends}) reached. Try again after current OTP expires.",
                    retryAfterSeconds = remainingWindowSec,
                    maxResendsReached = true
                )
            }
        }

        val dispatchResult = if (isResend) {
            gateway.resendOtp(normalized, isSignUp)
        } else {
            gateway.sendOtp(normalized, isSignUp)
        }

        return when (dispatchResult) {
            is OtpGatewaySendOutcome.RateLimited -> {
                if (dispatchResult.isLocked) {
                    OtpActionResult.LockedOut(
                        remainingSeconds = dispatchResult.retryAfterSeconds,
                        message = dispatchResult.message
                    )
                } else {
                    OtpActionResult.ResendRestricted(
                        message = dispatchResult.message,
                        retryAfterSeconds = dispatchResult.retryAfterSeconds,
                        maxResendsReached = dispatchResult.maxResendsReached
                    )
                }
            }
            is OtpGatewaySendOutcome.Failure -> OtpActionResult.Error(dispatchResult.message)
            OtpGatewaySendOutcome.Dispatched -> {
                val nextResendCount = if (existing != null && existing.expiresAtMs > now) {
                    existing.resendCount + 1
                } else {
                    0
                }
                val newState = OtpChallengeState(
                    email = normalized,
                    isSignUp = isSignUp,
                    issuedAtMs = now,
                    expiresAtMs = now + policy.expirationMs,
                    resendAvailableAtMs = now + policy.resendCooldownMs,
                    resendCount = nextResendCount
                )
                storage.putString(
                    challengeKey(normalized),
                    json.encodeToString(OtpChallengeState.serializer(), newState)
                )
                OtpActionResult.Sent(
                    email = normalized,
                    expiresAtEpochMs = newState.expiresAtMs,
                    resendAvailableAtEpochMs = newState.resendAvailableAtMs,
                    remainingResends = (policy.maxResends - nextResendCount).coerceAtLeast(0)
                )
            }
        }
    }

    suspend fun verifyOtp(
        email: String,
        code: String,
        isSignUp: Boolean = false
    ): OtpActionResult {
        val normalized = email.trim().lowercase()
        val trimmedCode = code.trim()

        if (!isValidEmailFormat(normalized)) {
            return OtpActionResult.Error("Please enter a valid email address.")
        }

        val lockout = lockoutManager.check(ACTION_OTP_VERIFY, normalized)
        if (lockout is LockoutCheckResult.Locked) {
            return OtpActionResult.LockedOut(
                remainingSeconds = lockout.remainingSeconds,
                message = lockout.formatUserMessage()
            )
        }

        if (!OTP_CODE_REGEX.matches(trimmedCode)) {
            return when (val next = lockoutManager.recordFailure(ACTION_OTP_VERIFY, normalized)) {
                is LockoutCheckResult.Locked -> OtpActionResult.LockedOut(
                    remainingSeconds = next.remainingSeconds,
                    message = next.formatUserMessage()
                )
                is LockoutCheckResult.Allowed -> OtpActionResult.InvalidOtp(
                    message = "Enter a valid 6 to 8 digit OTP code.",
                    remainingAttempts = next.remainingAttempts
                )
            }
        }

        val active = getActiveChallenge(normalized)
        val now = clock()
        if (active != null && now > active.expiresAtMs) {
            return OtpActionResult.ExpiredOtp(
                "This OTP has expired. Please request a new verification code."
            )
        }

        return when (val outcome = gateway.verifyOtp(normalized, trimmedCode, isSignUp)) {
            is OtpGatewayVerifyOutcome.Verified -> {
                lockoutManager.recordSuccess(ACTION_OTP_VERIFY, normalized)
                storage.remove(challengeKey(normalized))
                OtpActionResult.Verified(
                    userId = outcome.userId,
                    email = outcome.email,
                    session = outcome.session,
                    backendTokenRecordId = outcome.backendTokenRecordId
                )
            }
            is OtpGatewayVerifyOutcome.Expired -> OtpActionResult.ExpiredOtp(outcome.message)
            is OtpGatewayVerifyOutcome.LockedOut -> OtpActionResult.LockedOut(
                remainingSeconds = outcome.remainingSeconds,
                message = outcome.message
            )
            is OtpGatewayVerifyOutcome.InvalidCode -> {
                when (val next = lockoutManager.recordFailure(ACTION_OTP_VERIFY, normalized)) {
                    is LockoutCheckResult.Locked -> OtpActionResult.LockedOut(
                        remainingSeconds = next.remainingSeconds,
                        message = next.formatUserMessage()
                    )
                    is LockoutCheckResult.Allowed -> OtpActionResult.InvalidOtp(
                        message = "${outcome.message} (${next.remainingAttempts} attempt(s) remaining)",
                        remainingAttempts = next.remainingAttempts
                    )
                }
            }
            is OtpGatewayVerifyOutcome.Failure -> OtpActionResult.Error(outcome.message)
        }
    }

    fun clearChallenge(email: String) {
        storage.remove(challengeKey(email.trim().lowercase()))
    }

    private fun challengeKey(email: String): String = "otp_challenge_$email"

    companion object {
        const val ACTION_OTP_VERIFY = "otp_verify"
        private val EMAIL_REGEX = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
        private val OTP_CODE_REGEX = Regex("^\\d{6,8}$")

        fun isValidEmailFormat(email: String): Boolean = EMAIL_REGEX.matches(email.trim())
    }
}
