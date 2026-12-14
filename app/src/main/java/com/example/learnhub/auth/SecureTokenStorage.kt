package com.example.learnhub.auth

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class TamperedTokenException(
    message: String,
    cause: Throwable? = null
) : SecurityException(message, cause)

@Serializable
data class EncryptedPayload(
    val keyVersion: String,
    val ivBase64: String,
    val ciphertextBase64: String,
    val aad: String
)

@Serializable
data class StoredSessionMetadata(
    val userId: String = "",
    val keyVersion: String,
    val rotationCount: Int = 0,
    val savedAtEpochMs: Long = 0L,
    val lastRotatedAtEpochMs: Long = 0L
)

interface KeyValueStorage {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
    fun putStringSync(key: String, value: String): Boolean {
        putString(key, value)
        return true
    }

    fun removeSync(key: String): Boolean {
        remove(key)
        return true
    }
}

class SharedPreferencesKeyValueStorage(
    private val preferences: SharedPreferences
) : KeyValueStorage {
    override fun getString(key: String): String? = preferences.getString(key, null)

    override fun putString(key: String, value: String) {
        preferences.edit().putString(key, value).apply()
    }

    override fun remove(key: String) {
        preferences.edit().remove(key).apply()
    }

    override fun putStringSync(key: String, value: String): Boolean {
        return preferences.edit().putString(key, value).commit()
    }

    override fun removeSync(key: String): Boolean {
        return preferences.edit().remove(key).commit()
    }
}

class InMemoryKeyValueStorage : KeyValueStorage {
    private val data = linkedMapOf<String, String>()

    @Synchronized
    override fun getString(key: String): String? = data[key]

    @Synchronized
    override fun putString(key: String, value: String) {
        data[key] = value
    }

    @Synchronized
    override fun remove(key: String) {
        data.remove(key)
    }

    @Synchronized
    fun snapshot(): Map<String, String> = data.toMap()
}

interface TokenCipher {
    val currentKeyVersion: String
    fun encrypt(plaintext: String, associatedData: String): EncryptedPayload
    fun decrypt(payload: EncryptedPayload, expectedAssociatedData: String): String
    fun rotateKey(): String
}

/**
 * Hardware/OS-backed Android Keystore AES-256-GCM cipher.
 * Keys never leave AndroidKeyStore and are never embedded in source code or BuildConfig.
 */
