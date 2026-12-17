package com.example.learnhub.files

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.learnhub.lms.LmsErrorCode
import com.example.learnhub.lms.LmsResult
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID

data class FileValidationPolicy(
    val maxFileSizeBytes: Long,
    val allowedMimeToExtensions: Map<String, Set<String>>
) {
    companion object {
        const val COURSE_RESOURCE_MAX_BYTES: Long = 52_428_800L // 50 MiB
        const val ASSIGNMENT_ATTACHMENT_MAX_BYTES: Long = 26_214_400L // 25 MiB

        private val COMMON_DOCUMENT_MIMES: Map<String, Set<String>> = mapOf(
            "application/pdf" to setOf("pdf"),
            "application/msword" to setOf("doc"),
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to setOf("docx"),
            "application/vnd.ms-powerpoint" to setOf("ppt"),
            "application/vnd.openxmlformats-officedocument.presentationml.presentation" to setOf("pptx"),
            "application/vnd.ms-excel" to setOf("xls"),
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to setOf("xlsx"),
            "text/plain" to setOf("txt"),
            "text/csv" to setOf("csv"),
            "image/png" to setOf("png"),
            "image/jpeg" to setOf("jpg", "jpeg"),
            "image/webp" to setOf("webp")
        )

        val COURSE_RESOURCE = FileValidationPolicy(
            maxFileSizeBytes = COURSE_RESOURCE_MAX_BYTES,
            allowedMimeToExtensions = COMMON_DOCUMENT_MIMES + ("video/mp4" to setOf("mp4"))
        )

        val ASSIGNMENT_ATTACHMENT = FileValidationPolicy(
            maxFileSizeBytes = ASSIGNMENT_ATTACHMENT_MAX_BYTES,
            allowedMimeToExtensions = COMMON_DOCUMENT_MIMES
        )

        val DOCUMENT_PICKER_MIME_TYPES: Array<String> =
            (COMMON_DOCUMENT_MIMES.keys + "video/mp4").toTypedArray()

        val ASSIGNMENT_PICKER_MIME_TYPES: Array<String> =
            COMMON_DOCUMENT_MIMES.keys.toTypedArray()
    }
}

data class ValidatedFileDraft(
    val fileUuid: String,
    val originalFileName: String,
    val fileExtension: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val stagedFile: File
)

object FileValidator {

    private const val STREAM_BUFFER_BYTES = 8192
    private const val MAX_FILENAME_LENGTH = 180

    private val SAFE_EXTENSION_REGEX = Regex("^[a-z0-9]{1,10}$")
    private val INVALID_FILENAME_CHARS_REGEX = Regex("[/\\\\<>:\"|?*\\x00-\\x1F]")

    /**
     * Validates filename, extension, MIME consistency, non-empty size, max size, and
     * magic-byte signatures while streaming in 8 KB chunks to an app-private staging file.
     * Never loads the full file into memory.
     */
    fun validateAndStageStream(
        inputStream: InputStream,
        rawFileName: String?,
        declaredMimeType: String?,
        reportedSizeBytes: Long?,
        policy: FileValidationPolicy,
        stagingDirectory: File,
        fileUuid: String = UUID.randomUUID().toString()
    ): LmsResult<ValidatedFileDraft> {
        val cleanName = sanitizeDisplayFileName(rawFileName)
            ?: return LmsResult.Failure(
                "Invalid or missing filename. Avoid path separators or special control characters.",
                LmsErrorCode.VALIDATION
            )

        val ext = extractExtension(cleanName)
            ?: return LmsResult.Failure(
                "File must have a valid extension (e.g., .pdf, .docx, .png).",
                LmsErrorCode.VALIDATION
            )

        val normalizedMime = declaredMimeType?.trim()?.lowercase()?.substringBefore(';').orEmpty()
        if (normalizedMime.isEmpty()) {
            return LmsResult.Failure("Unable to determine file MIME type.", LmsErrorCode.VALIDATION)
        }

        val expectedExtensions = policy.allowedMimeToExtensions[normalizedMime]
            ?: return LmsResult.Failure(
                "Unsupported file format '$normalizedMime'.",
                LmsErrorCode.VALIDATION
            )

        if (ext !in expectedExtensions) {
            return LmsResult.Failure(
                "File extension '.$ext' does not match declared MIME type '$normalizedMime'.",
                LmsErrorCode.VALIDATION
            )
        }

        if (reportedSizeBytes != null && reportedSizeBytes == 0L) {
            return LmsResult.Failure("Empty files (0 bytes) cannot be uploaded.", LmsErrorCode.VALIDATION)
        }
        if (reportedSizeBytes != null && reportedSizeBytes > policy.maxFileSizeBytes) {
            return LmsResult.Failure(
                "File exceeds maximum allowed size of ${policy.maxFileSizeBytes / (1024 * 1024)} MiB.",
                LmsErrorCode.VALIDATION
            )
        }

        stagingDirectory.mkdirs()
        val stagedFile = File(stagingDirectory, "$fileUuid.$ext")
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        val header = ByteArray(16)
        var headerRead = 0
        var totalBytes = 0L

        try {
            FileOutputStream(stagedFile).use { out ->
                while (true) {
                    val count = inputStream.read(buffer)
                    if (count <= 0) break

                    if (headerRead < header.size) {
                        val copyLen = minOf(count, header.size - headerRead)
                        System.arraycopy(buffer, 0, header, headerRead, copyLen)
                        headerRead += copyLen
                    }

                    totalBytes += count
                    if (totalBytes > policy.maxFileSizeBytes) {
                        throw IllegalArgumentException(
                            "File exceeds maximum allowed size of ${policy.maxFileSizeBytes / (1024 * 1024)} MiB."
                        )
                    }
                    out.write(buffer, 0, count)
                }
                out.flush()
            }
        } catch (e: Exception) {
            stagedFile.delete()
            return LmsResult.Failure(
                e.message ?: "Failed to read selected file.",
                LmsErrorCode.VALIDATION,
                e
            )
        }

        if (totalBytes <= 0L) {
            stagedFile.delete()
            return LmsResult.Failure("Empty files (0 bytes) cannot be uploaded.", LmsErrorCode.VALIDATION)
        }

        val sigCheck = verifyMagicBytes(header, headerRead, normalizedMime, ext)
        if (sigCheck is LmsResult.Failure) {
            stagedFile.delete()
            return sigCheck
        }

        return LmsResult.Success(
            ValidatedFileDraft(
                fileUuid = fileUuid,
                originalFileName = cleanName,
                fileExtension = ext,
                mimeType = normalizedMime,
                fileSizeBytes = totalBytes,
                stagedFile = stagedFile
            )
        )
    }

