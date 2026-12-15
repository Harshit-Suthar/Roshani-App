package com.example.learnhub.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface EnrollmentDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEnrollmentInternal(enrollment: EnrollmentEntity)

    @Query("""
        SELECT * FROM enrollments
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
        AND courseId = :courseId
        ORDER BY
            CASE WHEN userEmail = LOWER(TRIM(:userEmail)) THEN 0 ELSE 1 END ASC,
            progress DESC,
            enrolledAt ASC,
            userEmail ASC
    """)
    suspend fun getEnrollmentsForUserAndCourseOnce(
        userEmail: String,
        courseId: String
    ): List<EnrollmentEntity>

    @Query("""
        UPDATE enrollments
        SET userEmail = :newUserEmail,
            progress = :newProgress
        WHERE userEmail = :existingUserEmail
        AND courseId = :courseId
    """)
    suspend fun updateEnrollmentRecord(
        existingUserEmail: String,
        courseId: String,
        newUserEmail: String,
        newProgress: Float
    )

    @Transaction
    suspend fun insertEnrollment(enrollment: EnrollmentEntity) {
        val normalizedEmail = enrollment.userEmail.trim().lowercase()
        val existing = getEnrollmentsForUserAndCourseOnce(
            userEmail = normalizedEmail,
            courseId = enrollment.courseId
        )
        if (existing.isEmpty()) {
            insertEnrollmentInternal(enrollment.copy(userEmail = normalizedEmail))
        } else {
            val target = existing.first()
            val targetEmail = if (existing.any { it.userEmail == normalizedEmail }) {
                target.userEmail
            } else {
                normalizedEmail
            }
            val mergedProgress = maxOf(
                existing.maxOf { it.progress },
                enrollment.progress
            )
            updateEnrollmentRecord(
                existingUserEmail = target.userEmail,
                courseId = enrollment.courseId,
                newUserEmail = targetEmail,
                newProgress = mergedProgress
            )
        }
    }

    @Query("""
        SELECT * FROM enrollments
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
        ORDER BY enrolledAt DESC
    """)
    fun getEnrollmentsForUser(
        userEmail: String
    ): Flow<List<EnrollmentEntity>>

    @Query("""
        SELECT courseId FROM enrollments
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
    """)
    fun getEnrolledCourseIds(
        userEmail: String
    ): Flow<List<String>>

    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM enrollments
            WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
            AND courseId = :courseId
        )
    """)
    fun isEnrolled(
        userEmail: String,
        courseId: String
    ): Flow<Boolean>

    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM enrollments
            WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
            AND courseId = :courseId
        )
    """)
    suspend fun isEnrolledOnce(
        userEmail: String,
        courseId: String
    ): Boolean

    @Query("""
        UPDATE enrollments
        SET progress = :newProgress
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
        AND courseId = :courseId
    """)
    suspend fun updateEnrollmentProgress(
        userEmail: String,
        courseId: String,
        newProgress: Float
    )

    @Query("""
        DELETE FROM enrollments
        WHERE courseId = :courseId
    """)
    suspend fun deleteEnrollmentsForCourse(
        courseId: String
    )

    @Query("""
        SELECT * FROM enrollments
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
          AND courseId = :courseId
        LIMIT 1
    """)
    suspend fun getEnrollmentOnce(userEmail: String, courseId: String): EnrollmentEntity?

    @Query("""
        SELECT * FROM enrollments
        WHERE courseId = :courseId
          AND (:status IS NULL OR status = :status)
        ORDER BY enrolledAt DESC
    """)
    fun observeEnrollmentsForCourse(courseId: String, status: String? = null): Flow<List<EnrollmentEntity>>

    @Query("""
        SELECT * FROM enrollments
        WHERE (:status IS NULL OR status = :status)
        ORDER BY enrolledAt DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getAllEnrollmentsPaged(
        status: String? = null,
        limit: Int = 50,
        offset: Int = 0
    ): List<EnrollmentEntity>

    @Query("""
        UPDATE enrollments
        SET status = :status,
            completedAt = CASE WHEN :status = 'completed' THEN COALESCE(completedAt, :updatedAt) ELSE completedAt END,
            updatedAt = :updatedAt,
            syncStatus = :syncStatus
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
          AND courseId = :courseId
    """)
    suspend fun updateEnrollmentStatus(
        userEmail: String,
        courseId: String,
        status: String,
        updatedAt: Long = System.currentTimeMillis(),
        syncStatus: String = "LOCAL_ONLY"
    ): Int

    @Query("""
        UPDATE enrollments
        SET lastLessonId = :lastLessonId,
            lastAccessedAt = :accessedAt,
            updatedAt = :accessedAt,
            syncStatus = :syncStatus
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
          AND courseId = :courseId
    """)
    suspend fun updateLastAccessedLesson(
        userEmail: String,
        courseId: String,
        lastLessonId: String?,
        accessedAt: Long = System.currentTimeMillis(),
        syncStatus: String = "LOCAL_ONLY"
    ): Int

    @Query("""
        UPDATE enrollments
        SET progress = :newProgress,
            status = CASE
                WHEN :newProgress >= 1.0 AND status = 'active' THEN 'completed'
                ELSE status
            END,
            completedAt = CASE
                WHEN :newProgress >= 1.0 THEN COALESCE(completedAt, :updatedAt)
                ELSE completedAt
            END,
            updatedAt = :updatedAt,
            syncStatus = :syncStatus
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
          AND courseId = :courseId
    """)
    suspend fun updateEnrollmentProgressV13(
        userEmail: String,
        courseId: String,
        newProgress: Float,
        updatedAt: Long = System.currentTimeMillis(),
        syncStatus: String = "LOCAL_ONLY"
    ): Int

    @Query("""
        SELECT * FROM enrollments
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
          AND status IN ('active', 'completed')
        ORDER BY COALESCE(lastAccessedAt, enrolledAt) DESC
    """)
    fun observeActiveEnrollmentsForUser(userEmail: String): Flow<List<EnrollmentEntity>>

    @Query("""
        UPDATE enrollments
        SET syncStatus = :syncStatus,
            updatedAt = :updatedAt
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
          AND courseId = :courseId
    """)
    suspend fun updateEnrollmentSyncStatus(
        userEmail: String,
        courseId: String,
        syncStatus: String,
        updatedAt: Long = System.currentTimeMillis()
    )
}
