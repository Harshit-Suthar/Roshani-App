package com.example.learnhub.auth

import com.example.learnhub.data.SupabaseProfile
import com.example.learnhub.data.SupabaseProfileRepository
import com.example.learnhub.data.UserDao
import com.example.learnhub.data.UserEntity
import com.example.learnhub.normalizeEmail
import com.example.learnhub.registerLocalUserProfile
import com.example.learnhub.syncAuthenticatedUserProfile
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.SignOutScope
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

sealed interface AuthResult {
    data class Authenticated(
        val supabaseUserId: String,
        val email: String,
        val userEntity: UserEntity
    ) : AuthResult

    data class LockedOut(
        val remainingSeconds: Long,
        val message: String
    ) : AuthResult

    data class Failure(
        val message: String,
        val remainingAttempts: Int? = null
    ) : AuthResult
}

sealed interface SessionRefreshResult {
    data class Refreshed(
        val session: UserSession,
        val keyVersion: String?,
        val rotationCount: Int?
    ) : SessionRefreshResult

    data class Unauthenticated(val reason: String) : SessionRefreshResult
    data class Error(val message: String) : SessionRefreshResult
}

interface AuthBackendGateway {
    suspend fun signInWithEmail(email: String, password: String): Pair<String, String>
    suspend fun signUpWithEmail(name: String, email: String, password: String): String?
    suspend fun fetchCurrentProfile(): SupabaseProfile
    suspend fun currentSession(): UserSession?
    suspend fun importSession(session: UserSession) {}
    suspend fun loadSessionFromStorage(): Boolean
    suspend fun refreshCurrentSession(): UserSession?
    suspend fun signOut(global: Boolean)
}

class SupabaseAuthBackendGateway(
    private val clientProvider: () -> SupabaseClient,
    private val profileRepositoryProvider: () -> SupabaseProfileRepository = { SupabaseProfileRepository() }
) : AuthBackendGateway {

    override suspend fun signInWithEmail(email: String, password: String): Pair<String, String> =
        withContext(Dispatchers.IO) {
            val auth = clientProvider().auth
            auth.signInWith(Email) {
                this.email = email
                this.password = password
            }
            val user = auth.currentUserOrNull()
                ?: throw IllegalStateException("No authenticated Supabase user found.")
            val userId = user.id.trim()
            require(userId.isNotEmpty()) { "Authenticated Supabase user UUID is missing." }
            val resolvedEmail = normalizeEmail(user.email?.takeIf { it.isNotBlank() } ?: email)
            userId to resolvedEmail
        }

    override suspend fun signUpWithEmail(name: String, email: String, password: String): String? =
        withContext(Dispatchers.IO) {
            val auth = clientProvider().auth
            val result = auth.signUpWith(Email) {
                this.email = email
                this.password = password
                data = buildJsonObject {
                    put("name", name.trim())
                }
            }
            (result?.id ?: auth.currentUserOrNull()?.id)?.trim()?.takeIf { it.isNotEmpty() }
        }

    override suspend fun fetchCurrentProfile(): SupabaseProfile = withContext(Dispatchers.IO) {
        profileRepositoryProvider().getCurrentUserProfile()
    }

    override suspend fun currentSession(): UserSession? {
        return clientProvider().auth.currentSessionOrNull()
    }

    override suspend fun importSession(session: UserSession) = withContext(Dispatchers.IO) {
        clientProvider().auth.importSession(
            session = session,
            autoRefresh = session.refreshToken.isNotBlank()
        )
    }

    override suspend fun loadSessionFromStorage(): Boolean = withContext(Dispatchers.IO) {
        clientProvider().auth.loadFromStorage()
    }

    override suspend fun refreshCurrentSession(): UserSession? = withContext(Dispatchers.IO) {
        val auth = clientProvider().auth
        auth.refreshCurrentSession()
        auth.currentSessionOrNull()
    }

    override suspend fun signOut(global: Boolean) = withContext(Dispatchers.IO) {
        val auth = clientProvider().auth
        auth.signOut(if (global) SignOutScope.GLOBAL else SignOutScope.LOCAL)
    }
}

