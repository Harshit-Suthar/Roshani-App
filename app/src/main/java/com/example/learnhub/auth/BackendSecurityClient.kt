package com.example.learnhub.auth

import com.example.learnhub.BuildConfig
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class BackendOAuthInitResponse(
    val state: String,
    val expiresAtMs: Long,
    val authorizationUrl: String
)

@Serializable
data class BackendOAuthCallbackResponse(
    val verified: Boolean,
    val stateId: String,
    val provider: String,
    val encryptedTokenRecordId: String? = null
)

@Serializable
data class BackendLoginGuardResponse(
    val isLocked: Boolean,
    val failedAttempts: Int = 0,
    val remainingAttempts: Int = 5,
    val remainingLockoutSeconds: Long = 0L,
    val lockedUntil: String? = null
)

@Serializable
data class BackendTokenSessionResponse(
    val tokenRecordId: String? = null,
    val tokenFamilyId: String? = null,
    val keyVersion: String? = null,
    val rotationCount: Int? = null,
    val revoked: Boolean? = null
)

@Serializable
data class BackendAdminUpdateRoleResponse(
    val updated: Boolean = false
)

@Serializable
private data class BackendErrorEnvelope(
    val error: BackendErrorDetail? = null
)

@Serializable
private data class BackendErrorDetail(
    val code: String = "",
    val message: String = ""
)

sealed interface BackendCallResult<out T> {
    data class Success<T>(val data: T) : BackendCallResult<T>
    data class Rejected(val httpStatus: Int, val code: String, val message: String) : BackendCallResult<Nothing>
    data class Unavailable(val message: String) : BackendCallResult<Nothing>
}

interface BackendAuthSecurityService {
    suspend fun initGoogleOAuth(
        redirectUri: String,
        clientNonce: String
    ): BackendCallResult<BackendOAuthInitResponse>

    suspend fun verifyOAuthCallback(
        accessToken: String,
        state: String,
        clientNonce: String,
        redirectUri: String
    ): BackendCallResult<BackendOAuthCallbackResponse>

    suspend fun checkLoginGuard(
        email: String,
        action: String,
        actionType: String,
        bearerToken: String? = null
    ): BackendCallResult<BackendLoginGuardResponse>

    suspend fun storeEncryptedToken(
        accessToken: String,
        refreshToken: String,
        provider: String
    ): BackendCallResult<BackendTokenSessionResponse>

    suspend fun rotateEncryptedToken(
        accessToken: String,
        tokenRecordId: String,
        newRefreshToken: String,
        previousRefreshToken: String? = null,
        expectedRotationCount: Int? = null
    ): BackendCallResult<BackendTokenSessionResponse>

    suspend fun revokeEncryptedTokens(
        accessToken: String,
        tokenRecordId: String? = null
    ): BackendCallResult<BackendTokenSessionResponse>

    suspend fun adminUpdateUserRole(
        accessToken: String,
        targetUserId: String,
        newRole: String
    ): BackendCallResult<BackendAdminUpdateRoleResponse>
}

/**
 * Communicates with Supabase Edge Functions using ONLY the public publishable key
 * and the caller's short-lived user JWT. Never embeds service_role or encryption secrets.
 */
