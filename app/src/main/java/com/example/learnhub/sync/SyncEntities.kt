package com.example.learnhub.sync

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

object SyncEntityType {
    const val COURSE = "COURSE"
    const val COURSE_SECTION = "COURSE_SECTION"
    const val LESSON = "LESSON"
    const val LESSON_RESOURCE = "LESSON_RESOURCE"
    const val ENROLLMENT = "ENROLLMENT"
    const val LESSON_PROGRESS = "LESSON_PROGRESS"
    const val QUIZ = "QUIZ"
    const val QUIZ_QUESTION = "QUIZ_QUESTION"
    const val QUIZ_OPTION = "QUIZ_OPTION"
    const val QUIZ_ATTEMPT = "QUIZ_ATTEMPT"
    const val ASSIGNMENT = "ASSIGNMENT"
    const val ASSIGNMENT_SUBMISSION = "ASSIGNMENT_SUBMISSION"
    const val ANNOUNCEMENT = "ANNOUNCEMENT"
}

object SyncOpType {
    const val CREATE = "CREATE"
    const val UPDATE = "UPDATE"
    const val DELETE = "DELETE"
    const val RPC_ENROLL = "RPC_ENROLL"
    const val RPC_SUBMIT_QUIZ = "RPC_SUBMIT_QUIZ"
    const val RPC_GRADE_SUBMISSION = "RPC_GRADE_SUBMISSION"
}

object SyncOpStatus {
    const val PENDING = "PENDING"
    const val PROCESSING = "PROCESSING"
    const val SYNCED = "SYNCED"
    const val RETRY_SCHEDULED = "RETRY_SCHEDULED"
    const val CONFLICT = "CONFLICT"
    const val FAILED_PERMANENT = "FAILED_PERMANENT"
    /** Transient in-memory return marker when an unsynced offline CREATE is cancelled by DELETE (never stored). */
    const val CANCELLED = "CANCELLED"

    val UNRESOLVED = listOf(PENDING, PROCESSING, RETRY_SCHEDULED, CONFLICT)
    val ACTIONABLE = listOf(PENDING, RETRY_SCHEDULED)
}

object SyncErrorCategory {
    const val TRANSIENT_NETWORK = "TRANSIENT_NETWORK"
    const val TRANSIENT_SERVER = "TRANSIENT_SERVER"
    const val AUTH_REQUIRED = "AUTH_REQUIRED"
    const val ACCOUNT_MISMATCH = "ACCOUNT_MISMATCH"
    const val PERMISSION_DENIED = "PERMISSION_DENIED"
    const val VALIDATION = "VALIDATION"
    const val NOT_FOUND = "NOT_FOUND"
    const val CONFLICT = "CONFLICT"
    const val INVALID_STATE = "INVALID_STATE"
    const val DUPLICATE = "DUPLICATE"
    const val UNKNOWN = "UNKNOWN"
}

@Entity(
    tableName = "sync_operations",
    indices = [
        Index(value = ["idempotencyKey"], unique = true),
        Index(value = ["ownerUserId", "status", "nextAttemptAt"]),
        Index(value = ["ownerUserId", "entityType", "entityId"])
    ]
)
data class SyncOperationEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    /** Authenticated Supabase user UUID that owns this queued operation. Never empty. */
    val ownerUserId: String,
    /** Normalized lowercase email used only for aligning local Room queries. */
    val ownerEmail: String = "",
    val entityType: String,
    val entityId: String,
    val operationType: String,
    val payloadJson: String,
    val idempotencyKey: String,
    val status: String = SyncOpStatus.PENDING,
    val retryCount: Int = 0,
    val maxRetries: Int = 5,
    val nextAttemptAt: Long = 0L,
    val lastAttemptAt: Long? = null,
    val lastErrorCategory: String? = null,
    val lastErrorMessage: String? = null,
    /** Local entity updatedAt timestamp at enqueue time, used for optimistic conflict detection. */
    val baseUpdatedAt: Long? = null,
    /** Preserves server state snapshot when an unresolved conflict occurs (zero data loss). */
    val conflictServerJson: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class SyncStateSummary(
    val pendingCount: Int = 0,
    val processingCount: Int = 0,
    val retryScheduledCount: Int = 0,
    val conflictCount: Int = 0,
    val failedPermanentCount: Int = 0,
    val syncedCount: Int = 0
) {
    val totalUnresolved: Int
        get() = pendingCount + processingCount + retryScheduledCount + conflictCount + failedPermanentCount
}
