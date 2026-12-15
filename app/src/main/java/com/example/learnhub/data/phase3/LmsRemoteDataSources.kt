package com.example.learnhub.data.phase3

import com.example.learnhub.SupabaseClientProvider
import com.example.learnhub.lms.EnrollCourseRpcResult
import com.example.learnhub.lms.SubmitQuizAttemptRpcResult
import com.example.learnhub.lms.SupabaseAnnouncementDto
import com.example.learnhub.lms.SupabaseAnnouncementWriteDto
import com.example.learnhub.lms.SupabaseAssignmentDto
import com.example.learnhub.lms.SupabaseAssignmentSubmissionDto
import com.example.learnhub.lms.SupabaseAssignmentWriteDto
import com.example.learnhub.lms.SupabaseCourseSectionDto
import com.example.learnhub.lms.SupabaseCourseSectionWriteDto
import com.example.learnhub.lms.SupabaseEnrollmentDto
import com.example.learnhub.lms.SupabaseLessonDto
import com.example.learnhub.lms.SupabaseLessonProgressDto
import com.example.learnhub.lms.SupabaseLessonResourceDto
import com.example.learnhub.lms.SupabaseLessonResourceWriteDto
import com.example.learnhub.lms.SupabaseLessonWriteDto
import com.example.learnhub.lms.SupabaseQuizAttemptDto
import com.example.learnhub.lms.SupabaseQuizDto
import com.example.learnhub.lms.SupabaseQuizOptionWriteDto
import com.example.learnhub.lms.SupabaseQuizQuestionWriteDto
import com.example.learnhub.lms.SupabaseQuizWriteDto
import com.example.learnhub.lms.SupabaseStudentQuizOptionDto
import com.example.learnhub.lms.SupabaseStudentQuizQuestionDto
import com.example.learnhub.lms.SupabaseSubmissionInsertDto
import com.example.learnhub.lms.SupabaseSubmissionUpdateDto
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

interface LmsRemoteDataSource {
    // Curriculum (Module B)
    suspend fun fetchSections(courseId: String): List<SupabaseCourseSectionDto>
    suspend fun fetchSectionById(sectionId: String): SupabaseCourseSectionDto? = null
    suspend fun upsertSection(dto: SupabaseCourseSectionWriteDto): SupabaseCourseSectionDto =
        throw UnsupportedOperationException("Section upsert not implemented.")
    suspend fun deleteSection(sectionId: String): Boolean =
        throw UnsupportedOperationException("Section delete not implemented.")

    suspend fun fetchLessons(courseId: String): List<SupabaseLessonDto>
    suspend fun fetchLessonById(lessonId: String): SupabaseLessonDto? = null
    suspend fun upsertLesson(dto: SupabaseLessonWriteDto): SupabaseLessonDto =
        throw UnsupportedOperationException("Lesson upsert not implemented.")
    suspend fun deleteLesson(lessonId: String): Boolean =
        throw UnsupportedOperationException("Lesson delete not implemented.")

    suspend fun fetchResources(courseId: String): List<SupabaseLessonResourceDto>
    suspend fun upsertResource(dto: SupabaseLessonResourceWriteDto): SupabaseLessonResourceDto =
        throw UnsupportedOperationException("Resource upsert not implemented.")
    suspend fun deleteResource(resourceId: String): Boolean =
        throw UnsupportedOperationException("Resource delete not implemented.")

    // Enrollments (Module C)
    suspend fun enrollInCourse(courseId: String): EnrollCourseRpcResult
    suspend fun fetchMyEnrollments(userId: String): List<SupabaseEnrollmentDto>
    suspend fun fetchEnrollmentsForCourse(courseId: String): List<SupabaseEnrollmentDto> = emptyList()
    suspend fun cancelOwnEnrollment(userId: String, courseId: String): SupabaseEnrollmentDto? =
        throw UnsupportedOperationException("Cancel enrollment not implemented.")
    suspend fun updateEnrollmentStatusAsStaff(
        targetUserId: String,
        courseId: String,
        newStatus: String
    ): SupabaseEnrollmentDto? =
        throw UnsupportedOperationException("Staff enrollment status update not implemented.")

    // Lesson Progress (Module D)
    suspend fun fetchMyLessonProgress(userId: String): List<SupabaseLessonProgressDto> = emptyList()
    suspend fun upsertLessonProgress(dto: SupabaseLessonProgressDto): SupabaseLessonProgressDto =
        throw UnsupportedOperationException("Lesson progress upsert not implemented.")

