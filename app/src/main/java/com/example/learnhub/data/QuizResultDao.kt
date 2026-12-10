package com.example.learnhub.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface QuizResultDao {

    // Save a new quiz attempt
    @Insert
    suspend fun insertQuizResult(result: QuizResultEntity)

    // Retrieve quiz attempts for a particular course and user
    @Query("""
        SELECT * FROM quiz_results
        WHERE courseTitle = :courseTitle
        AND LOWER(userEmail) = LOWER(:userEmail)
        ORDER BY attemptDate DESC
    """)
    fun getResultsForCourse(
        courseTitle: String,
        userEmail: String
    ): Flow<List<QuizResultEntity>>

    // Retrieve all quiz attempts
    @Query("""
        SELECT * FROM quiz_results
        ORDER BY attemptDate DESC
    """)
    fun getAllQuizResults(): Flow<List<QuizResultEntity>>
}
