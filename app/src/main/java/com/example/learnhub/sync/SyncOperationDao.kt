package com.example.learnhub.sync

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncOperationDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(operation: SyncOperationEntity): Long

    @Query("SELECT * FROM sync_operations WHERE id = :id LIMIT 1")
    suspend fun getByIdOnce(id: String): SyncOperationEntity?

    @Query("SELECT * FROM sync_operations WHERE idempotencyKey = :key LIMIT 1")
    suspend fun getByIdempotencyKeyOnce(key: String): SyncOperationEntity?

    @Query("""
        SELECT * FROM sync_operations
        WHERE ownerUserId = :ownerUserId
          AND entityType = :entityType
          AND entityId = :entityId
          AND status IN ('PENDING', 'RETRY_SCHEDULED')
        ORDER BY updatedAt DESC
        LIMIT 1
    """)
    suspend fun findCoalescablePendingOperation(
        ownerUserId: String,
        entityType: String,
        entityId: String
    ): SyncOperationEntity?

    @Query("""
        UPDATE sync_operations
        SET operationType = :operationType,
            payloadJson = :payloadJson,
            status = 'PENDING',
            nextAttemptAt = 0,
            lastErrorCategory = NULL,
            lastErrorMessage = NULL,
            updatedAt = :updatedAt
        WHERE id = :id
          AND ownerUserId = :ownerUserId
          AND status IN ('PENDING', 'RETRY_SCHEDULED')
    """)
    suspend fun updateCoalescedOperation(
        id: String,
        ownerUserId: String,
        operationType: String,
        payloadJson: String,
        updatedAt: Long
    ): Int

    @Query("""
        DELETE FROM sync_operations
        WHERE id = :id
          AND ownerUserId = :ownerUserId
          AND operationType = 'CREATE'
          AND status = 'PENDING'
          AND retryCount = 0
          AND lastAttemptAt IS NULL
    """)
    suspend fun deleteNeverAttemptedCreate(id: String, ownerUserId: String): Int

    /**
     * Atomically deduplicates by idempotencyKey and coalesces repeated PENDING/RETRY_SCHEDULED
     * mutations on the same mutable entity so offline edits do not generate duplicate cloud writes.
     *
     * Rules (strictly scoped by ownerUserId):
     * - Never-attempted CREATE + DELETE (PENDING, retryCount = 0, lastAttemptAt = NULL):
     *   cancels and deletes the CREATE row outright (no remote DELETE queued), returning a
     *   transient SyncOpStatus.CANCELLED marker.
     * - Already-attempted CREATE (RETRY_SCHEDULED / lastAttemptAt != NULL / retryCount > 0) + DELETE:
     *   replaces with DELETE because the server may have committed the CREATE before timeout.
     * - In-flight PROCESSING or SYNCED CREATE + DELETE:
     *   not matched by findCoalescablePendingOperation, so a recoverable DELETE is queued normally.
     * - CREATE + UPDATE: stays CREATE with latest payloadJson.
     * - UPDATE + UPDATE: keeps original baseUpdatedAt while updating payloadJson.
     * - UPDATE + DELETE: replaces with DELETE because the entity exists remotely.
     */
    @Transaction
    suspend fun enqueueOrCoalesce(
        operation: SyncOperationEntity,
        allowCoalesce: Boolean
    ): SyncOperationEntity {
        val byKey = getByIdempotencyKeyOnce(operation.idempotencyKey)
        if (byKey != null) return byKey

        if (allowCoalesce) {
            val existing = findCoalescablePendingOperation(
                ownerUserId = operation.ownerUserId,
                entityType = operation.entityType,
                entityId = operation.entityId
            )
            if (existing != null) {
                if (
                    existing.operationType == SyncOpType.CREATE &&
                    operation.operationType == SyncOpType.DELETE &&
                    existing.status == SyncOpStatus.PENDING &&
                    existing.retryCount == 0 &&
                    existing.lastAttemptAt == null
                ) {
                    val deletedRows = deleteNeverAttemptedCreate(existing.id, operation.ownerUserId)
                    if (deletedRows > 0) {
                        return existing.copy(
                            operationType = SyncOpType.DELETE,
                            status = SyncOpStatus.CANCELLED,
                            updatedAt = operation.updatedAt
                        )
                    }
                }

                val resolvedOpType = if (
                    existing.operationType == SyncOpType.CREATE &&
                    operation.operationType == SyncOpType.UPDATE
                ) {
                    SyncOpType.CREATE
                } else {
                    operation.operationType
                }
                val updatedRows = updateCoalescedOperation(
                    id = existing.id,
                    ownerUserId = operation.ownerUserId,
                    operationType = resolvedOpType,
                    payloadJson = operation.payloadJson,
                    updatedAt = operation.updatedAt
                )
                if (updatedRows > 0) {
                    return getByIdOnce(existing.id) ?: existing
                }
            }
        }

        val inserted = insertIfAbsent(operation)
        return if (inserted != -1L) {
            operation
        } else {
            getByIdempotencyKeyOnce(operation.idempotencyKey) ?: operation
        }
    }

    /**
     * Recovers operations left in PROCESSING after a crash or worker interruption,
     * scoped strictly to the currently authenticated owner UUID.
     */
    @Query("""
        UPDATE sync_operations
        SET status = 'PENDING',
            nextAttemptAt = 0,
            updatedAt = :now
        WHERE ownerUserId = :ownerUserId
          AND status = 'PROCESSING'
    """)
    suspend fun recoverStuckProcessing(ownerUserId: String, now: Long = System.currentTimeMillis()): Int

    @Query("""
        SELECT * FROM sync_operations
        WHERE ownerUserId = :ownerUserId
          AND status IN ('PENDING', 'RETRY_SCHEDULED')
          AND nextAttemptAt <= :now
        ORDER BY createdAt ASC
        LIMIT :limit
    """)
    suspend fun getReadyOperationsForOwner(
        ownerUserId: String,
        now: Long = System.currentTimeMillis(),
        limit: Int = 20
    ): List<SyncOperationEntity>

    @Query("""
        UPDATE sync_operations
        SET status = 'PROCESSING',
            lastAttemptAt = :now,
            updatedAt = :now
        WHERE id = :id
          AND ownerUserId = :ownerUserId
          AND status IN ('PENDING', 'RETRY_SCHEDULED')
    """)
    suspend fun claimOperation(id: String, ownerUserId: String, now: Long = System.currentTimeMillis()): Int

    @Query("""
        UPDATE sync_operations
        SET status = 'SYNCED',
            lastErrorCategory = NULL,
            lastErrorMessage = NULL,
            conflictServerJson = NULL,
            updatedAt = :now
        WHERE id = :id AND ownerUserId = :ownerUserId
    """)
    suspend fun markSynced(id: String, ownerUserId: String, now: Long = System.currentTimeMillis()): Int

    @Query("""
        UPDATE sync_operations
        SET status = 'RETRY_SCHEDULED',
            retryCount = :retryCount,
            nextAttemptAt = :nextAttemptAt,
            lastErrorCategory = :errorCategory,
            lastErrorMessage = :errorMessage,
            updatedAt = :now
        WHERE id = :id AND ownerUserId = :ownerUserId
    """)
    suspend fun markRetryScheduled(
        id: String,
        ownerUserId: String,
        retryCount: Int,
        nextAttemptAt: Long,
        errorCategory: String,
        errorMessage: String,
        now: Long = System.currentTimeMillis()
    ): Int

    @Query("""
        UPDATE sync_operations
        SET status = 'FAILED_PERMANENT',
            retryCount = :retryCount,
            lastErrorCategory = :errorCategory,
            lastErrorMessage = :errorMessage,
            updatedAt = :now
        WHERE id = :id AND ownerUserId = :ownerUserId
    """)
    suspend fun markFailedPermanent(
        id: String,
        ownerUserId: String,
        retryCount: Int,
        errorCategory: String,
        errorMessage: String,
        now: Long = System.currentTimeMillis()
    ): Int

    @Query("""
        UPDATE sync_operations
        SET status = 'CONFLICT',
            lastErrorCategory = 'CONFLICT',
            lastErrorMessage = :errorMessage,
            conflictServerJson = :serverSnapshotJson,
            updatedAt = :now
        WHERE id = :id AND ownerUserId = :ownerUserId
    """)
    suspend fun markConflict(
        id: String,
        ownerUserId: String,
        errorMessage: String,
        serverSnapshotJson: String?,
        now: Long = System.currentTimeMillis()
    ): Int

    @Query("""
        UPDATE sync_operations
        SET status = 'PENDING',
            retryCount = 0,
            nextAttemptAt = 0,
            lastErrorCategory = NULL,
            lastErrorMessage = NULL,
            updatedAt = :now
        WHERE id = :id AND ownerUserId = :ownerUserId
          AND status IN ('FAILED_PERMANENT', 'CONFLICT', 'RETRY_SCHEDULED')
    """)
    suspend fun resetForManualRetry(id: String, ownerUserId: String, now: Long = System.currentTimeMillis()): Int

    @Query("""
        SELECT COUNT(*) > 0 FROM sync_operations
        WHERE ownerUserId = :ownerUserId
          AND entityType = :entityType
          AND entityId = :entityId
          AND status IN ('PENDING', 'PROCESSING', 'RETRY_SCHEDULED', 'CONFLICT')
    """)
    suspend fun hasUnresolvedForEntity(
        ownerUserId: String,
        entityType: String,
        entityId: String
    ): Boolean

    @Query("""
        SELECT entityId FROM sync_operations
        WHERE ownerUserId = :ownerUserId
          AND entityType = :entityType
          AND status IN ('PENDING', 'PROCESSING', 'RETRY_SCHEDULED', 'CONFLICT')
    """)
    suspend fun getUnresolvedEntityIds(
        ownerUserId: String,
        entityType: String
    ): List<String>

    @Query("""
        SELECT * FROM sync_operations
        WHERE ownerUserId = :ownerUserId
        ORDER BY updatedAt DESC
    """)
    fun observeAllForOwner(ownerUserId: String): Flow<List<SyncOperationEntity>>

    @Query("""
        SELECT * FROM sync_operations
        WHERE ownerUserId = :ownerUserId
        ORDER BY updatedAt DESC
    """)
    suspend fun getAllForOwnerOnce(ownerUserId: String): List<SyncOperationEntity>

    @Query("""
        SELECT
            SUM(CASE WHEN status = 'PENDING' THEN 1 ELSE 0 END) AS pendingCount,
            SUM(CASE WHEN status = 'PROCESSING' THEN 1 ELSE 0 END) AS processingCount,
            SUM(CASE WHEN status = 'RETRY_SCHEDULED' THEN 1 ELSE 0 END) AS retryScheduledCount,
            SUM(CASE WHEN status = 'CONFLICT' THEN 1 ELSE 0 END) AS conflictCount,
            SUM(CASE WHEN status = 'FAILED_PERMANENT' THEN 1 ELSE 0 END) AS failedPermanentCount,
            SUM(CASE WHEN status = 'SYNCED' THEN 1 ELSE 0 END) AS syncedCount
        FROM sync_operations
        WHERE ownerUserId = :ownerUserId
    """)
    fun observeSummaryForOwner(ownerUserId: String): Flow<SyncStateSummary?>

    @Query("""
        SELECT COUNT(*) FROM sync_operations
        WHERE ownerUserId = :ownerUserId
          AND status IN ('PENDING', 'RETRY_SCHEDULED')
    """)
    suspend fun countRunnableForOwner(ownerUserId: String): Int

    @Query("""
        DELETE FROM sync_operations
        WHERE ownerUserId = :ownerUserId
          AND status = 'SYNCED'
          AND updatedAt < :olderThanMs
    """)
    suspend fun pruneOldSynced(ownerUserId: String, olderThanMs: Long): Int

    @Query("DELETE FROM sync_operations WHERE id = :id AND ownerUserId = :ownerUserId")
    suspend fun deleteByIdForOwner(id: String, ownerUserId: String): Int
}
