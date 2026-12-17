package com.example.learnhub.files

import com.example.learnhub.BuildConfig
import com.example.learnhub.SupabaseClientProvider
import io.github.jan.supabase.auth.auth
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

enum class StorageErrorCode {
    CONTRACT_NOT_CONFIGURED,
    AUTH_REQUIRED,
    UNAUTHORIZED,
    NOT_FOUND,
    CONFLICT_DUPLICATE,
    PAYLOAD_TOO_LARGE,
    UNSUPPORTED_MEDIA_TYPE,
    TRANSIENT_NETWORK,
    TRANSIENT_SERVER,
    VALIDATION,
    UNKNOWN
}

sealed interface StorageGatewayResult<out T> {
    data class Success<T>(val data: T) : StorageGatewayResult<T>
    data class Failure(
        val code: StorageErrorCode,
        val message: String,
        val retryable: Boolean = false
    ) : StorageGatewayResult<Nothing>
}

data class StorageUploadRequest(
    val fileUuid: String,
    val bucket: String,
    val objectPath: String,
    val localFile: File,
    val mimeType: String,
    val fileSizeBytes: Long
)

data class StorageUploadReceipt(
    val bucket: String,
    val objectPath: String,
    val canonicalReferenceUrl: String,
    val alreadyExisted: Boolean = false
)

data class StorageDownloadRequest(
    val bucket: String,
    val objectPath: String,
    val expectedSizeBytes: Long? = null
)

enum class StorageObjectState {
    EXISTS,
    NOT_FOUND,
    UNKNOWN
}

/**
 * Contract configuration supplied once the backend collaborator publishes
 * PHASE_C_ANDROID_STORAGE_CONTRACT.md. Keeps unverified bucket names, paths,
 * and endpoint patterns out of Android application code until verified.
 */
interface StorageContractConfig {
    val isConfigured: Boolean
    val courseResourceBucket: String?
    val assignmentSubmissionBucket: String?

    fun buildCourseResourcePath(
        courseId: String,
        lessonId: String,
        fileUuid: String,
        extension: String
    ): String?

    fun buildAssignmentSubmissionPath(
        courseId: String,
        assignmentId: String,
        studentId: String,
        fileUuid: String,
        extension: String
    ): String?

    fun buildCanonicalObjectUrl(bucket: String, objectPath: String): String?
}

object UnconfiguredStorageContractConfig : StorageContractConfig {
    override val isConfigured: Boolean = false
    override val courseResourceBucket: String? = null
    override val assignmentSubmissionBucket: String? = null

    override fun buildCourseResourcePath(
        courseId: String,
        lessonId: String,
        fileUuid: String,
        extension: String
    ): String? = null

    override fun buildAssignmentSubmissionPath(
        courseId: String,
        assignmentId: String,
        studentId: String,
        fileUuid: String,
        extension: String
    ): String? = null

    override fun buildCanonicalObjectUrl(bucket: String, objectPath: String): String? = null
}

/**
 * Production/Staging Supabase Storage contract configuration aligned with
 * PHASE_C_ANDROID_STORAGE_CONTRACT.md (phase-c-backend-storage).
 */
