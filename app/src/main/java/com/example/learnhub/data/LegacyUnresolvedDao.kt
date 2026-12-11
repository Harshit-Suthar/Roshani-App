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
            entry.copy(userEmail = entry.userEmail.trim().lowercase())
        )
    }

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertUnresolvedLessonProgressInternal(entry: LegacyUnresolvedLessonProgressEntity)

    suspend fun insertUnresolvedLessonProgress(entry: LegacyUnresolvedLessonProgressEntity) {
        insertUnresolvedLessonProgressInternal(
            entry.copy(claimedByUserEmail = entry.claimedByUserEmail?.trim()?.lowercase())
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
}
