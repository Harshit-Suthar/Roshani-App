package com.example.learnhub.sync

import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.CoursePhase3Input
import com.example.learnhub.data.CourseRemoteDataSource
import com.example.learnhub.data.EnrollmentEntity
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.LessonProgressEntity
import com.example.learnhub.data.SupabaseCourse
import com.example.learnhub.data.phase3.AssignmentEntity
import com.example.learnhub.data.phase3.AssignmentSubmissionEntity
import com.example.learnhub.data.phase3.CourseSectionEntity
import com.example.learnhub.data.phase3.LessonEntity
import com.example.learnhub.data.phase3.LessonResourceEntity
import com.example.learnhub.data.phase3.LmsRemoteDataSource
import com.example.learnhub.data.phase3.QuizAttemptEntity
import com.example.learnhub.data.phase3.QuizEntity
import com.example.learnhub.data.phase3.QuizOptionEntity
import com.example.learnhub.data.phase3.QuizQuestionEntity
import com.example.learnhub.lms.SupabaseAnnouncementDto
import com.example.learnhub.lms.SupabaseAnnouncementWriteDto
import com.example.learnhub.lms.SupabaseAssignmentDto
import com.example.learnhub.lms.SupabaseAssignmentWriteDto
import com.example.learnhub.lms.SupabaseCourseSectionDto
import com.example.learnhub.lms.SupabaseCourseSectionWriteDto
import com.example.learnhub.lms.SupabaseLessonDto
import com.example.learnhub.lms.SupabaseLessonProgressDto
import com.example.learnhub.lms.SupabaseLessonResourceDto
import com.example.learnhub.lms.SupabaseLessonResourceWriteDto
import com.example.learnhub.lms.SupabaseLessonWriteDto
import com.example.learnhub.lms.SupabaseQuizDto
import com.example.learnhub.lms.SupabaseQuizOptionWriteDto
import com.example.learnhub.lms.SupabaseQuizQuestionWriteDto
import com.example.learnhub.lms.SupabaseQuizWriteDto
import com.example.learnhub.lms.SupabaseStudentQuizOptionDto
import com.example.learnhub.lms.SupabaseStudentQuizQuestionDto
import com.example.learnhub.lms.SupabaseSubmissionInsertDto
import com.example.learnhub.lms.SupabaseSubmissionUpdateDto
import com.example.learnhub.lms.SyncStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.util.UUID

interface SyncSessionProvider {
    fun currentUserId(): String?
    fun currentUserEmail(): String?
    fun isAuthenticated(): Boolean
}

interface SyncScheduler {
    fun scheduleImmediate()
    fun schedulePeriodic()
    fun cancelAll()
}

interface AccountScopeStore {
    fun lastActiveUserId(): String?
    fun setLastActiveUserId(userId: String?)
}

class InMemoryAccountScopeStore : AccountScopeStore {
    @Volatile
    private var lastUserId: String? = null

    override fun lastActiveUserId(): String? = lastUserId

    override fun setLastActiveUserId(userId: String?) {
        lastUserId = userId?.trim()?.takeIf { it.isNotEmpty() }
    }
}

data class SyncRunResult(
    val executed: Int = 0,
    val succeeded: Int = 0,
    val retried: Int = 0,
    val conflicted: Int = 0,
    val failedPermanent: Int = 0,
    val pausedForAuth: Boolean = false,
    val pausedForAccountMismatch: Boolean = false,
    val hasMoreReady: Boolean = false
)

data class CloudPullResult(
    val coursesSynced: Int = 0,
    val enrollmentsSynced: Int = 0,
    val progressSynced: Int = 0,
    val quizAttemptsSynced: Int = 0,
    val submissionsSynced: Int = 0,
    val announcementsSynced: Int = 0,
    val isComplete: Boolean = true,
    val errorMessage: String? = null
)