    // Quizzes & Attempts (Module E)
    suspend fun fetchQuizzes(courseId: String): List<SupabaseQuizDto>
    suspend fun fetchQuizById(quizId: String): SupabaseQuizDto? = null
    suspend fun upsertQuiz(dto: SupabaseQuizWriteDto): SupabaseQuizDto =
        throw UnsupportedOperationException("Quiz upsert not implemented.")
    suspend fun deleteQuiz(quizId: String): Boolean =
        throw UnsupportedOperationException("Quiz delete not implemented.")
    suspend fun fetchStudentQuestions(quizId: String): List<SupabaseStudentQuizQuestionDto>
    suspend fun fetchStudentOptions(quizQuestionIds: List<String>): List<SupabaseStudentQuizOptionDto>
    suspend fun getQuizForStaff(quizId: String): JsonObject =
        throw UnsupportedOperationException("get_quiz_for_staff not implemented.")
    suspend fun upsertQuizQuestion(dto: SupabaseQuizQuestionWriteDto): SupabaseStudentQuizQuestionDto =
        throw UnsupportedOperationException("Quiz question upsert not implemented.")
    suspend fun replaceQuizOptions(
        questionId: String,
        quizId: String,
        courseId: String,
        options: List<SupabaseQuizOptionWriteDto>
    ): Boolean =
        throw UnsupportedOperationException("Quiz options replace not implemented.")
    suspend fun deleteQuizQuestion(questionId: String): Boolean =
        throw UnsupportedOperationException("Quiz question delete not implemented.")
    suspend fun submitQuizAttempt(quizId: String, answers: Map<String, String>): SubmitQuizAttemptRpcResult
    suspend fun submitQuizAttemptIdempotent(
        quizId: String,
        answers: Map<String, String>,
        clientRequestId: String
    ): SubmitQuizAttemptRpcResult = submitQuizAttempt(quizId, answers)
    suspend fun fetchMyQuizAttempts(userId: String): List<SupabaseQuizAttemptDto> = emptyList()

    // Assignments & Submissions (Module F)
    suspend fun fetchAssignments(courseId: String): List<SupabaseAssignmentDto>
    suspend fun fetchAssignmentById(assignmentId: String): SupabaseAssignmentDto? = null
    suspend fun upsertAssignment(dto: SupabaseAssignmentWriteDto): SupabaseAssignmentDto =
        throw UnsupportedOperationException("Assignment upsert not implemented.")
    suspend fun deleteAssignment(assignmentId: String): Boolean =
        throw UnsupportedOperationException("Assignment delete not implemented.")
    suspend fun fetchSubmissions(assignmentId: String): List<SupabaseAssignmentSubmissionDto>
    suspend fun fetchMySubmissions(userId: String): List<SupabaseAssignmentSubmissionDto> = emptyList()
    suspend fun insertSubmission(dto: SupabaseSubmissionInsertDto): SupabaseAssignmentSubmissionDto =
        throw UnsupportedOperationException("Submission insert not implemented.")
    suspend fun updateSubmission(
        submissionId: String,
        dto: SupabaseSubmissionUpdateDto
    ): SupabaseAssignmentSubmissionDto? =
        throw UnsupportedOperationException("Submission update not implemented.")
    suspend fun gradeSubmission(submissionId: String, score: Int, feedback: String, status: String): Boolean

    // Announcements (Module G)
    suspend fun fetchAnnouncements(limit: Long = 50, offset: Long = 0): List<SupabaseAnnouncementDto>
    suspend fun fetchAnnouncementById(id: String): SupabaseAnnouncementDto? = null
    suspend fun upsertAnnouncement(dto: SupabaseAnnouncementWriteDto): SupabaseAnnouncementDto =
        throw UnsupportedOperationException("Announcement upsert not implemented.")
    suspend fun deleteAnnouncement(id: String): Boolean =
        throw UnsupportedOperationException("Announcement delete not implemented.")
}

class PostgrestLmsRemoteDataSource : LmsRemoteDataSource {

    private val supabase get() = SupabaseClientProvider.client

    // ---- Module B: Curriculum ----

    override suspend fun fetchSections(courseId: String): List<SupabaseCourseSectionDto> =
        withContext(Dispatchers.IO) {
            supabase.from("course_sections").select {
                filter { eq("course_id", courseId) }
                order("sort_order", Order.ASCENDING)
            }.decodeList()
        }

