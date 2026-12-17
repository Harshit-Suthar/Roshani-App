package com.example.learnhub

import com.example.learnhub.auth.AuthBackendGateway
import com.example.learnhub.auth.AuthResult
import com.example.learnhub.auth.AuthRoles
import com.example.learnhub.auth.BackendAdminUpdateRoleResponse
import com.example.learnhub.auth.BackendAuthSecurityService
import com.example.learnhub.auth.BackendCallResult
import com.example.learnhub.auth.BackendLoginGuardResponse
import com.example.learnhub.auth.BackendOAuthCallbackResponse
import com.example.learnhub.auth.BackendOAuthInitResponse
import com.example.learnhub.auth.BackendOtpSendResponse
import com.example.learnhub.auth.BackendOtpVerifyResponse
import com.example.learnhub.auth.BackendSessionDto
import com.example.learnhub.auth.BackendTokenSessionResponse
import com.example.learnhub.auth.BruteForceLockoutManager
import com.example.learnhub.auth.BruteForcePolicy
import com.example.learnhub.auth.EmailOtpManager
import com.example.learnhub.auth.EncryptedSessionManager
import com.example.learnhub.auth.GoogleOAuthGateway
import com.example.learnhub.auth.GoogleOAuthManager
import com.example.learnhub.auth.GoogleOAuthProviderDisabledException
import com.example.learnhub.auth.GoogleOAuthResult
import com.example.learnhub.auth.HmacCsrfTokenCodec
import com.example.learnhub.auth.HmacSha256Signer
import com.example.learnhub.auth.InMemoryKeyValueStorage
import com.example.learnhub.auth.JvmAesGcmTokenCipher
import com.example.learnhub.auth.LearnHubAuthRepository
import com.example.learnhub.auth.LockoutCheckResult
import com.example.learnhub.auth.OAuthCallbackParams
import com.example.learnhub.auth.OAuthCsrfStateManager
import com.example.learnhub.auth.OtpActionResult
import com.example.learnhub.auth.OtpGateway
import com.example.learnhub.auth.OtpGatewaySendOutcome
import com.example.learnhub.auth.OtpGatewayVerifyOutcome
import com.example.learnhub.auth.OtpPolicy
import com.example.learnhub.auth.SessionRefreshResult
import com.example.learnhub.auth.SupabaseOtpGateway
import com.example.learnhub.auth.TamperedTokenException
import com.example.learnhub.auth.UnauthorizedRoleChangeException
import com.example.learnhub.data.SupabaseProfile
import com.example.learnhub.data.UserDao
import com.example.learnhub.data.UserEntity
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import kotlin.time.Instant

@OptIn(kotlin.time.ExperimentalTime::class)
class AuthSecurityTest {

    private val testPkceChallenge = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCdE"

    private class FakeUserDao : UserDao {
        private val users = MutableStateFlow<List<UserEntity>>(emptyList())
        private var nextId = 1

        override suspend fun insertUserInternal(user: UserEntity): Long {
            val assignedId = if (user.id == 0) nextId++ else user.id
            val stored = user.copy(id = assignedId)
            users.value = users.value + stored
            return assignedId.toLong()
        }

        override suspend fun updateUserById(
            userId: Int,
            name: String,
            email: String,
            phone: String,
            bio: String,
            role: String,
            supabaseUserId: String?
        ): Int {
            var updated = 0
            users.value = users.value.map { existing ->
                if (existing.id == userId) {
                    updated++
                    existing.copy(
                        name = name,
                        email = email,
                        phone = phone,
                        bio = bio,
                        role = role,
                        supabaseUserId = supabaseUserId
                    )
                } else {
                    existing
                }
            }
            return updated
        }

        override fun getUserBySupabaseId(supabaseUserId: String): Flow<UserEntity?> {
            return users.map { list -> list.firstOrNull { it.supabaseUserId == supabaseUserId } }
        }

        override suspend fun getUserBySupabaseIdOnce(supabaseUserId: String): UserEntity? {
            return users.value.firstOrNull { it.supabaseUserId == supabaseUserId }
        }

        override fun getAllUsers(): Flow<List<UserEntity>> = users

        override suspend fun updateUser(
            userId: Int,
            name: String,
            phone: String,
            bio: String,
            role: String
        ) {
            users.value = users.value.map {
                if (it.id == userId) it.copy(name = name, phone = phone, bio = bio, role = role) else it
            }
        }

        override suspend fun updateUserRole(userId: Int, newRole: String, updatedAt: Long) {
            users.value = users.value.map {
                if (it.id == userId) it.copy(role = newRole, lastUpdatedAt = updatedAt) else it
            }
        }

        override suspend fun updateUserAccountStatusBySupabaseId(
            supabaseUserId: String,
            accountStatus: String,
            updatedAt: Long
        ) {
            users.value = users.value.map {
                if (it.supabaseUserId == supabaseUserId) {
                    it.copy(accountStatus = accountStatus, lastUpdatedAt = updatedAt)
                } else it
            }
        }

        override suspend fun updateUserProfileFieldsBySupabaseId(
            supabaseUserId: String,
            name: String,
            phone: String,
            bio: String,
            updatedAt: Long
        ) {
            users.value = users.value.map {
                if (it.supabaseUserId == supabaseUserId) {
                    it.copy(name = name, phone = phone, bio = bio, lastUpdatedAt = updatedAt)
                } else it
            }
        }

        override fun getUsersByRoles(roles: List<String>): Flow<List<UserEntity>> {
            return users.map { list -> list.filter { it.role in roles } }
        }

        override suspend fun deleteAllUsers() {
            users.value = emptyList()
        }
    }

    private data class LoginGuardInvocation(
        val email: String,
        val action: String,
        val actionType: String,
        val bearerToken: String?
    )

    private data class RotateInvocation(
        val accessToken: String,
        val tokenRecordId: String,
        val newRefreshToken: String,
        val previousRefreshToken: String?,
        val expectedRotationCount: Int?
    )

    private class FakeBackendSecurityService : BackendAuthSecurityService {
        var googleProviderEnabled = true
        var unavailableAuthSettings = false
        var unavailableOAuthInit = false
        var unavailableOAuthCallback = false
        var failOAuthCallbackAsRejected = false
        var oauthRejectCode = "CSRF_SIGNATURE_MISMATCH"
        var lastCodeChallenge: String? = null
        var backendLocked = false
        var usePasswordGuardEndpoint = false
        var passwordGuardResponse: BackendCallResult<BackendLoginGuardResponse>? = null
        var otpSendResponse: BackendCallResult<BackendOtpSendResponse>? = null
        var otpVerifyResponse: BackendCallResult<BackendOtpVerifyResponse>? = null
        var rejectRoleUpdateAs403 = false
        var unavailableRoleUpdate = false
        var throwCancellationOnRoleUpdate = false
        var confirmRoleUpdated = true
        var rejectRotateWithReuse = false
        val rotatedRecords = mutableListOf<RotateInvocation>()
        val revokedTokens = mutableListOf<String>()
        val loginGuardCalls = mutableListOf<LoginGuardInvocation>()
        val verifiedOAuthAccessTokens = mutableListOf<String>()
        var issuedState: String = "signed-payload.valid-hmac"
        var expiresAtMs: Long = Long.MAX_VALUE

        override suspend fun isGoogleOAuthEnabled(): BackendCallResult<Boolean> {
            if (unavailableAuthSettings) {
                return BackendCallResult.Unavailable("Auth settings endpoint unreachable.")
            }
            return BackendCallResult.Success(googleProviderEnabled)
        }

