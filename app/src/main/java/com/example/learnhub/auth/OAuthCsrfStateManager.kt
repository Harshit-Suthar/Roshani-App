package com.example.learnhub.auth

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@Serializable
data class PendingOAuthRequest(
    val clientNonce: String,
    val expectedState: String,
    val provider: String,
    val redirectUri: String,
    val issuedAtMs: Long,
    val expiresAtMs: Long,
    val backendIssuedState: Boolean
)

sealed interface CsrfValidationResult {
    data class Valid(val request: PendingOAuthRequest) : CsrfValidationResult
    data class Rejected(val code: String, val reason: String) : CsrfValidationResult
}

/**
 * Injectable HMAC signer abstraction.
 * In production Android, HMAC-SHA256 CSRF signing happens exclusively on the Supabase backend
 * Edge Functions (CSRF_HMAC_SECRET is never stored on the client).
 */
interface HmacSigner {
    fun sign(data: ByteArray): ByteArray
    fun verify(data: ByteArray, signature: ByteArray): Boolean
}

class HmacSha256Signer(secret: ByteArray) : HmacSigner {
    private val keyBytes = secret.copyOf()

    init {
        require(keyBytes.size >= 32) { "HMAC-SHA256 secret must be at least 32 bytes." }
    }

    override fun sign(data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA256"))
        return mac.doFinal(data)
    }

    override fun verify(data: ByteArray, signature: ByteArray): Boolean {
        val expected = sign(data)
        return MessageDigest.isEqual(expected, signature)
    }
}

/**
 * Verifies HMAC-SHA256 signed state tokens (`payloadB64Url.sigB64Url`) when given a server verifier/signer
 * (primarily used in tests and shared protocol verification).
 */
class HmacCsrfTokenCodec(
    private val signer: HmacSigner,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    @Serializable
    data class Payload(
        val stateId: String,
        val provider: String,
        val redirectUri: String,
        val clientNonce: String,
        val issuedAtMs: Long,
        val expiresAtMs: Long
    )

    fun createSignedState(
        stateId: String,
        provider: String,
        redirectUri: String,
        clientNonce: String,
        ttlMs: Long = 10L * 60_000L
    ): String {
        val now = clock()
        val payload = Payload(
            stateId = stateId,
            provider = provider,
            redirectUri = redirectUri,
            clientNonce = clientNonce,
            issuedAtMs = now,
            expiresAtMs = now + ttlMs
        )
        val payloadJson = json.encodeToString(Payload.serializer(), payload)
        val payloadB64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(payloadJson.toByteArray(StandardCharsets.UTF_8))
        val sig = signer.sign(payloadB64.toByteArray(StandardCharsets.UTF_8))
        val sigB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(sig)
        return "$payloadB64.$sigB64"
    }

    fun verifySignedState(
        stateToken: String,
        expectedProvider: String? = null,
        expectedRedirectUri: String? = null
    ): Result<Payload> {
        val parts = stateToken.split(".")
        if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            return Result.failure(SecurityException("Malformed CSRF state format."))
        }
        val payloadB64 = parts[0]
        val sigBytes = try {
            Base64.getUrlDecoder().decode(parts[1])
        } catch (_: IllegalArgumentException) {
            return Result.failure(SecurityException("Invalid base64url signature in CSRF state."))
        }

        if (!signer.verify(payloadB64.toByteArray(StandardCharsets.UTF_8), sigBytes)) {
            return Result.failure(SecurityException("Invalid CSRF HMAC signature."))
        }

        val payload = try {
            val raw = String(Base64.getUrlDecoder().decode(payloadB64), StandardCharsets.UTF_8)
            json.decodeFromString(Payload.serializer(), raw)
        } catch (_: Exception) {
            return Result.failure(SecurityException("Corrupted CSRF state payload."))
        }

        if (payload.expiresAtMs <= clock()) {
            return Result.failure(SecurityException("CSRF state token has expired."))
        }
        if (expectedProvider != null && payload.provider != expectedProvider) {
            return Result.failure(SecurityException("CSRF state provider mismatch."))
        }
        if (expectedRedirectUri != null && payload.redirectUri != expectedRedirectUri) {
            return Result.failure(SecurityException("CSRF state redirect URI mismatch."))
        }

        return Result.success(payload)
    }
}

