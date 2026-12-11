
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

    // Get all active (non-archived) courses
    @Query("""
        SELECT * FROM courses
        WHERE isArchived = 0
        ORDER BY title ASC
    """)
    fun getAllCourses(): Flow<List<CourseEntity>>

    // Delete a course
    @Delete
    suspend fun deleteCourse(course: CourseEntity)

    @Query("""
        SELECT * FROM courses
        ORDER BY isArchived ASC, title ASC
    """)
    fun getAllCoursesForManagement(): Flow<List<CourseEntity>>

    @Query("""
        UPDATE courses
        SET isArchived = 1,
            archivedAt = :archivedAt
        WHERE id = :courseId
    """)
    suspend fun archiveCourse(
        courseId: String,
        archivedAt: Long = System.currentTimeMillis()
    )

    @Query("""
        UPDATE courses
        SET isArchived = 0,
            archivedAt = NULL
        WHERE id = :courseId
    """)
    suspend fun restoreCourse(courseId: String)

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