        override suspend fun initGoogleOAuth(
            redirectUri: String,
            clientNonce: String,
            codeChallenge: String
        ): BackendCallResult<BackendOAuthInitResponse> {
            lastCodeChallenge = codeChallenge
            if (unavailableOAuthInit) {
                return BackendCallResult.Unavailable("Edge Function unavailable.")
            }
            return BackendCallResult.Success(
                BackendOAuthInitResponse(
                    state = issuedState,
                    expiresAtMs = expiresAtMs,
                    authorizationUrl = "https://example.supabase.co/auth/v1/authorize?provider=google&state=$issuedState&code_challenge=$codeChallenge"
                )
            )
        }

        override suspend fun verifyOAuthCallback(
            accessToken: String,
            state: String,
            clientNonce: String,
            redirectUri: String
        ): BackendCallResult<BackendOAuthCallbackResponse> {
            verifiedOAuthAccessTokens += accessToken
            if (unavailableOAuthCallback) {
                return BackendCallResult.Unavailable("OAuth callback endpoint unreachable.")
            }
            if (accessToken.isBlank()) {
                return BackendCallResult.Rejected(401, "MISSING_TOKEN", "Access token required.")
            }
            if (failOAuthCallbackAsRejected) {
                return BackendCallResult.Rejected(403, oauthRejectCode, "OAuth verification rejected.")
            }
            return BackendCallResult.Success(
                BackendOAuthCallbackResponse(
                    verified = true,
                    stateId = "state-1",
                    provider = "google",
                    encryptedTokenRecordId = "rec-1"
                )
            )
        }

        override suspend fun loginWithPasswordGuard(
            email: String,
            password: String
        ): BackendCallResult<BackendLoginGuardResponse> {
            if (!usePasswordGuardEndpoint) {
                return BackendCallResult.Unavailable("Fallback to FakeAuthBackendGateway enabled for unit test.")
            }
            return passwordGuardResponse
                ?: BackendCallResult.Rejected(401, "INVALID_CREDENTIALS", "Invalid email or password.", remainingAttempts = 4)
        }

        override suspend fun checkLoginGuard(
            email: String,
            action: String,
            actionType: String,
            bearerToken: String?
        ): BackendCallResult<BackendLoginGuardResponse> {
            loginGuardCalls += LoginGuardInvocation(email, action, actionType, bearerToken)
            return if (backendLocked) {
                BackendCallResult.Success(
                    BackendLoginGuardResponse(
                        isLocked = true,
                        failedAttempts = 5,
                        remainingAttempts = 0,
                        remainingLockoutSeconds = 900
                    )
                )
            } else {
                BackendCallResult.Success(BackendLoginGuardResponse(isLocked = false))
            }
        }

        override suspend fun sendEmailOtp(
            email: String,
            purpose: String
        ): BackendCallResult<BackendOtpSendResponse> {
            return otpSendResponse ?: BackendCallResult.Success(
                BackendOtpSendResponse(
                    challengeId = "chal-1",
                    expiresAt = "2026-12-14T12:00:00Z",
                    resendAvailableAt = "2026-12-14T11:51:00Z",
                    cooldownSeconds = 60L,
                    remainingResends = 5
                )
            )
        }

        override suspend fun verifyEmailOtp(
            email: String,
            token: String,
            type: String
        ): BackendCallResult<BackendOtpVerifyResponse> {
            return otpVerifyResponse ?: BackendCallResult.Rejected(401, "INVALID_OTP", "Invalid verification code.")
        }

        override suspend fun storeEncryptedToken(
            accessToken: String,
            refreshToken: String,
            provider: String
        ): BackendCallResult<BackendTokenSessionResponse> {
            return BackendCallResult.Success(
                BackendTokenSessionResponse(tokenRecordId = "tok-rec-1", keyVersion = "v1", rotationCount = 0)
            )
        }

        override suspend fun rotateEncryptedToken(
            accessToken: String,
            tokenRecordId: String,
            newRefreshToken: String,
            previousRefreshToken: String?,
            expectedRotationCount: Int?
        ): BackendCallResult<BackendTokenSessionResponse> {
            rotatedRecords += RotateInvocation(
                accessToken = accessToken,
                tokenRecordId = tokenRecordId,
                newRefreshToken = newRefreshToken,
                previousRefreshToken = previousRefreshToken,
                expectedRotationCount = expectedRotationCount
            )
            if (rejectRotateWithReuse) {
                return BackendCallResult.Rejected(
                    401,
                    "TOKEN_REUSE_DETECTED",
                    "Refresh token reuse detected; token family revoked."
                )
            }
            return BackendCallResult.Success(
                BackendTokenSessionResponse(tokenRecordId = tokenRecordId, rotationCount = rotatedRecords.size)
            )
        }

        override suspend fun revokeEncryptedTokens(
            accessToken: String,
            tokenRecordId: String?
        ): BackendCallResult<BackendTokenSessionResponse> {
            revokedTokens += accessToken
            return BackendCallResult.Success(BackendTokenSessionResponse(revoked = true, revokedCount = 1))
        }

        override suspend fun adminUpdateUserRole(
            accessToken: String,
            targetUserId: String,
            newRole: String
        ): BackendCallResult<BackendAdminUpdateRoleResponse> {
            if (throwCancellationOnRoleUpdate) {
                throw CancellationException("role update cancelled")
            }
            if (unavailableRoleUpdate) {
                return BackendCallResult.Unavailable("Authorization service unreachable.")
            }
            if (rejectRoleUpdateAs403) {
                return BackendCallResult.Rejected(403, "FORBIDDEN_ROLE", "Admin role required.")
            }
            return BackendCallResult.Success(BackendAdminUpdateRoleResponse(updated = confirmRoleUpdated))
        }
    }

    private inner class FakeAuthBackendGateway : AuthBackendGateway {
        var nextLoginError: Exception? = null
        var nextSignUpError: Exception? = null
        var nextLoadStorageError: Exception? = null
        var nextRefreshError: Exception? = null
        var refreshDelayMs: Long = 0L
        var activeSession: UserSession? = null
        var refreshedSession: UserSession? = null
        var refreshedSessionsQueue = ArrayDeque<UserSession>()
        var loadFromStorageResult = false
        var signOutError: Exception? = null
        var signOutCalls = 0
        var lastSignOutGlobal: Boolean? = null
        val profilesById = mutableMapOf<String, SupabaseProfile>()
        val credentialsToUser = mutableMapOf<Pair<String, String>, Pair<String, String>>()

        override suspend fun signInWithEmail(email: String, password: String): Pair<String, String> {
            nextLoginError?.let { throw it }
            val match = credentialsToUser[email to password]
                ?: throw IllegalStateException("invalid_credentials")
            activeSession = buildSession(match.first, match.second, "access-1", "refresh-1")
            return match
        }

        override suspend fun signUpWithEmail(name: String, email: String, password: String): String {
            nextSignUpError?.let { throw it }
            return "new-user-uuid"
        }

        override suspend fun fetchCurrentProfile(): SupabaseProfile {
            val uid = activeSession?.user?.id ?: throw IllegalStateException("No session")
            return profilesById[uid] ?: throw IllegalStateException("Profile missing for $uid")
        }

        override suspend fun currentSession(): UserSession? = activeSession

        override suspend fun importSession(session: UserSession) {
            activeSession = session
        }

        override suspend fun loadSessionFromStorage(): Boolean {
            nextLoadStorageError?.let { throw it }
            return loadFromStorageResult
        }

        override suspend fun refreshCurrentSession(): UserSession? {
            if (refreshDelayMs > 0L) delay(refreshDelayMs)
            nextRefreshError?.let { throw it }
            val next = if (refreshedSessionsQueue.isNotEmpty()) {
                refreshedSessionsQueue.removeFirst()
            } else {
                refreshedSession ?: return null
            }
            activeSession = next
            return next
        }

        override suspend fun signOut(global: Boolean) {
            signOutCalls++
            lastSignOutGlobal = global
            signOutError?.let { throw it }
            activeSession = null
        }
    }