class AndroidKeyStoreTokenCipher(
    private val metadataStorage: KeyValueStorage,
    private val aliasPrefix: String = "learnhub_session_aes256_"
) : TokenCipher {

    override val currentKeyVersion: String
        get() = metadataStorage.getString(KEY_VERSION_PREF) ?: "v1"

    override fun encrypt(plaintext: String, associatedData: String): EncryptedPayload {
        val version = currentKeyVersion
        val key = getOrCreateSecretKey(version)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(associatedData.toByteArray(StandardCharsets.UTF_8))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val iv = cipher.iv
        return EncryptedPayload(
            keyVersion = version,
            ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
            ciphertextBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP),
            aad = associatedData
        )
    }

    override fun decrypt(payload: EncryptedPayload, expectedAssociatedData: String): String {
        if (payload.keyVersion.isBlank()) {
            throw TamperedTokenException("Missing key version.")
        }
        val aadMatches = MessageDigest.isEqual(
            payload.aad.toByteArray(StandardCharsets.UTF_8),
            expectedAssociatedData.toByteArray(StandardCharsets.UTF_8)
        )
        if (!aadMatches) {
            throw TamperedTokenException("Associated authenticated data mismatch.")
        }
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val alias = aliasForVersion(payload.keyVersion)
        val secretKey = keyStore.getKey(alias, null) as? SecretKey
            ?: throw TamperedTokenException("Missing AndroidKeyStore key for version ${payload.keyVersion}")

        val iv = try {
            Base64.decode(payload.ivBase64, Base64.NO_WRAP)
        } catch (e: IllegalArgumentException) {
            throw TamperedTokenException("Invalid IV base64.", e)
        }
        val ciphertext = try {
            Base64.decode(payload.ciphertextBase64, Base64.NO_WRAP)
        } catch (e: IllegalArgumentException) {
            throw TamperedTokenException("Invalid ciphertext base64.", e)
        }

        if (iv.size != GCM_IV_LENGTH_BYTES) {
            throw TamperedTokenException("Invalid AES-GCM IV length: ${iv.size}")
        }
        if (ciphertext.size <= GCM_TAG_LENGTH_BYTES) {
            throw TamperedTokenException("Ciphertext too short to hold GCM authentication tag.")
        }

        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            cipher.updateAAD(expectedAssociatedData.toByteArray(StandardCharsets.UTF_8))
            String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
        } catch (e: AEADBadTagException) {
            throw TamperedTokenException("AES-256-GCM authentication tag verification failed.", e)
        } catch (e: Exception) {
            throw TamperedTokenException("Token decryption failed.", e)
        }
    }

    override fun rotateKey(): String {
        val current = currentKeyVersion
        val nextNum = (current.removePrefix("v").toIntOrNull() ?: 1) + 1
        val nextVersion = "v$nextNum"
        getOrCreateSecretKey(nextVersion)
        check(metadataStorage.putStringSync(KEY_VERSION_PREF, nextVersion)) {
            "Failed to persist rotated AndroidKeyStore key version '$nextVersion'."
        }
        return nextVersion
    }

    private fun aliasForVersion(version: String): String = "$aliasPrefix$version"

    private fun getOrCreateSecretKey(version: String): SecretKey {
        val alias = aliasForVersion(version)
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(alias, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH_BYTES = 12
        private const val GCM_TAG_LENGTH_BYTES = 16
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val KEY_VERSION_PREF = "active_keystore_key_version"
    }
}

/**
 * Pure JVM AES-256-GCM cipher using an ephemeral/injected in-memory key for deterministic tests.
 * Never embeds hardcoded keys in production.
 */
class JvmAesGcmTokenCipher(
    initialKey: ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) },
    initialVersion: String = "v1"
) : TokenCipher {

    private val keys = linkedMapOf<String, ByteArray>()
    private var activeVersion: String = initialVersion
    private val random = SecureRandom()

    init {
        require(initialKey.size == 32) { "AES-256-GCM requires a 32-byte key." }
        keys[initialVersion] = initialKey.copyOf()
    }

    override val currentKeyVersion: String
        @Synchronized get() = activeVersion

    @Synchronized
    override fun encrypt(plaintext: String, associatedData: String): EncryptedPayload {
        val rawKey = keys[activeVersion] ?: error("Missing key for $activeVersion")
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val keySpec = javax.crypto.spec.SecretKeySpec(rawKey, "AES")
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(128, iv))
        cipher.updateAAD(associatedData.toByteArray(StandardCharsets.UTF_8))
        val encrypted = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        return EncryptedPayload(
            keyVersion = activeVersion,
            ivBase64 = java.util.Base64.getEncoder().encodeToString(iv),
            ciphertextBase64 = java.util.Base64.getEncoder().encodeToString(encrypted),
            aad = associatedData
        )
    }

    @Synchronized
    override fun decrypt(payload: EncryptedPayload, expectedAssociatedData: String): String {
        if (payload.keyVersion.isBlank()) {
            throw TamperedTokenException("Missing key version.")
        }
        val aadMatches = MessageDigest.isEqual(
            payload.aad.toByteArray(StandardCharsets.UTF_8),
            expectedAssociatedData.toByteArray(StandardCharsets.UTF_8)
        )
        if (!aadMatches) {
            throw TamperedTokenException("Associated authenticated data mismatch.")
        }
        val rawKey = keys[payload.keyVersion]
            ?: throw TamperedTokenException("Unknown key version ${payload.keyVersion}")
        val iv = try {
            java.util.Base64.getDecoder().decode(payload.ivBase64)
        } catch (e: IllegalArgumentException) {
            throw TamperedTokenException("Malformed IV.", e)
        }
        val ciphertext = try {
            java.util.Base64.getDecoder().decode(payload.ciphertextBase64)
        } catch (e: IllegalArgumentException) {
            throw TamperedTokenException("Malformed ciphertext.", e)
        }
        if (iv.size != 12) {
            throw TamperedTokenException("Invalid GCM IV length.")
        }
        if (ciphertext.size <= 16) {
            throw TamperedTokenException("Ciphertext too short to hold GCM authentication tag.")
        }
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val keySpec = javax.crypto.spec.SecretKeySpec(rawKey, "AES")
            cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(128, iv))
            cipher.updateAAD(expectedAssociatedData.toByteArray(StandardCharsets.UTF_8))
            String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
        } catch (e: AEADBadTagException) {
            throw TamperedTokenException("Ciphertext or authentication tag tampered.", e)
        } catch (e: Exception) {
            throw TamperedTokenException("Failed to decrypt payload.", e)
        }
    }

    @Synchronized
    override fun rotateKey(): String {
        val nextNum = (activeVersion.removePrefix("v").toIntOrNull() ?: 1) + 1
        val nextVersion = "v$nextNum"
        val newKey = ByteArray(32).also { random.nextBytes(it) }
        keys[nextVersion] = newKey
        activeVersion = nextVersion
        return nextVersion
    }
}

