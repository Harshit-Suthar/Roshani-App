package com.example.learnhub.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface CourseDao {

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

    @Query("""
        SELECT * FROM courses
        WHERE id = :courseId
        LIMIT 1
    """)
    suspend fun getCourseByIdOnce(courseId: String): CourseEntity?

    @Query("""
        SELECT * FROM courses
        WHERE title = :title
        ORDER BY isArchived ASC, id ASC
        LIMIT 1
    """)
    suspend fun getCourseByTitleOnce(title: String): CourseEntity?

    @Query("""
        SELECT COUNT(*) FROM courses
        WHERE title = :title
    """)
    suspend fun countCoursesByTitle(title: String): Int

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
        SET title = :title,
            instructor = :instructor,
            description = :description,
            duration = :duration,
            category = :category
        WHERE id = :courseId
    """)
    suspend fun updateCourseDetailsById(
        courseId: String,
        title: String,
        instructor: String,
        description: String,
        duration: String,
        category: String
    )

    @Query("""
        DELETE FROM lesson_progress
        WHERE courseId = :courseId
    """)
    suspend fun deleteLessonProgressForCourse(courseId: String)

    @Query("""
        DELETE FROM quiz_results
        WHERE courseId = :courseId
    """)
    suspend fun deleteQuizResultsForCourse(courseId: String)

    @Query("""
        DELETE FROM enrollments
        WHERE courseId = :courseId
    """)
    suspend fun deleteEnrollmentsForCourse(courseId: String)

    @Query("""
        UPDATE announcements
        SET courseId = NULL
        WHERE courseId = :courseId
    """)
    suspend fun clearAnnouncementCourseIds(courseId: String)

    @Query("""
        DELETE FROM courses
        WHERE id = :courseId
    """)
    suspend fun deleteCourseById(courseId: String)

    @Transaction
    suspend fun deleteCourseAndRelatedData(courseId: String) {
        deleteLessonProgressForCourse(courseId)
        deleteQuizResultsForCourse(courseId)
        deleteEnrollmentsForCourse(courseId)
        clearAnnouncementCourseIds(courseId)
        deleteCourseById(courseId)
    }
}