    private fun buildSession(
        userId: String,
        email: String,
        accessToken: String,
        refreshToken: String,
        expiresAtMs: Long = 2_000_000_000_000L
    ): UserSession {
        return UserSession(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresIn = 3600L,
            tokenType = "bearer",
            user = UserInfo(
                id = userId,
                aud = "authenticated",
                email = email
            ),
            expiresAt = Instant.fromEpochMilliseconds(expiresAtMs)
        )
    }

    @Test
    fun googleOAuth_pkceAndCsrf_succeedsAndSignsOutLocalIfBackendRejects() = runBlocking {
        val now = 1_700_000_000_000L
        val storage = InMemoryKeyValueStorage()
        val csrfManager = OAuthCsrfStateManager(storage = storage, clock = { now })
        val backend = FakeBackendSecurityService().apply {
            issuedState = "hmac-signed-state-abc"
            expiresAtMs = now + 300_000L
        }
        val expectedSession = buildSession("google-uid-1", "student@learnhub.com", "at-g", "rt-g")
        var localSignOutCount = 0
        val gateway = object : GoogleOAuthGateway {
            override fun buildSupabaseGoogleAuthorizeUrl(redirectToWithState: String): String =
                "https://auth.example.com?redirect_to=$redirectToWithState&code_challenge=$testPkceChallenge&code_challenge_method=s256"

            override suspend fun exchangePkceCodeForSession(code: String): UserSession {
                assertEquals("pkce-code-123", code)
                return expectedSession
            }

            override suspend fun signInWithIdToken(idToken: String, nonce: String?): UserSession {
                return expectedSession
            }

            override suspend fun signOutLocal() {
                localSignOutCount++
            }
        }

        val manager = GoogleOAuthManager(csrfManager, backend, gateway)
        val launch = manager.prepareGoogleOAuthLaunch()
        assertEquals("hmac-signed-state-abc", launch.state)
        assertEquals(testPkceChallenge, backend.lastCodeChallenge)

        val callback = OAuthCallbackParams.fromUrlString(
            "learnhub://auth-callback?code=pkce-code-123&csrf_state=hmac-signed-state-abc"
        )!!
        val success = manager.handleOAuthCallback(callback)
        assertTrue(success is GoogleOAuthResult.Success)
        assertEquals("google-uid-1", (success as GoogleOAuthResult.Success).userId)
        assertEquals(listOf("at-g"), backend.verifiedOAuthAccessTokens)
        assertEquals(0, localSignOutCount)

        // Backend callback rejection triggers local session cleanup and fails
        manager.prepareGoogleOAuthLaunch()
        backend.failOAuthCallbackAsRejected = true
        backend.oauthRejectCode = "FORBIDDEN_CLIENT_IDENTITY_FIELDS"
        val rejected = manager.handleOAuthCallback(callback)
        assertTrue(rejected is GoogleOAuthResult.Failure)
        assertEquals("FORBIDDEN_CLIENT_IDENTITY_FIELDS", (rejected as GoogleOAuthResult.Failure).code)
        assertEquals(1, localSignOutCount)

        // Error callback failure case
        manager.prepareGoogleOAuthLaunch()
        val failedCallback = OAuthCallbackParams.fromUrlString(
            "learnhub://auth-callback?error=access_denied&error_description=User+cancelled"
        )!!
        val failure = manager.handleOAuthCallback(failedCallback)
        assertTrue(failure is GoogleOAuthResult.Failure)
        assertEquals("access_denied", (failure as GoogleOAuthResult.Failure).code)

        // ID token failure & success
        assertTrue(manager.signInWithIdToken("   ") is GoogleOAuthResult.Failure)
        assertTrue(manager.signInWithIdToken("valid-id-token", "nonce-1") is GoogleOAuthResult.Success)
    }

    @Test
    fun googleOAuth_failsClosedOnBackendUnavailable_missingPkce_andConflictingCallbackParams() = runBlocking {
        val now = 1_700_000_000_000L
        val storage = InMemoryKeyValueStorage()
        val csrfManager = OAuthCsrfStateManager(storage = storage, clock = { now })
        val backend = FakeBackendSecurityService().apply {
            issuedState = "hmac-state-failclosed"
            expiresAtMs = now + 300_000L
        }
        var pkceExchanges = 0
        var localSignOuts = 0
        var returnChallenge = testPkceChallenge
        val gateway = object : GoogleOAuthGateway {
            override fun buildSupabaseGoogleAuthorizeUrl(redirectToWithState: String): String =
                "https://auth.example.com?redirect_to=$redirectToWithState&code_challenge=$returnChallenge"

            override suspend fun exchangePkceCodeForSession(code: String): UserSession {
                pkceExchanges++
                return buildSession("uid-fc", "fc@learnhub.com", "at-fc", "rt-fc")
            }

            override suspend fun signInWithIdToken(idToken: String, nonce: String?) =
                buildSession("uid-fc", "fc@learnhub.com", "at-fc", "rt-fc")

            override suspend fun signOutLocal() {
                localSignOuts++
            }
        }
        val manager = GoogleOAuthManager(csrfManager, backend, gateway)

        // 1. Missing/malformed PKCE code_challenge throws SecurityException
        returnChallenge = "too-short"
        var pkceRejected = false
        try {
            manager.prepareGoogleOAuthLaunch()
        } catch (_: SecurityException) {
            pkceRejected = true
        }
        assertTrue("Malformed PKCE code_challenge must fail closed", pkceRejected)
        returnChallenge = testPkceChallenge

        // 2. Backend init Unavailable must fail closed (never downgrade to local nonce state)
        backend.unavailableOAuthInit = true
        var initFailedClosed = false
        try {
            manager.prepareGoogleOAuthLaunch()
        } catch (_: SecurityException) {
            initFailedClosed = true
        }
        assertTrue("Backend unavailable during OAuth init must fail closed", initFailedClosed)
        backend.unavailableOAuthInit = false

        // 3. Conflicting query/fragment callback params rejected before PKCE exchange
        manager.prepareGoogleOAuthLaunch()
        val conflictParams = OAuthCallbackParams.fromUrlString(
            "learnhub://auth-callback?code=c1&code=c2&csrf_state=hmac-state-failclosed"
        )!!
        assertTrue(conflictParams.hasConflict)
        val conflictRes = manager.handleOAuthCallback(conflictParams)
        assertTrue(conflictRes is GoogleOAuthResult.Failure)
        assertEquals("INVALID_CALLBACK_PARAMS", (conflictRes as GoogleOAuthResult.Failure).code)
        assertEquals(0, pkceExchanges)

        val dualStateConflict = OAuthCallbackParams.fromUrlString(
            "learnhub://auth-callback?code=c1&csrf_state=s1&state=s2"
        )!!
        assertTrue(dualStateConflict.hasConflict)

        // 4. Backend verifyOAuthCallback Unavailable must fail closed AND signOutLocal()
        manager.prepareGoogleOAuthLaunch()
        backend.unavailableOAuthCallback = true
        val callbackUnavailableRes = manager.handleOAuthCallback(
            OAuthCallbackParams("learnhub", "auth-callback", code = "pkce-code", state = "hmac-state-failclosed")
        )
        assertTrue(callbackUnavailableRes is GoogleOAuthResult.Failure)
        assertEquals("OAUTH_BACKEND_UNAVAILABLE", (callbackUnavailableRes as GoogleOAuthResult.Failure).code)
        assertEquals(1, localSignOuts)
    }