class SyncEngine(
    private val database: LearnHubDatabase,
    private val courseRemote: CourseRemoteDataSource,
    private val lmsRemote: LmsRemoteDataSource,
    private val sessionProvider: SyncSessionProvider,
    private val scheduler: SyncScheduler? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
    private val accountScopeStore: AccountScopeStore = InMemoryAccountScopeStore()
) : LmsSyncEnqueuer {
    private val mutex = Mutex()
    private val syncDao get() = database.syncOperationDao()

    fun observeSummaryForOwner(ownerUserId: String): Flow<SyncStateSummary> =
        syncDao.observeSummaryForOwner(ownerUserId).map { it ?: SyncStateSummary() }

    fun observeOperationsForOwner(ownerUserId: String): Flow<List<SyncOperationEntity>> =
        syncDao.observeAllForOwner(ownerUserId)

    suspend fun enqueueOperation(
        ownerUserId: String,
        ownerEmail: String,
        entityType: String,
        entityId: String,
        operationType: String,
        payloadJson: String,
        idempotencyKey: String = UUID.randomUUID().toString(),
        baseUpdatedAt: Long? = null,
        allowCoalesce: Boolean = true,
        triggerImmediateSync: Boolean = true
    ): SyncOperationEntity = withContext(Dispatchers.IO) {
        require(ownerUserId.isNotBlank()) { "Cannot enqueue sync operation without an authenticated ownerUserId." }
        val now = clockMs()
        val op = SyncOperationEntity(
            ownerUserId = ownerUserId.trim(),
            ownerEmail = ownerEmail.trim().lowercase(),
            entityType = entityType,
            entityId = entityId,
            operationType = operationType,
            payloadJson = payloadJson,
            idempotencyKey = idempotencyKey,
            status = SyncOpStatus.PENDING,
            retryCount = 0,
            nextAttemptAt = 0L,
            baseUpdatedAt = baseUpdatedAt,
            createdAt = now,
            updatedAt = now
        )
        val saved = syncDao.enqueueOrCoalesce(op, allowCoalesce = allowCoalesce)
        if (
            triggerImmediateSync &&
            saved.status in SyncOpStatus.ACTIONABLE &&
            sessionProvider.isAuthenticated() &&
            sessionProvider.currentUserId() == saved.ownerUserId
        ) {
            scheduler?.scheduleImmediate()
        }
        saved
    }

    override suspend fun enqueueCourseUpsert(
        ownerUserId: String,
        ownerEmail: String,
        course: CourseEntity,
        isCreate: Boolean,
        baseUpdatedAt: Long?
    ): SyncOperationEntity {
        val payload = CourseSyncPayload(
            id = course.id,
            title = course.title,
            instructor = course.instructor,
            description = course.description,
            duration = course.duration,
            category = course.category,
            status = course.status,
            thumbnailUrl = course.thumbnailUrl,
            instructorId = course.instructorId ?: ownerUserId,
            enrollmentType = course.enrollmentType,
            updatedAtMs = course.updatedAt
        )
        return enqueueOperation(
            ownerUserId = ownerUserId,
            ownerEmail = ownerEmail,
            entityType = SyncEntityType.COURSE,
            entityId = course.id,
            operationType = if (isCreate) SyncOpType.CREATE else SyncOpType.UPDATE,
            payloadJson = json.encodeToString(payload),
            idempotencyKey = "${SyncEntityType.COURSE}:${course.id}:${if (isCreate) "create" else UUID.randomUUID()}",
            baseUpdatedAt = if (isCreate) null else baseUpdatedAt,
            allowCoalesce = true
        )
    }

    override suspend fun enqueueCourseDelete(
        ownerUserId: String,
        ownerEmail: String,
        courseId: String
    ): SyncOperationEntity {
        return enqueueOperation(
            ownerUserId = ownerUserId,
            ownerEmail = ownerEmail,
            entityType = SyncEntityType.COURSE,
            entityId = courseId,
            operationType = SyncOpType.DELETE,
            payloadJson = buildJsonObject { put("id", courseId) }.toString(),
            idempotencyKey = "${SyncEntityType.COURSE}:$courseId:delete:${UUID.randomUUID()}",
            allowCoalesce = true
        )
    }

    override suspend fun enqueueSectionUpsert(
        ownerUserId: String,
        ownerEmail: String,
        section: CourseSectionEntity,
        isCreate: Boolean,
        baseUpdatedAt: Long?
    ): SyncOperationEntity {
        val payload = CourseSectionSyncPayload(
            id = section.id,
            courseId = section.courseId,
            title = section.title,
            description = section.description,
            sortOrder = section.sortOrder,
            isPublished = section.isPublished,
            updatedAtMs = section.updatedAt
        )
        return enqueueOperation(
            ownerUserId = ownerUserId,
            ownerEmail = ownerEmail,
            entityType = SyncEntityType.COURSE_SECTION,
            entityId = section.id,
            operationType = if (isCreate) SyncOpType.CREATE else SyncOpType.UPDATE,
            payloadJson = json.encodeToString(payload),
            baseUpdatedAt = if (isCreate) null else baseUpdatedAt,
            allowCoalesce = true
        )
    }

    override suspend fun enqueueSectionDelete(
        ownerUserId: String,
        ownerEmail: String,
        sectionId: String
    ): SyncOperationEntity = enqueueOperation(
        ownerUserId = ownerUserId,
        ownerEmail = ownerEmail,
        entityType = SyncEntityType.COURSE_SECTION,
        entityId = sectionId,
        operationType = SyncOpType.DELETE,
        payloadJson = buildJsonObject { put("id", sectionId) }.toString(),
        allowCoalesce = true
    )

    override suspend fun enqueueLessonUpsert(
        ownerUserId: String,
        ownerEmail: String,
        lesson: LessonEntity,
        isCreate: Boolean,
        baseUpdatedAt: Long?
    ): SyncOperationEntity {
        val payload = LessonSyncPayload(
            id = lesson.id,
            courseId = lesson.courseId,
            sectionId = lesson.sectionId,
            legacyLessonNumber = lesson.legacyLessonNumber,
            title = lesson.title,
            description = lesson.description,
            lessonType = lesson.lessonType,
            content = lesson.content,
            mediaUrl = lesson.mediaUrl,
            duration = lesson.duration,
            sortOrder = lesson.sortOrder,
            isPublished = lesson.isPublished,
            isPreview = lesson.isPreview,
            updatedAtMs = lesson.updatedAt
        )
        return enqueueOperation(
            ownerUserId = ownerUserId,
            ownerEmail = ownerEmail,
            entityType = SyncEntityType.LESSON,
            entityId = lesson.id,
            operationType = if (isCreate) SyncOpType.CREATE else SyncOpType.UPDATE,
            payloadJson = json.encodeToString(payload),
            baseUpdatedAt = if (isCreate) null else baseUpdatedAt,
            allowCoalesce = true
        )
    }

    override suspend fun enqueueLessonDelete(
        ownerUserId: String,
        ownerEmail: String,
        lessonId: String
    ): SyncOperationEntity = enqueueOperation(
        ownerUserId = ownerUserId,
        ownerEmail = ownerEmail,
        entityType = SyncEntityType.LESSON,
        entityId = lessonId,
        operationType = SyncOpType.DELETE,
        payloadJson = buildJsonObject { put("id", lessonId) }.toString(),
        allowCoalesce = true
    )

    override suspend fun enqueueResourceUpsert(
        ownerUserId: String,
        ownerEmail: String,
        resource: LessonResourceSyncPayload
    ): SyncOperationEntity = enqueueOperation(
        ownerUserId = ownerUserId,
        ownerEmail = ownerEmail,
        entityType = SyncEntityType.LESSON_RESOURCE,
        entityId = resource.id,
        operationType = SyncOpType.CREATE,
        payloadJson = json.encodeToString(resource),
        allowCoalesce = true
    )

    override suspend fun enqueueResourceDelete(
        ownerUserId: String,
        ownerEmail: String,
        resourceId: String
    ): SyncOperationEntity = enqueueOperation(
        ownerUserId = ownerUserId,
        ownerEmail = ownerEmail,
        entityType = SyncEntityType.LESSON_RESOURCE,
        entityId = resourceId,
        operationType = SyncOpType.DELETE,
        payloadJson = buildJsonObject { put("id", resourceId) }.toString(),
        allowCoalesce = true
    )

    override suspend fun enqueueEnrollmentAction(
        ownerUserId: String,
        ownerEmail: String,
        payload: EnrollmentSyncPayload
    ): SyncOperationEntity {
        val opType = when (payload.action) {
            "REQUEST" -> SyncOpType.RPC_ENROLL
            else -> SyncOpType.UPDATE
        }
        val keyEntity = if (payload.targetUserId != null) "${payload.courseId}:${payload.targetUserId}" else payload.courseId
        return enqueueOperation(
            ownerUserId = ownerUserId,
            ownerEmail = ownerEmail,
            entityType = SyncEntityType.ENROLLMENT,
            entityId = keyEntity,
            operationType = opType,
            payloadJson = json.encodeToString(payload),
            allowCoalesce = payload.action != "REQUEST"
        )
    }

    override suspend fun enqueueLessonProgress(
        ownerUserId: String,
        ownerEmail: String,
        payload: LessonProgressSyncPayload
    ): SyncOperationEntity = enqueueOperation(
        ownerUserId = ownerUserId,
        ownerEmail = ownerEmail,
        entityType = SyncEntityType.LESSON_PROGRESS,
        entityId = "${payload.courseId}:${payload.lessonUuid}",
        operationType = SyncOpType.UPDATE,
        payloadJson = json.encodeToString(payload),
        allowCoalesce = true
    )

    override suspend fun enqueueQuizUpsert(
        ownerUserId: String,
        ownerEmail: String,
        quiz: QuizEntity,
        isCreate: Boolean,
        baseUpdatedAt: Long?
    ): SyncOperationEntity {
        val payload = QuizSyncPayload(
            id = quiz.id,
            courseId = quiz.courseId,
            lessonId = quiz.lessonId,
            title = quiz.title,
            instructions = quiz.instructions,
            passingPercentage = quiz.passingPercentage,
            maxAttempts = quiz.maxAttempts,
            isPublished = quiz.isPublished,
            availableFromMs = quiz.availableFrom,
            availableUntilMs = quiz.availableUntil,
            updatedAtMs = quiz.updatedAt
        )
        return enqueueOperation(
            ownerUserId = ownerUserId,
            ownerEmail = ownerEmail,
            entityType = SyncEntityType.QUIZ,
            entityId = quiz.id,
            operationType = if (isCreate) SyncOpType.CREATE else SyncOpType.UPDATE,
            payloadJson = json.encodeToString(payload),
            baseUpdatedAt = if (isCreate) null else baseUpdatedAt,
            allowCoalesce = true
        )
    }

    override suspend fun enqueueQuizQuestionUpsert(
        ownerUserId: String,
        ownerEmail: String,
        payload: QuizQuestionSyncPayload
    ): SyncOperationEntity = enqueueOperation(
        ownerUserId = ownerUserId,
        ownerEmail = ownerEmail,
        entityType = SyncEntityType.QUIZ_QUESTION,
        entityId = payload.id,
        operationType = SyncOpType.UPDATE,
        payloadJson = json.encodeToString(payload),
        allowCoalesce = true
    )

    override suspend fun enqueueQuizQuestionDelete(
        ownerUserId: String,
        ownerEmail: String,
        questionId: String
    ): SyncOperationEntity = enqueueOperation(
        ownerUserId = ownerUserId,
        ownerEmail = ownerEmail,
        entityType = SyncEntityType.QUIZ_QUESTION,
        entityId = questionId,
        operationType = SyncOpType.DELETE,
        payloadJson = buildJsonObject { put("id", questionId) }.toString(),
        allowCoalesce = true
    )

    override suspend fun enqueueQuizAttemptSubmit(
        ownerUserId: String,
        ownerEmail: String,
        payload: QuizAttemptSubmitPayload
    ): SyncOperationEntity = enqueueOperation(
        ownerUserId = ownerUserId,
        ownerEmail = ownerEmail,
        entityType = SyncEntityType.QUIZ_ATTEMPT,
        entityId = payload.localAttemptId,
        operationType = SyncOpType.RPC_SUBMIT_QUIZ,
        payloadJson = json.encodeToString(payload),
        idempotencyKey = "quiz_attempt:${payload.clientRequestId}",
        allowCoalesce = false
    )

    override suspend fun enqueueAssignmentUpsert(
        ownerUserId: String,
        ownerEmail: String,
        assignment: AssignmentEntity,
        isCreate: Boolean,
        baseUpdatedAt: Long?
    ): SyncOperationEntity {
        val payload = AssignmentSyncPayload(
            id = assignment.id,
            courseId = assignment.courseId,
            lessonId = assignment.lessonId,
            title = assignment.title,
            description = assignment.description,
            dueAtMs = assignment.dueAt,
            maxScore = assignment.maxScore,
            isPublished = assignment.isPublished,
            updatedAtMs = assignment.updatedAt
        )
        return enqueueOperation(
            ownerUserId = ownerUserId,
            ownerEmail = ownerEmail,
            entityType = SyncEntityType.ASSIGNMENT,
            entityId = assignment.id,
            operationType = if (isCreate) SyncOpType.CREATE else SyncOpType.UPDATE,
            payloadJson = json.encodeToString(payload),
            baseUpdatedAt = if (isCreate) null else baseUpdatedAt,
            allowCoalesce = true
        )
    }

    override suspend fun enqueueAssignmentSubmission(
        ownerUserId: String,
        ownerEmail: String,
        payload: AssignmentSubmissionSyncPayload,
        isCreate: Boolean
    ): SyncOperationEntity = enqueueOperation(
        ownerUserId = ownerUserId,
        ownerEmail = ownerEmail,
        entityType = SyncEntityType.ASSIGNMENT_SUBMISSION,
        entityId = payload.localSubmissionId,
        operationType = if (isCreate) SyncOpType.CREATE else SyncOpType.UPDATE,
        payloadJson = json.encodeToString(payload),
        idempotencyKey = if (isCreate) {
            "submission:${payload.clientRequestId}"
        } else {
            "submission_update:${payload.localSubmissionId}:${UUID.randomUUID()}"
        },
        allowCoalesce = true
    )

    override suspend fun enqueueGradeSubmission(
        ownerUserId: String,
        ownerEmail: String,
        payload: GradeSubmissionSyncPayload
    ): SyncOperationEntity = enqueueOperation(
        ownerUserId = ownerUserId,
        ownerEmail = ownerEmail,
        entityType = SyncEntityType.ASSIGNMENT_SUBMISSION,
        entityId = payload.submissionId,
        operationType = SyncOpType.RPC_GRADE_SUBMISSION,
        payloadJson = json.encodeToString(payload),
        idempotencyKey = "grade:${payload.submissionId}:${UUID.randomUUID()}",
        allowCoalesce = false
    )

    override suspend fun enqueueAnnouncementUpsert(
        ownerUserId: String,
        ownerEmail: String,
        payload: AnnouncementSyncPayload,
        isCreate: Boolean,
        baseUpdatedAt: Long?
    ): SyncOperationEntity = enqueueOperation(
        ownerUserId = ownerUserId,
        ownerEmail = ownerEmail,
        entityType = SyncEntityType.ANNOUNCEMENT,
        entityId = payload.remoteId,
        operationType = if (isCreate) SyncOpType.CREATE else SyncOpType.UPDATE,
        payloadJson = json.encodeToString(payload),
        baseUpdatedAt = if (isCreate) null else baseUpdatedAt,
        allowCoalesce = true
    )

    override suspend fun enqueueAnnouncementDelete(
        ownerUserId: String,
        ownerEmail: String,
        remoteId: String
    ): SyncOperationEntity = enqueueOperation(
        ownerUserId = ownerUserId,
        ownerEmail = ownerEmail,
        entityType = SyncEntityType.ANNOUNCEMENT,
        entityId = remoteId,
        operationType = SyncOpType.DELETE,
        payloadJson = buildJsonObject { put("remoteId", remoteId) }.toString(),
        allowCoalesce = true
    )

    /** Called after login / session restore. Re-schedules background sync strictly for active user. */
    suspend fun onUserSignedIn(userId: String) = withContext(Dispatchers.IO) {
        val cleanUid = userId.trim()
        if (cleanUid.isEmpty()) return@withContext
        val previousUid = accountScopeStore.lastActiveUserId()?.trim()?.takeIf { it.isNotEmpty() }
        if (previousUid != null && previousUid != cleanUid) {
            // Switching accounts without an explicit logout must still wipe account-agnostic caches
            // and synced announcements while preserving each user's isolated sync_operations queue.
            clearAccountScopedCachesOnSignOut()
        }
        accountScopeStore.setLastActiveUserId(cleanUid)
        syncDao.recoverStuckProcessing(cleanUid, clockMs())
        scheduler?.schedulePeriodic()
        if (syncDao.countRunnableForOwner(cleanUid) > 0) {
            scheduler?.scheduleImmediate()
        }
    }

    /**
     * Called on sign-out. Cancels pending WorkManager work immediately while preserving
     * the signed-out user's queued operations intact & isolated under their ownerUserId.
     */
    fun onUserSignedOut() {
        scheduler?.cancelAll()
    }

    /**
     * Clears server-only caches and synced announcement rows that are not scoped by userEmail
     * to prevent cross-account cache leakage on logout, while preserving queued sync operations
     * and any unsynced local records.
     */
    suspend fun clearAccountScopedCachesOnSignOut() = withContext(Dispatchers.IO) {
        database.phase4CacheDao().clearAllCaches()
        database.announcementDao().deleteSyncedAnnouncements()
    }

    suspend fun processPendingOperations(
        expectedOwnerUserId: String? = sessionProvider.currentUserId(),
        batchSize: Int = DEFAULT_BATCH_SIZE
    ): SyncRunResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!sessionProvider.isAuthenticated()) {
                return@withContext SyncRunResult(pausedForAuth = true)
            }
            val activeUid = sessionProvider.currentUserId()?.trim().orEmpty()
            if (activeUid.isEmpty()) {
                return@withContext SyncRunResult(pausedForAuth = true)
            }
            if (!expectedOwnerUserId.isNullOrBlank() && expectedOwnerUserId.trim() != activeUid) {
                return@withContext SyncRunResult(pausedForAccountMismatch = true)
            }

            val now = clockMs()
            syncDao.recoverStuckProcessing(activeUid, now)
            // Prune synced tombstones older than 7 days
            syncDao.pruneOldSynced(activeUid, now - SYNCED_RETENTION_MS)

            val readyOps = syncDao.getReadyOperationsForOwner(activeUid, now, batchSize)
            if (readyOps.isEmpty()) {
                return@withContext SyncRunResult()
            }

            var executed = 0
            var succeeded = 0
            var retried = 0
            var conflicted = 0
            var failedPermanent = 0

            for (op in readyOps) {
                // CRITICAL: Re-verify active session UUID before EVERY single operation
                val currentUid = sessionProvider.currentUserId()?.trim()
                if (!sessionProvider.isAuthenticated() || currentUid.isNullOrEmpty()) {
                    return@withContext SyncRunResult(
                        executed = executed,
                        succeeded = succeeded,
                        retried = retried,
                        conflicted = conflicted,
                        failedPermanent = failedPermanent,
                        pausedForAuth = true,
                        hasMoreReady = true
                    )
                }
                if (currentUid != op.ownerUserId) {
                    return@withContext SyncRunResult(
                        executed = executed,
                        succeeded = succeeded,
                        retried = retried,
                        conflicted = conflicted,
                        failedPermanent = failedPermanent,
                        pausedForAccountMismatch = true
                    )
                }

                val claimNow = clockMs()
                if (syncDao.claimOperation(op.id, activeUid, claimNow) == 0) {
                    continue
                }
                executed++

                try {
                    when (val outcome = executeSingleOperation(op, activeUid)) {
                        is ExecutionOutcome.Synced -> {
                            syncDao.markSynced(op.id, activeUid, clockMs())
                            succeeded++
                        }
                        is ExecutionOutcome.Conflict -> {
                            syncDao.markConflict(
                                id = op.id,
                                ownerUserId = activeUid,
                                errorMessage = SyncPayloadSanitizer.sanitizeErrorMessage(outcome.reason),
                                serverSnapshotJson = outcome.serverSnapshotJson,
                                now = clockMs()
                            )
                            markEntitySyncFailed(op, SyncStatus.SYNC_FAILED)
                            conflicted++
                        }
                    }
                } catch (ce: CancellationException) {
                    // Revert to PENDING so worker restart picks it up cleanly
                    syncDao.markRetryScheduled(
                        id = op.id,
                        ownerUserId = activeUid,
                        retryCount = op.retryCount,
                        nextAttemptAt = 0L,
                        errorCategory = SyncErrorCategory.TRANSIENT_NETWORK,
                        errorMessage = "Sync cancelled; will resume.",
                        now = clockMs()
                    )
                    throw ce
                } catch (t: Throwable) {
                    val decision = RetryClassifier.classify(t)
                    val attemptNum = op.retryCount + 1
                    val attemptNow = clockMs()

                    // Special idempotency case: duplicate key (23505) on submission create means server already stored it!
                    if (
                        decision.category == SyncErrorCategory.DUPLICATE &&
                        op.entityType == SyncEntityType.ASSIGNMENT_SUBMISSION &&
                        op.operationType == SyncOpType.CREATE
                    ) {
                        syncDao.markSynced(op.id, activeUid, attemptNow)
                        markEntitySyncFailed(op, SyncStatus.SYNCED)
                        succeeded++
                    } else if (decision.isRetryable && attemptNum <= op.maxRetries) {
                        val nextAt = BackoffCalculator.nextAttemptTimestampMs(attemptNow, attemptNum)
                        syncDao.markRetryScheduled(
                            id = op.id,
                            ownerUserId = activeUid,
                            retryCount = attemptNum,
                            nextAttemptAt = nextAt,
                            errorCategory = decision.category,
                            errorMessage = decision.sanitizedMessage,
                            now = attemptNow
                        )
                        retried++
                    } else {
                        val finalCategory = if (decision.isRetryable) {
                            SyncErrorCategory.TRANSIENT_NETWORK
                        } else {
                            decision.category
                        }
                        syncDao.markFailedPermanent(
                            id = op.id,
                            ownerUserId = activeUid,
                            retryCount = attemptNum,
                            errorCategory = finalCategory,
                            errorMessage = decision.sanitizedMessage,
                            now = attemptNow
                        )
                        markEntitySyncFailed(op, SyncStatus.SYNC_FAILED)
                        failedPermanent++
                    }
                }
            }

            val hasMore = syncDao.getReadyOperationsForOwner(activeUid, clockMs(), 1).isNotEmpty()
            SyncRunResult(
                executed = executed,
                succeeded = succeeded,
                retried = retried,
                conflicted = conflicted,
                failedPermanent = failedPermanent,
                hasMoreReady = hasMore
            )
        }
    }

    private sealed interface ExecutionOutcome {
        data object Synced : ExecutionOutcome
        data class Conflict(val reason: String, val serverSnapshotJson: String?) : ExecutionOutcome
    }

    private suspend fun executeSingleOperation(
        op: SyncOperationEntity,
        activeUid: String
    ): ExecutionOutcome {
        return when (op.entityType) {
            SyncEntityType.COURSE -> executeCourseOp(op)
            SyncEntityType.COURSE_SECTION -> executeSectionOp(op)
            SyncEntityType.LESSON -> executeLessonOp(op)
            SyncEntityType.LESSON_RESOURCE -> executeResourceOp(op)
            SyncEntityType.ENROLLMENT -> executeEnrollmentOp(op, activeUid)
            SyncEntityType.LESSON_PROGRESS -> executeLessonProgressOp(op, activeUid)
            SyncEntityType.QUIZ -> executeQuizOp(op, activeUid)
            SyncEntityType.QUIZ_QUESTION -> executeQuizQuestionOp(op)
            SyncEntityType.QUIZ_ATTEMPT -> executeQuizAttemptOp(op, activeUid)
            SyncEntityType.ASSIGNMENT -> executeAssignmentOp(op, activeUid)
            SyncEntityType.ASSIGNMENT_SUBMISSION -> executeSubmissionOp(op, activeUid)
            SyncEntityType.ANNOUNCEMENT -> executeAnnouncementOp(op, activeUid)
            else -> throw IllegalArgumentException("Unsupported sync entityType: ${op.entityType}")
        }
    }

    private suspend fun executeCourseOp(op: SyncOperationEntity): ExecutionOutcome {
        if (op.operationType == SyncOpType.DELETE) {
            courseRemote.deleteCourse(op.entityId)
            return ExecutionOutcome.Synced
        }
        val payload = json.decodeFromString<CourseSyncPayload>(op.payloadJson)
        val input = CoursePhase3Input(
            title = payload.title,
            instructor = payload.instructor,
            description = payload.description,
            duration = payload.duration,
            category = payload.category,
            status = payload.status,
            thumbnailUrl = payload.thumbnailUrl,
            instructorId = payload.instructorId,
            enrollmentType = payload.enrollmentType
        )
        if (op.operationType == SyncOpType.UPDATE) {
            val remote = courseRemote.getCourseById(payload.id)
            if (remote != null) {
                val remoteMs = ConflictResolver.parseIsoToEpochMs(remote.updatedAt)
                when (
                    val check = ConflictResolver.checkOptimisticTimestamp(
                        baseLocalUpdatedAtMs = op.baseUpdatedAt,
                        remoteUpdatedAtMs = remoteMs,
                        remoteSnapshot = remote,
                        entityLabel = "Course '${remote.title}'"
                    )
                ) {
                    is ConflictOutcome.UnresolvedConflict ->
                        return ExecutionOutcome.Conflict(
                            reason = check.reason,
                            serverSnapshotJson = json.encodeToString(remote)
                        )
                    else -> Unit
                }
            }
            val updated = courseRemote.updateCoursePhase3(payload.id, input)
                ?: courseRemote.upsertCoursePhase3(payload.id, input)
            database.courseDao().upsertCloudCourses(listOf(updated.toCourseEntity()))
        } else {
            val created = courseRemote.upsertCoursePhase3(payload.id, input)
            database.courseDao().upsertCloudCourses(listOf(created.toCourseEntity()))
        }
        return ExecutionOutcome.Synced
    }

    private suspend fun executeSectionOp(op: SyncOperationEntity): ExecutionOutcome {
        if (op.operationType == SyncOpType.DELETE) {
            lmsRemote.deleteSection(op.entityId)
            return ExecutionOutcome.Synced
        }
        val payload = json.decodeFromString<CourseSectionSyncPayload>(op.payloadJson)
        if (op.operationType == SyncOpType.UPDATE) {
            val remote = lmsRemote.fetchSectionById(payload.id)
            if (remote != null) {
                val remoteMs = ConflictResolver.parseIsoToEpochMs(remote.updatedAt)
                val check = ConflictResolver.checkOptimisticTimestamp(
                    op.baseUpdatedAt, remoteMs, remote, "Section '${remote.title}'"
                )
                if (check is ConflictOutcome.UnresolvedConflict) {
                    return ExecutionOutcome.Conflict(check.reason, json.encodeToString(remote))
                }
            }
        }
        val saved = lmsRemote.upsertSection(
            SupabaseCourseSectionWriteDto(
                id = payload.id,
                courseId = payload.courseId,
                title = payload.title,
                description = payload.description,
                sortOrder = payload.sortOrder,
                isPublished = payload.isPublished
            )
        )
        database.courseSectionDao().upsertSection(saved.toEntity(SyncStatus.SYNCED))
        return ExecutionOutcome.Synced
    }

    private suspend fun executeLessonOp(op: SyncOperationEntity): ExecutionOutcome {
        if (op.operationType == SyncOpType.DELETE) {
            lmsRemote.deleteLesson(op.entityId)
            return ExecutionOutcome.Synced
        }
        val payload = json.decodeFromString<LessonSyncPayload>(op.payloadJson)
        if (op.operationType == SyncOpType.UPDATE) {
            val remote = lmsRemote.fetchLessonById(payload.id)
            if (remote != null) {
                val remoteMs = ConflictResolver.parseIsoToEpochMs(remote.updatedAt)
                val check = ConflictResolver.checkOptimisticTimestamp(
                    op.baseUpdatedAt, remoteMs, remote, "Lesson '${remote.title}'"
                )
                if (check is ConflictOutcome.UnresolvedConflict) {
                    return ExecutionOutcome.Conflict(check.reason, json.encodeToString(remote))
                }
            }
        }
        val saved = lmsRemote.upsertLesson(
            SupabaseLessonWriteDto(
                id = payload.id,
                courseId = payload.courseId,
                sectionId = payload.sectionId,
                legacyLessonNumber = payload.legacyLessonNumber,
                title = payload.title,
                description = payload.description,
                lessonType = payload.lessonType,
                content = payload.content,
                mediaUrl = payload.mediaUrl,
                duration = payload.duration,
                sortOrder = payload.sortOrder,
                isPublished = payload.isPublished,
                isPreview = payload.isPreview
            )
        )
        database.lessonDao().upsertLesson(saved.toEntity(SyncStatus.SYNCED))
        return ExecutionOutcome.Synced
    }

    private suspend fun executeResourceOp(op: SyncOperationEntity): ExecutionOutcome {
        if (op.operationType == SyncOpType.DELETE) {
            lmsRemote.deleteResource(op.entityId)
            return ExecutionOutcome.Synced
        }
        val payload = json.decodeFromString<LessonResourceSyncPayload>(op.payloadJson)
        lmsRemote.upsertResource(
            SupabaseLessonResourceWriteDto(
                id = payload.id,
                lessonId = payload.lessonId,
                courseId = payload.courseId,
                title = payload.title,
                resourceType = payload.resourceType,
                url = payload.url,
                mimeType = payload.mimeType,
                storageBucket = payload.storageBucket,
                storagePath = payload.storagePath,
                fileName = payload.fileName,
                fileSizeBytes = payload.fileSizeBytes,
                sortOrder = payload.sortOrder
            )
        )
        database.lessonResourceDao().updateSyncStatus(payload.id, SyncStatus.SYNCED)
        return ExecutionOutcome.Synced
    }

    private suspend fun executeEnrollmentOp(op: SyncOperationEntity, activeUid: String): ExecutionOutcome {
        val payload = json.decodeFromString<EnrollmentSyncPayload>(op.payloadJson)
        val targetEmail = payload.targetUserEmail.ifBlank { op.ownerEmail }
        when (payload.action) {
            "REQUEST" -> {
                val res = lmsRemote.enrollInCourse(payload.courseId)
                database.enrollmentDao().updateEnrollmentStatus(
                    userEmail = targetEmail,
                    courseId = payload.courseId,
                    status = res.enrollmentStatus,
                    updatedAt = clockMs(),
                    syncStatus = SyncStatus.SYNCED
                )
            }
            "CANCEL" -> {
                val updated = lmsRemote.cancelOwnEnrollment(activeUid, payload.courseId)
                if (updated != null) {
                    database.enrollmentDao().updateEnrollmentStatus(
                        userEmail = targetEmail,
                        courseId = payload.courseId,
                        status = updated.status,
                        updatedAt = clockMs(),
                        syncStatus = SyncStatus.SYNCED
                    )
                }
            }
            "STAFF_STATUS" -> {
                val targetUid = payload.targetUserId
                    ?: throw IllegalArgumentException("Staff enrollment update requires targetUserId.")
                val newStatus = payload.newStatus
                    ?: throw IllegalArgumentException("Staff enrollment update requires newStatus.")
                val updated = lmsRemote.updateEnrollmentStatusAsStaff(targetUid, payload.courseId, newStatus)
                if (updated != null) {
                    database.enrollmentDao().updateEnrollmentStatus(
                        userEmail = targetEmail,
                        courseId = payload.courseId,
                        status = updated.status,
                        updatedAt = clockMs(),
                        syncStatus = SyncStatus.SYNCED
                    )
                }
            }
            else -> throw IllegalArgumentException("Unknown enrollment action: ${payload.action}")
        }
        return ExecutionOutcome.Synced
    }

    private suspend fun executeLessonProgressOp(op: SyncOperationEntity, activeUid: String): ExecutionOutcome {
        val payload = json.decodeFromString<LessonProgressSyncPayload>(op.payloadJson)
        val dto = SupabaseLessonProgressDto(
            userId = activeUid,
            courseId = payload.courseId,
            lessonId = payload.lessonUuid,
            completed = payload.completed,
            completedAt = payload.completedAtMs?.let { Instant.ofEpochMilli(it).toString() },
            lastAccessedAt = Instant.ofEpochMilli(payload.lastAccessedAtMs).toString()
        )
        lmsRemote.upsertLessonProgress(dto)
        database.lessonProgressDao().updateSyncStatusByLessonUuid(
            userEmail = op.ownerEmail,
            courseId = payload.courseId,
            lessonUuid = payload.lessonUuid,
            syncStatus = SyncStatus.SYNCED
        )
        return ExecutionOutcome.Synced
    }

    private suspend fun executeQuizOp(op: SyncOperationEntity, activeUid: String): ExecutionOutcome {
        if (op.operationType == SyncOpType.DELETE) {
            lmsRemote.deleteQuiz(op.entityId)
            return ExecutionOutcome.Synced
        }
        val payload = json.decodeFromString<QuizSyncPayload>(op.payloadJson)
        if (op.operationType == SyncOpType.UPDATE) {
            val remote = lmsRemote.fetchQuizById(payload.id)
            if (remote != null) {
                val remoteMs = ConflictResolver.parseIsoToEpochMs(remote.updatedAt)
                val check = ConflictResolver.checkOptimisticTimestamp(
                    op.baseUpdatedAt, remoteMs, remote, "Quiz '${remote.title}'"
                )
                if (check is ConflictOutcome.UnresolvedConflict) {
                    return ExecutionOutcome.Conflict(check.reason, json.encodeToString(remote))
                }
            }
        }
        val saved = lmsRemote.upsertQuiz(
            SupabaseQuizWriteDto(
                id = payload.id,
                courseId = payload.courseId,
                lessonId = payload.lessonId,
                title = payload.title,
                instructions = payload.instructions,
                passingPercentage = payload.passingPercentage,
                maxAttempts = payload.maxAttempts,
                isPublished = payload.isPublished,
                availableFrom = payload.availableFromMs?.let { Instant.ofEpochMilli(it).toString() },
                availableUntil = payload.availableUntilMs?.let { Instant.ofEpochMilli(it).toString() },
                createdBy = activeUid
            )
        )
        database.quizDao().upsertQuiz(saved.toEntity(SyncStatus.SYNCED))
        return ExecutionOutcome.Synced
    }

    private suspend fun executeQuizQuestionOp(op: SyncOperationEntity): ExecutionOutcome {
        if (op.operationType == SyncOpType.DELETE) {
            lmsRemote.deleteQuizQuestion(op.entityId)
            return ExecutionOutcome.Synced
        }
        val payload = json.decodeFromString<QuizQuestionSyncPayload>(op.payloadJson)
        lmsRemote.upsertQuizQuestion(
            SupabaseQuizQuestionWriteDto(
                id = payload.id,
                quizId = payload.quizId,
                courseId = payload.courseId,
                questionText = payload.questionText,
                questionType = payload.questionType,
                explanation = payload.explanation,
                points = payload.points,
                sortOrder = payload.sortOrder
            )
        )
        val replaced = lmsRemote.replaceQuizOptions(
            questionId = payload.id,
            quizId = payload.quizId,
            courseId = payload.courseId,
            options = payload.options.map {
                SupabaseQuizOptionWriteDto(
                    id = it.id,
                    questionId = it.questionId,
                    courseId = it.courseId,
                    optionText = it.optionText,
                    isCorrect = it.isCorrect,
                    sortOrder = it.sortOrder
                )
            }
        )
        if (!replaced) {
            throw IllegalStateException("Atomic replace_quiz_options returned false for question ${payload.id}.")
        }
        database.quizDao().updateQuestionSyncStatus(payload.id, SyncStatus.SYNCED)
        return ExecutionOutcome.Synced
    }

    private suspend fun executeQuizAttemptOp(op: SyncOperationEntity, activeUid: String): ExecutionOutcome {
        val payload = json.decodeFromString<QuizAttemptSubmitPayload>(op.payloadJson)
        val rpc = lmsRemote.submitQuizAttemptIdempotent(
            quizId = payload.quizId,
            answers = payload.answersByQuestionId,
            clientRequestId = payload.clientRequestId
        )
        val submittedAtMs = ConflictResolver.parseIsoToEpochMs(rpc.submittedAt) ?: clockMs()
        database.quizDao().upsertAttempt(
            QuizAttemptEntity(
                id = rpc.attemptId,
                quizId = payload.quizId,
                courseId = payload.courseId,
                userEmail = op.ownerEmail,
                userId = activeUid,
                status = "submitted",
                totalQuestions = rpc.totalQuestions,
                correctAnswers = rpc.correctAnswers,
                incorrectAnswers = rpc.incorrectAnswers,
                unanswered = rpc.unanswered,
                scorePoints = rpc.scorePoints,
                maxPoints = rpc.maxPoints,
                percentage = rpc.percentage,
                passed = rpc.passed,
                startedAt = submittedAtMs,
                submittedAt = submittedAtMs,
                syncStatus = SyncStatus.SYNCED
            )
        )
        return ExecutionOutcome.Synced
    }

    private suspend fun executeAssignmentOp(op: SyncOperationEntity, activeUid: String): ExecutionOutcome {
        if (op.operationType == SyncOpType.DELETE) {
            lmsRemote.deleteAssignment(op.entityId)
            return ExecutionOutcome.Synced
        }
        val payload = json.decodeFromString<AssignmentSyncPayload>(op.payloadJson)
        if (op.operationType == SyncOpType.UPDATE) {
            val remote = lmsRemote.fetchAssignmentById(payload.id)
            if (remote != null) {
                val remoteMs = ConflictResolver.parseIsoToEpochMs(remote.updatedAt)
                val check = ConflictResolver.checkOptimisticTimestamp(
                    op.baseUpdatedAt, remoteMs, remote, "Assignment '${remote.title}'"
                )
                if (check is ConflictOutcome.UnresolvedConflict) {
                    return ExecutionOutcome.Conflict(check.reason, json.encodeToString(remote))
                }
            }
        }
        val saved = lmsRemote.upsertAssignment(
            SupabaseAssignmentWriteDto(
                id = payload.id,
                courseId = payload.courseId,
                lessonId = payload.lessonId,
                title = payload.title,
                description = payload.description,
                dueAt = payload.dueAtMs?.let { Instant.ofEpochMilli(it).toString() },
                maxScore = payload.maxScore,
                isPublished = payload.isPublished,
                createdBy = activeUid
            )
        )
        database.assignmentDao().upsertAssignment(saved.toEntity(SyncStatus.SYNCED))
        return ExecutionOutcome.Synced
    }

    private suspend fun executeSubmissionOp(op: SyncOperationEntity, activeUid: String): ExecutionOutcome {
        when (op.operationType) {
            SyncOpType.RPC_GRADE_SUBMISSION -> {
                val payload = json.decodeFromString<GradeSubmissionSyncPayload>(op.payloadJson)
                lmsRemote.gradeSubmission(
                    submissionId = payload.submissionId,
                    score = payload.score,
                    feedback = payload.feedback,
                    status = payload.status
                )
                database.assignmentDao().gradeSubmission(
                    submissionId = payload.submissionId,
                    score = payload.score,
                    feedback = payload.feedback,
                    status = payload.status,
                    gradedByUserId = activeUid,
                    gradedAt = clockMs(),
                    syncStatus = SyncStatus.SYNCED
                )
            }
            SyncOpType.UPDATE -> {
                val payload = json.decodeFromString<AssignmentSubmissionSyncPayload>(op.payloadJson)
                lmsRemote.updateSubmission(
                    submissionId = payload.localSubmissionId,
                    dto = SupabaseSubmissionUpdateDto(
                        submissionText = payload.submissionText,
                        attachmentUrl = payload.attachmentUrl,
                        attachmentName = payload.attachmentName,
                        attachmentBucket = payload.attachmentBucket,
                        attachmentPath = payload.attachmentPath,
                        attachmentMimeType = payload.attachmentMimeType,
                        attachmentSizeBytes = payload.attachmentSizeBytes,
                        status = payload.status
                    )
                )
                if (op.ownerEmail.isNotBlank()) {
                    database.assignmentDao().updateSubmissionSyncStatus(
                        submissionId = payload.localSubmissionId,
                        userEmail = op.ownerEmail,
                        syncStatus = SyncStatus.SYNCED
                    )
                }
            }
            else -> {
                val payload = json.decodeFromString<AssignmentSubmissionSyncPayload>(op.payloadJson)
                val saved = lmsRemote.insertSubmission(
                    SupabaseSubmissionInsertDto(
                        assignmentId = payload.assignmentId,
                        courseId = payload.courseId,
                        userId = activeUid,
                        submissionText = payload.submissionText,
                        attachmentUrl = payload.attachmentUrl,
                        attachmentName = payload.attachmentName,
                        attachmentBucket = payload.attachmentBucket,
                        attachmentPath = payload.attachmentPath,
                        attachmentMimeType = payload.attachmentMimeType,
                        attachmentSizeBytes = payload.attachmentSizeBytes,
                        status = payload.status,
                        clientRequestId = payload.clientRequestId
                    )
                )
                // Atomically replace provisional local submission ID with server-assigned ID
                val submittedMs = ConflictResolver.parseIsoToEpochMs(saved.submittedAt) ?: clockMs()
                database.assignmentDao().replaceLocalSubmissionWithServer(
                    localSubmissionId = payload.localSubmissionId,
                    serverSubmission = AssignmentSubmissionEntity(
                        id = saved.id,
                        assignmentId = saved.assignmentId,
                        courseId = saved.courseId,
                        userEmail = op.ownerEmail,
                        userId = activeUid,
                        submissionText = saved.submissionText,
                        attachmentUrl = saved.attachmentUrl,
                        attachmentName = saved.attachmentName,
                        status = saved.status,
                        score = saved.score,
                        feedback = saved.feedback,
                        gradedByUserId = saved.gradedBy,
                        submittedAt = submittedMs,
                        gradedAt = ConflictResolver.parseIsoToEpochMs(saved.gradedAt),
                        updatedAt = clockMs(),
                        syncStatus = SyncStatus.SYNCED
                    )
                )
            }
        }
        return ExecutionOutcome.Synced
    }

    private suspend fun executeAnnouncementOp(op: SyncOperationEntity, activeUid: String): ExecutionOutcome {
        if (op.operationType == SyncOpType.DELETE) {
            lmsRemote.deleteAnnouncement(op.entityId)
            return ExecutionOutcome.Synced
        }
        val payload = json.decodeFromString<AnnouncementSyncPayload>(op.payloadJson)
        if (op.operationType == SyncOpType.UPDATE) {
            val remote = lmsRemote.fetchAnnouncementById(payload.remoteId)
            if (remote != null) {
                val remoteMs = ConflictResolver.parseIsoToEpochMs(remote.updatedAt)
                val check = ConflictResolver.checkOptimisticTimestamp(
                    op.baseUpdatedAt, remoteMs, remote, "Announcement '${remote.title}'"
                )
                if (check is ConflictOutcome.UnresolvedConflict) {
                    return ExecutionOutcome.Conflict(check.reason, json.encodeToString(remote))
                }
            }
        }
        val saved = lmsRemote.upsertAnnouncement(
            SupabaseAnnouncementWriteDto(
                id = payload.remoteId,
                courseId = payload.courseId,
                title = payload.title,
                message = payload.message,
                targetAudience = payload.targetAudience,
                status = payload.status,
                createdBy = activeUid,
                publishedAt = payload.publishedAtMs?.let { Instant.ofEpochMilli(it).toString() }
            )
        )
        val local = database.announcementDao().getByRemoteIdOnce(saved.id)
        if (local != null) {
            database.announcementDao().updateSyncStatusByRemoteId(saved.id, SyncStatus.SYNCED)
        } else if (payload.localId > 0) {
            database.announcementDao().setRemoteIdAndSyncStatus(payload.localId, saved.id, SyncStatus.SYNCED)
        }
        return ExecutionOutcome.Synced
    }

    private suspend fun markEntitySyncFailed(op: SyncOperationEntity, status: String) {
        when (op.entityType) {
            // CourseEntity intentionally tracks provenance via syncSource rather than a syncStatus column.
            SyncEntityType.COURSE_SECTION -> {
                database.courseSectionDao().updateSyncStatus(op.entityId, status)
            }
            SyncEntityType.LESSON -> {
                database.lessonDao().updateSyncStatus(op.entityId, status)
            }
            SyncEntityType.LESSON_RESOURCE -> {
                database.lessonResourceDao().updateSyncStatus(op.entityId, status)
            }
            SyncEntityType.ENROLLMENT -> {
                val courseId = op.entityId.substringBefore(":")
                if (op.ownerEmail.isNotBlank()) {
                    database.enrollmentDao().updateEnrollmentSyncStatus(op.ownerEmail, courseId, status, clockMs())
                }
            }
            SyncEntityType.LESSON_PROGRESS -> {
                val parts = op.entityId.split(":", limit = 2)
                if (parts.size == 2 && op.ownerEmail.isNotBlank()) {
                    database.lessonProgressDao().updateSyncStatusByLessonUuid(op.ownerEmail, parts[0], parts[1], status)
                }
            }
            SyncEntityType.QUIZ -> {
                database.quizDao().updateSyncStatus(op.entityId, status)
            }
            SyncEntityType.QUIZ_QUESTION -> {
                database.quizDao().updateQuestionSyncStatus(op.entityId, status)
            }
            SyncEntityType.QUIZ_ATTEMPT -> {
                if (op.ownerEmail.isNotBlank()) {
                    database.quizDao().updateAttemptSyncStatus(op.entityId, op.ownerEmail, status)
                }
            }
            SyncEntityType.ASSIGNMENT -> {
                database.assignmentDao().updateSyncStatus(op.entityId, status)
            }
            SyncEntityType.ASSIGNMENT_SUBMISSION -> {
                if (op.ownerEmail.isNotBlank()) {
                    database.assignmentDao().updateSubmissionSyncStatus(op.entityId, op.ownerEmail, status)
                }
            }
            SyncEntityType.ANNOUNCEMENT -> {
                database.announcementDao().updateSyncStatusByRemoteId(op.entityId, status)
            }
        }
    }

    /**
     * Pulls authoritative server state into Room while strictly preserving unresolved local edits
     * (never overwriting PENDING / RETRY_SCHEDULED / CONFLICT rows) and merging lesson progress monotonically.
     */
    suspend fun pullCloudStateForUser(
        activeUserId: String,
        activeEmail: String
    ): CloudPullResult = withContext(Dispatchers.IO) {
        val cleanEmail = activeEmail.trim().lowercase()
        if (!sessionProvider.isAuthenticated() || sessionProvider.currentUserId() != activeUserId) {
            return@withContext CloudPullResult(isComplete = false, errorMessage = "Session mismatch; pull skipped.")
        }
        try {
            // 1. Courses (skip IDs with unresolved local edits; paginate if >200 courses)
            val unresolvedCourseIds = syncDao.getUnresolvedEntityIds(activeUserId, SyncEntityType.COURSE).toSet()
            val collectedCourses = LinkedHashMap<String, CourseEntity>()
            var offset = 0L
            while (true) {
                val page = courseRemote.fetchRange(offset, offset + 199L)
                for (remoteCourse in page) {
                    val trimmedId = remoteCourse.id.trim()
                    if (trimmedId.isNotBlank() && trimmedId !in unresolvedCourseIds) {
                        collectedCourses.putIfAbsent(trimmedId, remoteCourse.toCourseEntity())
                    }
                }
                if (page.size < 200) break
                offset += 200L
            }
            val coursesSynced = if (collectedCourses.isNotEmpty()) {
                database.courseDao().upsertCloudCourses(collectedCourses.values.toList())
            } else 0

            // 2. Enrollments (server authoritative for approval/rejection)
            val unresolvedEnrollIds = syncDao.getUnresolvedEntityIds(activeUserId, SyncEntityType.ENROLLMENT).toSet()
            var enrollmentsSynced = 0
            val enrolledCourseIds = linkedSetOf<String>()
            for (remote in lmsRemote.fetchMyEnrollments(activeUserId)) {
                if (remote.courseId.isNotBlank()) {
                    enrolledCourseIds.add(remote.courseId)
                }
                if (remote.courseId in unresolvedEnrollIds) continue
                val existing = database.enrollmentDao().getEnrollmentOnce(cleanEmail, remote.courseId)
                val enrolledMs = ConflictResolver.parseIsoToEpochMs(remote.enrolledAt) ?: clockMs()
                val accessedMs = ConflictResolver.parseIsoToEpochMs(remote.lastAccessedAt)
                val completedMs = ConflictResolver.parseIsoToEpochMs(remote.completedAt)
                val updatedMs = ConflictResolver.parseIsoToEpochMs(remote.updatedAt) ?: clockMs()
                val entity = EnrollmentEntity(
                    userEmail = cleanEmail,
                    courseId = remote.courseId,
                    progress = maxOf(existing?.progress ?: 0f, remote.progress),
                    enrolledAt = existing?.enrolledAt ?: enrolledMs,
                    userId = activeUserId,
                    status = remote.status,
                    lastAccessedAt = listOfNotNull(existing?.lastAccessedAt, accessedMs).maxOrNull(),
                    lastLessonId = remote.lastLessonId ?: existing?.lastLessonId,
                    completedAt = completedMs ?: existing?.completedAt,
                    syncStatus = SyncStatus.SYNCED,
                    updatedAt = updatedMs
                )
                if (existing == null) {
                    database.enrollmentDao().insertEnrollmentInternal(entity)
                } else {
                    database.enrollmentDao().updateEnrollmentStatus(cleanEmail, remote.courseId, entity.status, updatedMs, SyncStatus.SYNCED)
                    database.enrollmentDao().updateEnrollmentProgressV13(cleanEmail, remote.courseId, entity.progress, updatedMs, SyncStatus.SYNCED)
                }
                enrollmentsSynced++
            }

            // 2b. Pull course content (sections, lessons, resources, quizzes, student-safe questions/options, assignments)
            // for each enrolled course so cloud LMS modules render instead of legacy fallbacks.
            for (courseId in enrolledCourseIds) {
                pullCourseContent(courseId = courseId, activeUserId = activeUserId)
            }

            // 3. Lesson progress (monotonic merge across devices; preserve unresolved local syncStatus)
            val unresolvedProgressIds = syncDao.getUnresolvedEntityIds(activeUserId, SyncEntityType.LESSON_PROGRESS).toSet()
            var progressSynced = 0
            for (remote in lmsRemote.fetchMyLessonProgress(activeUserId)) {
                val existing = database.lessonProgressDao()
                    .getProgressByLessonUuidOnce(cleanEmail, remote.courseId, remote.lessonId)
                val remoteCompletedAt = ConflictResolver.parseIsoToEpochMs(remote.completedAt)
                val remoteLastAccessed = ConflictResolver.parseIsoToEpochMs(remote.lastAccessedAt) ?: 0L
                val merged = ConflictResolver.mergeLessonProgress(
                    localCompleted = existing?.completed ?: false,
                    localCompletedAtMs = existing?.completedAt,
                    localLastAccessedMs = existing?.lastAccessedAt ?: 0L,
                    remoteCompleted = remote.completed,
                    remoteCompletedAtMs = remoteCompletedAt,
                    remoteLastAccessedMs = remoteLastAccessed
                )
                val progressKey = "${remote.courseId}:${remote.lessonId}"
                val resolvedSyncStatus = if (progressKey in unresolvedProgressIds && existing != null) {
                    existing.syncStatus
                } else {
                    SyncStatus.SYNCED
                }
                val lessonNum = existing?.lessonId
                    ?: database.lessonDao().getLessonByIdOnce(remote.lessonId)?.legacyLessonNumber
                    ?: (remote.lessonId.hashCode() and 0x7FFFFFFF)
                database.lessonProgressDao().markLessonCompletedInternal(
                    LessonProgressEntity(
                        userEmail = cleanEmail,
                        courseId = remote.courseId,
                        lessonId = lessonNum,
                        lessonTitle = existing?.lessonTitle.orEmpty(),
                        completed = merged.completed,
                        userId = activeUserId,
                        lessonUuid = remote.lessonId,
                        lastAccessedAt = merged.lastAccessedAtMs,
                        completedAt = merged.completedAtMs,
                        syncStatus = resolvedSyncStatus
                    )
                )
                progressSynced++
            }

            // 4. Quiz attempts (server authoritative)
            var quizAttemptsSynced = 0
            for (remote in lmsRemote.fetchMyQuizAttempts(activeUserId)) {
                val startedMs = ConflictResolver.parseIsoToEpochMs(remote.startedAt) ?: clockMs()
                val submittedMs = ConflictResolver.parseIsoToEpochMs(remote.submittedAt)
                database.quizDao().upsertAttempt(
                    QuizAttemptEntity(
                        id = remote.id,
                        quizId = remote.quizId,
                        courseId = remote.courseId,
                        userEmail = cleanEmail,
                        userId = activeUserId,
                        status = remote.status,
                        totalQuestions = remote.totalQuestions,
                        correctAnswers = remote.correctAnswers,
                        incorrectAnswers = remote.incorrectAnswers,
                        unanswered = remote.unanswered,
                        scorePoints = remote.scorePoints,
                        maxPoints = remote.maxPoints,
                        percentage = remote.percentage,
                        passed = remote.passed,
                        startedAt = startedMs,
                        submittedAt = submittedMs,
                        syncStatus = SyncStatus.SYNCED
                    )
                )
                quizAttemptsSynced++
            }

            // 5. My assignment submissions (server authoritative for grades/feedback; skip unresolved local edits)
            val unresolvedSubmissionIds = syncDao.getUnresolvedEntityIds(activeUserId, SyncEntityType.ASSIGNMENT_SUBMISSION).toSet()
            var submissionsSynced = 0
            for (remote in lmsRemote.fetchMySubmissions(activeUserId)) {
                if (remote.id in unresolvedSubmissionIds) continue
                val submittedMs = ConflictResolver.parseIsoToEpochMs(remote.submittedAt) ?: clockMs()
                database.assignmentDao().upsertSubmission(
                    AssignmentSubmissionEntity(
                        id = remote.id,
                        assignmentId = remote.assignmentId,
                        courseId = remote.courseId,
                        userEmail = cleanEmail,
                        userId = activeUserId,
                        submissionText = remote.submissionText,
                        attachmentUrl = remote.attachmentUrl,
                        attachmentName = remote.attachmentName,
                        status = remote.status,
                        score = remote.score,
                        feedback = remote.feedback,
                        gradedByUserId = remote.gradedBy,
                        submittedAt = submittedMs,
                        gradedAt = ConflictResolver.parseIsoToEpochMs(remote.gradedAt),
                        updatedAt = clockMs(),
                        syncStatus = SyncStatus.SYNCED
                    )
                )
                submissionsSynced++
            }

            // 6. Announcements (skip unresolved local edits)
            val unresolvedAnnIds = syncDao.getUnresolvedEntityIds(activeUserId, SyncEntityType.ANNOUNCEMENT).toSet()
            var announcementsSynced = 0
            for (remote in lmsRemote.fetchAnnouncements(limit = 50, offset = 0)) {
                if (remote.id in unresolvedAnnIds) continue
                val existing = database.announcementDao().getByRemoteIdOnce(remote.id)
                val publishedMs = ConflictResolver.parseIsoToEpochMs(remote.publishedAt)
                val createdMs = ConflictResolver.parseIsoToEpochMs(remote.createdAt) ?: clockMs()
                val updatedMs = ConflictResolver.parseIsoToEpochMs(remote.updatedAt) ?: createdMs
                val courseTitle = remote.courseId?.let { database.courseDao().getCourseByIdOnce(it)?.title }.orEmpty()
                if (existing == null) {
                    database.announcementDao().insertAnnouncement(
                        AnnouncementEntity(
                            title = remote.title,
                            message = remote.message,
                            courseId = remote.courseId,
                            courseTitle = courseTitle,
                            date = publishedMs ?: createdMs,
                            isRead = false,
                            targetAudience = remote.targetAudience,
                            status = remote.status,
                            createdByUserId = remote.createdBy,
                            publishedAt = publishedMs,
                            updatedAt = updatedMs,
                            remoteId = remote.id,
                            syncStatus = SyncStatus.SYNCED
                        )
                    )
                } else {
                    database.announcementDao().updateAnnouncementDetails(
                        id = existing.id,
                        title = remote.title,
                        message = remote.message,
                        courseId = remote.courseId,
                        courseTitle = courseTitle,
                        targetAudience = remote.targetAudience,
                        status = remote.status,
                        publishedAt = publishedMs,
                        updatedAt = updatedMs,
                        syncStatus = SyncStatus.SYNCED
                    )
                }
                announcementsSynced++
            }

            CloudPullResult(
                coursesSynced = coursesSynced,
                enrollmentsSynced = enrollmentsSynced,
                progressSynced = progressSynced,
                quizAttemptsSynced = quizAttemptsSynced,
                submissionsSynced = submissionsSynced,
                announcementsSynced = announcementsSynced,
                isComplete = true
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            CloudPullResult(
                isComplete = false,
                errorMessage = SyncPayloadSanitizer.sanitizeErrorMessage(t.message)
            )
        }
    }

    /**
     * Pulls curriculum (sections, lessons, resources), quizzes (with student-safe questions/options),
     * and assignments for a single course into Room while strictly preserving unresolved local edits.
     */
    suspend fun pullCourseContent(
        courseId: String,
        activeUserId: String
    ): Boolean = withContext(Dispatchers.IO) {
        if (courseId.isBlank() || activeUserId.isBlank()) return@withContext false
        if (!sessionProvider.isAuthenticated() || sessionProvider.currentUserId() != activeUserId) {
            return@withContext false
        }
        try {
            // Ensure course exists locally before inserting FK-bound child records
            if (database.courseDao().getCourseByIdOnce(courseId) == null) {
                courseRemote.getCourseById(courseId)?.let {
                    database.courseDao().upsertCloudCourses(listOf(it.toCourseEntity()))
                } ?: return@withContext false
            }

            // Sections
            val unresolvedSectionIds = syncDao.getUnresolvedEntityIds(activeUserId, SyncEntityType.COURSE_SECTION).toSet()
            val remoteSections = lmsRemote.fetchSections(courseId)
            val sectionEntities = remoteSections
                .filter { it.id.isNotBlank() && it.id !in unresolvedSectionIds }
                .map { it.toEntity(SyncStatus.SYNCED) }
            if (sectionEntities.isNotEmpty()) {
                database.courseSectionDao().upsertSections(sectionEntities)
            }
            val validSectionIds = database.courseSectionDao().getSectionsForCourseOnce(courseId).map { it.id }.toSet()

            // Lessons
            val unresolvedLessonIds = syncDao.getUnresolvedEntityIds(activeUserId, SyncEntityType.LESSON).toSet()
            val remoteLessons = lmsRemote.fetchLessons(courseId)
            val lessonEntities = remoteLessons
                .filter { it.id.isNotBlank() && it.id !in unresolvedLessonIds && it.sectionId in validSectionIds }
                .map { it.toEntity(SyncStatus.SYNCED) }
            if (lessonEntities.isNotEmpty()) {
                database.lessonDao().upsertLessons(lessonEntities)
            }
            val validLessonIds = database.lessonDao().getOrderedLessonsForCourseOnce(courseId).map { it.id }.toSet()

            // Lesson Resources
            val unresolvedResourceIds = syncDao.getUnresolvedEntityIds(activeUserId, SyncEntityType.LESSON_RESOURCE).toSet()
            val resourceEntities = lmsRemote.fetchResources(courseId)
                .filter { it.id.isNotBlank() && it.id !in unresolvedResourceIds && it.lessonId in validLessonIds }
                .map { it.toEntity(SyncStatus.SYNCED) }
            if (resourceEntities.isNotEmpty()) {
                database.lessonResourceDao().upsertResources(resourceEntities)
            }

            // Quizzes + student-safe questions & options (isCorrect intentionally null)
            val unresolvedQuizIds = syncDao.getUnresolvedEntityIds(activeUserId, SyncEntityType.QUIZ).toSet()
            val unresolvedQuestionIds = syncDao.getUnresolvedEntityIds(activeUserId, SyncEntityType.QUIZ_QUESTION).toSet()
            val unresolvedOptionIds = syncDao.getUnresolvedEntityIds(activeUserId, SyncEntityType.QUIZ_OPTION).toSet()
            val remoteQuizzes = lmsRemote.fetchQuizzes(courseId)
            val quizEntities = remoteQuizzes
                .filter { it.id.isNotBlank() && it.id !in unresolvedQuizIds }
                .map { dto ->
                    val safeLessonId = dto.lessonId?.takeIf { it in validLessonIds }
                    dto.copy(lessonId = safeLessonId).toEntity(SyncStatus.SYNCED)
                }
            if (quizEntities.isNotEmpty()) {
                database.quizDao().upsertQuizzes(quizEntities)
            }
            for (quiz in remoteQuizzes) {
                if (quiz.id.isBlank()) continue
                val remoteQuestions = lmsRemote.fetchStudentQuestions(quiz.id)
                val questionEntities = remoteQuestions
                    .filter { it.id.isNotBlank() && it.id !in unresolvedQuestionIds }
                    .map { it.toEntity(SyncStatus.SYNCED) }
                if (questionEntities.isNotEmpty()) {
                    database.quizDao().upsertQuestions(questionEntities)
                }
                val validQuestionIds = database.quizDao().getQuestionsForQuizOnce(quiz.id).map { it.id }.toSet()
                val queryQuestionIds = remoteQuestions.map { it.id }.filter { it.isNotBlank() && it in validQuestionIds }
                if (queryQuestionIds.isNotEmpty()) {
                    val optionEntities = lmsRemote.fetchStudentOptions(queryQuestionIds)
                        .filter {
                            it.id.isNotBlank() &&
                                it.id !in unresolvedOptionIds &&
                                it.questionId !in unresolvedQuestionIds &&
                                it.questionId in validQuestionIds
                        }
                        .map { it.toEntity() }
                    if (optionEntities.isNotEmpty()) {
                        database.quizDao().upsertOptions(optionEntities)
                    }
                }
            }

            // Assignments
            val unresolvedAssignmentIds = syncDao.getUnresolvedEntityIds(activeUserId, SyncEntityType.ASSIGNMENT).toSet()
            val assignmentEntities = lmsRemote.fetchAssignments(courseId)
                .filter { it.id.isNotBlank() && it.id !in unresolvedAssignmentIds }
                .map { dto ->
                    val safeLessonId = dto.lessonId?.takeIf { it in validLessonIds }
                    dto.copy(lessonId = safeLessonId).toEntity(SyncStatus.SYNCED)
                }
            if (assignmentEntities.isNotEmpty()) {
                database.assignmentDao().upsertAssignments(assignmentEntities)
            }

            // Assignment Submissions (RLS scopes SELECT to student's own rows or assigned faculty's course rows)
            val unresolvedSubmissionIds = syncDao.getUnresolvedEntityIds(activeUserId, SyncEntityType.ASSIGNMENT_SUBMISSION).toSet()
            for (assignment in assignmentEntities) {
                val remoteSubs = runCatching { lmsRemote.fetchSubmissions(assignment.id) }.getOrDefault(emptyList())
                val subEntities = remoteSubs
                    .filter { it.id.isNotBlank() && it.id !in unresolvedSubmissionIds }
                    .map { dto ->
                        val resolvedEmail = database.userDao().getUserBySupabaseIdOnce(dto.userId)?.email
                            ?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
                            ?: dto.userId
                        val submittedMs = ConflictResolver.parseIsoToEpochMs(dto.submittedAt) ?: clockMs()
                        val gradedMs = ConflictResolver.parseIsoToEpochMs(dto.gradedAt)
                        AssignmentSubmissionEntity(
                            id = dto.id,
                            assignmentId = dto.assignmentId,
                            courseId = dto.courseId,
                            userEmail = resolvedEmail,
                            userId = dto.userId,
                            submissionText = dto.submissionText,
                            attachmentUrl = dto.attachmentUrl,
                            attachmentName = dto.attachmentName,
                            status = dto.status,
                            score = dto.score,
                            feedback = dto.feedback,
                            gradedByUserId = dto.gradedBy,
                            submittedAt = submittedMs,
                            gradedAt = gradedMs,
                            updatedAt = gradedMs ?: submittedMs,
                            syncStatus = SyncStatus.SYNCED
                        )
                    }
                if (subEntities.isNotEmpty()) {
                    database.assignmentDao().upsertSubmissions(subEntities)
                }
            }
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            false
        }
    }

    /** Resolves a CONFLICT by applying the preserved server snapshot locally and marking op SYNCED. */
    suspend fun resolveConflictUseServer(opId: String, ownerUserId: String): Boolean = withContext(Dispatchers.IO) {
        val op = syncDao.getByIdOnce(opId) ?: return@withContext false
        if (op.ownerUserId != ownerUserId) return@withContext false
        val serverJson = op.conflictServerJson ?: return@withContext false
        when (op.entityType) {
            SyncEntityType.COURSE -> {
                val remote = json.decodeFromString<SupabaseCourse>(serverJson)
                database.courseDao().upsertCloudCourses(listOf(remote.toCourseEntity()))
            }
            SyncEntityType.COURSE_SECTION -> {
                val remote = json.decodeFromString<SupabaseCourseSectionDto>(serverJson)
                database.courseSectionDao().upsertSection(remote.toEntity(SyncStatus.SYNCED))
            }
            SyncEntityType.LESSON -> {
                val remote = json.decodeFromString<SupabaseLessonDto>(serverJson)
                database.lessonDao().upsertLesson(remote.toEntity(SyncStatus.SYNCED))
            }
            SyncEntityType.QUIZ -> {
                val remote = json.decodeFromString<SupabaseQuizDto>(serverJson)
                database.quizDao().upsertQuiz(remote.toEntity(SyncStatus.SYNCED))
            }
            SyncEntityType.ASSIGNMENT -> {
                val remote = json.decodeFromString<SupabaseAssignmentDto>(serverJson)
                database.assignmentDao().upsertAssignment(remote.toEntity(SyncStatus.SYNCED))
            }
            SyncEntityType.ANNOUNCEMENT -> {
                val remote = json.decodeFromString<SupabaseAnnouncementDto>(serverJson)
                val existing = database.announcementDao().getByRemoteIdOnce(remote.id)
                if (existing != null) {
                    database.announcementDao().updateAnnouncementDetails(
                        id = existing.id,
                        title = remote.title,
                        message = remote.message,
                        courseId = remote.courseId,
                        courseTitle = existing.courseTitle,
                        targetAudience = remote.targetAudience,
                        status = remote.status,
                        publishedAt = ConflictResolver.parseIsoToEpochMs(remote.publishedAt),
                        updatedAt = ConflictResolver.parseIsoToEpochMs(remote.updatedAt) ?: clockMs(),
                        syncStatus = SyncStatus.SYNCED
                    )
                }
            }
        }
        syncDao.markSynced(opId, ownerUserId, clockMs())
        true
    }

    /** Retries a FAILED_PERMANENT or CONFLICT operation manually (user-triggered). */
    suspend fun resolveConflictRetryLocal(opId: String, ownerUserId: String): Boolean = withContext(Dispatchers.IO) {
        val updated = syncDao.resetForManualRetry(opId, ownerUserId, clockMs())
        if (updated > 0) {
            scheduler?.scheduleImmediate()
            true
        } else {
            false
        }
    }

    private fun SupabaseCourse.toCourseEntity(): CourseEntity = CourseEntity(
        id = id.trim(),
        title = title,
        instructor = instructor,
        description = description,
        duration = duration,
        category = category,
        createdAt = createdAt,
        syncSource = "SUPABASE",
        status = status?.takeIf { it.isNotBlank() } ?: "published",
        thumbnailUrl = thumbnailUrl,
        instructorId = instructorId,
        enrollmentType = enrollmentType?.takeIf { it.isNotBlank() } ?: "open",
        updatedAt = ConflictResolver.parseIsoToEpochMs(updatedAt)
    )

    private fun SupabaseCourseSectionDto.toEntity(syncStatus: String) = CourseSectionEntity(
        id = id,
        courseId = courseId,
        title = title,
        description = description,
        sortOrder = sortOrder,
        isPublished = isPublished,
        createdAt = ConflictResolver.parseIsoToEpochMs(createdAt) ?: clockMs(),
        updatedAt = ConflictResolver.parseIsoToEpochMs(updatedAt) ?: clockMs(),
        syncStatus = syncStatus
    )

    private fun SupabaseLessonDto.toEntity(syncStatus: String) = LessonEntity(
        id = id,
        courseId = courseId,
        sectionId = sectionId,
        legacyLessonNumber = legacyLessonNumber,
        title = title,
        description = description,
        lessonType = lessonType,
        content = content,
        mediaUrl = mediaUrl,
        duration = duration,
        sortOrder = sortOrder,
        isPublished = isPublished,
        isPreview = isPreview,
        createdAt = ConflictResolver.parseIsoToEpochMs(createdAt) ?: clockMs(),
        updatedAt = ConflictResolver.parseIsoToEpochMs(updatedAt) ?: clockMs(),
        syncStatus = syncStatus
    )

    private fun SupabaseQuizDto.toEntity(syncStatus: String) = QuizEntity(
        id = id,
        courseId = courseId,
        lessonId = lessonId,
        title = title,
        instructions = instructions,
        passingPercentage = passingPercentage,
        maxAttempts = maxAttempts,
        isPublished = isPublished,
        availableFrom = ConflictResolver.parseIsoToEpochMs(availableFrom),
        availableUntil = ConflictResolver.parseIsoToEpochMs(availableUntil),
        createdByUserId = createdBy,
        createdAt = ConflictResolver.parseIsoToEpochMs(createdAt) ?: 0L,
        updatedAt = ConflictResolver.parseIsoToEpochMs(updatedAt) ?: 0L,
        syncStatus = syncStatus
    )

    private fun SupabaseLessonResourceDto.toEntity(syncStatus: String) = LessonResourceEntity(
        id = id,
        lessonId = lessonId,
        courseId = courseId,
        title = title,
        resourceType = resourceType,
        url = url,
        mimeType = mimeType,
        sortOrder = sortOrder,
        createdAt = clockMs(),
        updatedAt = clockMs(),
        syncStatus = syncStatus
    )

    private fun SupabaseStudentQuizQuestionDto.toEntity(syncStatus: String) = QuizQuestionEntity(
        id = id,
        quizId = quizId,
        courseId = courseId,
        questionText = questionText,
        questionType = questionType,
        explanation = "",
        points = points,
        sortOrder = sortOrder,
        createdAt = clockMs(),
        updatedAt = clockMs(),
        syncStatus = syncStatus
    )

    private fun SupabaseStudentQuizOptionDto.toEntity() = QuizOptionEntity(
        id = id,
        questionId = questionId,
        courseId = courseId,
        optionText = optionText,
        isCorrect = null,
        sortOrder = sortOrder
    )

    private fun SupabaseAssignmentDto.toEntity(syncStatus: String) = AssignmentEntity(
        id = id,
        courseId = courseId,
        lessonId = lessonId,
        title = title,
        description = description,
        dueAt = ConflictResolver.parseIsoToEpochMs(dueAt),
        maxScore = maxScore,
        isPublished = isPublished,
        createdByUserId = createdBy,
        createdAt = ConflictResolver.parseIsoToEpochMs(createdAt) ?: 0L,
        updatedAt = ConflictResolver.parseIsoToEpochMs(updatedAt) ?: 0L,
        syncStatus = syncStatus
    )

    companion object {
        const val DEFAULT_BATCH_SIZE = 20
        const val SYNCED_RETENTION_MS = 7L * 24L * 60L * 60L * 1000L
    }
}
