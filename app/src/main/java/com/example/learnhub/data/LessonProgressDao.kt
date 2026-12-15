package com.example.learnhub.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface LessonProgressDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun markLessonCompletedInternal(progress: LessonProgressEntity)

    @Query("""
        SELECT * FROM lesson_progress
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
        AND courseId = :courseId
        AND lessonId = :lessonId
        ORDER BY
            CASE WHEN userEmail = LOWER(TRIM(:userEmail)) THEN 0 ELSE 1 END ASC,
            completed DESC,
            userEmail ASC
    """)
    suspend fun getLessonProgressForUserCourseAndLessonOnce(
        userEmail: String,
        courseId: String,
        lessonId: Int
    ): List<LessonProgressEntity>

    @Query("""
        UPDATE lesson_progress
        SET userEmail = :newUserEmail,
            lessonTitle = :lessonTitle,
            completed = :completed
        WHERE userEmail = :existingUserEmail
        AND courseId = :courseId
        AND lessonId = :lessonId
    """)
    suspend fun updateLessonProgressRecord(
        existingUserEmail: String,
        courseId: String,
        lessonId: Int,
        newUserEmail: String,
        lessonTitle: String,
        completed: Boolean
    )

    // Save a completed lesson for a user and course without duplicating mixed-case legacy rows
    @Transaction
    suspend fun markLessonCompleted(progress: LessonProgressEntity) {
        val normalizedEmail = progress.userEmail.trim().lowercase()
        val existing = getLessonProgressForUserCourseAndLessonOnce(
            userEmail = normalizedEmail,
            courseId = progress.courseId,
            lessonId = progress.lessonId
        )
        if (existing.isEmpty()) {
            markLessonCompletedInternal(progress.copy(userEmail = normalizedEmail))
        } else {
            val target = existing.first()
            val targetEmail = if (existing.any { it.userEmail == normalizedEmail }) {
                target.userEmail
            } else {
                normalizedEmail
            }
            val mergedCompleted = progress.completed || existing.any { it.completed }
            updateLessonProgressRecord(
                existingUserEmail = target.userEmail,
                courseId = progress.courseId,
                lessonId = progress.lessonId,
                newUserEmail = targetEmail,
                lessonTitle = progress.lessonTitle,
                completed = mergedCompleted
            )
        }
    }

    // Get all completed lesson IDs for a particular user and course
    @Query("""
        SELECT DISTINCT lessonId
        FROM lesson_progress
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
        AND courseId = :courseId
        AND completed = 1
    """)
    fun getCompletedLessonIds(
        userEmail: String,
        courseId: String
    ): Flow<List<Int>>

    // Mark a lesson as incomplete
    @Query("""
        DELETE FROM lesson_progress
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
        AND courseId = :courseId
        AND lessonId = :lessonId
    """)
    suspend fun markLessonIncomplete(
        userEmail: String,
        courseId: String,
        lessonId: Int
    )

    // Count completed lessons for a particular user and course
    @Query("""
        SELECT COUNT(DISTINCT lessonId)
        FROM lesson_progress
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
        AND courseId = :courseId
        AND completed = 1
    """)
    fun getCompletedCount(
        userEmail: String,
        courseId: String
    ): Flow<Int>

    @Query("""
        SELECT COUNT(DISTINCT COALESCE(lessonUuid, CAST(lessonId AS TEXT)))
        FROM lesson_progress
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
          AND courseId = :courseId
          AND completed = 1
    """)
    suspend fun countCompletedDistinctOnce(
        userEmail: String,
        courseId: String
    ): Int

    @Query("""
        SELECT lessonUuid FROM lesson_progress
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
          AND courseId = :courseId
          AND completed = 1
          AND lessonUuid IS NOT NULL
    """)
    fun observeCompletedLessonUuids(
        userEmail: String,
        courseId: String
    ): Flow<List<String>>

    @Query("""
        SELECT * FROM lesson_progress
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
          AND courseId = :courseId
          AND lessonUuid = :lessonUuid
        LIMIT 1
    """)
    suspend fun getProgressByLessonUuidOnce(
        userEmail: String,
        courseId: String,
        lessonUuid: String
    ): LessonProgressEntity?

    @Query("""
        SELECT * FROM lesson_progress
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
          AND courseId = :courseId
        ORDER BY lastAccessedAt DESC
        LIMIT 1
    """)
    suspend fun getMostRecentLessonForCourseOnce(
        userEmail: String,
        courseId: String
    ): LessonProgressEntity?

    @Query("""
        SELECT * FROM lesson_progress
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
        ORDER BY lastAccessedAt DESC
        LIMIT 1
    """)
    suspend fun getMostRecentLessonForUserOnce(userEmail: String): LessonProgressEntity?

    @Query("""
        SELECT * FROM lesson_progress
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
    """)
    suspend fun getAllProgressForUserOnce(userEmail: String): List<LessonProgressEntity>

    @Query("""
        UPDATE lesson_progress
        SET syncStatus = :syncStatus
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
          AND courseId = :courseId
          AND lessonUuid = :lessonUuid
    """)
    suspend fun updateSyncStatusByLessonUuid(
        userEmail: String,
        courseId: String,
        lessonUuid: String,
        syncStatus: String
    )
}