    @Test
    fun googleOAuth_preflightBlocksLaunchWhenGoogleProviderDisabledOrSettingsUnavailable() = runBlocking {
        val now = 1_700_000_000_000L
        val storage = InMemoryKeyValueStorage()
        val csrfManager = OAuthCsrfStateManager(storage = storage, clock = { now })
        val backend = FakeBackendSecurityService()
        val gateway = object : GoogleOAuthGateway {
            override fun buildSupabaseGoogleAuthorizeUrl(redirectToWithState: String): String =
                "https://auth.example.com?redirect_to=$redirectToWithState&code_challenge=$testPkceChallenge"

            override suspend fun exchangePkceCodeForSession(code: String): UserSession =
                buildSession("u", "u@learnhub.com", "a", "r")

            override suspend fun signInWithIdToken(idToken: String, nonce: String?): UserSession =
                buildSession("u", "u@learnhub.com", "a", "r")
        }
        val manager = GoogleOAuthManager(csrfManager, backend, gateway)

        backend.googleProviderEnabled = false
        var disabledThrown = false
        try {
            manager.prepareGoogleOAuthLaunch()
        } catch (_: GoogleOAuthProviderDisabledException) {
            disabledThrown = true
        }
        assertTrue("Disabled Google provider must fail before opening browser", disabledThrown)
        assertNull("initGoogleOAuth must not run when Google provider is disabled", backend.lastCodeChallenge)
        assertNull(
            "CSRF state must not be stored when Google provider is disabled",
            storage.getString("pending_oauth_csrf_request")
        )

        backend.googleProviderEnabled = true
        backend.unavailableAuthSettings = true
        var unavailableThrown = false
        try {
            manager.prepareGoogleOAuthLaunch()
        } catch (_: SecurityException) {
            unavailableThrown = true
        }
        assertTrue("Auth settings unavailability must fail closed", unavailableThrown)
        assertNull(backend.lastCodeChallenge)
    }

    @Test
    fun invalidCsrfState_missingTamperedExpiredAndReplayed_allRejected() = runBlocking {
        var now = 1_700_000_000_000L
        val storage = InMemoryKeyValueStorage()
        val csrfManager = OAuthCsrfStateManager(storage = storage, clock = { now })
        val backend = FakeBackendSecurityService().apply {
            issuedState = "valid-state-token"
            expiresAtMs = now + 60_000L
        }
        var pkceExchanges = 0
        val gateway = object : GoogleOAuthGateway {
            override fun buildSupabaseGoogleAuthorizeUrl(redirectToWithState: String) =
                "https://auth.example.com?redirect_to=$redirectToWithState&code_challenge=$testPkceChallenge"
            override suspend fun exchangePkceCodeForSession(code: String): UserSession {
                pkceExchanges++
                return buildSession("u", "u@learnhub.com", "a", "r")
            }
            override suspend fun signInWithIdToken(idToken: String, nonce: String?) =
                buildSession("u", "u@learnhub.com", "a", "r")
        }
        val manager = GoogleOAuthManager(csrfManager, backend, gateway)

        // 1. Missing CSRF state
        manager.prepareGoogleOAuthLaunch()
        val missingRes = manager.handleOAuthCallback(
            OAuthCallbackParams("learnhub", "auth-callback", code = "abc", state = null)
        )
        assertEquals("MISSING_CSRF_STATE", (missingRes as GoogleOAuthResult.Failure).code)

        // 2. Tampered CSRF state
        manager.prepareGoogleOAuthLaunch()
        val tamperedRes = manager.handleOAuthCallback(
            OAuthCallbackParams("learnhub", "auth-callback", code = "abc", state = "tampered-state")
        )
        assertEquals("INVALID_CSRF_STATE", (tamperedRes as GoogleOAuthResult.Failure).code)

        // 3. Replay after consumption
        val replayRes = manager.handleOAuthCallback(
            OAuthCallbackParams("learnhub", "auth-callback", code = "abc", state = "valid-state-token")
        )
        assertEquals("NO_PENDING_OAUTH", (replayRes as GoogleOAuthResult.Failure).code)

        // 4. Expired CSRF state
        manager.prepareGoogleOAuthLaunch()
        now += 61_000L
        val expiredRes = manager.handleOAuthCallback(
            OAuthCallbackParams("learnhub", "auth-callback", code = "abc", state = "valid-state-token")
        )
        assertEquals("EXPIRED_CSRF_STATE", (expiredRes as GoogleOAuthResult.Failure).code)

        assertEquals(0, pkceExchanges)

        // 5. Cryptographic HMAC-SHA256 codec tamper & expiry check
        val signer = HmacSha256Signer("0123456789abcdef0123456789abcdef".toByteArray())
        val codec = HmacCsrfTokenCodec(signer, clock = { now })
        val signed = codec.createSignedState("sid-1", "google", "learnhub://auth-callback", "nonce-1", ttlMs = 30_000L)
        assertTrue(codec.verifySignedState(signed, "google", "learnhub://auth-callback").isSuccess)
        assertTrue(codec.verifySignedState(signed.dropLast(2) + "xx").isFailure)
        now += 31_000L
        assertTrue(codec.verifySignedState(signed).isFailure)
    }

    @Test
    fun emailOtp_invalidExpiredAndResendRestrictions_handledCorrectly() = runBlocking {
        var now = 1_700_000_000_000L
        val storage = InMemoryKeyValueStorage()
        val lockout = BruteForceLockoutManager(storage, BruteForcePolicy(maxFailedAttempts = 5), clock = { now })
        val otpPolicy = OtpPolicy(expirationMs = 600_000L, resendCooldownMs = 60_000L, maxResends = 2)

        val expectedCode = "654321"
        val gateway = object : OtpGateway {
            override suspend fun sendOtp(email: String, isSignUp: Boolean) = OtpGatewaySendOutcome.Dispatched
            override suspend fun resendOtp(email: String, isSignUp: Boolean) = OtpGatewaySendOutcome.Dispatched
            override suspend fun verifyOtp(email: String, code: String, isSignUp: Boolean): OtpGatewayVerifyOutcome {
                return if (code == expectedCode) {
                    OtpGatewayVerifyOutcome.Verified(
                        userId = "otp-user-1",
                        email = email,
                        session = buildSession("otp-user-1", email, "at-otp", "rt-otp")
                    )
                } else {
                    OtpGatewayVerifyOutcome.InvalidCode("Invalid OTP token.")
                }
            }
        }

        val otpManager = EmailOtpManager(gateway, storage, lockout, otpPolicy, clock = { now })

        val sent = otpManager.sendOtp("student@learnhub.com")
        assertTrue(sent is OtpActionResult.Sent)

        val earlyResend = otpManager.sendOtp("student@learnhub.com", isResend = true)
        assertTrue(earlyResend is OtpActionResult.ResendRestricted)
        assertFalse((earlyResend as OtpActionResult.ResendRestricted).maxResendsReached)

        now += 61_000L
        assertTrue(otpManager.sendOtp("student@learnhub.com", isResend = true) is OtpActionResult.Sent)
        now += 61_000L
        assertTrue(otpManager.sendOtp("student@learnhub.com", isResend = true) is OtpActionResult.Sent)
        now += 61_000L
        val maxResendBlocked = otpManager.sendOtp("student@learnhub.com", isResend = true)
        assertTrue(maxResendBlocked is OtpActionResult.ResendRestricted)
        assertTrue((maxResendBlocked as OtpActionResult.ResendRestricted).maxResendsReached)

        // Calling sendOtp with isResend=false must NOT bypass maxResends while challenge is unexpired
        val bypassAttempt = otpManager.sendOtp("student@learnhub.com", isResend = false)
        assertTrue(bypassAttempt is OtpActionResult.ResendRestricted)
        assertTrue((bypassAttempt as OtpActionResult.ResendRestricted).maxResendsReached)

        val invalid = otpManager.verifyOtp("student@learnhub.com", "000000")
        assertTrue(invalid is OtpActionResult.InvalidOtp)
        assertEquals(4, (invalid as OtpActionResult.InvalidOtp).remainingAttempts)

        now += 700_000L
        val expired = otpManager.verifyOtp("student@learnhub.com", expectedCode)
        assertTrue(expired is OtpActionResult.ExpiredOtp)

        assertTrue(otpManager.sendOtp("student@learnhub.com") is OtpActionResult.Sent)
        val verified = otpManager.verifyOtp("student@learnhub.com", expectedCode)
        assertTrue(verified is OtpActionResult.Verified)
        assertEquals("otp-user-1", (verified as OtpActionResult.Verified).userId)
    }

