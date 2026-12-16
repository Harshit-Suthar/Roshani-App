package com.example.learnhub.data.phase3

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CourseSectionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSection(section: CourseSectionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSections(sections: List<CourseSectionEntity>)

    @Update
    suspend fun updateSection(section: CourseSectionEntity)

    @Query("SELECT * FROM course_sections WHERE courseId = :courseId ORDER BY sortOrder ASC, createdAt ASC")
    fun observeSectionsForCourse(courseId: String): Flow<List<CourseSectionEntity>>

    @Query("SELECT * FROM course_sections WHERE courseId = :courseId AND isPublished = 1 ORDER BY sortOrder ASC, createdAt ASC")
    fun observePublishedSectionsForCourse(courseId: String): Flow<List<CourseSectionEntity>>

    @Query("SELECT * FROM course_sections WHERE courseId = :courseId ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getSectionsForCourseOnce(courseId: String): List<CourseSectionEntity>

    @Query("SELECT * FROM course_sections WHERE id = :sectionId LIMIT 1")
    suspend fun getSectionByIdOnce(sectionId: String): CourseSectionEntity?

    @Query("UPDATE course_sections SET sortOrder = :sortOrder, updatedAt = :updatedAt WHERE id = :sectionId")
    suspend fun updateSortOrder(sectionId: String, sortOrder: Int, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE course_sections SET syncStatus = :syncStatus WHERE id = :sectionId")
    suspend fun updateSyncStatus(sectionId: String, syncStatus: String)

    @Query("DELETE FROM course_sections WHERE id = :sectionId")
    suspend fun deleteSectionById(sectionId: String)

    @Transaction
    suspend fun reorderSections(orderedIds: List<String>, updatedAt: Long = System.currentTimeMillis()) {
        orderedIds.forEachIndexed { index, id ->
            updateSortOrder(id, index, updatedAt)
        }
    }
}

@Dao
interface LessonDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLesson(lesson: LessonEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLessons(lessons: List<LessonEntity>)

    @Update
    suspend fun updateLesson(lesson: LessonEntity)

    @Query("SELECT * FROM lessons WHERE courseId = :courseId ORDER BY sortOrder ASC, createdAt ASC")
    fun observeLessonsForCourse(courseId: String): Flow<List<LessonEntity>>

    @Query("SELECT * FROM lessons WHERE courseId = :courseId AND isPublished = 1 ORDER BY sortOrder ASC, createdAt ASC")
    fun observePublishedLessonsForCourse(courseId: String): Flow<List<LessonEntity>>

    @Query("SELECT * FROM lessons WHERE sectionId = :sectionId ORDER BY sortOrder ASC, createdAt ASC")
    fun observeLessonsForSection(sectionId: String): Flow<List<LessonEntity>>

    @Query("""
        SELECT l.* FROM lessons l
        INNER JOIN course_sections s ON s.id = l.sectionId
        WHERE l.courseId = :courseId
        ORDER BY s.sortOrder ASC, l.sortOrder ASC, l.createdAt ASC
    """)
    suspend fun getOrderedLessonsForCourseOnce(courseId: String): List<LessonEntity>

    @Query("""
        SELECT l.* FROM lessons l
        INNER JOIN course_sections s ON s.id = l.sectionId
        WHERE l.courseId = :courseId
          AND l.isPublished = 1
          AND s.isPublished = 1
        ORDER BY s.sortOrder ASC, l.sortOrder ASC, l.createdAt ASC
    """)
    suspend fun getPublishedOrderedLessonsForCourseOnce(courseId: String): List<LessonEntity>

    @Query("SELECT * FROM lessons WHERE id = :lessonId LIMIT 1")
    suspend fun getLessonByIdOnce(lessonId: String): LessonEntity?

    @Query("""
        SELECT COUNT(*) FROM lessons l
        INNER JOIN course_sections s ON s.id = l.sectionId
        WHERE l.courseId = :courseId AND l.isPublished = 1 AND s.isPublished = 1
    """)
    suspend fun countPublishedLessonsForCourse(courseId: String): Int

    @Query("""
        SELECT COUNT(*) FROM lessons l
        INNER JOIN course_sections s ON s.id = l.sectionId
        WHERE l.courseId = :courseId AND l.isPublished = 1 AND s.isPublished = 1
    """)
    fun observePublishedLessonCountForCourse(courseId: String): Flow<Int>

    @Query("""
        SELECT l.* FROM lessons l
        INNER JOIN course_sections s ON s.id = l.sectionId
        WHERE l.courseId = :courseId
          AND (:publishedOnly = 0 OR (l.isPublished = 1 AND s.isPublished = 1))
          AND (:lessonType IS NULL OR l.lessonType = :lessonType)
          AND (
              :query = ''
              OR LOWER(l.title) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(l.description) LIKE '%' || LOWER(:query) || '%'
          )
        ORDER BY s.sortOrder ASC, l.sortOrder ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun searchLessonsPaged(
        courseId: String,
        query: String = "",
        lessonType: String? = null,
        publishedOnly: Boolean = true,
        limit: Int = 25,
        offset: Int = 0
    ): List<LessonEntity>

    @Query("UPDATE lessons SET sortOrder = :sortOrder, updatedAt = :updatedAt WHERE id = :lessonId")
    suspend fun updateSortOrder(lessonId: String, sortOrder: Int, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE lessons SET syncStatus = :syncStatus WHERE id = :lessonId")
    suspend fun updateSyncStatus(lessonId: String, syncStatus: String)

    @Query("DELETE FROM lessons WHERE id = :lessonId")
    suspend fun deleteLessonById(lessonId: String)

    @Transaction
    suspend fun reorderLessons(orderedIds: List<String>, updatedAt: Long = System.currentTimeMillis()) {
        orderedIds.forEachIndexed { index, id ->
            updateSortOrder(id, index, updatedAt)
        }
    }
}

@Dao
interface LessonResourceDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertResource(resource: LessonResourceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertResources(resources: List<LessonResourceEntity>)

    @Query("SELECT * FROM lesson_resources WHERE lessonId = :lessonId ORDER BY sortOrder ASC, createdAt ASC")
    fun observeResourcesForLesson(lessonId: String): Flow<List<LessonResourceEntity>>

    @Query("SELECT * FROM lesson_resources WHERE courseId = :courseId ORDER BY sortOrder ASC, createdAt ASC")
    fun observeResourcesForCourse(courseId: String): Flow<List<LessonResourceEntity>>

    @Query("SELECT * FROM lesson_resources WHERE lessonId = :lessonId ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getResourcesForLessonOnce(lessonId: String): List<LessonResourceEntity>

    @Query("UPDATE lesson_resources SET syncStatus = :syncStatus WHERE id = :resourceId")
    suspend fun updateSyncStatus(resourceId: String, syncStatus: String)

    @Query("DELETE FROM lesson_resources WHERE id = :resourceId")
    suspend fun deleteResourceById(resourceId: String)
}

@Dao
interface QuizDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuiz(quiz: QuizEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuizzes(quizzes: List<QuizEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuestion(question: QuizQuestionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuestions(questions: List<QuizQuestionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOption(option: QuizOptionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOptions(options: List<QuizOptionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttempt(attempt: QuizAttemptEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAnswers(answers: List<QuizAnswerEntity>)

    @Query("SELECT * FROM quizzes WHERE courseId = :courseId ORDER BY updatedAt DESC")
    fun observeQuizzesForCourse(courseId: String): Flow<List<QuizEntity>>

    @Query("SELECT * FROM quizzes WHERE courseId = :courseId AND isPublished = 1 ORDER BY updatedAt DESC")
    fun observePublishedQuizzesForCourse(courseId: String): Flow<List<QuizEntity>>

    @Query("SELECT * FROM quizzes WHERE id = :quizId LIMIT 1")
    suspend fun getQuizByIdOnce(quizId: String): QuizEntity?

    @Query("""
        SELECT * FROM quizzes
        WHERE (:courseId IS NULL OR courseId = :courseId)
          AND (:publishedOnly = 0 OR isPublished = 1)
          AND (
              :query = ''
              OR LOWER(title) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(instructions) LIKE '%' || LOWER(:query) || '%'
          )
        ORDER BY updatedAt DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun searchQuizzesPaged(
        courseId: String? = null,
        query: String = "",
        publishedOnly: Boolean = false,
        limit: Int = 20,
        offset: Int = 0
    ): List<QuizEntity>

    @Query("SELECT * FROM quiz_questions WHERE quizId = :quizId ORDER BY sortOrder ASC, createdAt ASC")
    fun observeQuestionsForQuiz(quizId: String): Flow<List<QuizQuestionEntity>>

    @Query("SELECT * FROM quiz_questions WHERE quizId = :quizId ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getQuestionsForQuizOnce(quizId: String): List<QuizQuestionEntity>

    @Query("SELECT * FROM quiz_options WHERE questionId = :questionId ORDER BY sortOrder ASC")
    suspend fun getOptionsForQuestionOnce(questionId: String): List<QuizOptionEntity>

    @Query("""
        SELECT o.* FROM quiz_options o
        INNER JOIN quiz_questions q ON q.id = o.questionId
        WHERE q.quizId = :quizId
        ORDER BY q.sortOrder ASC, o.sortOrder ASC
    """)
    suspend fun getOptionsForQuizOnce(quizId: String): List<QuizOptionEntity>

    @Query("DELETE FROM quiz_options WHERE questionId = :questionId")
    suspend fun deleteOptionsForQuestion(questionId: String)

    @Query("UPDATE quizzes SET syncStatus = :syncStatus WHERE id = :quizId")
    suspend fun updateSyncStatus(quizId: String, syncStatus: String)

    @Query("UPDATE quiz_questions SET syncStatus = :syncStatus WHERE id = :questionId")
    suspend fun updateQuestionSyncStatus(questionId: String, syncStatus: String)

    @Query("""
        UPDATE quiz_attempts
        SET syncStatus = :syncStatus
        WHERE id = :attemptId
          AND LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
    """)
    suspend fun updateAttemptSyncStatus(attemptId: String, userEmail: String, syncStatus: String)

    @Query("DELETE FROM quiz_questions WHERE id = :questionId")
    suspend fun deleteQuestionById(questionId: String)

    @Query("DELETE FROM quizzes WHERE id = :quizId")
    suspend fun deleteQuizById(quizId: String)

    @Query("""
        SELECT * FROM quiz_attempts
        WHERE quizId = :quizId AND LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
        ORDER BY startedAt DESC
    """)
    fun observeAttemptsForQuizAndUser(quizId: String, userEmail: String): Flow<List<QuizAttemptEntity>>

    @Query("""
        SELECT * FROM quiz_attempts
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
        ORDER BY startedAt DESC
        LIMIT :limit
    """)
    fun observeRecentAttemptsForUser(userEmail: String, limit: Int = 10): Flow<List<QuizAttemptEntity>>

    @Query("""
        SELECT * FROM quiz_attempts
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
        ORDER BY startedAt DESC
    """)
    suspend fun getAttemptsForUserOnce(userEmail: String): List<QuizAttemptEntity>

    @Query("""
        SELECT COUNT(*) FROM quiz_attempts
        WHERE quizId = :quizId AND LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail)) AND status = 'submitted'
    """)
    suspend fun countSubmittedAttempts(quizId: String, userEmail: String): Int

    @Query("SELECT * FROM quiz_answers WHERE attemptId = :attemptId")
    suspend fun getAnswersForAttemptOnce(attemptId: String): List<QuizAnswerEntity>

    @Transaction
    suspend fun replaceQuestionOptions(questionId: String, options: List<QuizOptionEntity>) {
        deleteOptionsForQuestion(questionId)
        upsertOptions(options)
    }

    @Transaction
    suspend fun saveAttemptWithAnswers(attempt: QuizAttemptEntity, answers: List<QuizAnswerEntity>) {
        upsertAttempt(attempt)
        upsertAnswers(answers)
    }
}

@Dao
interface AssignmentDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAssignment(assignment: AssignmentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAssignments(assignments: List<AssignmentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSubmission(submission: AssignmentSubmissionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSubmissions(submissions: List<AssignmentSubmissionEntity>)

    @Query("SELECT * FROM assignments WHERE courseId = :courseId ORDER BY COALESCE(dueAt, 9223372036854775807) ASC, createdAt DESC")
    fun observeAssignmentsForCourse(courseId: String): Flow<List<AssignmentEntity>>

    @Query("SELECT * FROM assignments WHERE courseId = :courseId AND isPublished = 1 ORDER BY COALESCE(dueAt, 9223372036854775807) ASC, createdAt DESC")
    fun observePublishedAssignmentsForCourse(courseId: String): Flow<List<AssignmentEntity>>

    @Query("""
        SELECT * FROM assignments
        WHERE (:courseId IS NULL OR courseId = :courseId)
          AND (:publishedOnly = 0 OR isPublished = 1)
          AND (
              :query = ''
              OR LOWER(title) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(description) LIKE '%' || LOWER(:query) || '%'
          )
        ORDER BY COALESCE(dueAt, 9223372036854775807) ASC, createdAt DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun searchAssignmentsPaged(
        courseId: String? = null,
        query: String = "",
        publishedOnly: Boolean = false,
        limit: Int = 20,
        offset: Int = 0
    ): List<AssignmentEntity>

    @Query("""
        SELECT a.* FROM assignments a
        INNER JOIN enrollments e ON e.courseId = a.courseId
        WHERE LOWER(TRIM(e.userEmail)) = LOWER(TRIM(:userEmail))
          AND e.status IN ('active', 'completed')
          AND a.isPublished = 1
          AND a.dueAt IS NOT NULL
          AND a.dueAt >= :fromTimeMs
        ORDER BY a.dueAt ASC
        LIMIT :limit
    """)
    fun observeUpcomingDeadlinesForUser(
        userEmail: String,
        fromTimeMs: Long,
        limit: Int = 5
    ): Flow<List<AssignmentEntity>>

    @Query("SELECT * FROM assignments WHERE id = :assignmentId LIMIT 1")
    suspend fun getAssignmentByIdOnce(assignmentId: String): AssignmentEntity?

    @Query("DELETE FROM assignments WHERE id = :assignmentId")
    suspend fun deleteAssignmentById(assignmentId: String)

    @Query("""
        SELECT * FROM assignment_submissions
        WHERE assignmentId = :assignmentId
          AND LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
        ORDER BY submittedAt DESC
    """)
    fun observeSubmissionsForAssignmentAndUser(
        assignmentId: String,
        userEmail: String
    ): Flow<List<AssignmentSubmissionEntity>>

    @Query("""
        SELECT * FROM assignment_submissions
        WHERE assignmentId = :assignmentId
        ORDER BY submittedAt DESC
    """)
    fun observeAllSubmissionsForAssignment(assignmentId: String): Flow<List<AssignmentSubmissionEntity>>

    @Query("""
        SELECT * FROM assignment_submissions
        WHERE LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
        ORDER BY submittedAt DESC
    """)
    fun observeSubmissionsForUser(userEmail: String): Flow<List<AssignmentSubmissionEntity>>

    @Query("SELECT * FROM assignment_submissions WHERE id = :submissionId LIMIT 1")
    suspend fun getSubmissionByIdOnce(submissionId: String): AssignmentSubmissionEntity?

    @Query("""
        SELECT * FROM assignment_submissions
        WHERE assignmentId = :assignmentId
          AND LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
        ORDER BY updatedAt DESC, submittedAt DESC
        LIMIT 1
    """)
    suspend fun getLatestSubmissionForAssignmentAndUserOnce(
        assignmentId: String,
        userEmail: String
    ): AssignmentSubmissionEntity?

    @Query("UPDATE assignments SET syncStatus = :syncStatus WHERE id = :assignmentId")
    suspend fun updateSyncStatus(assignmentId: String, syncStatus: String)

    @Query("""
        UPDATE assignment_submissions
        SET syncStatus = :syncStatus
        WHERE id = :submissionId
          AND LOWER(TRIM(userEmail)) = LOWER(TRIM(:userEmail))
    """)
    suspend fun updateSubmissionSyncStatus(submissionId: String, userEmail: String, syncStatus: String)

    @Query("DELETE FROM assignment_submissions WHERE id = :submissionId")
    suspend fun deleteSubmissionById(submissionId: String)

    @Transaction
    suspend fun replaceLocalSubmissionWithServer(
        localSubmissionId: String,
        serverSubmission: AssignmentSubmissionEntity
    ) {
        if (localSubmissionId != serverSubmission.id) {
            deleteSubmissionById(localSubmissionId)
        }
        upsertSubmission(serverSubmission)
    }

    @Query("""
        UPDATE assignment_submissions
        SET score = :score,
            feedback = :feedback,
            status = :status,
            gradedByUserId = :gradedByUserId,
            gradedAt = :gradedAt,
            updatedAt = :gradedAt,
            syncStatus = :syncStatus
        WHERE id = :submissionId
    """)
    suspend fun gradeSubmission(
        submissionId: String,
        score: Int,
        feedback: String,
        status: String,
        gradedByUserId: String?,
        gradedAt: Long = System.currentTimeMillis(),
        syncStatus: String = "LOCAL_ONLY"
    ): Int
}