    override suspend fun fetchSectionById(sectionId: String): SupabaseCourseSectionDto? =
        withContext(Dispatchers.IO) {
            supabase.from("course_sections").select {
                filter { eq("id", sectionId) }
                limit(1)
            }.decodeSingleOrNull()
        }

    override suspend fun upsertSection(dto: SupabaseCourseSectionWriteDto): SupabaseCourseSectionDto =
        withContext(Dispatchers.IO) {
            supabase.from("course_sections").upsert(dto) {
                select()
            }.decodeList<SupabaseCourseSectionDto>().first()
        }

    override suspend fun deleteSection(sectionId: String): Boolean =
        withContext(Dispatchers.IO) {
            supabase.from("course_sections").delete {
                select()
                filter { eq("id", sectionId) }
            }.decodeList<SupabaseCourseSectionDto>().isNotEmpty()
        }

    override suspend fun fetchLessons(courseId: String): List<SupabaseLessonDto> =
        withContext(Dispatchers.IO) {
            supabase.from("lessons").select {
                filter { eq("course_id", courseId) }
                order("sort_order", Order.ASCENDING)
            }.decodeList()
        }

    override suspend fun fetchLessonById(lessonId: String): SupabaseLessonDto? =
        withContext(Dispatchers.IO) {
            supabase.from("lessons").select {
                filter { eq("id", lessonId) }
                limit(1)
            }.decodeSingleOrNull()
        }

    override suspend fun upsertLesson(dto: SupabaseLessonWriteDto): SupabaseLessonDto =
        withContext(Dispatchers.IO) {
            supabase.from("lessons").upsert(dto) {
                select()
            }.decodeList<SupabaseLessonDto>().first()
        }

    override suspend fun deleteLesson(lessonId: String): Boolean =
        withContext(Dispatchers.IO) {
            supabase.from("lessons").delete {
                select()
                filter { eq("id", lessonId) }
            }.decodeList<SupabaseLessonDto>().isNotEmpty()
        }

    override suspend fun fetchResources(courseId: String): List<SupabaseLessonResourceDto> =
        withContext(Dispatchers.IO) {
            supabase.from("lesson_resources").select {
                filter { eq("course_id", courseId) }
                order("sort_order", Order.ASCENDING)
            }.decodeList()
        }

    override suspend fun upsertResource(dto: SupabaseLessonResourceWriteDto): SupabaseLessonResourceDto =
        withContext(Dispatchers.IO) {
            supabase.from("lesson_resources").upsert(dto) {
                select()
            }.decodeList<SupabaseLessonResourceDto>().first()
        }

    override suspend fun deleteResource(resourceId: String): Boolean =
        withContext(Dispatchers.IO) {
            supabase.from("lesson_resources").delete {
                select()
                filter { eq("id", resourceId) }
            }.decodeList<SupabaseLessonResourceDto>().isNotEmpty()
        }

    // ---- Module C: Enrollments ----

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

    override suspend fun fetchEnrollmentsForCourse(courseId: String): List<SupabaseEnrollmentDto> =
        withContext(Dispatchers.IO) {
            supabase.from("course_enrollments").select {
                filter { eq("course_id", courseId) }
                order("enrolled_at", Order.DESCENDING)
            }.decodeList()
        }

    override suspend fun cancelOwnEnrollment(userId: String, courseId: String): SupabaseEnrollmentDto? =
        withContext(Dispatchers.IO) {
            supabase.from("course_enrollments").update({
                set("status", "cancelled")
            }) {
                select()
                filter {
                    eq("user_id", userId)
                    eq("course_id", courseId)
                }
            }.decodeList<SupabaseEnrollmentDto>().firstOrNull()
        }

    override suspend fun updateEnrollmentStatusAsStaff(
        targetUserId: String,
        courseId: String,
        newStatus: String
    ): SupabaseEnrollmentDto? = withContext(Dispatchers.IO) {
        supabase.from("course_enrollments").update({
            set("status", newStatus)
        }) {
            select()
            filter {
                eq("user_id", targetUserId)
                eq("course_id", courseId)
            }
        }.decodeList<SupabaseEnrollmentDto>().firstOrNull()
    }

    // ---- Module D: Lesson Progress ----