    @Test
    fun supabaseOtpGateway_routesThroughBackendAndFailsClosed() = runBlocking {
        val backend = FakeBackendSecurityService()
        val dummyProvider: () -> SupabaseClient = {
            error("SupabaseClient should not be invoked when backend rejects or returns no session")
        }
        val gateway = SupabaseOtpGateway(dummyProvider, backend)

        // Dispatch success
        assertEquals(OtpGatewaySendOutcome.Dispatched, gateway.sendOtp("stu@learnhub.com", isSignUp = false))

        // Locked out 429 from auth-otp-send
        backend.otpSendResponse = BackendCallResult.Rejected(
            httpStatus = 429,
            code = "ACCOUNT_LOCKED",
            message = "Locked for 15 minutes.",
            remainingLockoutSeconds = 900L
        )
        val lockedSend = gateway.sendOtp("stu@learnhub.com", isSignUp = false)
        assertTrue(lockedSend is OtpGatewaySendOutcome.RateLimited)
        assertTrue((lockedSend as OtpGatewaySendOutcome.RateLimited).isLocked)
        assertEquals(900L, lockedSend.retryAfterSeconds)

        // Max resends 429 from auth-otp-send
        backend.otpSendResponse = BackendCallResult.Rejected(
            httpStatus = 429,
            code = "OTP_MAX_RESENDS_EXCEEDED",
            message = "Max resends reached.",
            retryAfterSeconds = 500L
        )
        val maxResend = gateway.resendOtp("stu@learnhub.com", isSignUp = false)
        assertTrue(maxResend is OtpGatewaySendOutcome.RateLimited)
        assertTrue((maxResend as OtpGatewaySendOutcome.RateLimited).maxResendsReached)

        // Unavailable fails closed (never falls back to direct GoTrue)
        backend.otpSendResponse = BackendCallResult.Unavailable("Offline")
        assertTrue(gateway.sendOtp("stu@learnhub.com", isSignUp = false) is OtpGatewaySendOutcome.Failure)

        // Verify expired (410), locked (429), and unavailable
        backend.otpVerifyResponse = BackendCallResult.Rejected(410, "OTP_EXPIRED", "Expired.")
        assertTrue(gateway.verifyOtp("stu@learnhub.com", "123456", false) is OtpGatewayVerifyOutcome.Expired)

        backend.otpVerifyResponse = BackendCallResult.Rejected(429, "ACCOUNT_LOCKED", "Locked.", remainingLockoutSeconds = 900L)
        val verifyLocked = gateway.verifyOtp("stu@learnhub.com", "123456", false)
        assertTrue(verifyLocked is OtpGatewayVerifyOutcome.LockedOut)
        assertEquals(900L, (verifyLocked as OtpGatewayVerifyOutcome.LockedOut).remainingSeconds)

        backend.otpVerifyResponse = BackendCallResult.Unavailable("Offline")
        assertTrue(gateway.verifyOtp("stu@learnhub.com", "123456", false) is OtpGatewayVerifyOutcome.Failure)

        // Verify success with null session preserves tokenRecordId & userId without touching SupabaseClient
        backend.otpVerifyResponse = BackendCallResult.Success(
            BackendOtpVerifyResponse(
                verified = true,
                userId = "otp-uid-backend",
                tokenRecordId = "otp-tok-rec-1",
                session = null
            )
        )
        val ok = gateway.verifyOtp("stu@learnhub.com", "123456", false)
        assertTrue(ok is OtpGatewayVerifyOutcome.Verified)
        assertEquals("otp-tok-rec-1", (ok as OtpGatewayVerifyOutcome.Verified).backendTokenRecordId)
    }

    @Test
    fun tokenEncryption_aes256Gcm_roundTripRotationAndTamperRejection() = runBlocking {
        val cipher = JvmAesGcmTokenCipher()
        val storage = InMemoryKeyValueStorage()
        val sessionMgr = EncryptedSessionManager(storage, cipher)

        val session = buildSession("uid-1", "admin@learnhub.com", "secret-jwt-access", "secret-refresh-token")
        sessionMgr.saveSession(session)

        val rawStored = storage.getString("encrypted_user_session")!!
        assertFalse(rawStored.contains("secret-jwt-access"))
        assertFalse(rawStored.contains("secret-refresh-token"))

        val loaded = sessionMgr.loadSession()
        assertNotNull(loaded)
        assertEquals("secret-refresh-token", loaded?.refreshToken)

        val rotatedMeta = sessionMgr.rotateStorageKeyAndReencrypt()
        assertEquals("v2", rotatedMeta?.keyVersion)
        assertEquals(1, rotatedMeta?.rotationCount)
        assertEquals("secret-refresh-token", sessionMgr.loadSession()?.refreshToken)

        // Tampering with stored metadata userId must fail per-user AAD verification
        val storedMeta = storage.getString("encrypted_user_session_meta")!!
        val userTamperedMeta = storedMeta.replace("\"uid-1\"", "\"uid-2\"")
        assertNotEquals(storedMeta, userTamperedMeta)
        storage.putString("encrypted_user_session_meta", userTamperedMeta)
        assertNull("User ID tampering must fail per-user AAD binding", sessionMgr.loadSession())

        // Tampering with metadata keyVersion must also fail verification
        sessionMgr.saveSession(session)
        val freshMeta = storage.getString("encrypted_user_session_meta")!!
        val kvTamperedMeta = freshMeta.replace("\"keyVersion\":\"v2\"", "\"keyVersion\":\"v9\"")
        assertNotEquals(freshMeta, kvTamperedMeta)
        storage.putString("encrypted_user_session_meta", kvTamperedMeta)
        assertNull("Key version swap must be rejected", sessionMgr.loadSession())

        // Raw cipher AAD & ciphertext tampering detection
        val payload = cipher.encrypt("sensitive-refresh-token", "aad:user-1")
        val cipherBytes = Base64.getDecoder().decode(payload.ciphertextBase64)
        cipherBytes[0] = (cipherBytes[0].toInt() xor 0xFF).toByte()
        val tamperedPayload = payload.copy(
            ciphertextBase64 = Base64.getEncoder().encodeToString(cipherBytes)
        )

        var tamperCaught = false
        try {
            cipher.decrypt(tamperedPayload, "aad:user-1")
        } catch (_: TamperedTokenException) {
            tamperCaught = true
        }
        assertTrue("Tampered AES-256-GCM ciphertext must throw TamperedTokenException", tamperCaught)

        sessionMgr.saveSession(session)
        val rawAgain = storage.getString("encrypted_user_session")!!
        val corruptedStored = rawAgain.let {
            val idx = it.indexOf("ciphertextBase64")
            it.substring(0, idx + 25) + "AAAA" + it.substring(idx + 29)
        }
        storage.putString("encrypted_user_session", corruptedStored)
        assertNull(sessionMgr.loadSession())
        assertNull(storage.getString("encrypted_user_session"))
    }

