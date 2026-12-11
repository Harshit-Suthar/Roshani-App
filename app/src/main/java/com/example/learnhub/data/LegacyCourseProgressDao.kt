package com.example.learnhub.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LegacyCourseProgressDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: LegacyCourseProgressEntity)

    @Query("""
        SELECT * FROM legacy_course_progress
        ORDER BY id ASC
    """)
    fun getAllLegacyCourseProgress(): Flow<List<LegacyCourseProgressEntity>>

    @Query("""
        SELECT * FROM legacy_course_progress
        WHERE resolutionStatus = 'PENDING'
        ORDER BY id ASC
    """)
    fun getPendingLegacyCourseProgress(): Flow<List<LegacyCourseProgressEntity>>

    @Query("""
        SELECT * FROM legacy_course_progress
        WHERE courseId = :courseId
        LIMIT 1
    """)
    suspend fun getByCourseId(courseId: String): LegacyCourseProgressEntity?

    @Query("""
        UPDATE legacy_course_progress
        SET claimedByUserEmail = LOWER(TRIM(:userEmail)),
            resolutionStatus = 'CLAIMED',
            resolvedAt = :resolvedAt
        WHERE id = :id
        AND resolutionStatus = 'PENDING'
    """)
    suspend fun markClaimed(
        id: Long,
        userEmail: String,
        resolvedAt: Long = System.currentTimeMillis()
    ): Int

    @Query("""
        UPDATE legacy_course_progress
        SET resolutionStatus = 'DISCARDED',
            resolvedAt = :resolvedAt
        WHERE id = :id
        AND resolutionStatus = 'PENDING'
    """)
    suspend fun markDiscarded(
        id: Long,
        resolvedAt: Long = System.currentTimeMillis()
    ): Int
}
