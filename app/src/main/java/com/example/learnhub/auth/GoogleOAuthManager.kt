package com.example.learnhub.auth

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.SignOutScope
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class OAuthLaunchRequest(
    val authorizationUrl: String,
    val state: String,
    val clientNonce: String
)

data class PreparedPkceOAuth(
    val authorizeUrl: String,
    val codeChallenge: String?
)

data class OAuthCallbackParams(
    val scheme: String,
    val host: String,
    val code: String? = null,
    val state: String? = null,
    val error: String? = null,
    val errorCode: String? = null,
    val errorDescription: String? = null,
    val hasConflict: Boolean = false
) {
    companion object {
        fun fromUrlString(rawUrl: String): OAuthCallbackParams? {
            val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return null
            val params = mutableMapOf<String, String>()
            var conflict = mergeQueryParamsStrict(uri.rawQuery, params)
            if (mergeQueryParamsStrict(uri.rawFragment, params)) {
                conflict = true
            }
            val csrfState = params["csrf_state"]
            val rawState = params["state"]
            if (csrfState != null && rawState != null && csrfState != rawState) {
                conflict = true
            }
            return OAuthCallbackParams(
                scheme = uri.scheme.orEmpty(),
                host = uri.host.orEmpty(),
                code = params["code"],
                state = csrfState ?: rawState,
                error = params["error"],
                errorCode = params["error_code"],
                errorDescription = params["error_description"],
                hasConflict = conflict
            )
        }

        private fun mergeQueryParamsStrict(
            raw: String?,
            target: MutableMap<String, String>
        ): Boolean {
            if (raw.isNullOrBlank()) return false
            var conflict = false
            raw.split("&").forEach { part ->
                val eq = part.indexOf('=')
                if (eq > 0) {
                    val key = URLDecoder.decode(part.substring(0, eq), StandardCharsets.UTF_8.name())
                    val value = URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8.name())
                    val existing = target[key]
                    if (existing != null && existing != value) {
                        conflict = true
                    } else {
                        target[key] = value
                    }
                }
            }
            return conflict
        }
    }
}

sealed interface GoogleOAuthResult {
    data class Success(
        val userId: String,
        val email: String,
        val session: UserSession
    ) : GoogleOAuthResult

    data class Failure(
        val code: String,
        val message: String
    ) : GoogleOAuthResult
}

class GoogleOAuthProviderDisabledException(message: String) : SecurityException(message)

interface GoogleOAuthGateway {
    fun buildSupabaseGoogleAuthorizeUrl(redirectToWithState: String): String
    fun preparePkceOAuth(redirectToWithState: String): PreparedPkceOAuth {
        val url = buildSupabaseGoogleAuthorizeUrl(redirectToWithState)
        return PreparedPkceOAuth(
            authorizeUrl = url,
            codeChallenge = extractQueryParam(url, "code_challenge")
        )
    }
    suspend fun exchangePkceCodeForSession(code: String): UserSession
    suspend fun signInWithIdToken(idToken: String, nonce: String?): UserSession
    suspend fun signOutLocal() {}
}

internal fun extractQueryParam(rawUrl: String, key: String): String? {
    val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return null
    val rawQuery = uri.rawQuery ?: return null
    for (part in rawQuery.split("&")) {
        val eq = part.indexOf('=')
        if (eq > 0) {
            val k = URLDecoder.decode(part.substring(0, eq), StandardCharsets.UTF_8.name())
            if (k == key) {
                return URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8.name())
            }
        }
    }
    return null
}

class SupabaseGoogleOAuthGateway(
    private val clientProvider: () -> SupabaseClient
) : GoogleOAuthGateway {

    override fun buildSupabaseGoogleAuthorizeUrl(redirectToWithState: String): String {
        return clientProvider().auth.getOAuthUrl(
            provider = Google,
            redirectUrl = redirectToWithState
        )
    }

    override fun preparePkceOAuth(redirectToWithState: String): PreparedPkceOAuth {
        val url = buildSupabaseGoogleAuthorizeUrl(redirectToWithState)
        val challenge = extractQueryParam(url, "code_challenge")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: throw IllegalStateException("Supabase PKCE OAuth URL is missing a code_challenge.")
        return PreparedPkceOAuth(
            authorizeUrl = url,
            codeChallenge = challenge
        )
    }

    override suspend fun exchangePkceCodeForSession(code: String): UserSession =
        withContext(Dispatchers.IO) {
            val auth = clientProvider().auth
            auth.exchangeCodeForSession(code = code, saveSession = true)
        }

    override suspend fun signInWithIdToken(idToken: String, nonce: String?): UserSession =
        withContext(Dispatchers.IO) {
            val auth = clientProvider().auth
            auth.signInWith(IDToken) {
                this.provider = Google
                this.idToken = idToken
                this.nonce = nonce
            }
            auth.currentSessionOrNull()
                ?: error("Google ID token login succeeded but no active session was created.")
        }

    override suspend fun signOutLocal() = withContext(Dispatchers.IO) {
        clientProvider().auth.signOut(SignOutScope.LOCAL)
    }
}