class EncryptedSessionManager(
    private val storage: KeyValueStorage,
    private val cipher: TokenCipher,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val json: Json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }
) : SessionManager {

    private val mutex = Mutex()

    override suspend fun saveSession(session: UserSession) {
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val userId = session.user?.id?.trim().orEmpty()
                require(userId.isNotEmpty()) {
                    "Cannot persist encrypted session without an authenticated Supabase user ID."
                }
                val serializedSession = json.encodeToString(UserSession.serializer(), session)
                val keyVersion = cipher.currentKeyVersion
                val aad = buildSessionAad(userId, keyVersion)
                val encrypted = cipher.encrypt(serializedSession, aad)
                check(encrypted.keyVersion == keyVersion) {
                    "Encrypted payload keyVersion '${encrypted.keyVersion}' did not match '$keyVersion'."
                }
                check(
                    storage.putStringSync(
                        ENCRYPTED_SESSION_KEY,
                        json.encodeToString(EncryptedPayload.serializer(), encrypted)
                    )
                ) { "Failed to persist encrypted session payload." }

                val prevMeta = readMetadataUnsafe()
                val now = clock()
                val nextMeta = StoredSessionMetadata(
                    userId = userId,
                    keyVersion = encrypted.keyVersion,
                    rotationCount = prevMeta?.rotationCount ?: 0,
                    savedAtEpochMs = now,
                    lastRotatedAtEpochMs = prevMeta?.lastRotatedAtEpochMs ?: now
                )
                check(
                    storage.putStringSync(
                        SESSION_META_KEY,
                        json.encodeToString(StoredSessionMetadata.serializer(), nextMeta)
                    )
                ) { "Failed to persist encrypted session metadata." }
            }
        }
    }

    override suspend fun loadSession(): UserSession? {
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                loadSessionUnsafe()
            }
        }
    }

    suspend fun rotateStorageKeyAndReencrypt(sessionOverride: UserSession? = null): StoredSessionMetadata? {
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                val activeSession = sessionOverride ?: loadSessionUnsafe() ?: return@withContext null
                val userId = activeSession.user?.id?.trim().orEmpty()
                require(userId.isNotEmpty()) {
                    "Cannot rotate encrypted session without an authenticated Supabase user ID."
                }
                val prevMeta = readMetadataUnsafe()
                val newVersion = cipher.rotateKey()
                val serializedSession = json.encodeToString(UserSession.serializer(), activeSession)
                val aad = buildSessionAad(userId, newVersion)
                val encrypted = cipher.encrypt(serializedSession, aad)
                check(encrypted.keyVersion == newVersion) {
                    "Rotated payload keyVersion '${encrypted.keyVersion}' did not match '$newVersion'."
                }
                check(
                    storage.putStringSync(
                        ENCRYPTED_SESSION_KEY,
                        json.encodeToString(EncryptedPayload.serializer(), encrypted)
                    )
                ) { "Failed to persist rotated encrypted session payload." }

                val now = clock()
                val updatedMeta = StoredSessionMetadata(
                    userId = userId,
                    keyVersion = newVersion,
                    rotationCount = (prevMeta?.rotationCount ?: 0) + 1,
                    savedAtEpochMs = prevMeta?.savedAtEpochMs ?: now,
                    lastRotatedAtEpochMs = now
                )
                check(
                    storage.putStringSync(
                        SESSION_META_KEY,
                        json.encodeToString(StoredSessionMetadata.serializer(), updatedMeta)
                    )
                ) { "Failed to persist rotated session metadata." }
                updatedMeta
            }
        }
    }

    fun getMetadata(): StoredSessionMetadata? = readMetadataUnsafe()

    override suspend fun deleteSession() {
        mutex.withLock {
            withContext(Dispatchers.IO) {
                deleteSessionUnsafe()
            }
        }
    }

    private fun loadSessionUnsafe(): UserSession? {
        val rawEnvelope = storage.getString(ENCRYPTED_SESSION_KEY) ?: return null
        val meta = readMetadataUnsafe() ?: run {
            deleteSessionUnsafe()
            return null
        }
        val expectedUserId = meta.userId.trim()
        if (expectedUserId.isEmpty() || meta.keyVersion.isBlank()) {
            deleteSessionUnsafe()
            return null
        }
        return try {
            val envelope = json.decodeFromString(EncryptedPayload.serializer(), rawEnvelope)
            if (envelope.keyVersion != meta.keyVersion) {
                deleteSessionUnsafe()
                return null
            }
            val expectedAad = buildSessionAad(expectedUserId, envelope.keyVersion)
            val decrypted = cipher.decrypt(envelope, expectedAad)
            val session = json.decodeFromString(UserSession.serializer(), decrypted)
            if (session.user?.id?.trim() != expectedUserId) {
                deleteSessionUnsafe()
                return null
            }
            session
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: TamperedTokenException) {
            deleteSessionUnsafe()
            null
        } catch (_: Exception) {
            deleteSessionUnsafe()
            null
        }
    }

    private fun readMetadataUnsafe(): StoredSessionMetadata? {
        val raw = storage.getString(SESSION_META_KEY) ?: return null
        return runCatching {
            json.decodeFromString(StoredSessionMetadata.serializer(), raw)
        }.getOrNull()
    }

    private fun deleteSessionUnsafe() {
        storage.removeSync(ENCRYPTED_SESSION_KEY)
        storage.removeSync(SESSION_META_KEY)
    }

    companion object {
        private const val ENCRYPTED_SESSION_KEY = "encrypted_user_session"
        private const val SESSION_META_KEY = "encrypted_user_session_meta"

        fun buildSessionAad(userId: String, keyVersion: String): String {
            return "learnhub:supabase:user_session:user=${userId.trim()}:kv=${keyVersion.trim()}"
        }

        fun createAndroidDefault(context: Context): EncryptedSessionManager {
            val prefs = context.applicationContext.getSharedPreferences(
                "learnhub_secure_auth_prefs",
                Context.MODE_PRIVATE
            )
            val storage = SharedPreferencesKeyValueStorage(prefs)
            val cipher = AndroidKeyStoreTokenCipher(storage)
            return EncryptedSessionManager(storage = storage, cipher = cipher)
        }
    }
}