    @Test
    fun bruteForceLockout_locksFor15Minutes_sendsBearerOnSuccess_andUnlocksAfterExpiry() = runBlocking {
        var now = 1_700_000_000_000L
        val storage = InMemoryKeyValueStorage()
        val lockout = BruteForceLockoutManager(
            storage = storage,
            policy = BruteForcePolicy(maxFailedAttempts = 5, lockoutDurationMs = 15L * 60_000L),
            clock = { now }
        )
        val userDao = FakeUserDao()
        val backend = FakeBackendSecurityService()
        val gateway = FakeAuthBackendGateway().apply {
            credentialsToUser["user@learnhub.com" to "CorrectPass1!"] = "u-1" to "user@learnhub.com"
            profilesById["u-1"] = SupabaseProfile("u-1", "User One", role = "Student")
        }
        val repo = LearnHubAuthRepository(
            userDao = userDao,
            authGateway = gateway,
            lockoutManager = lockout,
            backendSecurityService = backend,
            clock = { now }
        )

        repeat(4) {
            val res = repo.loginWithEmail("user@learnhub.com", "WrongPass")
            assertTrue(res is AuthResult.Failure)
        }

        val fifth = repo.loginWithEmail("user@learnhub.com", "WrongPass")
        assertTrue(fifth is AuthResult.LockedOut)
        assertEquals(900L, (fifth as AuthResult.LockedOut).remainingSeconds)

        now += 5 * 60_000L
        val blockedEvenValid = repo.loginWithEmail("user@learnhub.com", "CorrectPass1!")
        assertTrue(blockedEvenValid is AuthResult.LockedOut)

        now += 10 * 60_000L + 1L
        val unlockedLogin = repo.loginWithEmail("user@learnhub.com", "CorrectPass1!")
        assertTrue(unlockedLogin is AuthResult.Authenticated)
        val checkAfter = lockout.check(LearnHubAuthRepository.ACTION_PASSWORD_LOGIN, "user@learnhub.com")
        assertTrue(checkAfter is LockoutCheckResult.Allowed)
        assertEquals(0, (checkAfter as LockoutCheckResult.Allowed).failedAttempts)

        val successGuardCall = backend.loginGuardCalls.last { it.action == "record_success" }
        assertEquals("access-1", successGuardCall.bearerToken)
        assertFalse(
            "Unauthenticated record_failure must never be sent by Android client",
            backend.loginGuardCalls.any { it.action == "record_failure" }
        )
    }

    @Test
    fun loginWithPasswordGuard_enforcesServer429_401_andImportsVerifiedSession() = runBlocking {
        val now = 1_700_000_000_000L
        val storage = InMemoryKeyValueStorage()
        val lockout = BruteForceLockoutManager(storage, clock = { now })
        val userDao = FakeUserDao()
        val gateway = FakeAuthBackendGateway().apply {
            profilesById["guard-uid-1"] = SupabaseProfile("guard-uid-1", "Guarded User", role = "Student")
        }
        val backend = FakeBackendSecurityService().apply {
            usePasswordGuardEndpoint = true
        }
        val repo = LearnHubAuthRepository(
            userDao = userDao,
            authGateway = gateway,
            lockoutManager = lockout,
            backendSecurityService = backend,
            clock = { now }
        )

        // 401 failure returns remaining attempts
        backend.passwordGuardResponse = BackendCallResult.Rejected(
            httpStatus = 401,
            code = "INVALID_CREDENTIALS",
            message = "Invalid email or password.",
            remainingAttempts = 3
        )
        val rejected = repo.loginWithEmail("guard@learnhub.com", "BadPass!")
        assertTrue(rejected is AuthResult.Failure)
        assertEquals(3, (rejected as AuthResult.Failure).remainingAttempts)

        // 429 lockout maps to LockedOut immediately
        backend.passwordGuardResponse = BackendCallResult.Rejected(
            httpStatus = 429,
            code = "ACCOUNT_LOCKED",
            message = "Too many failed attempts. Account locked for 15 minutes.",
            remainingLockoutSeconds = 900L
        )
        val locked = repo.loginWithEmail("guard@learnhub.com", "BadPass!")
        assertTrue(locked is AuthResult.LockedOut)
        assertEquals(900L, (locked as AuthResult.LockedOut).remainingSeconds)

        // 200 success imports session, syncs Room, and tracks backend tokenRecordId
        backend.passwordGuardResponse = BackendCallResult.Success(
            BackendLoginGuardResponse(
                isLocked = false,
                authenticated = true,
                userId = "guard-uid-1",
                tokenRecordId = "guard-rec-1",
                rotationCount = 0,
                session = BackendSessionDto(
                    accessToken = "guard-at-1",
                    refreshToken = "guard-rt-1",
                    expiresIn = 3600L,
                    user = UserInfo(id = "guard-uid-1", aud = "authenticated", email = "guard@learnhub.com")
                )
            )
        )
        val ok = repo.loginWithEmail("guard@learnhub.com", "GoodPass1!")
        assertTrue(ok is AuthResult.Authenticated)
        assertEquals("guard-uid-1", (ok as AuthResult.Authenticated).supabaseUserId)
        assertEquals("guard-at-1", gateway.currentSession()?.accessToken)
    }

