package com.example.learnhub.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LegacyUnresolvedDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertUnresolvedEnrollmentInternal(entry: LegacyUnresolvedEnrollmentEntity)

    suspend fun insertUnresolvedEnrollment(entry: LegacyUnresolvedEnrollmentEntity) {
        insertUnresolvedEnrollmentInternal(
            entry.copy(
                userEmail = entry.userEmail.trim().lowercase(),
                claimedByUserEmail = entry.claimedByUserEmail?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
                claimedBySupabaseUserId = entry.claimedBySupabaseUserId?.trim()?.takeIf { it.isNotEmpty() }
            )
        )
    }

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertUnresolvedLessonProgressInternal(entry: LegacyUnresolvedLessonProgressEntity)

    suspend fun insertUnresolvedLessonProgress(entry: LegacyUnresolvedLessonProgressEntity) {
        insertUnresolvedLessonProgressInternal(
            entry.copy(
                claimedByUserEmail = entry.claimedByUserEmail?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
                claimedBySupabaseUserId = entry.claimedBySupabaseUserId?.trim()?.takeIf { it.isNotEmpty() }
            )
        )
    }

    @Query("""
        SELECT * FROM legacy_unresolved_enrollments
        ORDER BY id ASC
    """)
    fun getAllUnresolvedEnrollments(): Flow<List<LegacyUnresolvedEnrollmentEntity>>

    @Query("""
        SELECT * FROM legacy_unresolved_enrollments
        WHERE resolutionStatus = 'PENDING'
        ORDER BY id ASC
    """)
    fun getPendingUnresolvedEnrollments(): Flow<List<LegacyUnresolvedEnrollmentEntity>>

    @Query("""
        SELECT * FROM legacy_unresolved_enrollments
        WHERE id = :id
        LIMIT 1
    """)
    suspend fun getUnresolvedEnrollmentByIdOnce(id: Long): LegacyUnresolvedEnrollmentEntity?

    @Query("""
        UPDATE legacy_unresolved_enrollments
        SET claimedByUserEmail = LOWER(TRIM(:claimedByUserEmail)),
            claimedBySupabaseUserId = :claimedBySupabaseUserId,
            resolvedCourseId = :resolvedCourseId,
            resolutionStatus = 'RESOLVED',
            resolvedAt = :resolvedAt
        WHERE id = :id
        AND resolutionStatus = 'PENDING'
    """)
    suspend fun markUnresolvedEnrollmentResolved(
        id: Long,
        claimedByUserEmail: String,
        claimedBySupabaseUserId: String,
        resolvedCourseId: String,
        resolvedAt: Long
    ): Int

    @Query("""
        UPDATE legacy_unresolved_enrollments
        SET resolutionStatus = 'DISCARDED',
            resolvedAt = :resolvedAt
        WHERE id = :id
        AND resolutionStatus = 'PENDING'
    """)
    suspend fun markUnresolvedEnrollmentDiscarded(
        id: Long,
        resolvedAt: Long
    ): Int

    @Query("""
        SELECT * FROM legacy_unresolved_lesson_progress
        ORDER BY id ASC
    """)
    fun getAllUnresolvedLessonProgress(): Flow<List<LegacyUnresolvedLessonProgressEntity>>

    @Query("""
        SELECT * FROM legacy_unresolved_lesson_progress
        WHERE resolutionStatus = 'PENDING'
        ORDER BY id ASC
    """)
    fun getPendingUnresolvedLessonProgress(): Flow<List<LegacyUnresolvedLessonProgressEntity>>

    @Query("""
        SELECT * FROM legacy_unresolved_lesson_progress
        WHERE id = :id
        LIMIT 1
    """)
    suspend fun getUnresolvedLessonProgressByIdOnce(id: Long): LegacyUnresolvedLessonProgressEntity?

    @Query("""
        UPDATE legacy_unresolved_lesson_progress
        SET claimedByUserEmail = LOWER(TRIM(:claimedByUserEmail)),
            claimedBySupabaseUserId = :claimedBySupabaseUserId,
            resolvedCourseId = :resolvedCourseId,
            resolutionStatus = 'RESOLVED',
            resolvedAt = :resolvedAt
        WHERE id = :id
        AND resolutionStatus = 'PENDING'
    """)
    suspend fun markUnresolvedLessonProgressResolved(
        id: Long,
        claimedByUserEmail: String,
        claimedBySupabaseUserId: String,
        resolvedCourseId: String,
        resolvedAt: Long
    ): Int

    @Query("""
        UPDATE legacy_unresolved_lesson_progress
        SET resolutionStatus = 'DISCARDED',
            resolvedAt = :resolvedAt
        WHERE id = :id
        AND resolutionStatus = 'PENDING'
    """)
    suspend fun markUnresolvedLessonProgressDiscarded(
        id: Long,
        resolvedAt: Long
    ): Int
}