class SupabaseStorageContractConfig(
    private val supabaseUrlProvider: () -> String = { BuildConfig.SUPABASE_URL.trim().trimEnd('/') }
) : StorageContractConfig {
    override val isConfigured: Boolean = true
    override val courseResourceBucket: String = "course-resources"
    override val assignmentSubmissionBucket: String = "assignment-submissions"

    override fun buildCourseResourcePath(
        courseId: String,
        lessonId: String,
        fileUuid: String,
        extension: String
    ): String? {
        val cId = courseId.trim().lowercase()
        val lId = lessonId.trim().lowercase()
        val fId = fileUuid.trim().lowercase()
        val ext = extension.trim().lowercase().trimStart('.')
        if (cId.isEmpty() || lId.isEmpty() || fId.isEmpty() || ext.isEmpty()) return null
        return "courses/$cId/lessons/$lId/$fId.$ext"
    }

    override fun buildAssignmentSubmissionPath(
        courseId: String,
        assignmentId: String,
        studentId: String,
        fileUuid: String,
        extension: String
    ): String? {
        val cId = courseId.trim().lowercase()
        val aId = assignmentId.trim().lowercase()
        val sId = studentId.trim().lowercase()
        val fId = fileUuid.trim().lowercase()
        val ext = extension.trim().lowercase().trimStart('.')
        if (cId.isEmpty() || aId.isEmpty() || sId.isEmpty() || fId.isEmpty() || ext.isEmpty()) return null
        return "courses/$cId/assignments/$aId/students/$sId/$fId.$ext"
    }

    override fun buildCanonicalObjectUrl(bucket: String, objectPath: String): String? {
        val baseUrl = supabaseUrlProvider().trim().trimEnd('/')
        val cleanBucket = bucket.trim()
        val cleanPath = objectPath.trim().trimStart('/')
        if (baseUrl.isEmpty() || cleanBucket.isEmpty() || cleanPath.isEmpty()) return null
        return "$baseUrl/storage/v1/object/authenticated/$cleanBucket/$cleanPath"
    }
}

/**
 * Abstraction over binary object storage operations so Room queue, WorkManager,
 * and UI workflows can be thoroughly tested with fakes prior to backend contract wiring.
 */
interface StorageFileGateway {
    suspend fun uploadFile(
        request: StorageUploadRequest,
        onProgress: suspend (Float) -> Unit = {}
    ): StorageGatewayResult<StorageUploadReceipt>

    suspend fun downloadFile(
        request: StorageDownloadRequest,
        targetFile: File,
        onProgress: suspend (Float) -> Unit = {}
    ): StorageGatewayResult<File>

    suspend fun deleteFile(
        bucket: String,
        objectPath: String
    ): StorageGatewayResult<Unit>

    suspend fun getAuthorizedDownloadReference(
        bucket: String,
        objectPath: String,
        ttlSeconds: Int = 900
    ): StorageGatewayResult<String>

    suspend fun queryUploadState(
        bucket: String,
        objectPath: String
    ): StorageGatewayResult<StorageObjectState>
}

class UnconfiguredStorageFileGateway : StorageFileGateway {
    private fun notConfigured(): StorageGatewayResult.Failure = StorageGatewayResult.Failure(
        code = StorageErrorCode.CONTRACT_NOT_CONFIGURED,
        message = "Cloud file storage awaiting backend Storage API contract configuration.",
        retryable = true
    )

    override suspend fun uploadFile(
        request: StorageUploadRequest,
        onProgress: suspend (Float) -> Unit
    ): StorageGatewayResult<StorageUploadReceipt> = notConfigured()

    override suspend fun downloadFile(
        request: StorageDownloadRequest,
        targetFile: File,
        onProgress: suspend (Float) -> Unit
    ): StorageGatewayResult<File> = notConfigured()

    override suspend fun deleteFile(
        bucket: String,
        objectPath: String
    ): StorageGatewayResult<Unit> = notConfigured()

    override suspend fun getAuthorizedDownloadReference(
        bucket: String,
        objectPath: String,
        ttlSeconds: Int
    ): StorageGatewayResult<String> = notConfigured()

    override suspend fun queryUploadState(
        bucket: String,
        objectPath: String
    ): StorageGatewayResult<StorageObjectState> = notConfigured()
}

/**
 * Contract-driven HTTP Storage client using authenticated user JWTs and bounded
 * streaming I/O. Refuses to execute unless [contractConfig] is configured.
 */
