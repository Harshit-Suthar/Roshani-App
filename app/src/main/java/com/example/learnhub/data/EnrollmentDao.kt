package com.example.learnhub.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface EnrollmentDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEnrollment(enrollment: EnrollmentEntity)

    @Query("""
        SELECT * FROM enrollments
        WHERE LOWER(userEmail) = LOWER(:userEmail)
        ORDER BY enrolledAt DESC
    """)
    fun getEnrollmentsForUser(
        userEmail: String
    ): Flow<List<EnrollmentEntity>>

    @Query("""
        SELECT courseTitle FROM enrollments
        WHERE LOWER(userEmail) = LOWER(:userEmail)
    """)
    fun getEnrolledCourseTitles(
        userEmail: String
    ): Flow<List<String>>

    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM enrollments
            WHERE LOWER(userEmail) = LOWER(:userEmail)
            AND courseTitle = :courseTitle
        )
    """)
    fun isEnrolled(
        userEmail: String,
        courseTitle: String
    ): Flow<Boolean>

    @Query("""
        UPDATE enrollments
        SET progress = :newProgress
        WHERE LOWER(userEmail) = LOWER(:userEmail)
        AND courseTitle = :courseTitle
    """)
    suspend fun updateEnrollmentProgress(
        userEmail: String,
        courseTitle: String,
        newProgress: Float
    )

    @Query("""
        DELETE FROM enrollments
        WHERE courseTitle = :courseTitle
    """)
    suspend fun deleteEnrollmentsForCourse(
        courseTitle: String
    )
}
