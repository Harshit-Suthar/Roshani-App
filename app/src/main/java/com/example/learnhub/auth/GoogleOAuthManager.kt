package com.example.learnhub.auth

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.user.UserSession
import io.ktor.http.encodeURLParameter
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

data class OAuthCallbackParams(
    val scheme: String,
    val host: String,
    val code: String? = null,
    val state: String? = null,
    val error: String? = null,
    val errorCode: String? = null,
    val errorDescription: String? = null
) {
    companion object {
        fun fromUrlString(rawUrl: String): OAuthCallbackParams? {
            val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return null
            val params = parseQueryParams(uri.rawQuery) + parseQueryParams(uri.rawFragment)
            return OAuthCallbackParams(
                scheme = uri.scheme.orEmpty(),
                host = uri.host.orEmpty(),
                code = params["code"],
                state = params["csrf_state"] ?: params["state"],
                error = params["error"],
                errorCode = params["error_code"],
                errorDescription = params["error_description"]
            )
        }

        private fun parseQueryParams(raw: String?): Map<String, String> {
            if (raw.isNullOrBlank()) return emptyMap()
            return raw.split("&")
                .mapNotNull { part ->
                    val eq = part.indexOf('=')
                    if (eq <= 0) null
                    else {
                        val key = URLDecoder.decode(part.substring(0, eq), StandardCharsets.UTF_8.name())
                        val value = URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8.name())
                        key to value
                    }
                }
                .toMap()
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

interface GoogleOAuthGateway {
    fun buildSupabaseGoogleAuthorizeUrl(redirectToWithState: String): String
    suspend fun exchangePkceCodeForSession(code: String): UserSession
    suspend fun signInWithIdToken(idToken: String, nonce: String?): UserSession
    suspend fun signOutLocal() {}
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
        clientProvider().auth.signOut(io.github.jan.supabase.auth.SignOutScope.LOCAL)
    }
}

class GoogleOAuthManager(
    private val csrfStateManager: OAuthCsrfStateManager,
    private val backendSecurityService: BackendAuthSecurityService,
    private val oAuthGateway: GoogleOAuthGateway,
    private val redirectUri: String = OAuthCsrfStateManager.DEFAULT_REDIRECT_URI
) {

    suspend fun prepareGoogleOAuthLaunch(): OAuthLaunchRequest {
        val clientNonce = csrfStateManager.generateClientNonce()

        return when (
            val backendInit = backendSecurityService.initGoogleOAuth(
                redirectUri = redirectUri,
                clientNonce = clientNonce
            )
        ) {
            is BackendCallResult.Success -> {
                csrfStateManager.registerPendingRequest(
                    clientNonce = clientNonce,
                    expectedState = backendInit.data.state,
                    provider = "google",
                    redirectUri = redirectUri,
                    expiresAtMs = backendInit.data.expiresAtMs,
                    backendIssuedState = true
                )
                OAuthLaunchRequest(
                    authorizationUrl = backendInit.data.authorizationUrl,
                    state = backendInit.data.state,
                    clientNonce = clientNonce
                )
            }
            is BackendCallResult.Rejected -> {
                throw SecurityException("OAuth initialization rejected: ${backendInit.message}")
            }
            is BackendCallResult.Unavailable -> {
                // Fallback when Edge Functions are not deployed: bind client PKCE flow with opaque single-use nonce
                csrfStateManager.registerPendingRequest(
                    clientNonce = clientNonce,
                    expectedState = clientNonce,
                    provider = "google",
                    redirectUri = redirectUri,
                    backendIssuedState = false
                )
                val encodedState = clientNonce.encodeURLParameter()
                val url = oAuthGateway.buildSupabaseGoogleAuthorizeUrl(
                    redirectToWithState = "$redirectUri?csrf_state=$encodedState"
                )
                OAuthLaunchRequest(
                    authorizationUrl = url,
                    state = clientNonce,
                    clientNonce = clientNonce
                )
            }
        }
    }

    suspend fun handleOAuthCallback(params: OAuthCallbackParams): GoogleOAuthResult {
        val expectedUri = URI(redirectUri)
        if (params.scheme != expectedUri.scheme || params.host != expectedUri.host) {
            return GoogleOAuthResult.Failure(
                code = "INVALID_CALLBACK_URI",
                message = "Unexpected OAuth callback URI."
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
                return GoogleOAuthResult.Failure(
                    code = "MISSING_USER_ID",
                    message = "OAuth session did not contain a Supabase user UUID."
                )
            }

            if (pending.backendIssuedState) {
                val backendVerify = backendSecurityService.verifyOAuthCallback(
                    accessToken = session.accessToken,
                    state = params.state.orEmpty(),
                    clientNonce = pending.clientNonce,
                    redirectUri = redirectUri
                )
                if (backendVerify is BackendCallResult.Rejected) {
                    try {
                        oAuthGateway.signOutLocal()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Exception) {
                        // Ignore secondary cleanup error
                    }
                    return GoogleOAuthResult.Failure(
                        code = backendVerify.code,
                        message = backendVerify.message
                    )
                }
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
}
