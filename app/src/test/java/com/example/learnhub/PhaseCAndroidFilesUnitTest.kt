package com.example.learnhub

import com.example.learnhub.files.FileValidationPolicy
import com.example.learnhub.files.FileValidator
import com.example.learnhub.files.StorageDownloadRequest
import com.example.learnhub.files.StorageErrorCode
import com.example.learnhub.files.StorageFileGateway
import com.example.learnhub.files.StorageGatewayResult
import com.example.learnhub.files.StorageUploadRequest
import com.example.learnhub.files.UnconfiguredStorageContractConfig
import com.example.learnhub.files.UnconfiguredStorageFileGateway
import com.example.learnhub.lms.LmsResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files

class PhaseCAndroidFilesUnitTest {

    private fun tempStagingDir(): File =
        Files.createTempDirectory("learnhub_file_validation_test").toFile()

    @Test
    fun validateAndStageStream_acceptsValidPdfAndStagesToDisk() {
        val dir = tempStagingDir()
        try {
            val pdfBytes = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n".toByteArray()
            val result = FileValidator.validateAndStageStream(
                inputStream = ByteArrayInputStream(pdfBytes),
                rawFileName = "Lecture Notes 01.pdf",
                declaredMimeType = "application/pdf",
                reportedSizeBytes = pdfBytes.size.toLong(),
                policy = FileValidationPolicy.COURSE_RESOURCE,
                stagingDirectory = dir,
                fileUuid = "11111111-1111-4111-8111-111111111111"
            )
            assertTrue("Expected valid PDF to succeed: $result", result is LmsResult.Success)
            val draft = (result as LmsResult.Success).data
            assertEquals("Lecture Notes 01.pdf", draft.originalFileName)
            assertEquals("pdf", draft.fileExtension)
            assertEquals("application/pdf", draft.mimeType)
            assertEquals(pdfBytes.size.toLong(), draft.fileSizeBytes)
            assertTrue(draft.stagedFile.exists())
            assertEquals(pdfBytes.size.toLong(), draft.stagedFile.length())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun validateAndStageStream_rejectsEmptyFile() {
        val dir = tempStagingDir()
        try {
            val result = FileValidator.validateAndStageStream(
                inputStream = ByteArrayInputStream(ByteArray(0)),
                rawFileName = "empty.pdf",
                declaredMimeType = "application/pdf",
                reportedSizeBytes = 0L,
                policy = FileValidationPolicy.ASSIGNMENT_ATTACHMENT,
                stagingDirectory = dir
            )
            assertTrue(result is LmsResult.Failure)
            assertEquals(0, dir.listFiles()?.size ?: 0)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun validateAndStageStream_rejectsOversizedFileAndCleansPartialStage() {
        val dir = tempStagingDir()
        try {
            val tightPolicy = FileValidationPolicy(
                maxFileSizeBytes = 10L,
                allowedMimeToExtensions = mapOf("text/plain" to setOf("txt"))
            )
            val payload = "0123456789ABCDEF".toByteArray()
            val result = FileValidator.validateAndStageStream(
                inputStream = ByteArrayInputStream(payload),
                rawFileName = "notes.txt",
                declaredMimeType = "text/plain",
                reportedSizeBytes = payload.size.toLong(),
                policy = tightPolicy,
                stagingDirectory = dir
            )
            assertTrue(result is LmsResult.Failure)
            assertEquals(0, dir.listFiles()?.size ?: 0)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun validateAndStageStream_rejectsExtensionMimeMismatch() {
        val dir = tempStagingDir()
        try {
            val pngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            val result = FileValidator.validateAndStageStream(
                inputStream = ByteArrayInputStream(pngHeader),
                rawFileName = "diagram.pdf",
                declaredMimeType = "image/png",
                reportedSizeBytes = pngHeader.size.toLong(),
                policy = FileValidationPolicy.COURSE_RESOURCE,
                stagingDirectory = dir
            )
            assertTrue(result is LmsResult.Failure)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun validateAndStageStream_rejectsExecutableSignatureDisguisedAsPdf() {
        val dir = tempStagingDir()
        try {
            val exeBytes = byteArrayOf(0x4D, 0x5A, 0x90.toByte(), 0x00, 0x03, 0x00) // "MZ..."
            val result = FileValidator.validateAndStageStream(
                inputStream = ByteArrayInputStream(exeBytes),
                rawFileName = "malware.pdf",
                declaredMimeType = "application/pdf",
                reportedSizeBytes = exeBytes.size.toLong(),
                policy = FileValidationPolicy.ASSIGNMENT_ATTACHMENT,
                stagingDirectory = dir
            )
            assertTrue(result is LmsResult.Failure)
            assertEquals(0, dir.listFiles()?.size ?: 0)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun validateAndStageStream_rejectsInvalidFilenamesAndUnsupportedFormats() {
        val dir = tempStagingDir()
        try {
            val bytes = "hello".toByteArray()
            val badName = FileValidator.validateAndStageStream(
                inputStream = ByteArrayInputStream(bytes),
                rawFileName = "../../secret.txt",
                declaredMimeType = "text/plain",
                reportedSizeBytes = bytes.size.toLong(),
                policy = FileValidationPolicy.ASSIGNMENT_ATTACHMENT,
                stagingDirectory = dir
            )
            assertTrue(badName is LmsResult.Failure)

            val badFormat = FileValidator.validateAndStageStream(
                inputStream = ByteArrayInputStream(bytes),
                rawFileName = "script.sh",
                declaredMimeType = "application/x-sh",
                reportedSizeBytes = bytes.size.toLong(),
                policy = FileValidationPolicy.ASSIGNMENT_ATTACHMENT,
                stagingDirectory = dir
            )
            assertTrue(badFormat is LmsResult.Failure)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun unconfiguredStorageGateway_failsClosedWithoutHardcodedBuckets() = runBlocking {
        assertFalse(UnconfiguredStorageContractConfig.isConfigured)
        val gateway: StorageFileGateway = UnconfiguredStorageFileGateway()
        val tempFile = Files.createTempFile("learnhub_gw", ".pdf").toFile()
        try {
            tempFile.writeText("%PDF-1.4")
            val up = gateway.uploadFile(
                StorageUploadRequest(
                    fileUuid = "t-1",
                    bucket = "unverified",
                    objectPath = "unverified/path.pdf",
                    localFile = tempFile,
                    mimeType = "application/pdf",
                    fileSizeBytes = tempFile.length()
                )
            )
            assertTrue(up is StorageGatewayResult.Failure)
            assertEquals(StorageErrorCode.CONTRACT_NOT_CONFIGURED, (up as StorageGatewayResult.Failure).code)

            val down = gateway.downloadFile(
                StorageDownloadRequest(bucket = "unverified", objectPath = "unverified/path.pdf"),
                targetFile = tempFile
            )
            assertTrue(down is StorageGatewayResult.Failure)
            assertEquals(StorageErrorCode.CONTRACT_NOT_CONFIGURED, (down as StorageGatewayResult.Failure).code)

            val signed = gateway.getAuthorizedDownloadReference("b", "p")
            assertTrue(signed is StorageGatewayResult.Failure)
        } finally {
            tempFile.delete()
        }
    }
}