    @Test
    fun sessionRefreshAndLogout_rotatesWithTracking_handlesReuseAndCleansUpOnFailure() = runBlocking {
        val now = 1_700_000_000_000L
        val storage = InMemoryKeyValueStorage()
        val cipher = JvmAesGcmTokenCipher()
        val encryptedMgr = EncryptedSessionManager(storage, cipher, clock = { now })
        val backend = FakeBackendSecurityService()
        val userDao = FakeUserDao()
        val gateway = FakeAuthBackendGateway().apply {
            credentialsToUser["faculty@learnhub.com" to "Pass123!"] = "fac-1" to "faculty@learnhub.com"
            profilesById["fac-1"] = SupabaseProfile("fac-1", "Prof. Rao", role = "Faculty")
            refreshedSession = buildSession("fac-1", "faculty@learnhub.com", "access-2", "refresh-2")
        }

        val repo = LearnHubAuthRepository(
            userDao = userDao,
            authGateway = gateway,
            lockoutManager = BruteForceLockoutManager(storage, clock = { now }),
            backendSecurityService = backend,
            encryptedSessionManager = encryptedMgr,
            clock = { now }
        )

        val login = repo.loginWithEmail("faculty@learnhub.com", "Pass123!")
        assertTrue(login is AuthResult.Authenticated)
        encryptedMgr.saveSession(gateway.currentSession()!!)

        // Refresh tracks previousRefreshToken & expectedRotationCount
        val refreshed = repo.refreshSession()
        assertTrue(refreshed is SessionRefreshResult.Refreshed)
        val refreshData = refreshed as SessionRefreshResult.Refreshed
        assertEquals("access-2", refreshData.session.accessToken)
        assertEquals("v2", refreshData.keyVersion)
        assertEquals(1, backend.rotatedRecords.size)
        assertEquals("refresh-1", backend.rotatedRecords[0].previousRefreshToken)
        assertEquals("refresh-2", backend.rotatedRecords[0].newRefreshToken)
        assertEquals(0, backend.rotatedRecords[0].expectedRotationCount)

        // Concurrent refreshSession calls are serialized by Mutex (no overlapping rotationCount=1)
        gateway.refreshDelayMs = 40L
        gateway.refreshedSessionsQueue.addLast(buildSession("fac-1", "faculty@learnhub.com", "access-2b", "refresh-2b"))
        gateway.refreshedSessionsQueue.addLast(buildSession("fac-1", "faculty@learnhub.com", "access-2c", "refresh-2c"))
        val concurrent = listOf(
            async { repo.refreshSession() },
            async { repo.refreshSession() }
        ).awaitAll()
        assertTrue(concurrent.all { it is SessionRefreshResult.Refreshed })
        assertEquals(3, backend.rotatedRecords.size)
        assertEquals(listOf(0, 1, 2), backend.rotatedRecords.map { it.expectedRotationCount })
        gateway.refreshDelayMs = 0L

        // Token reuse detection (401 from backend) triggers global signout + wipes local session
        backend.rejectRotateWithReuse = true
        gateway.refreshedSession = buildSession("fac-1", "faculty@learnhub.com", "access-3", "refresh-3")
        val reuseResult = repo.refreshSession()
        assertTrue(reuseResult is SessionRefreshResult.Unauthenticated)
        assertEquals(1, gateway.signOutCalls)
        assertEquals(true, gateway.lastSignOutGlobal)
        assertNull(encryptedMgr.loadSession())

        // Re-login and verify logout still wipes local storage even when remote signOut fails
        backend.rejectRotateWithReuse = false
        assertTrue(repo.loginWithEmail("faculty@learnhub.com", "Pass123!") is AuthResult.Authenticated)
        encryptedMgr.saveSession(gateway.currentSession()!!)
        gateway.signOutError = IllegalStateException("Network offline")

        val logoutResult = repo.logout()
        assertTrue(logoutResult.isFailure)
        assertTrue(backend.revokedTokens.contains("access-1"))
        assertNull(encryptedMgr.loadSession())
    }

    @Test
    fun sessionRestore_refreshesNearExpirySessionAndSyncsUser() = runBlocking {
        val now = 1_700_000_000_000L
        val storage = InMemoryKeyValueStorage()
        val encryptedMgr = EncryptedSessionManager(storage, JvmAesGcmTokenCipher(), clock = { now })
        val userDao = FakeUserDao()
        val gateway = FakeAuthBackendGateway().apply {
            loadFromStorageResult = true
            activeSession = buildSession(
                userId = "restore-u-1",
                email = "restore@learnhub.com",
                accessToken = "old-access",
                refreshToken = "old-refresh",
                expiresAtMs = now + 20_000L
            )
            profilesById["restore-u-1"] = SupabaseProfile("restore-u-1", "Restored Student", role = "Student")
            refreshedSession = buildSession(
                userId = "restore-u-1",
                email = "restore@learnhub.com",
                accessToken = "new-access",
                refreshToken = "new-refresh",
                expiresAtMs = now + 3_600_000L
            )
        }

        val repo = LearnHubAuthRepository(
            userDao = userDao,
            authGateway = gateway,
            lockoutManager = BruteForceLockoutManager(storage, clock = { now }),
            backendSecurityService = FakeBackendSecurityService(),
            encryptedSessionManager = encryptedMgr,
            clock = { now }
        )

        val restored = repo.restoreSession()
        assertTrue(restored is AuthResult.Authenticated)
        assertEquals("restore-u-1", (restored as AuthResult.Authenticated).supabaseUserId)
        assertEquals("new-access", gateway.currentSession()?.accessToken)
        assertEquals("v2", encryptedMgr.getMetadata()?.keyVersion)
    }

    @Test
    fun roleAuthorization_failsClosedWithoutSessionUuidOrBackend_andPreservesRoles() = runBlocking {
        val storage = InMemoryKeyValueStorage()
        val userDao = FakeUserDao()
        val backend = FakeBackendSecurityService()
        val gateway = FakeAuthBackendGateway().apply {
            credentialsToUser["student@learnhub.com" to "Pass1!"] = "stu-1" to "student@learnhub.com"
            credentialsToUser["faculty@learnhub.com" to "Pass1!"] = "fac-1" to "faculty@learnhub.com"
            credentialsToUser["instructor@learnhub.com" to "Pass1!"] = "ins-1" to "instructor@learnhub.com"
            credentialsToUser["admin@learnhub.com" to "Pass1!"] = "adm-1" to "admin@learnhub.com"
            profilesById["stu-1"] = SupabaseProfile("stu-1", "Student User", role = "Student")
            profilesById["fac-1"] = SupabaseProfile("fac-1", "Faculty User", role = "Faculty")
            profilesById["ins-1"] = SupabaseProfile("ins-1", "Instructor User", role = "Instructor")
            profilesById["adm-1"] = SupabaseProfile("adm-1", "Admin User", role = "Admin")
        }

        val repo = LearnHubAuthRepository(
            userDao = userDao,
            authGateway = gateway,
            lockoutManager = BruteForceLockoutManager(storage),
            backendSecurityService = backend
        )

        val stuAuth = repo.loginWithEmail("student@learnhub.com", "Pass1!") as AuthResult.Authenticated
        val facAuth = repo.loginWithEmail("faculty@learnhub.com", "Pass1!") as AuthResult.Authenticated
        val insAuth = repo.loginWithEmail("instructor@learnhub.com", "Pass1!") as AuthResult.Authenticated
        val admAuth = repo.loginWithEmail("admin@learnhub.com", "Pass1!") as AuthResult.Authenticated

        assertEquals("Student", stuAuth.userEntity.role)
        assertEquals("Faculty", facAuth.userEntity.role)
        assertEquals("Instructor", insAuth.userEntity.role)
        assertEquals("Admin", admAuth.userEntity.role)

        assertTrue(AuthRoles.isFacultyOrInstructor(facAuth.userEntity.role))
        assertTrue(AuthRoles.isFacultyOrInstructor(insAuth.userEntity.role))
        assertFalse(AuthRoles.canManageUsers("Student"))
        assertFalse(AuthRoles.canManageUsers("Faculty"))
        assertFalse(AuthRoles.canManageUsers("Instructor"))
        assertTrue(AuthRoles.canManageUsers("Admin"))

        // Student & Faculty blocked locally before backend
        val stuAttempt = repo.updateUserRole("Student", stuAuth.userEntity, "Admin")
        assertTrue(stuAttempt.isFailure)
        assertTrue(stuAttempt.exceptionOrNull() is UnauthorizedRoleChangeException)

        val facAttempt = repo.updateUserRole("Faculty", stuAuth.userEntity, "Admin")
        assertTrue(facAttempt.isFailure)
        assertTrue(facAttempt.exceptionOrNull() is UnauthorizedRoleChangeException)

        // Unknown/invalid role string rejected
        val invalidRoleAttempt = repo.updateUserRole("Admin", stuAuth.userEntity, "SuperAdmin")
        assertTrue(invalidRoleAttempt.isFailure)
        assertEquals("Student", userDao.getUserBySupabaseIdOnce("stu-1")?.role)

        // Admin without active session fails closed
        val savedAdminSession = gateway.activeSession
        gateway.activeSession = null
        val noSessionAttempt = repo.updateUserRole("Admin", stuAuth.userEntity, "Faculty")
        assertTrue(noSessionAttempt.isFailure)
        assertEquals("Student", userDao.getUserBySupabaseIdOnce("stu-1")?.role)
        gateway.activeSession = savedAdminSession

        // Target without supabaseUserId fails closed
        val unlinkedTarget = UserEntity(id = 999, name = "Legacy", email = "legacy@learnhub.com", role = "Student", supabaseUserId = null)
        val unlinkedAttempt = repo.updateUserRole("Admin", unlinkedTarget, "Faculty")
        assertTrue(unlinkedAttempt.isFailure)

        // Backend unavailable fails closed (does NOT fall back to local update!)
        backend.unavailableRoleUpdate = true
        val unavailableAttempt = repo.updateUserRole("Admin", stuAuth.userEntity, "Faculty")
        assertTrue(unavailableAttempt.isFailure)
        assertEquals("Student", userDao.getUserBySupabaseIdOnce("stu-1")?.role)
        backend.unavailableRoleUpdate = false

        // Backend 403 rejection fails closed
        backend.rejectRoleUpdateAs403 = true
        val backendRejected = repo.updateUserRole("Admin", stuAuth.userEntity, "Instructor")
        assertTrue(backendRejected.isFailure)
        assertEquals("Student", userDao.getUserBySupabaseIdOnce("stu-1")?.role)
        backend.rejectRoleUpdateAs403 = false

        // Backend updated=false fails closed
        backend.confirmRoleUpdated = false
        val notConfirmed = repo.updateUserRole("Admin", stuAuth.userEntity, "Faculty")
        assertTrue(notConfirmed.isFailure)
        assertEquals("Student", userDao.getUserBySupabaseIdOnce("stu-1")?.role)
        backend.confirmRoleUpdated = true

        // Authorized Admin with active session and backend confirmation succeeds
        val adminAllowed = repo.updateUserRole("Admin", stuAuth.userEntity, "Faculty")
        assertTrue(adminAllowed.isSuccess)
        assertEquals("Faculty", userDao.getUserBySupabaseIdOnce("stu-1")?.role)
        assertNotEquals("Admin", userDao.getUserBySupabaseIdOnce("stu-1")?.role)
    }

