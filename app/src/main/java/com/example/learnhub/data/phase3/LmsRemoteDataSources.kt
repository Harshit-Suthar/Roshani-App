package com.example.learnhub.data.phase3

import com.example.learnhub.SupabaseClientProvider
import com.example.learnhub.lms.EnrollCourseRpcResult
import com.example.learnhub.lms.SubmitQuizAttemptRpcResult
import com.example.learnhub.lms.SupabaseAnnouncementDto
import com.example.learnhub.lms.SupabaseAssignmentDto
import com.example.learnhub.lms.SupabaseAssignmentSubmissionDto
import com.example.learnhub.lms.SupabaseCourseSectionDto
import com.example.learnhub.lms.SupabaseEnrollmentDto
import com.example.learnhub.lms.SupabaseLessonDto
import com.example.learnhub.lms.SupabaseLessonResourceDto
import com.example.learnhub.lms.SupabaseQuizDto
import com.example.learnhub.lms.SupabaseStudentQuizOptionDto
import com.example.learnhub.lms.SupabaseStudentQuizQuestionDto
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

interface LmsRemoteDataSource {
    suspend fun fetchSections(courseId: String): List<SupabaseCourseSectionDto>
    suspend fun fetchLessons(courseId: String): List<SupabaseLessonDto>
    suspend fun fetchResources(courseId: String): List<SupabaseLessonResourceDto>
    suspend fun enrollInCourse(courseId: String): EnrollCourseRpcResult
    suspend fun fetchMyEnrollments(userId: String): List<SupabaseEnrollmentDto>
    suspend fun fetchQuizzes(courseId: String): List<SupabaseQuizDto>
    suspend fun fetchStudentQuestions(quizId: String): List<SupabaseStudentQuizQuestionDto>
    suspend fun fetchStudentOptions(quizQuestionIds: List<String>): List<SupabaseStudentQuizOptionDto>
    suspend fun submitQuizAttempt(quizId: String, answers: Map<String, String>): SubmitQuizAttemptRpcResult
    suspend fun fetchAssignments(courseId: String): List<SupabaseAssignmentDto>
    suspend fun fetchSubmissions(assignmentId: String): List<SupabaseAssignmentSubmissionDto>
    suspend fun gradeSubmission(submissionId: String, score: Int, feedback: String, status: String): Boolean
    suspend fun fetchAnnouncements(limit: Long = 50, offset: Long = 0): List<SupabaseAnnouncementDto>
}

class PostgrestLmsRemoteDataSource : LmsRemoteDataSource {

    private val supabase get() = SupabaseClientProvider.client

    override suspend fun fetchSections(courseId: String): List<SupabaseCourseSectionDto> =
        withContext(Dispatchers.IO) {
            supabase.from("course_sections").select {
                filter { eq("course_id", courseId) }
                order("sort_order", Order.ASCENDING)
            }.decodeList()
        }

    override suspend fun fetchLessons(courseId: String): List<SupabaseLessonDto> =
        withContext(Dispatchers.IO) {
            supabase.from("lessons").select {
                filter { eq("course_id", courseId) }
                order("sort_order", Order.ASCENDING)
            }.decodeList()
        }

    override suspend fun fetchResources(courseId: String): List<SupabaseLessonResourceDto> =
        withContext(Dispatchers.IO) {
            supabase.from("lesson_resources").select {
                filter { eq("course_id", courseId) }
                order("sort_order", Order.ASCENDING)
            }.decodeList()
        }

    override suspend fun enrollInCourse(courseId: String): EnrollCourseRpcResult =
        withContext(Dispatchers.IO) {
            supabase.postgrest.rpc(
                function = "enroll_in_course",
                parameters = buildJsonObject { put("p_course_id", courseId) }
            ).decodeList<EnrollCourseRpcResult>().first()
        }

    override suspend fun fetchMyEnrollments(userId: String): List<SupabaseEnrollmentDto> =
        withContext(Dispatchers.IO) {
            supabase.from("course_enrollments").select {
                filter { eq("user_id", userId) }
                order("enrolled_at", Order.DESCENDING)
            }.decodeList()
        }

    override suspend fun fetchQuizzes(courseId: String): List<SupabaseQuizDto> =
        withContext(Dispatchers.IO) {
            supabase.from("quizzes").select {
                filter { eq("course_id", courseId) }
            }.decodeList()
        }

    override suspend fun fetchStudentQuestions(quizId: String): List<SupabaseStudentQuizQuestionDto> =
        withContext(Dispatchers.IO) {
            // Column-scoped SELECT avoids touching revoked `explanation` column
            supabase.from("quiz_questions").select(
                columns = Columns.list(
                    "id", "quiz_id", "course_id", "question_text", "question_type", "points", "sort_order"
                )
            ) {
                filter { eq("quiz_id", quizId) }
                order("sort_order", Order.ASCENDING)
            }.decodeList()
        }

    override suspend fun fetchStudentOptions(
        quizQuestionIds: List<String>
    ): List<SupabaseStudentQuizOptionDto> = withContext(Dispatchers.IO) {
        if (quizQuestionIds.isEmpty()) return@withContext emptyList()
        // CRITICAL: Never request `is_correct` from student client queries!
        supabase.from("quiz_options").select(
            columns = Columns.list("id", "question_id", "course_id", "option_text", "sort_order")
        ) {
            filter { isIn("question_id", quizQuestionIds) }
            order("sort_order", Order.ASCENDING)
        }.decodeList()
    }

    override suspend fun submitQuizAttempt(
        quizId: String,
        answers: Map<String, String>
    ): SubmitQuizAttemptRpcResult = withContext(Dispatchers.IO) {
        val answersJson = JsonObject(answers.mapValues { JsonPrimitive(it.value) })
        supabase.postgrest.rpc(
            function = "submit_quiz_attempt",
            parameters = buildJsonObject {
                put("p_quiz_id", quizId)
                put("p_answers", answersJson)
            }
        ).decodeList<SubmitQuizAttemptRpcResult>().first()
    }

    override suspend fun fetchAssignments(courseId: String): List<SupabaseAssignmentDto> =
        withContext(Dispatchers.IO) {
            supabase.from("assignments").select {
                filter { eq("course_id", courseId) }
                order("due_at", Order.ASCENDING, nullsFirst = false)
            }.decodeList()
        }

    override suspend fun fetchSubmissions(assignmentId: String): List<SupabaseAssignmentSubmissionDto> =
        withContext(Dispatchers.IO) {
            supabase.from("assignment_submissions").select {
                filter { eq("assignment_id", assignmentId) }
                order("submitted_at", Order.DESCENDING)
            }.decodeList()
        }

    override suspend fun gradeSubmission(
        submissionId: String,
        score: Int,
        feedback: String,
        status: String
    ): Boolean = withContext(Dispatchers.IO) {
        supabase.postgrest.rpc(
            function = "grade_assignment_submission",
            parameters = buildJsonObject {
                put("p_submission_id", submissionId)
                put("p_score", score)
                put("p_feedback", feedback)
                put("p_status", status)
            }
        ).decodeAs<Boolean>()
    }

    override suspend fun fetchAnnouncements(limit: Long, offset: Long): List<SupabaseAnnouncementDto> =
        withContext(Dispatchers.IO) {
            supabase.from("announcements").select {
                order("published_at", Order.DESCENDING, nullsFirst = false)
                range(from = offset, to = offset + limit - 1)
            }.decodeList()
        }
}
