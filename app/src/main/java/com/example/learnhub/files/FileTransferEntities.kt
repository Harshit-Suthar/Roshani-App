package com.example.learnhub.files

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.util.UUID

object FileTransferScope {
    const val COURSE_RESOURCE = "COURSE_RESOURCE"
    const val ASSIGNMENT_ATTACHMENT = "ASSIGNMENT_ATTACHMENT"
}

object FileTransferDirection {
    const val UPLOAD = "UPLOAD"
    const val DOWNLOAD = "DOWNLOAD"
}

object FileTransferStatus {
    const val QUEUED = "QUEUED"
    const val UPLOADING = "UPLOADING"
    const val DOWNLOADING = "DOWNLOADING"
    const val UPLOADED = "UPLOADED"
    const val SYNCED = "SYNCED"
    const val RETRY_SCHEDULED = "RETRY_SCHEDULED"
    const val FAILED = "FAILED"
    const val CANCELLED = "CANCELLED"

    val ACTIONABLE_UPLOADS = listOf(QUEUED, RETRY_SCHEDULED)
    val UNRESOLVED = listOf(QUEUED, UPLOADING, UPLOADED, RETRY_SCHEDULED, FAILED)
}

@Entity(
    tableName = "file_transfers",
    indices = [
        Index(value = ["ownerUserId", "status", "nextAttemptAt"]),
        Index(value = ["ownerUserId", "scopeType", "targetEntityId"]),
        Index(value = ["linkedRecordId"])
    ]
)
data class FileTransferEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    /** Authenticated Supabase user UUID owning this file transfer. Never blank. */
    val ownerUserId: String,
    val ownerEmail: String = "",
    val scopeType: String,
    val courseId: String,
    val targetEntityId: String,
    val linkedRecordId: String,
    val direction: String = FileTransferDirection.UPLOAD,
    val localFilePath: String,
    val originalFileName: String,
    val mimeType: String,
    val fileExtension: String,
    val fileSizeBytes: Long,
    val storageBucket: String? = null,
    val storagePath: String? = null,
    val remoteReferenceUrl: String? = null,
    val status: String = FileTransferStatus.QUEUED,
    val progress: Float = 0f,
    val retryCount: Int = 0,
    val maxRetries: Int = 5,
    val nextAttemptAt: Long = 0L,
    val lastErrorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface FileTransferDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(transfer: FileTransferEntity)

    @Query("SELECT * FROM file_transfers WHERE id = :id LIMIT 1")
    suspend fun getByIdOnce(id: String): FileTransferEntity?

    @Query("""
        SELECT * FROM file_transfers
        WHERE ownerUserId = :ownerUserId
          AND direction = 'UPLOAD'
          AND status IN ('QUEUED', 'RETRY_SCHEDULED')
          AND nextAttemptAt <= :nowMs
        ORDER BY createdAt ASC
    """)
    suspend fun getDueUploadsForOwner(ownerUserId: String, nowMs: Long): List<FileTransferEntity>

    @Query("""
        SELECT * FROM file_transfers
        WHERE ownerUserId = :ownerUserId
          AND scopeType = :scopeType
          AND targetEntityId = :targetEntityId
          AND status <> 'CANCELLED'
        ORDER BY createdAt DESC
    """)
    fun observeForTarget(
        ownerUserId: String,
        scopeType: String,
        targetEntityId: String
    ): Flow<List<FileTransferEntity>>

    @Query("""
        SELECT * FROM file_transfers
        WHERE ownerUserId = :ownerUserId
          AND linkedRecordId = :linkedRecordId
          AND status <> 'CANCELLED'
        ORDER BY createdAt DESC
    """)
    fun observeForLinkedRecord(ownerUserId: String, linkedRecordId: String): Flow<List<FileTransferEntity>>

    @Query("""
        SELECT * FROM file_transfers
        WHERE ownerUserId = :ownerUserId
          AND linkedRecordId = :linkedRecordId
          AND status <> 'CANCELLED'
        ORDER BY createdAt DESC
    """)
    suspend fun getForLinkedRecordOnce(ownerUserId: String, linkedRecordId: String): List<FileTransferEntity>

    @Query("""
        SELECT * FROM file_transfers
        WHERE ownerUserId = :ownerUserId
          AND direction = 'UPLOAD'
          AND status IN ('QUEUED', 'UPLOADING', 'UPLOADED', 'RETRY_SCHEDULED', 'FAILED')
        ORDER BY createdAt DESC
    """)
    fun observeUnresolvedUploadsForOwner(ownerUserId: String): Flow<List<FileTransferEntity>>

    @Query("""
        SELECT * FROM file_transfers
        WHERE ownerUserId = :ownerUserId
        ORDER BY createdAt DESC
    """)
    suspend fun getAllForOwnerOnce(ownerUserId: String): List<FileTransferEntity>

    @Query("""
        UPDATE file_transfers
        SET status = :status,
            progress = :progress,
            updatedAt = :updatedAt
        WHERE id = :id
    """)
    suspend fun updateProgress(id: String, status: String, progress: Float, updatedAt: Long = System.currentTimeMillis())

    @Query("""
        UPDATE file_transfers
        SET status = :status,
            retryCount = :retryCount,
            nextAttemptAt = :nextAttemptAt,
            lastErrorMessage = :errorMessage,
            updatedAt = :updatedAt
        WHERE id = :id
    """)
    suspend fun recordRetryOrFailure(
        id: String,
        status: String,
        retryCount: Int,
        nextAttemptAt: Long,
        errorMessage: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("""
        UPDATE file_transfers
        SET status = 'SYNCED',
            progress = 1.0,
            storageBucket = :bucket,
            storagePath = :path,
            remoteReferenceUrl = :remoteUrl,
            lastErrorMessage = NULL,
            updatedAt = :updatedAt
        WHERE id = :id
    """)
    suspend fun markSynced(
        id: String,
        bucket: String,
        path: String,
        remoteUrl: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM file_transfers WHERE id = :id")
    suspend fun deleteById(id: String)
}