    override suspend fun fetchMyLessonProgress(userId: String): List<SupabaseLessonProgressDto> =
        withContext(Dispatchers.IO) {
            supabase.from("lesson_progress").select {
                filter { eq("user_id", userId) }
                order("last_accessed_at", Order.DESCENDING)
            }.decodeList()
        }

    override suspend fun upsertLessonProgress(dto: SupabaseLessonProgressDto): SupabaseLessonProgressDto =
        withContext(Dispatchers.IO) {
            supabase.from("lesson_progress").upsert(dto) {
                select()
            }.decodeList<SupabaseLessonProgressDto>().first()
        }

    // ---- Module E: Quizzes ----

    override suspend fun fetchQuizzes(courseId: String): List<SupabaseQuizDto> =
        withContext(Dispatchers.IO) {
            supabase.from("quizzes").select {
                filter { eq("course_id", courseId) }
            }.decodeList()
        }

    override suspend fun fetchQuizById(quizId: String): SupabaseQuizDto? =
        withContext(Dispatchers.IO) {
            supabase.from("quizzes").select {
                filter { eq("id", quizId) }
                limit(1)
            }.decodeSingleOrNull()
        }

    override suspend fun upsertQuiz(dto: SupabaseQuizWriteDto): SupabaseQuizDto =
        withContext(Dispatchers.IO) {
            supabase.from("quizzes").upsert(dto) {
                select()
            }.decodeList<SupabaseQuizDto>().first()
        }

