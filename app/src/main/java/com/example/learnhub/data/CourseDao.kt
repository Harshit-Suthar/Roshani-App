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

    @Query("""
        UPDATE courses
        SET title = :title,
            instructor = :instructor,
            description = :description,
            duration = :duration,
            category = :category,
            createdAt = :createdAt,
            syncSource = :syncSource,
            status = COALESCE(:status, status),
            thumbnailUrl = :thumbnailUrl,
            instructorId = COALESCE(:instructorId, instructorId),
            enrollmentType = COALESCE(:enrollmentType, enrollmentType),
            updatedAt = COALESCE(:updatedAt, updatedAt)
        WHERE id = :courseId
    """)
    suspend fun updateCloudCourseMetadata(
        courseId: String,
        title: String,
        instructor: String,
        description: String,
        duration: String,
        category: String,
        createdAt: String?,
        syncSource: String,
        status: String? = null,
        thumbnailUrl: String? = null,
        instructorId: String? = null,
        enrollmentType: String? = null,
        updatedAt: Long? = null
    ): Int

    @Transaction
    suspend fun upsertCloudCourses(courses: List<CourseEntity>): Int {
        var upsertedCount = 0
        val seenIds = LinkedHashSet<String>()
        for (course in courses) {
            val trimmedId = course.id.trim()
            if (trimmedId.isEmpty() || !seenIds.add(trimmedId)) continue
            val normalizedCourse = course.copy(id = trimmedId)
            val existing = getCourseByIdOnce(trimmedId)
            if (existing == null) {
                insertCourseIfNotExists(normalizedCourse)
            } else {
                updateCloudCourseMetadata(
                    courseId = trimmedId,
                    title = normalizedCourse.title,
                    instructor = normalizedCourse.instructor,
                    description = normalizedCourse.description,
                    duration = normalizedCourse.duration,
                    category = normalizedCourse.category,
                    createdAt = normalizedCourse.createdAt ?: existing.createdAt,
                    syncSource = normalizedCourse.syncSource,
                    status = normalizedCourse.status,
                    thumbnailUrl = normalizedCourse.thumbnailUrl ?: existing.thumbnailUrl,
                    instructorId = normalizedCourse.instructorId ?: existing.instructorId,
                    enrollmentType = normalizedCourse.enrollmentType,
                    updatedAt = normalizedCourse.updatedAt ?: existing.updatedAt
                )
            }
            upsertedCount++
        }
        return upsertedCount
    }

    @Query("SELECT * FROM courses")
    suspend fun getAllCoursesOnce(): List<CourseEntity>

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
            archivedAt = :archivedAt,
            updatedAt = COALESCE(:updatedAt, updatedAt)
        WHERE id = :courseId
    """)
    suspend fun archiveCourse(
        courseId: String,
        archivedAt: Long = System.currentTimeMillis(),
        updatedAt: Long? = archivedAt
    )

    @Query("""
        UPDATE courses
        SET isArchived = 0,
            archivedAt = NULL,
            updatedAt = COALESCE(:updatedAt, updatedAt)
        WHERE id = :courseId
    """)
    suspend fun restoreCourse(
        courseId: String,
        updatedAt: Long? = System.currentTimeMillis()
    )

    @Query("""
        UPDATE courses
        SET title = :title,
            instructor = :instructor,
            description = :description,
            duration = :duration,
            category = :category,
            updatedAt = :updatedAt
        WHERE id = :courseId
    """)
    suspend fun updateCourseDetailsById(
        courseId: String,
        title: String,
        instructor: String,
        description: String,
        duration: String,
        category: String,
        updatedAt: Long = System.currentTimeMillis()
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
        SELECT (
            (SELECT COUNT(*) FROM enrollments WHERE courseId = :courseId) +
            (SELECT COUNT(*) FROM lesson_progress WHERE courseId = :courseId) +
            (SELECT COUNT(*) FROM quiz_results WHERE courseId = :courseId)
        )
    """)
    suspend fun countCourseDeletionBlockers(courseId: String): Int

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

    @Query("""
        UPDATE courses
        SET title = :title,
            instructor = :instructor,
            description = :description,
            duration = :duration,
            category = :category,
            status = :status,
            thumbnailUrl = :thumbnailUrl,
            instructorId = :instructorId,
            enrollmentType = :enrollmentType,
            updatedAt = :updatedAt
        WHERE id = :courseId
    """)
    suspend fun updateCourseMetadataV13(
        courseId: String,
        title: String,
        instructor: String,
        description: String,
        duration: String,
        category: String,
        status: String,
        thumbnailUrl: String?,
        instructorId: String?,
        enrollmentType: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE courses SET status = :status, updatedAt = :updatedAt WHERE id = :courseId")
    suspend fun updateCourseStatus(
        courseId: String,
        status: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("""
        SELECT DISTINCT category FROM courses
        WHERE isArchived = 0 AND (:publishedOnly = 0 OR status = 'published')
        ORDER BY category ASC
    """)
    fun observeCategories(publishedOnly: Boolean = true): Flow<List<String>>

    @Query("""
        SELECT * FROM courses
        WHERE (:includeArchived = 1 OR isArchived = 0)
          AND (:status IS NULL OR status = :status)
          AND (:category IS NULL OR LOWER(TRIM(category)) = LOWER(TRIM(:category)))
          AND (
              :query = ''
              OR LOWER(title) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(description) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(instructor) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(category) LIKE '%' || LOWER(:query) || '%'
          )
        ORDER BY isArchived ASC, title ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun searchCoursesPaged(
        query: String = "",
        category: String? = null,
        status: String? = null,
        includeArchived: Boolean = false,
        limit: Int = 20,
        offset: Int = 0
    ): List<CourseEntity>

    @Query("""
        SELECT COUNT(*) FROM courses
        WHERE (:includeArchived = 1 OR isArchived = 0)
          AND (:status IS NULL OR status = :status)
          AND (:category IS NULL OR LOWER(TRIM(category)) = LOWER(TRIM(:category)))
          AND (
              :query = ''
              OR LOWER(title) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(description) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(instructor) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(category) LIKE '%' || LOWER(:query) || '%'
          )
    """)
    suspend fun countCoursesMatching(
        query: String = "",
        category: String? = null,
        status: String? = null,
        includeArchived: Boolean = false
    ): Int
}