class GoogleOAuthManager(
    private val csrfStateManager: OAuthCsrfStateManager,
    private val backendSecurityService: BackendAuthSecurityService,
    private val oAuthGateway: GoogleOAuthGateway,
    private val redirectUri: String = OAuthCsrfStateManager.DEFAULT_REDIRECT_URI
) {

    suspend fun prepareGoogleOAuthLaunch(): OAuthLaunchRequest {
        when (val providerStatus = backendSecurityService.isGoogleOAuthEnabled()) {
            is BackendCallResult.Success -> {
                if (!providerStatus.data) {
                    throw GoogleOAuthProviderDisabledException(
                        "Google Sign-In is not enabled in Supabase yet. Enable the Google provider in Supabase Dashboard, or sign in with Email & Password or Email OTP."
                    )
                }
            }
            is BackendCallResult.Rejected -> {
                throw SecurityException(
                    "Unable to verify Google Sign-In availability: ${providerStatus.message}"
                )
            }
            is BackendCallResult.Unavailable -> {
                throw SecurityException(
                    "OAuth initialization failed closed: security backend unavailable (${providerStatus.message})."
                )
            }
        }

        val pkcePrepared = oAuthGateway.preparePkceOAuth(redirectUri)
        val codeChallenge = pkcePrepared.codeChallenge?.trim().orEmpty()
        if (!PKCE_CHALLENGE_REGEX.matches(codeChallenge)) {
            throw SecurityException("PKCE S256 code_challenge is missing or malformed.")
        }

        val clientNonce = csrfStateManager.generateClientNonce()

        return when (
            val backendInit = backendSecurityService.initGoogleOAuth(
                redirectUri = redirectUri,
                clientNonce = clientNonce,
                codeChallenge = codeChallenge
            )
        ) {
            is BackendCallResult.Success -> {
                val state = backendInit.data.state.trim()
                val authUrl = backendInit.data.authorizationUrl.trim()
                if (state.isEmpty() || authUrl.isEmpty()) {
                    throw SecurityException("OAuth initialization returned incomplete state or URL.")
                }
                csrfStateManager.registerPendingRequest(
                    clientNonce = clientNonce,
                    expectedState = state,
                    provider = "google",
                    redirectUri = redirectUri,
                    expiresAtMs = backendInit.data.expiresAtMs,
                    backendIssuedState = true
                )
                OAuthLaunchRequest(
                    authorizationUrl = authUrl,
                    state = state,
                    clientNonce = clientNonce
                )
            }
            is BackendCallResult.Rejected -> {
                throw SecurityException("OAuth initialization rejected: ${backendInit.message}")
            }
            is BackendCallResult.Unavailable -> {
                throw SecurityException(
                    "OAuth initialization failed closed: security backend unavailable (${backendInit.message})."
                )
            }
        }
    }

    suspend fun handleOAuthCallback(params: OAuthCallbackParams): GoogleOAuthResult {
        val expectedUri = URI(redirectUri)
        if (!params.scheme.equals(expectedUri.scheme, ignoreCase = true) ||
            !params.host.equals(expectedUri.host, ignoreCase = true)
        ) {
            return GoogleOAuthResult.Failure(
                code = "INVALID_CALLBACK_URI",
                message = "Unexpected OAuth callback URI."
            )
        }

        if (params.hasConflict) {
            csrfStateManager.clearPending()
            return GoogleOAuthResult.Failure(
                code = "INVALID_CALLBACK_PARAMS",
                message = "Conflicting OAuth callback parameters detected."
            )
        }

        if (!params.error.isNullOrBlank() || !params.errorCode.isNullOrBlank()) {
            csrfStateManager.clearPending()
            val detail = params.errorDescription ?: params.error ?: params.errorCode ?: "OAuth cancelled or denied."
            return GoogleOAuthResult.Failure(
                code = params.errorCode ?: params.error ?: "OAUTH_PROVIDER_ERROR",
                message = "Google OAuth failed: $detail"
            )
        }

        // Validate single-use CSRF state BEFORE exchanging PKCE authorization code
        val pending = when (
            val csrfResult = csrfStateManager.consumeAndValidate(
                returnedState = params.state,
                expectedProvider = "google",
                expectedRedirectUri = redirectUri
            )
        ) {
            is CsrfValidationResult.Rejected -> {
                return GoogleOAuthResult.Failure(
                    code = csrfResult.code,
                    message = csrfResult.reason
                )
            }
            is CsrfValidationResult.Valid -> csrfResult.request
        }

        val authCode = params.code?.trim().orEmpty()
        if (authCode.isBlank()) {
            return GoogleOAuthResult.Failure(
                code = "MISSING_AUTH_CODE",
                message = "Google OAuth callback did not contain an authorization code."
            )
        }

        return try {
            val session = oAuthGateway.exchangePkceCodeForSession(authCode)
            val userId = session.user?.id?.trim().orEmpty()
            val email = session.user?.email?.trim()?.lowercase().orEmpty()
            if (userId.isBlank()) {
                safeSignOutLocal()
                return GoogleOAuthResult.Failure(
                    code = "MISSING_USER_ID",
                    message = "OAuth session did not contain a Supabase user UUID."
                )
            }

            if (pending.backendIssuedState) {
                when (
                    val backendVerify = backendSecurityService.verifyOAuthCallback(
                        accessToken = session.accessToken,
                        state = params.state.orEmpty(),
                        clientNonce = pending.clientNonce,
                        redirectUri = redirectUri
                    )
                ) {
                    is BackendCallResult.Success -> Unit
                    is BackendCallResult.Rejected -> {
                        safeSignOutLocal()
                        return GoogleOAuthResult.Failure(
                            code = backendVerify.code,
                            message = backendVerify.message
                        )
                    }
                    is BackendCallResult.Unavailable -> {
                        safeSignOutLocal()
                        return GoogleOAuthResult.Failure(
                            code = "OAUTH_BACKEND_UNAVAILABLE",
                            message = "OAuth verification failed closed: security backend unavailable (${backendVerify.message})."
                        )
                    }
                }
            } else {
                safeSignOutLocal()
                return GoogleOAuthResult.Failure(
                    code = "UNVERIFIED_OAUTH_STATE",
                    message = "OAuth state was not issued by the security backend."
                )
            }

            GoogleOAuthResult.Success(
                userId = userId,
                email = email,
                session = session
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            GoogleOAuthResult.Failure(
                code = "OAUTH_EXCHANGE_FAILED",
                message = e.message ?: "Failed to complete Google OAuth exchange."
            )
        }
    }

    suspend fun signInWithIdToken(idToken: String, nonce: String? = null): GoogleOAuthResult {
        if (idToken.isBlank()) {
            return GoogleOAuthResult.Failure(
                code = "INVALID_ID_TOKEN",
                message = "Google ID token must not be blank."
            )
        }
        return try {
            val session = oAuthGateway.signInWithIdToken(idToken.trim(), nonce?.trim())
            val userId = session.user?.id?.trim().orEmpty()
            val email = session.user?.email?.trim()?.lowercase().orEmpty()
            if (userId.isBlank()) {
                safeSignOutLocal()
                GoogleOAuthResult.Failure(
                    code = "MISSING_USER_ID",
                    message = "Authenticated Google session is missing user ID."
                )
            } else {
                GoogleOAuthResult.Success(userId = userId, email = email, session = session)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            GoogleOAuthResult.Failure(
                code = "GOOGLE_ID_TOKEN_FAILED",
                message = e.message ?: "Google ID token authentication failed."
            )
        }
    }

    private suspend fun safeSignOutLocal() {
        try {
            oAuthGateway.signOutLocal()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Ignore secondary cleanup error
        }
    }

    companion object {
        private val PKCE_CHALLENGE_REGEX = Regex("^[A-Za-z0-9_-]{43,128}$")
    }
}
