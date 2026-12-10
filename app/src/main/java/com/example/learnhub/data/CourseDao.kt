
package com.example.learnhub.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Delete
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface CourseDao {

    // Add a course to the database
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCourse(course: CourseEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCourseIfNotExists(course: CourseEntity)

    // Get all enrolled courses
    @Query("SELECT * FROM courses")
    fun getAllCourses(): Flow<List<CourseEntity>>

    // Delete a course using its title
    @Delete
    suspend fun deleteCourse(course: CourseEntity)

    // Update course progress
    @Query("UPDATE courses SET progress = :newProgress WHERE title = :courseTitle")
    suspend fun updateProgress(
        courseTitle: String,
        newProgress: Float
    )

    @Query("""
        SELECT * FROM courses
        ORDER BY title ASC
    """)
    fun getAllCoursesForManagement(): Flow<List<CourseEntity>>

    @Query("""
        UPDATE courses
        SET instructor = :instructor,
            description = :description,
            duration = :duration,
            category = :category
        WHERE title = :oldTitle
    """)
    suspend fun updateCourseDetails(
        oldTitle: String,
        instructor: String,
        description: String,
        duration: String,
        category: String
    )

    @Query("""
        DELETE FROM lesson_progress
        WHERE courseTitle = :courseTitle
    """)
    suspend fun deleteLessonProgressForCourse(courseTitle: String)

    @Query("""
        DELETE FROM quiz_results
        WHERE courseTitle = :courseTitle
    """)
    suspend fun deleteQuizResultsForCourse(courseTitle: String)

    @Query("""
        DELETE FROM courses
        WHERE title = :courseTitle
    """)
    suspend fun deleteCourseByTitle(courseTitle: String)

    @Query("""
        DELETE FROM enrollments
        WHERE courseTitle = :courseTitle
    """)
    suspend fun deleteEnrollmentsForCourse(courseTitle: String)

    @Transaction
    suspend fun deleteCourseAndRelatedData(courseTitle: String) {
        deleteLessonProgressForCourse(courseTitle)
        deleteQuizResultsForCourse(courseTitle)
        deleteEnrollmentsForCourse(courseTitle)
        deleteCourseByTitle(courseTitle)
    }
}
