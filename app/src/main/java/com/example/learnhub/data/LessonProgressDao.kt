
package com.example.learnhub.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LessonProgressDao {

    // Save a completed lesson
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun markLessonCompleted(progress: LessonProgressEntity)

    // Get all completed lesson IDs for a particular course
    @Query("""
        SELECT lessonId
        FROM lesson_progress
        WHERE courseTitle = :courseTitle
        AND completed = 1
    """)
    fun getCompletedLessonIds(courseTitle: String): Flow<List<Int>>

    // Mark a lesson as incomplete
    @Query("""
        DELETE FROM lesson_progress
        WHERE courseTitle = :courseTitle
        AND lessonId = :lessonId
    """)
    suspend fun markLessonIncomplete(
        courseTitle: String,
        lessonId: Int
    )

    // Count completed lessons in a particular course
    @Query("""
        SELECT COUNT(*)
        FROM lesson_progress
        WHERE courseTitle = :courseTitle
        AND completed = 1
    """)
    fun getCompletedCount(courseTitle: String): Flow<Int>
}