    @Test
    fun cancellationException_isPropagatedAcrossAuthComponents() = runBlocking {
        val storage = InMemoryKeyValueStorage()
        val userDao = FakeUserDao()
        val backend = FakeBackendSecurityService()
        val gateway = FakeAuthBackendGateway().apply {
            nextLoginError = CancellationException("cancelled")
            nextSignUpError = CancellationException("cancelled")
        }
        val repo = LearnHubAuthRepository(
            userDao = userDao,
            authGateway = gateway,
            lockoutManager = BruteForceLockoutManager(storage),
            backendSecurityService = backend
        )

        var loginCancelled = false
        try {
            repo.loginWithEmail("user@learnhub.com", "Password123")
        } catch (_: CancellationException) {
            loginCancelled = true
        }
        assertTrue("loginWithEmail must rethrow CancellationException", loginCancelled)

        var registerCancelled = false
        try {
            repo.registerWithEmail("User", "user@learnhub.com", "Password123")
        } catch (_: CancellationException) {
            registerCancelled = true
        }
        assertTrue("registerWithEmail must rethrow CancellationException", registerCancelled)

        // restoreSession CancellationException
        gateway.nextLoadStorageError = CancellationException("restore cancelled")
        var restoreCancelled = false
        try {
            repo.restoreSession()
        } catch (_: CancellationException) {
            restoreCancelled = true
        }
        assertTrue("restoreSession must rethrow CancellationException", restoreCancelled)
        gateway.nextLoadStorageError = null

        // refreshSession CancellationException
        gateway.activeSession = buildSession("u-ce", "ce@learnhub.com", "at-ce", "rt-ce")
        gateway.nextRefreshError = CancellationException("refresh cancelled")
        var refreshCancelled = false
        try {
            repo.refreshSession()
        } catch (_: CancellationException) {
            refreshCancelled = true
        }
        assertTrue("refreshSession must rethrow CancellationException", refreshCancelled)
        gateway.nextRefreshError = null

        // updateUserRole CancellationException
        backend.throwCancellationOnRoleUpdate = true
        var roleCancelled = false
        try {
            repo.updateUserRole(
                actorRole = "Admin",
                targetUser = UserEntity(id = 1, name = "U", email = "u@learnhub.com", role = "Student", supabaseUserId = "u-1"),
                newRole = "Faculty"
            )
        } catch (_: CancellationException) {
            roleCancelled = true
        }
        assertTrue("updateUserRole must rethrow CancellationException", roleCancelled)
        backend.throwCancellationOnRoleUpdate = false

        // logout CancellationException
        gateway.signOutError = CancellationException("logout cancelled")
        var logoutCancelled = false
        try {
            repo.logout()
        } catch (_: CancellationException) {
            logoutCancelled = true
        }
        assertTrue("logout must rethrow CancellationException", logoutCancelled)
        gateway.signOutError = null

        val now = 1_700_000_000_000L
        val csrfMgr = OAuthCsrfStateManager(storage, clock = { now })
        val oAuthMgr = GoogleOAuthManager(
            csrfStateManager = csrfMgr,
            backendSecurityService = backend.apply { expiresAtMs = now + 60_000L },
            oAuthGateway = object : GoogleOAuthGateway {
                override fun buildSupabaseGoogleAuthorizeUrl(redirectToWithState: String) =
                    "https://auth.example.com?redirect_to=$redirectToWithState&code_challenge=$testPkceChallenge"
                override suspend fun exchangePkceCodeForSession(code: String): UserSession {
                    throw CancellationException("oauth cancelled")
                }
                override suspend fun signInWithIdToken(idToken: String, nonce: String?): UserSession {
                    throw CancellationException("id token cancelled")
                }
            }
        )
        val launch = oAuthMgr.prepareGoogleOAuthLaunch()
        var oauthCancelled = false
        try {
            oAuthMgr.handleOAuthCallback(
                OAuthCallbackParams("learnhub", "auth-callback", code = "abc", state = launch.state)
            )
        } catch (_: CancellationException) {
            oauthCancelled = true
        }
        assertTrue("GoogleOAuthManager.handleOAuthCallback must rethrow CancellationException", oauthCancelled)

        var idTokenCancelled = false
        try {
            oAuthMgr.signInWithIdToken("valid-id-token")
        } catch (_: CancellationException) {
            idTokenCancelled = true
        }
        assertTrue("GoogleOAuthManager.signInWithIdToken must rethrow CancellationException", idTokenCancelled)

        val otpMgr = EmailOtpManager(
            gateway = object : OtpGateway {
                override suspend fun sendOtp(email: String, isSignUp: Boolean): OtpGatewaySendOutcome {
                    throw CancellationException("otp send cancelled")
                }
                override suspend fun resendOtp(email: String, isSignUp: Boolean) = OtpGatewaySendOutcome.Dispatched
                override suspend fun verifyOtp(email: String, code: String, isSignUp: Boolean): OtpGatewayVerifyOutcome {
                    throw CancellationException("otp verify cancelled")
                }
            },
            storage = storage,
            lockoutManager = BruteForceLockoutManager(storage, clock = { now }),
            clock = { now }
        )
        var otpSendCancelled = false
        try {
            otpMgr.sendOtp("user@learnhub.com")
        } catch (_: CancellationException) {
            otpSendCancelled = true
        }
        assertTrue("EmailOtpManager.sendOtp must rethrow CancellationException", otpSendCancelled)
    }
}
