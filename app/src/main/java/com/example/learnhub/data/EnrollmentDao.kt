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
}