    fun stageFromContentUri(
        context: Context,
        uri: Uri,
        ownerUserId: String,
        policy: FileValidationPolicy
    ): LmsResult<ValidatedFileDraft> {
        val resolver = context.contentResolver
        var displayName: String? = null
        var reportedSize: Long? = null

        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                    displayName = cursor.getString(nameIdx)
                }
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    reportedSize = cursor.getLong(sizeIdx)
                }
            }
        }

        if (displayName.isNullOrBlank()) {
            displayName = uri.lastPathSegment?.substringAfterLast('/')
        }

        val mime = resolver.getType(uri)
        val userStagingDir = File(context.filesDir, "pending_uploads/${ownerUserId.trim()}")
        val stream = resolver.openInputStream(uri)
            ?: return LmsResult.Failure("Unable to open selected document.", LmsErrorCode.VALIDATION)

        return stream.use { input ->
            validateAndStageStream(
                inputStream = input,
                rawFileName = displayName,
                declaredMimeType = mime,
                reportedSizeBytes = reportedSize,
                policy = policy,
                stagingDirectory = userStagingDir
            )
        }
    }

    internal fun sanitizeDisplayFileName(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > MAX_FILENAME_LENGTH) return null
        if (trimmed.contains("..")) return null
        if (INVALID_FILENAME_CHARS_REGEX.containsMatchIn(trimmed)) return null
        if (trimmed.startsWith(".")) return null
        return trimmed
    }

    internal fun extractExtension(fileName: String): String? {
        val dot = fileName.lastIndexOf('.')
        if (dot <= 0 || dot >= fileName.lastIndex) return null
        val ext = fileName.substring(dot + 1).lowercase()
        return ext.takeIf { SAFE_EXTENSION_REGEX.matches(it) }
    }

    internal fun verifyMagicBytes(
        header: ByteArray,
        headerLength: Int,
        mimeType: String,
        extension: String
    ): LmsResult<Unit> {
        if (headerLength <= 0) {
            return LmsResult.Failure("Empty file header.", LmsErrorCode.VALIDATION)
        }
        // Explicitly reject common executable / script payloads regardless of claimed MIME
        if (hasExecutableSignature(header, headerLength)) {
            return LmsResult.Failure(
                "Executable or script files are not allowed.",
                LmsErrorCode.VALIDATION
            )
        }

        val ok = when (mimeType) {
            "application/pdf" ->
                headerLength >= 5 &&
                    header[0] == 0x25.toByte() && header[1] == 0x50.toByte() &&
                    header[2] == 0x44.toByte() && header[3] == 0x46.toByte() &&
                    header[4] == 0x2D.toByte()

            "image/png" ->
                headerLength >= 8 &&
                    header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
                    header[2] == 0x4E.toByte() && header[3] == 0x47.toByte() &&
                    header[4] == 0x0D.toByte() && header[5] == 0x0A.toByte() &&
                    header[6] == 0x1A.toByte() && header[7] == 0x0A.toByte()

            "image/jpeg" ->
                headerLength >= 3 &&
                    header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()

            "image/webp" ->
                headerLength >= 12 &&
                    header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
                    header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
                    header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
                    header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()

            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" ->
                headerLength >= 4 &&
                    header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
                    header[2] == 0x03.toByte() && header[3] == 0x04.toByte()

            "application/msword",
            "application/vnd.ms-powerpoint",
            "application/vnd.ms-excel" ->
                headerLength >= 8 &&
                    header[0] == 0xD0.toByte() && header[1] == 0xCF.toByte() &&
                    header[2] == 0x11.toByte() && header[3] == 0xE0.toByte() &&
                    header[4] == 0xA1.toByte() && header[5] == 0xB1.toByte() &&
                    header[6] == 0x1A.toByte() && header[7] == 0xE1.toByte()

            "video/mp4" ->
                headerLength >= 8 &&
                    header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() &&
                    header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()

            "text/plain", "text/csv" ->
                (0 until headerLength).none { header[it] == 0x00.toByte() }

            else -> false
        }

        return if (ok) {
            LmsResult.Success(Unit)
        } else {
            LmsResult.Failure(
                "File content signature does not match declared type '.$extension' ($mimeType).",
                LmsErrorCode.VALIDATION
            )
        }
    }

    private fun hasExecutableSignature(header: ByteArray, len: Int): Boolean {
        if (len >= 2 && header[0] == 0x4D.toByte() && header[1] == 0x5A.toByte()) return true // PE/MZ
        if (len >= 4 && header[0] == 0x7F.toByte() && header[1] == 'E'.code.toByte() &&
            header[2] == 'L'.code.toByte() && header[3] == 'F'.code.toByte()
        ) return true // ELF
        if (len >= 2 && header[0] == '#'.code.toByte() && header[1] == '!'.code.toByte()) return true // shebang
        return false
    }
}
