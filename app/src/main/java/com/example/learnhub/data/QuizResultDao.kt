package com.example.learnhub.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface QuizResultDao {

    @Insert
    suspend fun insertQuizResultInternal(result: QuizResultEntity)

    // Save a new quiz attempt
    suspend fun insertQuizResult(result: QuizResultEntity) {
        insertQuizResultInternal(
            result.copy(userEmail = result.userEmail.trim().lowercase())
        )
    }

    // Retrieve quiz attempts for a particular course ID and user
    @Query("""
        SELECT * FROM quiz_results
        WHERE courseId = :courseId
        AND LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
        ORDER BY attemptDate DESC
    """)
    fun getResultsForCourse(
        courseId: String,
        userEmail: String
    ): Flow<List<QuizResultEntity>>

    // Retrieve all quiz attempts
    @Query("""
        SELECT * FROM quiz_results
        ORDER BY attemptDate DESC
    """)
    fun getAllQuizResults(): Flow<List<QuizResultEntity>>

    @Query("""
        SELECT * FROM quiz_results
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
        ORDER BY attemptDate DESC
        LIMIT :limit
    """)
    fun observeRecentResultsForUser(userEmail: String, limit: Int = 10): Flow<List<QuizResultEntity>>
}