    override suspend fun deleteQuiz(quizId: String): Boolean =
        withContext(Dispatchers.IO) {
            supabase.from("quizzes").delete {
                select()
                filter { eq("id", quizId) }
            }.decodeList<SupabaseQuizDto>().isNotEmpty()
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

    override suspend fun getQuizForStaff(quizId: String): JsonObject =
        withContext(Dispatchers.IO) {
            supabase.postgrest.rpc(
                function = "get_quiz_for_staff",
                parameters = buildJsonObject { put("p_quiz_id", quizId) }
            ).decodeAs<JsonObject>()
        }

    override suspend fun upsertQuizQuestion(dto: SupabaseQuizQuestionWriteDto): SupabaseStudentQuizQuestionDto =
        withContext(Dispatchers.IO) {
            supabase.from("quiz_questions").upsert(dto) {
                select(
                    columns = Columns.list(
                        "id", "quiz_id", "course_id", "question_text", "question_type", "points", "sort_order"
                    )
                )
            }.decodeList<SupabaseStudentQuizQuestionDto>().first()
        }

    override suspend fun replaceQuizOptions(
        questionId: String,
        quizId: String,
        courseId: String,
        options: List<SupabaseQuizOptionWriteDto>
    ): Boolean = withContext(Dispatchers.IO) {
        require(questionId.isNotBlank()) { "questionId is required for atomic replace_quiz_options." }
        require(quizId.isNotBlank()) { "quizId is required for atomic replace_quiz_options." }
        require(courseId.isNotBlank()) { "courseId is required for atomic replace_quiz_options." }
        val optionsArray: JsonArray = buildJsonArray {
            options.forEach { opt ->
                add(
                    buildJsonObject {
                        put("id", opt.id)
                        put("question_id", opt.questionId)
                        put("course_id", opt.courseId)
                        put("option_text", opt.optionText)
                        put("is_correct", opt.isCorrect)
                        put("sort_order", opt.sortOrder)
                    }
                )
            }
        }
        val response = supabase.postgrest.rpc(
            function = "replace_quiz_options",
            parameters = buildJsonObject {
                put("p_question_id", questionId)
                put("p_quiz_id", quizId)
                put("p_course_id", courseId)
                put("p_options", optionsArray)
            }
        ).decodeAs<JsonObject>()
        val replacedCount = response["replaced_count"]?.jsonPrimitive?.intOrNull
            ?: response["replaced_count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        replacedCount != null && replacedCount == options.size
    }

    override suspend fun deleteQuizQuestion(questionId: String): Boolean =
        withContext(Dispatchers.IO) {
            supabase.from("quiz_questions").delete {
                filter { eq("id", questionId) }
            }
            true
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

    override suspend fun submitQuizAttemptIdempotent(
        quizId: String,
        answers: Map<String, String>,
        clientRequestId: String
    ): SubmitQuizAttemptRpcResult = withContext(Dispatchers.IO) {
        val answersJson = JsonObject(answers.mapValues { JsonPrimitive(it.value) })
        supabase.postgrest.rpc(
            function = "submit_quiz_attempt_idempotent",
            parameters = buildJsonObject {
                put("p_quiz_id", quizId)
                put("p_answers", answersJson)
                put("p_client_request_id", clientRequestId)
            }
        ).decodeList<SubmitQuizAttemptRpcResult>().first()
    }

    override suspend fun fetchMyQuizAttempts(userId: String): List<SupabaseQuizAttemptDto> =
        withContext(Dispatchers.IO) {
            supabase.from("quiz_attempts").select {
                filter { eq("user_id", userId) }
                order("started_at", Order.DESCENDING)
            }.decodeList()
        }

    // ---- Module F: Assignments & Submissions ----

    override suspend fun fetchAssignments(courseId: String): List<SupabaseAssignmentDto> =
        withContext(Dispatchers.IO) {
            supabase.from("assignments").select {
                filter { eq("course_id", courseId) }
                order("due_at", Order.ASCENDING, nullsFirst = false)
            }.decodeList()
        }

    override suspend fun fetchAssignmentById(assignmentId: String): SupabaseAssignmentDto? =
        withContext(Dispatchers.IO) {
            supabase.from("assignments").select {
                filter { eq("id", assignmentId) }
                limit(1)
            }.decodeSingleOrNull()
        }

    override suspend fun upsertAssignment(dto: SupabaseAssignmentWriteDto): SupabaseAssignmentDto =
        withContext(Dispatchers.IO) {
            supabase.from("assignments").upsert(dto) {
                select()
            }.decodeList<SupabaseAssignmentDto>().first()
        }

    override suspend fun deleteAssignment(assignmentId: String): Boolean =
        withContext(Dispatchers.IO) {
            supabase.from("assignments").delete {
                select()
                filter { eq("id", assignmentId) }
            }.decodeList<SupabaseAssignmentDto>().isNotEmpty()
        }

    override suspend fun fetchSubmissions(assignmentId: String): List<SupabaseAssignmentSubmissionDto> =
        withContext(Dispatchers.IO) {
            supabase.from("assignment_submissions").select {
                filter { eq("assignment_id", assignmentId) }
                order("submitted_at", Order.DESCENDING)
            }.decodeList()
        }

    override suspend fun fetchMySubmissions(userId: String): List<SupabaseAssignmentSubmissionDto> =
        withContext(Dispatchers.IO) {
            supabase.from("assignment_submissions").select {
                filter { eq("user_id", userId) }
                order("submitted_at", Order.DESCENDING)
            }.decodeList()
        }

    override suspend fun insertSubmission(dto: SupabaseSubmissionInsertDto): SupabaseAssignmentSubmissionDto =
        withContext(Dispatchers.IO) {
            supabase.from("assignment_submissions").insert(dto) {
                select()
            }.decodeList<SupabaseAssignmentSubmissionDto>().first()
        }

    override suspend fun updateSubmission(
        submissionId: String,
        dto: SupabaseSubmissionUpdateDto
    ): SupabaseAssignmentSubmissionDto? = withContext(Dispatchers.IO) {
        supabase.from("assignment_submissions").update(dto) {
            select()
            filter { eq("id", submissionId) }
        }.decodeList<SupabaseAssignmentSubmissionDto>().firstOrNull()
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

    // ---- Module G: Announcements ----

    override suspend fun fetchAnnouncements(limit: Long, offset: Long): List<SupabaseAnnouncementDto> =
        withContext(Dispatchers.IO) {
            supabase.from("announcements").select {
                order("published_at", Order.DESCENDING, nullsFirst = false)
                range(from = offset, to = offset + limit - 1)
            }.decodeList()
        }

    override suspend fun fetchAnnouncementById(id: String): SupabaseAnnouncementDto? =
        withContext(Dispatchers.IO) {
            supabase.from("announcements").select {
                filter { eq("id", id) }
                limit(1)
            }.decodeSingleOrNull()
        }

    override suspend fun upsertAnnouncement(dto: SupabaseAnnouncementWriteDto): SupabaseAnnouncementDto =
        withContext(Dispatchers.IO) {
            supabase.from("announcements").upsert(dto) {
                select()
            }.decodeList<SupabaseAnnouncementDto>().first()
        }

    override suspend fun deleteAnnouncement(id: String): Boolean =
        withContext(Dispatchers.IO) {
            supabase.from("announcements").delete {
                select()
                filter { eq("id", id) }
            }.decodeList<SupabaseAnnouncementDto>().isNotEmpty()
        }
}
