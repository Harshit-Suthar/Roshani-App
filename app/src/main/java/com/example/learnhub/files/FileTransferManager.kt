package com.example.learnhub.files

import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.phase3.AssignmentSubmissionEntity
import com.example.learnhub.data.phase3.LessonResourceEntity
import com.example.learnhub.lms.EnrollmentStatus
import com.example.learnhub.lms.LmsAuthorization
import com.example.learnhub.lms.LmsErrorCode
import com.example.learnhub.lms.LmsResult
import com.example.learnhub.lms.ResourceType
import com.example.learnhub.lms.SubmissionStatus
import com.example.learnhub.lms.SyncStatus
import com.example.learnhub.sync.AssignmentSubmissionSyncPayload
import com.example.learnhub.sync.BackoffCalculator
import com.example.learnhub.sync.LessonResourceSyncPayload
import com.example.learnhub.sync.LmsSyncEnqueuer
import com.example.learnhub.sync.SyncSessionProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class FileUploadBatchReport(
    val attempted: Int = 0,
    val succeeded: Int = 0,
    val retried: Int = 0,
    val failed: Int = 0,
    val pausedForAuth: Boolean = false,
    val pausedForAccountMismatch: Boolean = false
)

class FileTransferManager(
    private val database: LearnHubDatabase,
    private val storageGateway: StorageFileGateway,
    private val contractConfig: StorageContractConfig,
    private val sessionProvider: SyncSessionProvider,
    private val syncEnqueuer: LmsSyncEnqueuer? = null,
    private val scheduler: FileTransferScheduler = NoOpFileTransferScheduler,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val transferDao = database.fileTransferDao()

    fun observeTransfersForLesson(ownerUserId: String?, lessonId: String): Flow<List<FileTransferEntity>> {
        val uid = ownerUserId?.trim().orEmpty()
        if (uid.isEmpty()) return flowOf(emptyList())
        return transferDao.observeForTarget(uid, FileTransferScope.COURSE_RESOURCE, lessonId)
    }

    fun observeTransfersForAssignment(ownerUserId: String?, assignmentId: String): Flow<List<FileTransferEntity>> {
        val uid = ownerUserId?.trim().orEmpty()
        if (uid.isEmpty()) return flowOf(emptyList())
        return transferDao.observeForTarget(uid, FileTransferScope.ASSIGNMENT_ATTACHMENT, assignmentId)
    }

    fun observeTransfersForSubmission(ownerUserId: String?, submissionId: String): Flow<List<FileTransferEntity>> {
        val uid = ownerUserId?.trim().orEmpty()
        if (uid.isEmpty()) return flowOf(emptyList())
        return transferDao.observeForLinkedRecord(uid, submissionId)
    }

    suspend fun enqueueCourseResourceUpload(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        courseId: String,
        lessonId: String,
        title: String,
        resourceType: String,
        draft: ValidatedFileDraft
    ): LmsResult<FileTransferEntity> = withContext(Dispatchers.IO) {
        val uid = actorUserId?.trim().orEmpty()
        if (uid.isEmpty()) {
            return@withContext LmsResult.Failure("Authentication required to upload course resources.", LmsErrorCode.UNAUTHORIZED)
        }
        val course = database.courseDao().getCourseByIdOnce(courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canManageCurriculum(actorRole, uid, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to upload resources for this course.", LmsErrorCode.UNAUTHORIZED)
        }
        database.lessonDao().getLessonByIdOnce(lessonId)
            ?: return@withContext LmsResult.Failure("Lesson not found.", LmsErrorCode.NOT_FOUND)
        val cleanTitle = title.trim().ifEmpty { draft.originalFileName }
        if (!ResourceType.isValid(resourceType)) {
            return@withContext LmsResult.Failure("Invalid resource type '$resourceType'.", LmsErrorCode.VALIDATION)
        }

        val now = clockMs()
        val resourceId = UUID.randomUUID().toString()
        val bucket = contractConfig.courseResourceBucket
        val objectPath = if (contractConfig.isConfigured) {
            contractConfig.buildCourseResourcePath(courseId, lessonId, draft.fileUuid, draft.fileExtension)
        } else null
        val pendingUrl = bucket?.let { b ->
            objectPath?.let { p -> contractConfig.buildCanonicalObjectUrl(b, p) }
        } ?: "https://pending-storage.local/course-resources/$courseId/$lessonId/${draft.fileUuid}.${draft.fileExtension}"

        val existingCount = database.lessonResourceDao().getResourcesForLessonOnce(lessonId).size
        val resourceEntity = LessonResourceEntity(
            id = resourceId,
            lessonId = lessonId,
            courseId = courseId,
            title = cleanTitle,
            resourceType = resourceType.lowercase(),
            url = pendingUrl,
            mimeType = draft.mimeType,
            sortOrder = existingCount,
            createdAt = now,
            updatedAt = now,
            syncStatus = SyncStatus.PENDING_UPLOAD
        )
        database.lessonResourceDao().upsertResource(resourceEntity)

        val transfer = FileTransferEntity(
            id = draft.fileUuid,
            ownerUserId = uid,
            ownerEmail = actorEmail.orEmpty().trim().lowercase(),
            scopeType = FileTransferScope.COURSE_RESOURCE,
            courseId = courseId,
            targetEntityId = lessonId,
            linkedRecordId = resourceId,
            direction = FileTransferDirection.UPLOAD,
            localFilePath = draft.stagedFile.absolutePath,
            originalFileName = draft.originalFileName,
            mimeType = draft.mimeType,
            fileExtension = draft.fileExtension,
            fileSizeBytes = draft.fileSizeBytes,
            storageBucket = bucket,
            storagePath = objectPath,
            remoteReferenceUrl = null,
            status = FileTransferStatus.QUEUED,
            progress = 0f,
            createdAt = now,
            updatedAt = now
        )
        transferDao.upsert(transfer)
        scheduler.scheduleImmediate()
        LmsResult.Success(transfer)
    }

    suspend fun enqueueAssignmentAttachmentUpload(
        userEmail: String,
        userId: String?,
        assignmentId: String,
        submissionText: String,
        draft: ValidatedFileDraft
    ): LmsResult<Pair<AssignmentSubmissionEntity, FileTransferEntity>> = withContext(Dispatchers.IO) {
        val uid = userId?.trim().orEmpty()
        val cleanEmail = userEmail.trim().lowercase()
        if (uid.isEmpty() || cleanEmail.isEmpty()) {
            return@withContext LmsResult.Failure("Authentication required to submit assignment attachments.", LmsErrorCode.UNAUTHORIZED)
        }
        val assignment = database.assignmentDao().getAssignmentByIdOnce(assignmentId)
            ?: return@withContext LmsResult.Failure("Assignment not found.", LmsErrorCode.NOT_FOUND)
        if (!assignment.isPublished) {
            return@withContext LmsResult.Failure("This assignment is not published.", LmsErrorCode.UNAUTHORIZED)
        }
        val enrollment = database.enrollmentDao().getEnrollmentOnce(cleanEmail, assignment.courseId)
        if (enrollment == null || enrollment.status !in EnrollmentStatus.ACTIVE_LIKE) {
            return@withContext LmsResult.Failure("Active course enrollment required.", LmsErrorCode.UNAUTHORIZED)
        }

        val existing = database.assignmentDao().getLatestSubmissionForAssignmentAndUserOnce(assignmentId, cleanEmail)
        if (existing != null && existing.status == SubmissionStatus.GRADED) {
            return@withContext LmsResult.Failure(
                "This submission has already been graded and cannot be resubmitted.",
                LmsErrorCode.VALIDATION
            )
        }

        val now = clockMs()
        val subStatus = if (assignment.dueAt != null && now > assignment.dueAt) {
            SubmissionStatus.LATE
        } else {
            SubmissionStatus.SUBMITTED
        }
        val bucket = contractConfig.assignmentSubmissionBucket
        val objectPath = if (contractConfig.isConfigured) {
            contractConfig.buildAssignmentSubmissionPath(
                assignment.courseId,
                assignmentId,
                uid,
                draft.fileUuid,
                draft.fileExtension
            )
        } else null
        val pendingUrl = bucket?.let { b ->
            objectPath?.let { p -> contractConfig.buildCanonicalObjectUrl(b, p) }
        } ?: "https://pending-storage.local/assignment-submissions/${assignment.courseId}/$assignmentId/$uid/${draft.fileUuid}.${draft.fileExtension}"

        // Preserve existing submission UUID on resubmission to prevent duplicate submission rows
        val submission = if (existing != null) {
            existing.copy(
                userId = uid,
                submissionText = submissionText.trim(),
                attachmentUrl = pendingUrl,
                attachmentName = draft.originalFileName,
                status = subStatus,
                updatedAt = now,
                syncStatus = SyncStatus.PENDING_UPLOAD
            )
        } else {
            AssignmentSubmissionEntity(
                assignmentId = assignmentId,
                courseId = assignment.courseId,
                userEmail = cleanEmail,
                userId = uid,
                submissionText = submissionText.trim(),
                attachmentUrl = pendingUrl,
                attachmentName = draft.originalFileName,
                status = subStatus,
                submittedAt = now,
                updatedAt = now,
                syncStatus = SyncStatus.PENDING_UPLOAD
            )
        }
        database.assignmentDao().upsertSubmission(submission)

        val transfer = FileTransferEntity(
            id = draft.fileUuid,
            ownerUserId = uid,
            ownerEmail = cleanEmail,
            scopeType = FileTransferScope.ASSIGNMENT_ATTACHMENT,
            courseId = assignment.courseId,
            targetEntityId = assignmentId,
            linkedRecordId = submission.id,
            direction = FileTransferDirection.UPLOAD,
            localFilePath = draft.stagedFile.absolutePath,
            originalFileName = draft.originalFileName,
            mimeType = draft.mimeType,
            fileExtension = draft.fileExtension,
            fileSizeBytes = draft.fileSizeBytes,
            storageBucket = bucket,
            storagePath = objectPath,
            remoteReferenceUrl = null,
            status = FileTransferStatus.QUEUED,
            progress = 0f,
            createdAt = now,
            updatedAt = now
        )
        transferDao.upsert(transfer)
        scheduler.scheduleImmediate()
        LmsResult.Success(submission to transfer)
    }

    suspend fun processPendingUploads(expectedOwnerUserId: String): FileUploadBatchReport =
        withContext(Dispatchers.IO) {
            val activeUid = sessionProvider.currentUserId()?.trim().orEmpty()
            if (activeUid.isEmpty() || !sessionProvider.isAuthenticated()) {
                return@withContext FileUploadBatchReport(pausedForAuth = true)
            }
            if (activeUid != expectedOwnerUserId.trim()) {
                return@withContext FileUploadBatchReport(pausedForAccountMismatch = true)
            }

            val due = transferDao.getDueUploadsForOwner(activeUid, clockMs())
            var attempted = 0
            var succeeded = 0
            var retried = 0
            var failed = 0

            for (transfer in due) {
                val currentSessionUid = sessionProvider.currentUserId()?.trim().orEmpty()
                if (currentSessionUid != activeUid || transfer.ownerUserId != activeUid) {
                    return@withContext FileUploadBatchReport(
                        attempted = attempted,
                        succeeded = succeeded,
                        retried = retried,
                        failed = failed,
                        pausedForAccountMismatch = true
                    )
                }

                attempted++
                val localFile = File(transfer.localFilePath)
                if (!localFile.exists() || localFile.length() <= 0L) {
                    transferDao.recordRetryOrFailure(
                        id = transfer.id,
                        status = FileTransferStatus.FAILED,
                        retryCount = transfer.retryCount,
                        nextAttemptAt = Long.MAX_VALUE,
                        errorMessage = "Staged local file missing or empty. Please re-select file.",
                        updatedAt = clockMs()
                    )
                    failed++
                    continue
                }

                if (!contractConfig.isConfigured) {
                    val nextRetry = transfer.retryCount + 1
                    val delay = BackoffCalculator.nextDelayMs(nextRetry)
                    transferDao.recordRetryOrFailure(
                        id = transfer.id,
                        status = FileTransferStatus.RETRY_SCHEDULED,
                        retryCount = nextRetry,
                        nextAttemptAt = clockMs() + delay,
                        errorMessage = "Awaiting backend Storage API contract configuration.",
                        updatedAt = clockMs()
                    )
                    retried++
                    continue
                }

                val bucket = transfer.storageBucket ?: resolveBucketForScope(transfer.scopeType)
                val objectPath = transfer.storagePath ?: resolvePathForTransfer(transfer, activeUid)
                if (bucket.isNullOrBlank() || objectPath.isNullOrBlank()) {
                    transferDao.recordRetryOrFailure(
                        id = transfer.id,
                        status = FileTransferStatus.FAILED,
                        retryCount = transfer.retryCount,
                        nextAttemptAt = Long.MAX_VALUE,
                        errorMessage = "Storage contract bucket/path unavailable for ${transfer.scopeType}.",
                        updatedAt = clockMs()
                    )
                    failed++
                    continue
                }

                transferDao.updateProgress(transfer.id, FileTransferStatus.UPLOADING, 0.05f, clockMs())
                val uploadRes = storageGateway.uploadFile(
                    request = StorageUploadRequest(
                        fileUuid = transfer.id,
                        bucket = bucket,
                        objectPath = objectPath,
                        localFile = localFile,
                        mimeType = transfer.mimeType,
                        fileSizeBytes = transfer.fileSizeBytes
                    ),
                    onProgress = { pct ->
                        transferDao.updateProgress(transfer.id, FileTransferStatus.UPLOADING, pct, clockMs())
                    }
                )

                when (uploadRes) {
                    is StorageGatewayResult.Success -> {
                        val receipt = uploadRes.data
                        val metadataLinked = linkUploadedMetadata(transfer, receipt)
                        if (metadataLinked) {
                            transferDao.markSynced(
                                id = transfer.id,
                                bucket = receipt.bucket,
                                path = receipt.objectPath,
                                remoteUrl = receipt.canonicalReferenceUrl,
                                updatedAt = clockMs()
                            )
                            // Delete temporary staged file ONLY after upload + metadata confirmation
                            runCatching { localFile.delete() }
                            succeeded++
                        } else {
                            // Keep staged file intact for safe retry
                            val nextRetry = transfer.retryCount + 1
                            transferDao.recordRetryOrFailure(
                                id = transfer.id,
                                status = FileTransferStatus.RETRY_SCHEDULED,
                                retryCount = nextRetry,
                                nextAttemptAt = clockMs() + BackoffCalculator.nextDelayMs(nextRetry),
                                errorMessage = "Uploaded to Storage, retrying metadata link.",
                                updatedAt = clockMs()
                            )
                            retried++
                        }
                    }

                    is StorageGatewayResult.Failure -> {
                        if (uploadRes.code == StorageErrorCode.AUTH_REQUIRED) {
                            transferDao.updateProgress(transfer.id, FileTransferStatus.RETRY_SCHEDULED, transfer.progress, clockMs())
                            return@withContext FileUploadBatchReport(
                                attempted = attempted,
                                succeeded = succeeded,
                                retried = retried,
                                failed = failed,
                                pausedForAuth = true
                            )
                        }
                        val nextRetry = transfer.retryCount + 1
                        val shouldRetry = uploadRes.retryable && nextRetry <= transfer.maxRetries
                        transferDao.recordRetryOrFailure(
                            id = transfer.id,
                            status = if (shouldRetry) FileTransferStatus.RETRY_SCHEDULED else FileTransferStatus.FAILED,
                            retryCount = nextRetry,
                            nextAttemptAt = if (shouldRetry) clockMs() + BackoffCalculator.nextDelayMs(nextRetry) else Long.MAX_VALUE,
                            errorMessage = uploadRes.message,
                            updatedAt = clockMs()
                        )
                        if (shouldRetry) retried++ else failed++
                    }
                }
            }

            FileUploadBatchReport(
                attempted = attempted,
                succeeded = succeeded,
                retried = retried,
                failed = failed
            )
        }

    private suspend fun linkUploadedMetadata(
        transfer: FileTransferEntity,
        receipt: StorageUploadReceipt
    ): Boolean {
        return try {
            when (transfer.scopeType) {
                FileTransferScope.COURSE_RESOURCE -> {
                    val existing = database.lessonResourceDao()
                        .getResourcesForLessonOnce(transfer.targetEntityId)
                        .firstOrNull { it.id == transfer.linkedRecordId }
                        ?: return false
                    val updated = existing.copy(
                        url = receipt.canonicalReferenceUrl,
                        mimeType = transfer.mimeType,
                        updatedAt = clockMs(),
                        syncStatus = if (syncEnqueuer != null) SyncStatus.PENDING_UPLOAD else SyncStatus.SYNCED
                    )
                    database.lessonResourceDao().upsertResource(updated)
                    syncEnqueuer?.enqueueResourceUpsert(
                        ownerUserId = transfer.ownerUserId,
                        ownerEmail = transfer.ownerEmail,
                        resource = LessonResourceSyncPayload(
                            id = updated.id,
                            lessonId = updated.lessonId,
                            courseId = updated.courseId,
                            title = updated.title,
                            resourceType = updated.resourceType,
                            url = updated.url,
                            mimeType = updated.mimeType,
                            storageBucket = receipt.bucket,
                            storagePath = receipt.objectPath,
                            fileName = transfer.originalFileName,
                            fileSizeBytes = transfer.fileSizeBytes,
                            sortOrder = updated.sortOrder
                        )
                    )
                    true
                }

                FileTransferScope.ASSIGNMENT_ATTACHMENT -> {
                    val existing = database.assignmentDao()
                        .getSubmissionByIdOnce(transfer.linkedRecordId)
                        ?: return false
                    val isCreate = existing.syncStatus == SyncStatus.LOCAL_ONLY ||
                        existing.syncStatus == SyncStatus.PENDING_UPLOAD
                    val updated = existing.copy(
                        attachmentUrl = receipt.canonicalReferenceUrl,
                        attachmentName = transfer.originalFileName,
                        updatedAt = clockMs(),
                        syncStatus = if (syncEnqueuer != null) SyncStatus.PENDING_UPLOAD else SyncStatus.SYNCED
                    )
                    database.assignmentDao().upsertSubmission(updated)
                    syncEnqueuer?.enqueueAssignmentSubmission(
                        ownerUserId = transfer.ownerUserId,
                        ownerEmail = transfer.ownerEmail,
                        payload = AssignmentSubmissionSyncPayload(
                            localSubmissionId = updated.id,
                            assignmentId = updated.assignmentId,
                            courseId = updated.courseId,
                            clientRequestId = updated.id,
                            submissionText = updated.submissionText,
                            attachmentUrl = updated.attachmentUrl,
                            attachmentName = updated.attachmentName,
                            attachmentBucket = receipt.bucket,
                            attachmentPath = receipt.objectPath,
                            attachmentMimeType = transfer.mimeType,
                            attachmentSizeBytes = transfer.fileSizeBytes,
                            status = updated.status
                        ),
                        isCreate = isCreate
                    )
                    true
                }

                else -> false
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            false
        }
    }

    suspend fun retryTransfer(ownerUserId: String, transferId: String): LmsResult<FileTransferEntity> =
        withContext(Dispatchers.IO) {
            val existing = transferDao.getByIdOnce(transferId)
                ?: return@withContext LmsResult.Failure("Transfer record not found.", LmsErrorCode.NOT_FOUND)
            if (existing.ownerUserId != ownerUserId.trim()) {
                return@withContext LmsResult.Failure("Cannot retry another account's file transfer.", LmsErrorCode.UNAUTHORIZED)
            }
            val updated = existing.copy(
                status = FileTransferStatus.QUEUED,
                retryCount = 0,
                nextAttemptAt = 0L,
                lastErrorMessage = null,
                updatedAt = clockMs()
            )
            transferDao.upsert(updated)
            scheduler.scheduleImmediate()
            LmsResult.Success(updated)
        }

    suspend fun cancelOrDeleteTransfer(
        ownerUserId: String,
        transferId: String,
        deleteRemote: Boolean = false
    ): LmsResult<Unit> = withContext(Dispatchers.IO) {
        val existing = transferDao.getByIdOnce(transferId)
            ?: return@withContext LmsResult.Success(Unit)
        if (existing.ownerUserId != ownerUserId.trim()) {
            return@withContext LmsResult.Failure("Cannot modify another account's file transfer.", LmsErrorCode.UNAUTHORIZED)
        }
        if (deleteRemote && !existing.storageBucket.isNullOrBlank() && !existing.storagePath.isNullOrBlank()) {
            when (val del = storageGateway.deleteFile(existing.storageBucket, existing.storagePath)) {
                is StorageGatewayResult.Failure ->
                    return@withContext LmsResult.Failure(del.message, LmsErrorCode.NETWORK)
                is StorageGatewayResult.Success -> Unit
            }
        }
        runCatching { File(existing.localFilePath).delete() }
        transferDao.deleteById(transferId)
        LmsResult.Success(Unit)
    }

    suspend fun downloadFile(
        ownerUserId: String,
        bucket: String?,
        objectPath: String?,
        fileName: String,
        targetDir: File,
        onProgress: suspend (Float) -> Unit = {}
    ): LmsResult<File> = withContext(Dispatchers.IO) {
        val uid = ownerUserId.trim()
        if (uid.isEmpty()) {
            return@withContext LmsResult.Failure("Authentication required to download files.", LmsErrorCode.UNAUTHORIZED)
        }
        if (bucket.isNullOrBlank() || objectPath.isNullOrBlank()) {
            return@withContext LmsResult.Failure(
                "Storage object reference is unavailable until backend Storage contract is configured.",
                LmsErrorCode.UNSUPPORTED
            )
        }
        val cleanName = FileValidator.sanitizeDisplayFileName(fileName) ?: "downloaded_file"
        val userDir = File(targetDir, uid)
        userDir.mkdirs()
        val destFile = File(userDir, cleanName)
        when (
            val res = storageGateway.downloadFile(
                request = StorageDownloadRequest(bucket = bucket, objectPath = objectPath),
                targetFile = destFile,
                onProgress = onProgress
            )
        ) {
            is StorageGatewayResult.Success -> LmsResult.Success(res.data)
            is StorageGatewayResult.Failure -> LmsResult.Failure(
                res.message,
                when (res.code) {
                    StorageErrorCode.UNAUTHORIZED, StorageErrorCode.AUTH_REQUIRED -> LmsErrorCode.UNAUTHORIZED
                    StorageErrorCode.NOT_FOUND -> LmsErrorCode.NOT_FOUND
                    StorageErrorCode.CONTRACT_NOT_CONFIGURED -> LmsErrorCode.UNSUPPORTED
                    else -> LmsErrorCode.NETWORK
                }
            )
        }
    }

    suspend fun onUserSignedIn(userId: String) = withContext(Dispatchers.IO) {
        val uid = userId.trim()
        if (uid.isNotEmpty() && transferDao.getDueUploadsForOwner(uid, Long.MAX_VALUE).isNotEmpty()) {
            scheduler.scheduleImmediate()
        }
    }

    fun onUserSignedOut() {
        scheduler.cancelAll()
    }

    private fun resolveBucketForScope(scopeType: String): String? = when (scopeType) {
        FileTransferScope.COURSE_RESOURCE -> contractConfig.courseResourceBucket
        FileTransferScope.ASSIGNMENT_ATTACHMENT -> contractConfig.assignmentSubmissionBucket
        else -> null
    }

    private fun resolvePathForTransfer(transfer: FileTransferEntity, activeUid: String): String? = when (transfer.scopeType) {
        FileTransferScope.COURSE_RESOURCE -> contractConfig.buildCourseResourcePath(
            courseId = transfer.courseId,
            lessonId = transfer.targetEntityId,
            fileUuid = transfer.id,
            extension = transfer.fileExtension
        )
        FileTransferScope.ASSIGNMENT_ATTACHMENT -> contractConfig.buildAssignmentSubmissionPath(
            courseId = transfer.courseId,
            assignmentId = transfer.targetEntityId,
            studentId = activeUid,
            fileUuid = transfer.id,
            extension = transfer.fileExtension
        )
        else -> null
    }
}