class SupabaseEdgeSecurityService(
    private val supabaseUrlProvider: () -> String = { BuildConfig.SUPABASE_URL.trim() },
    private val publishableKeyProvider: () -> String = { BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim() },
    private val httpClient: HttpClient = HttpClient(Android)
) : BackendAuthSecurityService {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Serializable
    private data class OAuthInitBody(
        val provider: String = "google",
        val redirectUri: String,
        val clientNonce: String
    )

    @Serializable
    private data class OAuthCallbackBody(
        val state: String,
        val clientNonce: String,
        val redirectUri: String,
        val provider: String = "google"
    )

    @Serializable
    private data class LoginGuardBody(
        val email: String,
        val action: String,
        val actionType: String
    )

    @Serializable
    private data class TokenSessionBody(
        val action: String,
        val tokenRecordId: String? = null,
        val refreshToken: String? = null,
        val previousRefreshToken: String? = null,
        val newRefreshToken: String? = null,
        val expectedRotationCount: Int? = null,
        val provider: String? = null
    )

    @Serializable
    private data class AdminUpdateRoleBody(
        val targetUserId: String,
        val newRole: String
    )

    override suspend fun initGoogleOAuth(
        redirectUri: String,
        clientNonce: String
    ): BackendCallResult<BackendOAuthInitResponse> = invokeFunction(
        functionName = "auth-oauth-init",
        bodyJson = json.encodeToString(
            OAuthInitBody.serializer(),
            OAuthInitBody(redirectUri = redirectUri, clientNonce = clientNonce)
        ),
        bearerToken = null
    ) { raw -> json.decodeFromString(BackendOAuthInitResponse.serializer(), raw) }

    override suspend fun verifyOAuthCallback(
        accessToken: String,
        state: String,
        clientNonce: String,
        redirectUri: String
    ): BackendCallResult<BackendOAuthCallbackResponse> {
        if (accessToken.isBlank()) {
            return BackendCallResult.Rejected(401, "MISSING_TOKEN", "Authenticated session token is required.")
        }
        return invokeFunction(
            functionName = "auth-oauth-callback",
            bodyJson = json.encodeToString(
                OAuthCallbackBody.serializer(),
                OAuthCallbackBody(
                    state = state,
                    clientNonce = clientNonce,
                    redirectUri = redirectUri
                )
            ),
            bearerToken = accessToken
        ) { raw -> json.decodeFromString(BackendOAuthCallbackResponse.serializer(), raw) }
    }

    override suspend fun checkLoginGuard(
        email: String,
        action: String,
        actionType: String,
        bearerToken: String?
    ): BackendCallResult<BackendLoginGuardResponse> = invokeFunction(
        functionName = "auth-login-guard",
        bodyJson = json.encodeToString(
            LoginGuardBody.serializer(),
            LoginGuardBody(email = email, action = action, actionType = actionType)
        ),
        bearerToken = bearerToken
    ) { raw -> json.decodeFromString(BackendLoginGuardResponse.serializer(), raw) }

    override suspend fun storeEncryptedToken(
        accessToken: String,
        refreshToken: String,
        provider: String
    ): BackendCallResult<BackendTokenSessionResponse> {
        if (accessToken.isBlank()) {
            return BackendCallResult.Rejected(401, "MISSING_TOKEN", "Authenticated session token is required.")
        }
        return invokeFunction(
            functionName = "auth-token-session",
            bodyJson = json.encodeToString(
                TokenSessionBody.serializer(),
                TokenSessionBody(action = "store", refreshToken = refreshToken, provider = provider)
            ),
            bearerToken = accessToken
        ) { raw -> json.decodeFromString(BackendTokenSessionResponse.serializer(), raw) }
    }

    override suspend fun rotateEncryptedToken(
        accessToken: String,
        tokenRecordId: String,
        newRefreshToken: String,
        previousRefreshToken: String?,
        expectedRotationCount: Int?
    ): BackendCallResult<BackendTokenSessionResponse> {
        if (accessToken.isBlank()) {
            return BackendCallResult.Rejected(401, "MISSING_TOKEN", "Authenticated session token is required.")
        }
        return invokeFunction(
            functionName = "auth-token-session",
            bodyJson = json.encodeToString(
                TokenSessionBody.serializer(),
                TokenSessionBody(
                    action = "rotate",
                    tokenRecordId = tokenRecordId,
                    previousRefreshToken = previousRefreshToken,
                    newRefreshToken = newRefreshToken,
                    expectedRotationCount = expectedRotationCount
                )
            ),
            bearerToken = accessToken
        ) { raw -> json.decodeFromString(BackendTokenSessionResponse.serializer(), raw) }
    }

    override suspend fun revokeEncryptedTokens(
        accessToken: String,
        tokenRecordId: String?
    ): BackendCallResult<BackendTokenSessionResponse> {
        if (accessToken.isBlank()) {
            return BackendCallResult.Rejected(401, "MISSING_TOKEN", "Authenticated session token is required.")
        }
        return invokeFunction(
            functionName = "auth-token-session",
            bodyJson = json.encodeToString(
                TokenSessionBody.serializer(),
                TokenSessionBody(action = "revoke", tokenRecordId = tokenRecordId)
            ),
            bearerToken = accessToken
        ) { raw -> json.decodeFromString(BackendTokenSessionResponse.serializer(), raw) }
    }

    override suspend fun adminUpdateUserRole(
        accessToken: String,
        targetUserId: String,
        newRole: String
    ): BackendCallResult<BackendAdminUpdateRoleResponse> {
        if (accessToken.isBlank()) {
            return BackendCallResult.Rejected(401, "MISSING_TOKEN", "Authenticated session token is required.")
        }
        return invokeFunction(
            functionName = "admin-update-role",
            bodyJson = json.encodeToString(
                AdminUpdateRoleBody.serializer(),
                AdminUpdateRoleBody(targetUserId = targetUserId, newRole = newRole)
            ),
            bearerToken = accessToken
        ) { raw -> json.decodeFromString(BackendAdminUpdateRoleResponse.serializer(), raw) }
    }

    private suspend fun <T> invokeFunction(
        functionName: String,
        bodyJson: String,
        bearerToken: String?,
        decoder: (String) -> T
    ): BackendCallResult<T> = withContext(Dispatchers.IO) {
        val baseUrl = supabaseUrlProvider().trimEnd('/')
        val publishableKey = publishableKeyProvider()
        if (baseUrl.isBlank() || publishableKey.isBlank()) {
            return@withContext BackendCallResult.Unavailable("Supabase URL or publishable key is missing.")
        }

        try {
            val response = httpClient.post("$baseUrl/functions/v1/$functionName") {
                contentType(ContentType.Application.Json)
                header("apikey", publishableKey)
                val authBearer = bearerToken?.takeIf { it.isNotBlank() } ?: publishableKey
                header(HttpHeaders.Authorization, "Bearer $authBearer")
                setBody(bodyJson)
            }
            val raw = response.bodyAsText()
            val status = response.status.value
            when {
                status in 200..299 -> BackendCallResult.Success(decoder(raw))
                status == 404 -> BackendCallResult.Unavailable("Edge Function '$functionName' not deployed (404).")
                else -> {
                    val parsed = runCatching {
                        json.decodeFromString(BackendErrorEnvelope.serializer(), raw)
                    }.getOrNull()
                    BackendCallResult.Rejected(
                        httpStatus = status,
                        code = parsed?.error?.code ?: "HTTP_$status",
                        message = parsed?.error?.message ?: raw.ifBlank { "Request rejected ($status)." }
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            BackendCallResult.Unavailable(e.message ?: "Network unavailable.")
        }
    }
}