/**
 * Client-side single-use OAuth CSRF state binder.
 * Tracks pending OAuth requests with TTL + constant-time state comparison + replay prevention.
 */
class OAuthCsrfStateManager(
    private val storage: KeyValueStorage,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val secureRandom: SecureRandom = SecureRandom(),
    private val json: Json = Json { ignoreUnknownKeys = true }
) {

    fun generateClientNonce(): String {
        val bytes = ByteArray(24)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun registerPendingRequest(
        clientNonce: String,
        expectedState: String,
        provider: String = "google",
        redirectUri: String = DEFAULT_REDIRECT_URI,
        expiresAtMs: Long = clock() + DEFAULT_TTL_MS,
        backendIssuedState: Boolean
    ): PendingOAuthRequest {
        val pending = PendingOAuthRequest(
            clientNonce = clientNonce,
            expectedState = expectedState,
            provider = provider,
            redirectUri = redirectUri,
            issuedAtMs = clock(),
            expiresAtMs = expiresAtMs,
            backendIssuedState = backendIssuedState
        )
        storage.putString(
            PENDING_OAUTH_KEY,
            json.encodeToString(PendingOAuthRequest.serializer(), pending)
        )
        return pending
    }

    fun consumeAndValidate(
        returnedState: String?,
        expectedProvider: String = "google",
        expectedRedirectUri: String = DEFAULT_REDIRECT_URI
    ): CsrfValidationResult {
        if (returnedState.isNullOrBlank()) {
            return CsrfValidationResult.Rejected(
                code = "MISSING_CSRF_STATE",
                reason = "Missing OAuth CSRF state parameter in callback."
            )
        }

        val raw = storage.getString(PENDING_OAUTH_KEY)
            ?: return CsrfValidationResult.Rejected(
                code = "NO_PENDING_OAUTH",
                reason = "No active OAuth request found (already consumed or never initiated)."
            )

        val pending = runCatching {
            json.decodeFromString(PendingOAuthRequest.serializer(), raw)
        }.getOrNull() ?: run {
            storage.remove(PENDING_OAUTH_KEY)
            return CsrfValidationResult.Rejected(
                code = "CORRUPT_PENDING_OAUTH",
                reason = "Corrupted pending OAuth state."
            )
        }

        // Single-use: consume immediately to prevent replay attacks
        storage.remove(PENDING_OAUTH_KEY)

        val now = clock()
        if (pending.expiresAtMs <= now) {
            return CsrfValidationResult.Rejected(
                code = "EXPIRED_CSRF_STATE",
                reason = "OAuth CSRF state has expired. Please retry Google sign-in."
            )
        }

        if (pending.provider != expectedProvider || pending.redirectUri != expectedRedirectUri) {
            return CsrfValidationResult.Rejected(
                code = "OAUTH_CONTEXT_MISMATCH",
                reason = "OAuth provider or redirect URI mismatch."
            )
        }

        val expectedBytes = pending.expectedState.toByteArray(StandardCharsets.UTF_8)
        val providedBytes = returnedState.trim().toByteArray(StandardCharsets.UTF_8)
        if (!MessageDigest.isEqual(expectedBytes, providedBytes)) {
            return CsrfValidationResult.Rejected(
                code = "INVALID_CSRF_STATE",
                reason = "Invalid OAuth CSRF state; possible CSRF attack rejected."
            )
        }

        return CsrfValidationResult.Valid(pending)
    }

    fun clearPending() {
        storage.remove(PENDING_OAUTH_KEY)
    }

    companion object {
        const val DEFAULT_REDIRECT_URI = "learnhub://auth-callback"
        const val DEFAULT_TTL_MS = 10L * 60_000L
        private const val PENDING_OAUTH_KEY = "pending_oauth_csrf_request"
    }
}