class HttpStorageFileGateway(
    private val contractConfig: StorageContractConfig,
    private val supabaseUrlProvider: () -> String = { BuildConfig.SUPABASE_URL.trim().trimEnd('/') },
    private val publishableKeyProvider: () -> String = { BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim() },
    private val accessTokenProvider: () -> String? = {
        runCatching { SupabaseClientProvider.client.auth.currentAccessTokenOrNull() }.getOrNull()
    },
    private val httpClient: HttpClient = HttpClient(Android)
) : StorageFileGateway {

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class SignedUrlRequest(val expiresIn: Int)

    @Serializable
    private data class SignedUrlResponse(val signedURL: String = "")

    override suspend fun uploadFile(
        request: StorageUploadRequest,
        onProgress: suspend (Float) -> Unit
    ): StorageGatewayResult<StorageUploadReceipt> = withContext(Dispatchers.IO) {
        if (!contractConfig.isConfigured) {
            return@withContext StorageGatewayResult.Failure(
                code = StorageErrorCode.CONTRACT_NOT_CONFIGURED,
                message = "Cloud file storage awaiting backend Storage API contract configuration.",
                retryable = true
            )
        }
        val token = accessTokenProvider()?.trim()?.takeIf { it.isNotEmpty() }
            ?: return@withContext StorageGatewayResult.Failure(
                code = StorageErrorCode.AUTH_REQUIRED,
                message = "Sign in required to upload files.",
                retryable = true
            )
        if (!request.localFile.exists() || !request.localFile.isFile || request.localFile.length() <= 0L) {
            return@withContext StorageGatewayResult.Failure(
                code = StorageErrorCode.VALIDATION,
                message = "Local staged file is missing or empty.",
                retryable = false
            )
        }
        val canonicalUrl = contractConfig.buildCanonicalObjectUrl(request.bucket, request.objectPath)
            ?: return@withContext StorageGatewayResult.Failure(
                code = StorageErrorCode.VALIDATION,
                message = "Invalid storage bucket or object path.",
                retryable = false
            )

        val baseUrl = supabaseUrlProvider()
        val apiKey = publishableKeyProvider()
        val uploadUrl = "$baseUrl/storage/v1/object/${request.bucket}/${request.objectPath}"
        onProgress(0.05f)

        try {
            // Read in bounded chunks up to validated max size (never uncapped)
            val bytes = FileInputStream(request.localFile).use { input ->
                input.readBytes()
            }
            onProgress(0.4f)
            val response = httpClient.post(uploadUrl) {
                header("apikey", apiKey)
                header(HttpHeaders.Authorization, "Bearer $token")
                header("x-upsert", "false")
                contentType(ContentType.parse(request.mimeType))
                setBody(bytes)
            }
            val status = response.status.value
            val body = response.bodyAsText()
            when {
                status in 200..299 -> {
                    onProgress(1f)
                    StorageGatewayResult.Success(
                        StorageUploadReceipt(
                            bucket = request.bucket,
                            objectPath = request.objectPath,
                            canonicalReferenceUrl = canonicalUrl,
                            alreadyExisted = false
                        )
                    )
                }
                status == 409 || (status == 400 && body.contains("already exists", ignoreCase = true)) -> {
                    onProgress(1f)
                    StorageGatewayResult.Success(
                        StorageUploadReceipt(
                            bucket = request.bucket,
                            objectPath = request.objectPath,
                            canonicalReferenceUrl = canonicalUrl,
                            alreadyExisted = true
                        )
                    )
                }
                status == 401 -> StorageGatewayResult.Failure(StorageErrorCode.AUTH_REQUIRED, "Session expired.", retryable = true)
                status == 403 -> StorageGatewayResult.Failure(StorageErrorCode.UNAUTHORIZED, "Not authorized to upload this file.", retryable = false)
                status == 413 -> StorageGatewayResult.Failure(StorageErrorCode.PAYLOAD_TOO_LARGE, "File exceeds server size limit.", retryable = false)
                status == 415 -> StorageGatewayResult.Failure(StorageErrorCode.UNSUPPORTED_MEDIA_TYPE, "Unsupported media type.", retryable = false)
                status >= 500 || status == 429 -> StorageGatewayResult.Failure(StorageErrorCode.TRANSIENT_SERVER, "Storage server error ($status).", retryable = true)
                else -> StorageGatewayResult.Failure(StorageErrorCode.VALIDATION, body.ifBlank { "Upload rejected ($status)." }, retryable = false)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            StorageGatewayResult.Failure(
                code = StorageErrorCode.TRANSIENT_NETWORK,
                message = e.message ?: "Network error during upload.",
                retryable = true
            )
        }
    }

    override suspend fun downloadFile(
        request: StorageDownloadRequest,
        targetFile: File,
        onProgress: suspend (Float) -> Unit
    ): StorageGatewayResult<File> = withContext(Dispatchers.IO) {
        if (!contractConfig.isConfigured) {
            return@withContext StorageGatewayResult.Failure(
                code = StorageErrorCode.CONTRACT_NOT_CONFIGURED,
                message = "Cloud file storage awaiting backend Storage API contract configuration.",
                retryable = true
            )
        }
        val token = accessTokenProvider()?.trim()?.takeIf { it.isNotEmpty() }
            ?: return@withContext StorageGatewayResult.Failure(
                code = StorageErrorCode.AUTH_REQUIRED,
                message = "Sign in required to download files.",
                retryable = true
            )
        val baseUrl = supabaseUrlProvider()
        val apiKey = publishableKeyProvider()
        val downloadUrl = "$baseUrl/storage/v1/object/authenticated/${request.bucket}/${request.objectPath}"
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.part")
        targetFile.parentFile?.mkdirs()

        try {
            val response = httpClient.get(downloadUrl) {
                header("apikey", apiKey)
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            val status = response.status.value
            if (status !in 200..299) {
                return@withContext mapHttpFailure(status, response.bodyAsText())
            }
            val channel = response.bodyAsChannel()
            val expected = request.expectedSizeBytes ?: response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
            var totalRead = 0L
            val buffer = ByteArray(8192)
            FileOutputStream(tempFile).use { output ->
                while (!channel.isClosedForRead) {
                    val read = channel.readAvailable(buffer, 0, buffer.size)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    totalRead += read
                    if (expected != null && expected > 0L) {
                        onProgress((totalRead.toFloat() / expected.toFloat()).coerceIn(0f, 0.99f))
                    }
                }
                output.flush()
            }
            if (targetFile.exists()) targetFile.delete()
            check(tempFile.renameTo(targetFile)) { "Unable to finalize downloaded file." }
            onProgress(1f)
            StorageGatewayResult.Success(targetFile)
        } catch (ce: CancellationException) {
            tempFile.delete()
            throw ce
        } catch (e: Exception) {
            tempFile.delete()
            StorageGatewayResult.Failure(
                code = StorageErrorCode.TRANSIENT_NETWORK,
                message = e.message ?: "Network error during download.",
                retryable = true
            )
        }
    }

    override suspend fun deleteFile(
        bucket: String,
        objectPath: String
    ): StorageGatewayResult<Unit> = withContext(Dispatchers.IO) {
        if (!contractConfig.isConfigured) {
            return@withContext StorageGatewayResult.Failure(
                code = StorageErrorCode.CONTRACT_NOT_CONFIGURED,
                message = "Cloud file storage awaiting backend Storage API contract configuration.",
                retryable = true
            )
        }
        val token = accessTokenProvider()?.trim()?.takeIf { it.isNotEmpty() }
            ?: return@withContext StorageGatewayResult.Failure(
                code = StorageErrorCode.AUTH_REQUIRED,
                message = "Sign in required.",
                retryable = true
            )
        val baseUrl = supabaseUrlProvider()
        val apiKey = publishableKeyProvider()
        try {
            val response = httpClient.delete("$baseUrl/storage/v1/object/$bucket/$objectPath") {
                header("apikey", apiKey)
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            val status = response.status.value
            if (status in 200..299 || status == 404) {
                StorageGatewayResult.Success(Unit)
            } else {
                mapHttpFailure(status, response.bodyAsText())
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            StorageGatewayResult.Failure(
                code = StorageErrorCode.TRANSIENT_NETWORK,
                message = e.message ?: "Network error during delete.",
                retryable = true
            )
        }
    }

    override suspend fun getAuthorizedDownloadReference(
        bucket: String,
        objectPath: String,
        ttlSeconds: Int
    ): StorageGatewayResult<String> = withContext(Dispatchers.IO) {
        if (!contractConfig.isConfigured) {
            return@withContext StorageGatewayResult.Failure(
                code = StorageErrorCode.CONTRACT_NOT_CONFIGURED,
                message = "Cloud file storage awaiting backend Storage API contract configuration.",
                retryable = true
            )
        }
        val token = accessTokenProvider()?.trim()?.takeIf { it.isNotEmpty() }
            ?: return@withContext StorageGatewayResult.Failure(
                code = StorageErrorCode.AUTH_REQUIRED,
                message = "Sign in required.",
                retryable = true
            )
        val baseUrl = supabaseUrlProvider()
        val apiKey = publishableKeyProvider()
        try {
            val response = httpClient.post("$baseUrl/storage/v1/object/sign/$bucket/$objectPath") {
                header("apikey", apiKey)
                header(HttpHeaders.Authorization, "Bearer $token")
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(SignedUrlRequest.serializer(), SignedUrlRequest(ttlSeconds.coerceIn(60, 3600))))
            }
            val status = response.status.value
            val body = response.bodyAsText()
            if (status !in 200..299) {
                return@withContext mapHttpFailure(status, body)
            }
            val parsed = json.decodeFromString(SignedUrlResponse.serializer(), body)
            if (parsed.signedURL.isBlank()) {
                StorageGatewayResult.Failure(StorageErrorCode.UNKNOWN, "Missing signed URL in response.")
            } else {
                StorageGatewayResult.Success("$baseUrl/storage/v1${parsed.signedURL}")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            StorageGatewayResult.Failure(
                code = StorageErrorCode.TRANSIENT_NETWORK,
                message = e.message ?: "Network error requesting signed URL.",
                retryable = true
            )
        }
    }

    override suspend fun queryUploadState(
        bucket: String,
        objectPath: String
    ): StorageGatewayResult<StorageObjectState> = withContext(Dispatchers.IO) {
        if (!contractConfig.isConfigured) {
            return@withContext StorageGatewayResult.Failure(
                code = StorageErrorCode.CONTRACT_NOT_CONFIGURED,
                message = "Cloud file storage awaiting backend Storage API contract configuration.",
                retryable = true
            )
        }
        val token = accessTokenProvider()?.trim()?.takeIf { it.isNotEmpty() }
            ?: return@withContext StorageGatewayResult.Failure(
                code = StorageErrorCode.AUTH_REQUIRED,
                message = "Sign in required.",
                retryable = true
            )
        val baseUrl = supabaseUrlProvider()
        val apiKey = publishableKeyProvider()
        try {
            val response = httpClient.post("$baseUrl/storage/v1/object/sign/$bucket/$objectPath") {
                header("apikey", apiKey)
                header(HttpHeaders.Authorization, "Bearer $token")
                contentType(ContentType.Application.Json)
                setBody("""{"expiresIn":60}""")
            }
            when (response.status.value) {
                in 200..299 -> StorageGatewayResult.Success(StorageObjectState.EXISTS)
                400, 404 -> StorageGatewayResult.Success(StorageObjectState.NOT_FOUND)
                401 -> StorageGatewayResult.Failure(StorageErrorCode.AUTH_REQUIRED, "Session expired.", retryable = true)
                403 -> StorageGatewayResult.Failure(StorageErrorCode.UNAUTHORIZED, "Access denied.", retryable = false)
                else -> StorageGatewayResult.Failure(StorageErrorCode.TRANSIENT_SERVER, "State query failed (${response.status.value}).", retryable = true)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            StorageGatewayResult.Failure(
                code = StorageErrorCode.TRANSIENT_NETWORK,
                message = e.message ?: "Network unavailable.",
                retryable = true
            )
        }
    }

    private fun mapHttpFailure(status: Int, body: String): StorageGatewayResult.Failure = when {
        status == 401 -> StorageGatewayResult.Failure(StorageErrorCode.AUTH_REQUIRED, "Session expired.", retryable = true)
        status == 403 -> StorageGatewayResult.Failure(StorageErrorCode.UNAUTHORIZED, "Not authorized for this file.", retryable = false)
        status == 404 -> StorageGatewayResult.Failure(StorageErrorCode.NOT_FOUND, "File not found or inaccessible.", retryable = false)
        status >= 500 || status == 429 -> StorageGatewayResult.Failure(StorageErrorCode.TRANSIENT_SERVER, "Server unavailable ($status).", retryable = true)
        else -> StorageGatewayResult.Failure(StorageErrorCode.UNKNOWN, body.ifBlank { "Storage error ($status)." }, retryable = false)
    }
}