class LearnHubAuthRepository(
    private val userDao: UserDao,
    private val authGateway: AuthBackendGateway,
    private val lockoutManager: BruteForceLockoutManager,
    private val backendSecurityService: BackendAuthSecurityService,
    private val encryptedSessionManager: EncryptedSessionManager? = null,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val sessionMutex = Mutex()
    @Volatile
    private var activeBackendTokenRecordId: String? = null
    @Volatile
    private var activeBackendRotationCount: Int? = null

    @OptIn(kotlin.time.ExperimentalTime::class)
    suspend fun loginWithEmail(email: String, password: String): AuthResult {
        val normalizedEmail = normalizeEmail(email)
        if (!EmailOtpManager.isValidEmailFormat(normalizedEmail) || password.isBlank()) {
            return AuthResult.Failure("Please enter a valid email and password.")
        }

        // 1. Client-side 15-minute brute-force lockout check
        val localLockout = lockoutManager.check(ACTION_PASSWORD_LOGIN, normalizedEmail)
        if (localLockout is LockoutCheckResult.Locked) {
            return AuthResult.LockedOut(
                remainingSeconds = localLockout.remainingSeconds,
                message = localLockout.formatUserMessage()
            )
        }

        // 2. Server-verified credential auth + IP/account brute-force lockout guard
        when (val guardLogin = backendSecurityService.loginWithPasswordGuard(normalizedEmail, password)) {
            is BackendCallResult.Success -> {
                val payload = guardLogin.data
                if (payload.isLocked) {
                    return AuthResult.LockedOut(
                        remainingSeconds = payload.remainingLockoutSeconds.coerceAtLeast(1L),
                        message = "Too many failed attempts. Account locked for 15 minutes."
                    )
                }
                val rawSession = payload.session?.toUserSession()
                if (!payload.authenticated || rawSession == null) {
                    return AuthResult.Failure("Authentication failed.")
                }
                val hydratedSession = if (rawSession.user != null || payload.userId.isNullOrBlank()) {
                    rawSession
                } else {
                    rawSession.copy(
                        user = UserInfo(
                            id = payload.userId,
                            aud = "authenticated",
                            email = normalizedEmail
                        )
                    )
                }
                val supabaseUserId = hydratedSession.user?.id?.trim().orEmpty()
                    .ifBlank { payload.userId?.trim().orEmpty() }
                if (supabaseUserId.isBlank()) {
                    return AuthResult.Failure("Authenticated session is missing Supabase user UUID.")
                }

                return try {
                    authGateway.importSession(hydratedSession)
                    val cloudProfile = authGateway.fetchCurrentProfile()
                    val syncedEmail = normalizeEmail(
                        hydratedSession.user?.email?.takeIf { it.isNotBlank() } ?: normalizedEmail
                    )
                    val userEntity = syncAuthenticatedUserProfile(
                        userDao = userDao,
                        supabaseUserId = supabaseUserId,
                        email = syncedEmail,
                        cloudProfile = cloudProfile
                    )
                    lockoutManager.recordSuccess(ACTION_PASSWORD_LOGIN, normalizedEmail)
                    sessionMutex.withLock {
                        activeBackendTokenRecordId = payload.tokenRecordId
                        activeBackendRotationCount = payload.rotationCount ?: 0
                    }
                    AuthResult.Authenticated(
                        supabaseUserId = supabaseUserId,
                        email = syncedEmail,
                        userEntity = userEntity
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    safeLocalSignOut()
                    AuthResult.Failure(
                        message = formatAuthFailure(e, remainingAttempts = null),
                        remainingAttempts = null
                    )
                }
            }
            is BackendCallResult.Rejected -> {
                if (guardLogin.httpStatus == 429) {
                    val remainingSec = (
                        guardLogin.remainingLockoutSeconds
                            ?: guardLogin.retryAfterSeconds
                            ?: 900L
                        ).coerceAtLeast(1L)
                    return AuthResult.LockedOut(
                        remainingSeconds = remainingSec,
                        message = guardLogin.message
                    )
                }
                val nextLocal = lockoutManager.recordFailure(ACTION_PASSWORD_LOGIN, normalizedEmail)
                return if (nextLocal is LockoutCheckResult.Locked) {
                    AuthResult.LockedOut(
                        remainingSeconds = nextLocal.remainingSeconds,
                        message = nextLocal.formatUserMessage()
                    )
                } else {
                    val remaining = guardLogin.remainingAttempts
                        ?: (nextLocal as? LockoutCheckResult.Allowed)?.remainingAttempts
                    val detail = if (remaining != null && remaining in 1..4) {
                        "${guardLogin.message} ($remaining attempt(s) left before 15-minute lockout)"
                    } else {
                        guardLogin.message
                    }
                    AuthResult.Failure(
                        message = detail,
                        remainingAttempts = remaining
                    )
                }
            }
            is BackendCallResult.Unavailable -> Unit
        }

        // 3. Compatibility fallback when auth-login-guard Edge Function is not deployed
        return try {
            val (supabaseUserId, syncedEmail) = authGateway.signInWithEmail(normalizedEmail, password)
            val cloudProfile = authGateway.fetchCurrentProfile()
            val userEntity = syncAuthenticatedUserProfile(
                userDao = userDao,
                supabaseUserId = supabaseUserId,
                email = syncedEmail,
                cloudProfile = cloudProfile
            )

            val activeSession = authGateway.currentSession()

            // Reset brute-force counters on successful login (using verified session Bearer token)
            lockoutManager.recordSuccess(ACTION_PASSWORD_LOGIN, normalizedEmail)
            backendSecurityService.checkLoginGuard(
                email = normalizedEmail,
                action = "record_success",
                actionType = ACTION_PASSWORD_LOGIN,
                bearerToken = activeSession?.accessToken
            )

            // Store AES-256-GCM encrypted token record on trusted backend
            activeSession?.let { session ->
                if (session.refreshToken.isNotBlank()) {
                    val stored = backendSecurityService.storeEncryptedToken(
                        accessToken = session.accessToken,
                        refreshToken = session.refreshToken,
                        provider = "email"
                    )
                    if (stored is BackendCallResult.Success) {
                        sessionMutex.withLock {
                            activeBackendTokenRecordId = stored.data.tokenRecordId
                            activeBackendRotationCount = stored.data.rotationCount ?: 0
                        }
                    }
                }
            }

            AuthResult.Authenticated(
                supabaseUserId = supabaseUserId,
                email = syncedEmail,
                userEntity = userEntity
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            safeLocalSignOut()

            val nextLocal = lockoutManager.recordFailure(ACTION_PASSWORD_LOGIN, normalizedEmail)
            if (nextLocal is LockoutCheckResult.Locked) {
                AuthResult.LockedOut(
                    remainingSeconds = nextLocal.remainingSeconds,
                    message = nextLocal.formatUserMessage()
                )
            } else {
                val remaining = (nextLocal as? LockoutCheckResult.Allowed)?.remainingAttempts
                AuthResult.Failure(
                    message = formatAuthFailure(e, remaining),
                    remainingAttempts = remaining
                )
            }
        }
    }

    suspend fun registerWithEmail(name: String, email: String, password: String): Result<String?> {
        val trimmedName = name.trim()
        val normalizedEmail = normalizeEmail(email)
        if (trimmedName.isBlank()) {
            return Result.failure(IllegalArgumentException("Full name is required."))
        }
        if (!EmailOtpManager.isValidEmailFormat(normalizedEmail)) {
            return Result.failure(IllegalArgumentException("Please enter a valid email address."))
        }
        if (password.length < 6) {
            return Result.failure(IllegalArgumentException("Password must be at least 6 characters."))
        }

        return try {
            val registeredId = authGateway.signUpWithEmail(trimmedName, normalizedEmail, password)
            if (registeredId != null) {
                registerLocalUserProfile(
                    userDao = userDao,
                    supabaseUserId = registeredId,
                    name = trimmedName,
                    email = normalizedEmail
                )
            }
            Result.success(registeredId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun completeExternalSessionSignIn(
        session: UserSession,
        backendTokenRecordId: String? = null
    ): AuthResult {
        val supabaseUserId = session.user?.id?.trim().orEmpty()
        if (supabaseUserId.isBlank()) {
            return AuthResult.Failure("Authenticated session is missing Supabase user UUID.")
        }
        return try {
            val cloudProfile = authGateway.fetchCurrentProfile()
            val email = normalizeEmail(session.user?.email.orEmpty())
            val userEntity = syncAuthenticatedUserProfile(
                userDao = userDao,
                supabaseUserId = supabaseUserId,
                email = email,
                cloudProfile = cloudProfile
            )

            sessionMutex.withLock {
                if (!backendTokenRecordId.isNullOrBlank()) {
                    activeBackendTokenRecordId = backendTokenRecordId
                    activeBackendRotationCount = 0
                } else if (session.refreshToken.isNotBlank()) {
                    val stored = backendSecurityService.storeEncryptedToken(
                        accessToken = session.accessToken,
                        refreshToken = session.refreshToken,
                        provider = "oauth_or_otp"
                    )
                    if (stored is BackendCallResult.Success) {
                        activeBackendTokenRecordId = stored.data.tokenRecordId
                        activeBackendRotationCount = stored.data.rotationCount ?: 0
                    }
                }
            }

            AuthResult.Authenticated(
                supabaseUserId = supabaseUserId,
                email = email,
                userEntity = userEntity
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            safeLocalSignOut()
            AuthResult.Failure("Profile synchronization failed: ${e.message ?: "Unknown error"}")
        }
    }

    @OptIn(kotlin.time.ExperimentalTime::class)
    suspend fun restoreSession(): AuthResult = sessionMutex.withLock {
        try {
            val loaded = authGateway.loadSessionFromStorage()
            if (!loaded) {
                return@withLock AuthResult.Failure("No saved session.")
            }

            var session = authGateway.currentSession()
                ?: return@withLock AuthResult.Failure("Session storage empty.")

            // Refresh token automatically if expired or within 60s of expiring
            val expiresAtMs = session.expiresAt.toEpochMilliseconds()
            if (expiresAtMs <= clock() + 60_000L) {
                val refreshed = refreshSessionLocked()
                if (refreshed is SessionRefreshResult.Refreshed) {
                    session = refreshed.session
                } else if (expiresAtMs <= clock()) {
                    encryptedSessionManager?.deleteSession()
                    return@withLock AuthResult.Failure("Session expired. Please login again.")
                }
            }

            val userId = session.user?.id?.trim().orEmpty()
            if (userId.isBlank()) {
                return@withLock AuthResult.Failure("Saved session missing user identifier.")
            }
            val cloudProfile = authGateway.fetchCurrentProfile()
            val email = normalizeEmail(session.user?.email.orEmpty())
            val userEntity = syncAuthenticatedUserProfile(
                userDao = userDao,
                supabaseUserId = userId,
                email = email,
                cloudProfile = cloudProfile
            )

            AuthResult.Authenticated(
                supabaseUserId = userId,
                email = email,
                userEntity = userEntity
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AuthResult.Failure(e.message ?: "Unable to restore session.")
        }
    }

    suspend fun refreshSession(): SessionRefreshResult = sessionMutex.withLock {
        refreshSessionLocked()
    }

    private suspend fun refreshSessionLocked(): SessionRefreshResult {
        val current = authGateway.currentSession()
            ?: return SessionRefreshResult.Unauthenticated("No active session to refresh.")

        return try {
            val refreshed = authGateway.refreshCurrentSession()
                ?: return SessionRefreshResult.Unauthenticated("Session refresh returned null.")

            val rotatedMeta = encryptedSessionManager?.rotateStorageKeyAndReencrypt(refreshed)

            val recordId = activeBackendTokenRecordId
            if (!recordId.isNullOrBlank()) {
                when (
                    val rotateResult = backendSecurityService.rotateEncryptedToken(
                        accessToken = refreshed.accessToken,
                        tokenRecordId = recordId,
                        newRefreshToken = refreshed.refreshToken,
                        previousRefreshToken = current.refreshToken,
                        expectedRotationCount = activeBackendRotationCount
                    )
                ) {
                    is BackendCallResult.Success -> {
                        activeBackendRotationCount = rotateResult.data.rotationCount
                            ?: ((activeBackendRotationCount ?: 0) + 1)
                    }
                    is BackendCallResult.Rejected -> {
                        if (rotateResult.httpStatus == 401 ||
                            rotateResult.code == "TOKEN_REVOKED" ||
                            rotateResult.code == "TOKEN_REUSE_DETECTED"
                        ) {
                            try {
                                authGateway.signOut(global = true)
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Exception) {
                            } finally {
                                activeBackendTokenRecordId = null
                                activeBackendRotationCount = null
                                encryptedSessionManager?.deleteSession()
                            }
                            return SessionRefreshResult.Unauthenticated(rotateResult.message)
                        }
                    }
                    is BackendCallResult.Unavailable -> Unit
                }
            }

            SessionRefreshResult.Refreshed(
                session = refreshed,
                keyVersion = rotatedMeta?.keyVersion,
                rotationCount = rotatedMeta?.rotationCount
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            SessionRefreshResult.Error(e.message ?: "Token refresh failed (using session ${current.tokenType}).")
        }
    }

    suspend fun logout(): Result<Unit> = sessionMutex.withLock {
        var cloudWarning: Throwable? = null
        try {
            val session = authGateway.currentSession()
            if (session != null) {
                backendSecurityService.revokeEncryptedTokens(
                    accessToken = session.accessToken,
                    tokenRecordId = activeBackendTokenRecordId
                )
            }
            authGateway.signOut(global = true)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            cloudWarning = e
        } finally {
            activeBackendTokenRecordId = null
            activeBackendRotationCount = null
            encryptedSessionManager?.deleteSession()
        }
        return@withLock if (cloudWarning == null) Result.success(Unit) else Result.failure(cloudWarning)
    }

    suspend fun updateUserRole(
        actorRole: String?,
        targetUser: UserEntity,
        newRole: String
    ): Result<Unit> {
        return try {
            val activeSession = authGateway.currentSession()
            val actorSupabaseId = activeSession?.user?.id?.trim().orEmpty()
            val targetSupabaseId = targetUser.supabaseUserId?.trim().orEmpty()

            AuthRoles.requireRoleChangeAuthorized(
                actorRole = actorRole,
                newRole = newRole,
                actorUserId = actorSupabaseId.ifEmpty { null },
                targetUserId = targetSupabaseId.ifEmpty { null }
            )
            val normalizedNewRole = AuthRoles.normalizeRole(newRole)

            // Fail-closed: backend authorization is mandatory for every role change.
            val activeToken = activeSession?.accessToken?.trim().orEmpty()
            if (activeToken.isEmpty()) {
                return Result.failure(
                    SecurityException("An active authenticated session is required for Admin role changes.")
                )
            }

            if (targetSupabaseId.isEmpty()) {
                return Result.failure(
                    IllegalStateException("Target user must have a verified Supabase user ID before modifying roles.")
                )
            }

            when (
                val res = backendSecurityService.adminUpdateUserRole(
                    accessToken = activeToken,
                    targetUserId = targetSupabaseId,
                    newRole = normalizedNewRole
                )
            ) {
                is BackendCallResult.Rejected -> {
                    return Result.failure(SecurityException(res.message))
                }
                is BackendCallResult.Unavailable -> {
                    return Result.failure(
                        IllegalStateException(
                            "Role update failed closed: authorization backend is unavailable (${res.message})."
                        )
                    )
                }
                is BackendCallResult.Success -> {
                    if (!res.data.updated) {
                        return Result.failure(
                            IllegalStateException("Backend authorization did not confirm role update.")
                        )
                    }
                }
            }

            userDao.updateUserRole(userId = targetUser.id, newRole = normalizedNewRole)
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun safeLocalSignOut() {
        try {
            authGateway.signOut(global = false)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Ignore secondary cleanup error
        }
    }

    private fun formatAuthFailure(error: Exception, remainingAttempts: Int?): String {
        val raw = error.message.orEmpty()
        val detail = when {
            raw.contains("invalid_credentials", ignoreCase = true) ->
                "Invalid email or password."
            raw.contains("email_not_confirmed", ignoreCase = true) ->
                "Please verify your email address before logging in."
            raw.contains("over_email_send_rate_limit", ignoreCase = true) ->
                "Email rate limit reached. Please wait before retrying."
            raw.isNotBlank() -> raw
            else -> "Please check your credentials."
        }
        return if (remainingAttempts != null && remainingAttempts in 1..4) {
            "$detail ($remainingAttempts attempt(s) left before 15-minute lockout)"
        } else {
            detail
        }
    }

    companion object {
        const val ACTION_PASSWORD_LOGIN = "password_login"
    }
}
