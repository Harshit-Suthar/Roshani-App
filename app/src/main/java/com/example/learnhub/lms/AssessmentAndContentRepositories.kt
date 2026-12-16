package com.example.learnhub.lms

import com.example.learnhub.data.AnnouncementDao
import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.data.CourseDao
import com.example.learnhub.data.EnrollmentDao
import com.example.learnhub.data.LessonProgressDao
import com.example.learnhub.data.phase3.AssignmentDao
import com.example.learnhub.data.phase3.AssignmentEntity
import com.example.learnhub.data.phase3.AssignmentSubmissionEntity
import com.example.learnhub.data.phase3.LessonDao
import com.example.learnhub.data.phase3.LmsRemoteDataSource
import com.example.learnhub.data.phase3.QuizAnswerEntity
import com.example.learnhub.data.phase3.QuizAttemptEntity
import com.example.learnhub.data.phase3.QuizDao
import com.example.learnhub.data.phase3.QuizEntity
import com.example.learnhub.data.phase3.QuizOptionEntity
import com.example.learnhub.data.phase3.QuizQuestionEntity
import com.example.learnhub.sync.AnnouncementSyncPayload
import com.example.learnhub.sync.AssignmentSubmissionSyncPayload
import com.example.learnhub.sync.GradeSubmissionSyncPayload
import com.example.learnhub.sync.LmsSyncEnqueuer
import com.example.learnhub.sync.QuizAttemptSubmitPayload
import com.example.learnhub.sync.QuizOptionSyncPayload
import com.example.learnhub.sync.QuizQuestionSyncPayload
import com.example.learnhub.sync.RetryClassifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import java.util.UUID

/** Student-safe option view model: never exposes `isCorrect` before submission. */
data class StudentQuizOption(
    val id: String,
    val questionId: String,
    val optionText: String,
    val sortOrder: Int
)

data class StudentQuizQuestion(
    val id: String,
    val quizId: String,
    val questionText: String,
    val questionType: String,
    val points: Int,
    val sortOrder: Int,
    val options: List<StudentQuizOption>
)

data class QuizAttemptSummary(
    val attempt: QuizAttemptEntity,
    val remainingAttempts: Int
)

class QuizRepository(
    private val courseDao: CourseDao,
    private val quizDao: QuizDao,
    private val enrollmentDao: EnrollmentDao,
    private val remoteDataSource: LmsRemoteDataSource? = null,
    private val syncEnqueuer: LmsSyncEnqueuer? = null
) {
    fun observeQuizzesForCourse(courseId: String, includeUnpublished: Boolean): Flow<List<QuizEntity>> =
        if (includeUnpublished) quizDao.observeQuizzesForCourse(courseId)
        else quizDao.observePublishedQuizzesForCourse(courseId)

    fun observeQuestionsForQuiz(quizId: String): Flow<List<QuizQuestionEntity>> =
        quizDao.observeQuestionsForQuiz(quizId)

    fun observeAttemptsForQuizAndUser(quizId: String, userEmail: String): Flow<List<QuizAttemptEntity>> =
        quizDao.observeAttemptsForQuizAndUser(quizId, userEmail.trim().lowercase())

    suspend fun searchQuizzes(
        courseId: String? = null,
        query: String = "",
        publishedOnly: Boolean = true,
        page: Int = 0,
        pageSize: Int = 20
    ): PageResult<QuizEntity> = withContext(Dispatchers.IO) {
        val safePage = page.coerceAtLeast(0)
        val safeSize = pageSize.coerceIn(1, 100)
        val rows = quizDao.searchQuizzesPaged(
            courseId = courseId,
            query = query.trim(),
            publishedOnly = publishedOnly,
            limit = safeSize + 1,
            offset = safePage * safeSize
        )
        val hasMore = rows.size > safeSize
        PageResult(if (hasMore) rows.take(safeSize) else rows, safePage, safeSize, hasMore)
    }

    suspend fun saveQuiz(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        courseId: String,
        quizId: String? = null,
        lessonId: String? = null,
        title: String,
        instructions: String,
        passingPercentage: Float,
        maxAttempts: Int,
        isPublished: Boolean,
        availableFrom: Long? = null,
        availableUntil: Long? = null
    ): LmsResult<QuizEntity> = withContext(Dispatchers.IO) {
        val course = courseDao.getCourseByIdOnce(courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canManageQuiz(actorRole, actorUserId, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to manage quizzes.", LmsErrorCode.UNAUTHORIZED)
        }
        if (title.isBlank()) return@withContext LmsResult.Failure("Quiz title cannot be empty.", LmsErrorCode.VALIDATION)
        if (passingPercentage !in 0f..100f) {
            return@withContext LmsResult.Failure("Passing percentage must be between 0 and 100.", LmsErrorCode.VALIDATION)
        }
        if (maxAttempts < 1) {
            return@withContext LmsResult.Failure("Maximum attempts must be at least 1.", LmsErrorCode.VALIDATION)
        }
        if (availableFrom != null && availableUntil != null && availableUntil < availableFrom) {
            return@withContext LmsResult.Failure("End date cannot be earlier than start date.", LmsErrorCode.VALIDATION)
        }
        val queued = syncEnqueuer != null && !actorUserId.isNullOrBlank()
        val existing = quizId?.let { quizDao.getQuizByIdOnce(it) }
        val entity = QuizEntity(
            id = existing?.id ?: quizId ?: UUID.randomUUID().toString(),
            courseId = courseId,
            lessonId = lessonId,
            title = title.trim(),
            instructions = instructions.trim(),
            passingPercentage = passingPercentage,
            maxAttempts = maxAttempts,
            isPublished = isPublished,
            availableFrom = availableFrom,
            availableUntil = availableUntil,
            createdByUserId = existing?.createdByUserId ?: actorUserId,
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            syncStatus = if (queued) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
        )
        quizDao.upsertQuiz(entity)
        if (queued) {
            syncEnqueuer.enqueueQuizUpsert(
                ownerUserId = actorUserId,
                ownerEmail = actorEmail.orEmpty(),
                quiz = entity,
                isCreate = existing == null,
                baseUpdatedAt = existing?.updatedAt
            )
        }
        LmsResult.Success(entity)
    }

    suspend fun saveQuestionWithOptions(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        quizId: String,
        questionId: String? = null,
        questionText: String,
        questionType: String,
        explanation: String = "",
        points: Int = 1,
        options: List<Pair<String, Boolean>>
    ): LmsResult<QuizQuestionEntity> = withContext(Dispatchers.IO) {
        val quiz = quizDao.getQuizByIdOnce(quizId)
            ?: return@withContext LmsResult.Failure("Quiz not found.", LmsErrorCode.NOT_FOUND)
        val course = courseDao.getCourseByIdOnce(quiz.courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canManageQuiz(actorRole, actorUserId, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to edit quiz questions.", LmsErrorCode.UNAUTHORIZED)
        }
        if (questionText.isBlank()) {
            return@withContext LmsResult.Failure("Question text cannot be empty.", LmsErrorCode.VALIDATION)
        }
        if (!QuestionType.isValid(questionType)) {
            return@withContext LmsResult.Failure("Invalid question type '$questionType'.", LmsErrorCode.VALIDATION)
        }
        if (points < 1) return@withContext LmsResult.Failure("Points must be at least 1.", LmsErrorCode.VALIDATION)
        val cleanOptions = options.map { it.first.trim() to it.second }.filter { it.first.isNotEmpty() }
        if (cleanOptions.size < 2) {
            return@withContext LmsResult.Failure("At least 2 non-empty answer options are required.", LmsErrorCode.VALIDATION)
        }
        if (cleanOptions.count { it.second } != 1) {
            return@withContext LmsResult.Failure("Exactly 1 option must be marked as correct.", LmsErrorCode.VALIDATION)
        }
        val existingQuestions = quizDao.getQuestionsForQuizOnce(quizId)
        val resolvedQId = questionId ?: UUID.randomUUID().toString()
        val existing = existingQuestions.firstOrNull { it.id == resolvedQId }
        val queued = syncEnqueuer != null && !actorUserId.isNullOrBlank()
        val qEntity = QuizQuestionEntity(
            id = resolvedQId,
            quizId = quizId,
            courseId = quiz.courseId,
            questionText = questionText.trim(),
            questionType = questionType.lowercase(),
            explanation = explanation.trim(),
            points = points,
            sortOrder = existing?.sortOrder ?: existingQuestions.size,
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            syncStatus = if (queued) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
        )
        quizDao.upsertQuestion(qEntity)
        val optionEntities = cleanOptions.mapIndexed { idx, (text, isCorrect) ->
            QuizOptionEntity(
                questionId = resolvedQId,
                courseId = quiz.courseId,
                optionText = text,
                isCorrect = isCorrect,
                sortOrder = idx
            )
        }
        quizDao.replaceQuestionOptions(resolvedQId, optionEntities)
        if (queued) {
            syncEnqueuer!!.enqueueQuizQuestionUpsert(
                ownerUserId = actorUserId!!,
                ownerEmail = actorEmail.orEmpty(),
                payload = QuizQuestionSyncPayload(
                    id = qEntity.id,
                    quizId = qEntity.quizId,
                    courseId = qEntity.courseId,
                    questionText = qEntity.questionText,
                    questionType = qEntity.questionType,
                    explanation = qEntity.explanation,
                    points = qEntity.points,
                    sortOrder = qEntity.sortOrder,
                    options = optionEntities.map {
                        QuizOptionSyncPayload(
                            id = it.id,
                            questionId = it.questionId,
                            courseId = it.courseId,
                            optionText = it.optionText,
                            isCorrect = it.isCorrect ?: false,
                            sortOrder = it.sortOrder
                        )
                    }
                )
            )
        }
        LmsResult.Success(qEntity)
    }

    suspend fun deleteQuestion(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        quizId: String,
        questionId: String
    ): LmsResult<Unit> = withContext(Dispatchers.IO) {
        val quiz = quizDao.getQuizByIdOnce(quizId)
            ?: return@withContext LmsResult.Failure("Quiz not found.", LmsErrorCode.NOT_FOUND)
        val course = courseDao.getCourseByIdOnce(quiz.courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canManageQuiz(actorRole, actorUserId, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to delete quiz questions.", LmsErrorCode.UNAUTHORIZED)
        }
        quizDao.deleteQuestionById(questionId)
        if (syncEnqueuer != null && !actorUserId.isNullOrBlank()) {
            syncEnqueuer.enqueueQuizQuestionDelete(actorUserId, actorEmail.orEmpty(), questionId)
        }
        LmsResult.Success(Unit)
    }

    /** Returns questions and options WITHOUT exposing `isCorrect` or `explanation`. */
    suspend fun getStudentQuizQuestions(quizId: String): List<StudentQuizQuestion> = withContext(Dispatchers.IO) {
        val questions = quizDao.getQuestionsForQuizOnce(quizId)
        val optionsByQuestion = quizDao.getOptionsForQuizOnce(quizId).groupBy { it.questionId }
        questions.map { q ->
            StudentQuizQuestion(
                id = q.id,
                quizId = q.quizId,
                questionText = q.questionText,
                questionType = q.questionType,
                points = q.points,
                sortOrder = q.sortOrder,
                options = optionsByQuestion[q.id].orEmpty().map { o ->
                    StudentQuizOption(
                        id = o.id,
                        questionId = o.questionId,
                        optionText = o.optionText,
                        sortOrder = o.sortOrder
                    )
                }
            )
        }
    }

    suspend fun submitQuizAttempt(
        userEmail: String,
        userId: String?,
        userRole: String?,
        quizId: String,
        selectedOptionByQuestionId: Map<String, String>,
        preferServerGrading: Boolean = false
    ): LmsResult<QuizAttemptSummary> = withContext(Dispatchers.IO) {
        val cleanEmail = userEmail.trim().lowercase()
        val quiz = quizDao.getQuizByIdOnce(quizId)
            ?: return@withContext LmsResult.Failure("Quiz not found.", LmsErrorCode.NOT_FOUND)
        val course = courseDao.getCourseByIdOnce(quiz.courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        val isManager = LmsAuthorization.canManageQuiz(userRole, userId, cleanEmail, course)
        if (!quiz.isPublished && !isManager) {
            return@withContext LmsResult.Failure("This quiz is not currently published.", LmsErrorCode.UNAUTHORIZED)
        }
        val enrollment = enrollmentDao.getEnrollmentOnce(cleanEmail, quiz.courseId)
        if (!isManager && (enrollment == null || enrollment.status !in EnrollmentStatus.ACTIVE_LIKE)) {
            return@withContext LmsResult.Failure("You must be enrolled in this course to take this quiz.", LmsErrorCode.UNAUTHORIZED)
        }
        val now = System.currentTimeMillis()
        if (quiz.availableFrom != null && now < quiz.availableFrom) {
            return@withContext LmsResult.Failure("This quiz is not yet open.", LmsErrorCode.VALIDATION)
        }
        if (quiz.availableUntil != null && now > quiz.availableUntil) {
            return@withContext LmsResult.Failure("The quiz deadline has passed.", LmsErrorCode.VALIDATION)
        }
        val usedAttempts = quizDao.countSubmittedAttempts(quizId, cleanEmail)
        if (usedAttempts >= quiz.maxAttempts) {
            return@withContext LmsResult.Failure("Maximum attempts (${quiz.maxAttempts}) reached.", LmsErrorCode.VALIDATION)
        }

        // Idempotent server-side grading path when synced with Supabase
        val clientRequestId = UUID.randomUUID().toString()
        if (preferServerGrading && remoteDataSource != null && quiz.syncStatus == SyncStatus.SYNCED) {
            return@withContext try {
                val rpc = remoteDataSource.submitQuizAttemptIdempotent(
                    quizId = quizId,
                    answers = selectedOptionByQuestionId,
                    clientRequestId = clientRequestId
                )
                val attempt = QuizAttemptEntity(
                    id = rpc.attemptId,
                    quizId = quizId,
                    courseId = quiz.courseId,
                    userEmail = cleanEmail,
                    userId = userId,
                    status = "submitted",
                    totalQuestions = rpc.totalQuestions,
                    correctAnswers = rpc.correctAnswers,
                    incorrectAnswers = rpc.incorrectAnswers,
                    unanswered = rpc.unanswered,
                    scorePoints = rpc.scorePoints,
                    maxPoints = rpc.maxPoints,
                    percentage = rpc.percentage,
                    passed = rpc.passed,
                    startedAt = now,
                    submittedAt = now,
                    syncStatus = SyncStatus.SYNCED
                )
                quizDao.upsertAttempt(attempt)
                LmsResult.Success(QuizAttemptSummary(attempt, (quiz.maxAttempts - usedAttempts - 1).coerceAtLeast(0)))
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val retryable = RetryClassifier.classify(e).isRetryable
                if (retryable && syncEnqueuer != null && !userId.isNullOrBlank()) {
                    syncEnqueuer.enqueueQuizAttemptSubmit(
                        ownerUserId = userId,
                        ownerEmail = cleanEmail,
                        payload = QuizAttemptSubmitPayload(
                            localAttemptId = clientRequestId,
                            quizId = quizId,
                            courseId = quiz.courseId,
                            clientRequestId = clientRequestId,
                            answersByQuestionId = selectedOptionByQuestionId
                        )
                    )
                    LmsResult.Failure(
                        "You are offline. Your quiz submission has been queued securely and will be graded automatically when back online.",
                        LmsErrorCode.NETWORK,
                        e
                    )
                } else {
                    LmsResult.Failure(e.message ?: "Server grading failed.", LmsErrorCode.NETWORK, e)
                }
            }
        }

        // Local-only grading path (fails closed if answer keys are absent on device)
        val questions = quizDao.getQuestionsForQuizOnce(quizId)
        val optionsByQuestion = quizDao.getOptionsForQuizOnce(quizId).groupBy { it.questionId }
        val hasKeys = optionsByQuestion.values.all { list -> list.any { it.isCorrect != null } }
        if (!hasKeys && questions.isNotEmpty()) {
            if (syncEnqueuer != null && !userId.isNullOrBlank() && quiz.syncStatus == SyncStatus.SYNCED) {
                syncEnqueuer.enqueueQuizAttemptSubmit(
                    ownerUserId = userId,
                    ownerEmail = cleanEmail,
                    payload = QuizAttemptSubmitPayload(
                        localAttemptId = clientRequestId,
                        quizId = quizId,
                        courseId = quiz.courseId,
                        clientRequestId = clientRequestId,
                        answersByQuestionId = selectedOptionByQuestionId
                    )
                )
            }
            return@withContext LmsResult.Failure(
                "Answer verification requires a live connection for this cloud quiz.",
                LmsErrorCode.NETWORK
            )
        }

        var correct = 0
        var incorrect = 0
        var unanswered = 0
        var scorePoints = 0
        var maxPoints = 0
        val attemptId = UUID.randomUUID().toString()
        val answerEntities = mutableListOf<QuizAnswerEntity>()

        for (q in questions) {
            maxPoints += q.points
            val chosenId = selectedOptionByQuestionId[q.id]
            val opts = optionsByQuestion[q.id].orEmpty()
            val chosenOpt = chosenId?.let { id -> opts.firstOrNull { it.id == id } }
            val isCorrect = when {
                chosenOpt == null -> {
                    unanswered++
                    false
                }
                chosenOpt.isCorrect == true -> {
                    correct++
                    scorePoints += q.points
                    true
                }
                else -> {
                    incorrect++
                    false
                }
            }
            answerEntities += QuizAnswerEntity(
                attemptId = attemptId,
                questionId = q.id,
                selectedOptionId = chosenOpt?.id,
                isCorrect = isCorrect
            )
        }

        val pct = if (maxPoints > 0) (scorePoints.toFloat() / maxPoints.toFloat()) * 100f else 0f
        val passed = pct >= quiz.passingPercentage
        val attempt = QuizAttemptEntity(
            id = attemptId,
            quizId = quizId,
            courseId = quiz.courseId,
            userEmail = cleanEmail,
            userId = userId,
            status = "submitted",
            totalQuestions = questions.size,
            correctAnswers = correct,
            incorrectAnswers = incorrect,
            unanswered = unanswered,
            scorePoints = scorePoints,
            maxPoints = maxPoints,
            percentage = pct,
            passed = passed,
            startedAt = now,
            submittedAt = now,
            syncStatus = SyncStatus.LOCAL_ONLY
        )
        quizDao.saveAttemptWithAnswers(attempt, answerEntities)
        LmsResult.Success(QuizAttemptSummary(attempt, (quiz.maxAttempts - usedAttempts - 1).coerceAtLeast(0)))
    }
}

class AssignmentRepository(
    private val courseDao: CourseDao,
    private val assignmentDao: AssignmentDao,
    private val enrollmentDao: EnrollmentDao,
    private val syncEnqueuer: LmsSyncEnqueuer? = null
) {
    fun observeAssignmentsForCourse(courseId: String, includeUnpublished: Boolean): Flow<List<AssignmentEntity>> =
        if (includeUnpublished) assignmentDao.observeAssignmentsForCourse(courseId)
        else assignmentDao.observePublishedAssignmentsForCourse(courseId)

    fun observeStudentSubmissions(assignmentId: String, userEmail: String): Flow<List<AssignmentSubmissionEntity>> =
        assignmentDao.observeSubmissionsForAssignmentAndUser(assignmentId, userEmail.trim().lowercase())

    fun observeAllSubmissionsForAssignment(assignmentId: String): Flow<List<AssignmentSubmissionEntity>> =
        assignmentDao.observeAllSubmissionsForAssignment(assignmentId)

    suspend fun searchAssignments(
        courseId: String? = null,
        query: String = "",
        publishedOnly: Boolean = true,
        page: Int = 0,
        pageSize: Int = 20
    ): PageResult<AssignmentEntity> = withContext(Dispatchers.IO) {
        val safePage = page.coerceAtLeast(0)
        val safeSize = pageSize.coerceIn(1, 100)
        val rows = assignmentDao.searchAssignmentsPaged(
            courseId = courseId,
            query = query.trim(),
            publishedOnly = publishedOnly,
            limit = safeSize + 1,
            offset = safePage * safeSize
        )
        val hasMore = rows.size > safeSize
        PageResult(if (hasMore) rows.take(safeSize) else rows, safePage, safeSize, hasMore)
    }

    suspend fun saveAssignment(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        courseId: String,
        assignmentId: String? = null,
        lessonId: String? = null,
        title: String,
        description: String,
        dueAt: Long?,
        maxScore: Int = 100,
        isPublished: Boolean = false
    ): LmsResult<AssignmentEntity> = withContext(Dispatchers.IO) {
        val course = courseDao.getCourseByIdOnce(courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canManageCourse(actorRole, actorUserId, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to manage assignments.", LmsErrorCode.UNAUTHORIZED)
        }
        if (title.isBlank()) return@withContext LmsResult.Failure("Assignment title cannot be empty.", LmsErrorCode.VALIDATION)
        if (maxScore < 1) return@withContext LmsResult.Failure("Maximum score must be at least 1.", LmsErrorCode.VALIDATION)
        val queued = syncEnqueuer != null && !actorUserId.isNullOrBlank()
        val existing = assignmentId?.let { assignmentDao.getAssignmentByIdOnce(it) }
        val entity = AssignmentEntity(
            id = existing?.id ?: assignmentId ?: UUID.randomUUID().toString(),
            courseId = courseId,
            lessonId = lessonId,
            title = title.trim(),
            description = description.trim(),
            dueAt = dueAt,
            maxScore = maxScore,
            isPublished = isPublished,
            createdByUserId = existing?.createdByUserId ?: actorUserId,
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            syncStatus = if (queued) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
        )
        assignmentDao.upsertAssignment(entity)
        if (queued) {
            syncEnqueuer!!.enqueueAssignmentUpsert(
                ownerUserId = actorUserId!!,
                ownerEmail = actorEmail.orEmpty(),
                assignment = entity,
                isCreate = existing == null,
                baseUpdatedAt = existing?.updatedAt
            )
        }
        LmsResult.Success(entity)
    }

    suspend fun submitAssignment(
        userEmail: String,
        userId: String?,
        assignmentId: String,
        submissionText: String,
        attachmentUrl: String? = null,
        attachmentName: String? = null
    ): LmsResult<AssignmentSubmissionEntity> = withContext(Dispatchers.IO) {
        val cleanEmail = userEmail.trim().lowercase()
        val assignment = assignmentDao.getAssignmentByIdOnce(assignmentId)
            ?: return@withContext LmsResult.Failure("Assignment not found.", LmsErrorCode.NOT_FOUND)
        if (!assignment.isPublished) {
            return@withContext LmsResult.Failure("This assignment is not published.", LmsErrorCode.UNAUTHORIZED)
        }
        val enrollment = enrollmentDao.getEnrollmentOnce(cleanEmail, assignment.courseId)
        if (enrollment == null || enrollment.status !in EnrollmentStatus.ACTIVE_LIKE) {
            return@withContext LmsResult.Failure("Enrollment required to submit assignments.", LmsErrorCode.UNAUTHORIZED)
        }
        val validUrl = when (val r = HttpsUrlValidator.validateOptional(attachmentUrl, "Attachment URL")) {
            is LmsResult.Success -> r.data
            is LmsResult.Failure -> return@withContext r
        }
        if (submissionText.isBlank() && validUrl == null) {
            return@withContext LmsResult.Failure("Provide submission text or a valid HTTPS attachment URL.", LmsErrorCode.VALIDATION)
        }
        val existing = assignmentDao.getLatestSubmissionForAssignmentAndUserOnce(assignmentId, cleanEmail)
        if (existing != null && existing.status == SubmissionStatus.GRADED) {
            return@withContext LmsResult.Failure(
                "This submission has already been graded and cannot be resubmitted.",
                LmsErrorCode.VALIDATION
            )
        }
        val now = System.currentTimeMillis()
        val status = if (assignment.dueAt != null && now > assignment.dueAt) {
            SubmissionStatus.LATE
        } else {
            SubmissionStatus.SUBMITTED
        }
        val queued = syncEnqueuer != null && !userId.isNullOrBlank()
        val isCreate = existing == null || existing.syncStatus == SyncStatus.LOCAL_ONLY
        val submission = if (existing != null) {
            existing.copy(
                userId = userId ?: existing.userId,
                submissionText = submissionText.trim(),
                attachmentUrl = validUrl,
                attachmentName = attachmentName?.trim()?.takeIf { it.isNotEmpty() },
                status = status,
                updatedAt = now,
                syncStatus = if (queued) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
            )
        } else {
            AssignmentSubmissionEntity(
                assignmentId = assignmentId,
                courseId = assignment.courseId,
                userEmail = cleanEmail,
                userId = userId,
                submissionText = submissionText.trim(),
                attachmentUrl = validUrl,
                attachmentName = attachmentName?.trim()?.takeIf { it.isNotEmpty() },
                status = status,
                submittedAt = now,
                updatedAt = now,
                syncStatus = if (queued) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
            )
        }
        assignmentDao.upsertSubmission(submission)
        if (queued) {
            syncEnqueuer!!.enqueueAssignmentSubmission(
                ownerUserId = userId!!,
                ownerEmail = cleanEmail,
                payload = AssignmentSubmissionSyncPayload(
                    localSubmissionId = submission.id,
                    assignmentId = assignmentId,
                    courseId = assignment.courseId,
                    clientRequestId = submission.id,
                    submissionText = submission.submissionText,
                    attachmentUrl = submission.attachmentUrl,
                    attachmentName = submission.attachmentName,
                    status = submission.status
                ),
                isCreate = isCreate
            )
        }
        LmsResult.Success(submission)
    }

    suspend fun gradeSubmission(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        submissionId: String,
        score: Int,
        feedback: String,
        status: String = SubmissionStatus.GRADED
    ): LmsResult<Unit> = withContext(Dispatchers.IO) {
        val submission = assignmentDao.getSubmissionByIdOnce(submissionId)
            ?: return@withContext LmsResult.Failure("Submission not found.", LmsErrorCode.NOT_FOUND)
        val course = courseDao.getCourseByIdOnce(submission.courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canGradeSubmission(actorRole, actorUserId, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to grade this submission.", LmsErrorCode.UNAUTHORIZED)
        }
        val assignment = assignmentDao.getAssignmentByIdOnce(submission.assignmentId)
        val maxScore = assignment?.maxScore ?: 100
        if (score !in 0..maxScore) {
            return@withContext LmsResult.Failure("Score must be between 0 and $maxScore.", LmsErrorCode.VALIDATION)
        }
        if (status !in setOf(SubmissionStatus.GRADED, SubmissionStatus.RETURNED)) {
            return@withContext LmsResult.Failure("Invalid grading status '$status'.", LmsErrorCode.VALIDATION)
        }
        val queued = syncEnqueuer != null && !actorUserId.isNullOrBlank()
        assignmentDao.gradeSubmission(
            submissionId = submissionId,
            score = score,
            feedback = feedback.trim(),
            status = status,
            gradedByUserId = actorUserId,
            syncStatus = if (queued) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
        )
        if (queued) {
            syncEnqueuer!!.enqueueGradeSubmission(
                ownerUserId = actorUserId!!,
                ownerEmail = actorEmail.orEmpty(),
                payload = GradeSubmissionSyncPayload(
                    submissionId = submissionId,
                    score = score,
                    feedback = feedback.trim(),
                    status = status
                )
            )
        }
        LmsResult.Success(Unit)
    }
}

class AnnouncementRepository(
    private val courseDao: CourseDao,
    private val announcementDao: AnnouncementDao,
    private val syncEnqueuer: LmsSyncEnqueuer? = null
) {
    fun observeAll(): Flow<List<AnnouncementEntity>> = announcementDao.getAllAnnouncements()

    suspend fun searchAnnouncements(
        query: String = "",
        audience: String? = null,
        courseId: String? = null,
        publishedOnly: Boolean = false,
        page: Int = 0,
        pageSize: Int = 20
    ): PageResult<AnnouncementEntity> = withContext(Dispatchers.IO) {
        val safePage = page.coerceAtLeast(0)
        val safeSize = pageSize.coerceIn(1, 100)
        val rows = announcementDao.searchAnnouncementsPaged(
            query = query.trim(),
            audience = audience?.takeIf { it.isNotBlank() && !it.equals("All", ignoreCase = true) },
            courseId = courseId?.takeIf { it.isNotBlank() },
            publishedOnly = publishedOnly,
            limit = safeSize + 1,
            offset = safePage * safeSize
        )
        val hasMore = rows.size > safeSize
        PageResult(if (hasMore) rows.take(safeSize) else rows, safePage, safeSize, hasMore)
    }

    suspend fun createAnnouncement(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        title: String,
        message: String,
        targetAudience: String,
        courseId: String? = null,
        status: String = AnnouncementStatus.PUBLISHED
    ): LmsResult<Unit> = withContext(Dispatchers.IO) {
        val course = courseId?.let { courseDao.getCourseByIdOnce(it) }
        if (!LmsAuthorization.canCreateAnnouncement(actorRole, actorUserId, actorEmail, targetAudience, course)) {
            return@withContext LmsResult.Failure(
                "Not authorized to publish an announcement for audience '$targetAudience'.",
                LmsErrorCode.UNAUTHORIZED
            )
        }
        if (title.isBlank() || message.isBlank()) {
            return@withContext LmsResult.Failure("Title and message are required.", LmsErrorCode.VALIDATION)
        }
        if (!AnnouncementAudience.isValid(targetAudience) || !AnnouncementStatus.isValid(status)) {
            return@withContext LmsResult.Failure("Invalid audience or status.", LmsErrorCode.VALIDATION)
        }
        val now = System.currentTimeMillis()
        val remoteId = UUID.randomUUID().toString()
        val queued = syncEnqueuer != null && !actorUserId.isNullOrBlank()
        val publishedAt = if (status.equals(AnnouncementStatus.PUBLISHED, ignoreCase = true)) now else null
        val localId = announcementDao.insertAnnouncementReturningId(
            AnnouncementEntity(
                title = title.trim(),
                message = message.trim(),
                courseId = course?.id,
                courseTitle = course?.title.orEmpty(),
                date = now,
                isRead = false,
                targetAudience = targetAudience.lowercase(),
                status = status.lowercase(),
                createdByUserId = actorUserId,
                publishedAt = publishedAt,
                updatedAt = now,
                remoteId = remoteId,
                syncStatus = if (queued) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
            )
        ).toInt()
        if (queued) {
            syncEnqueuer!!.enqueueAnnouncementUpsert(
                ownerUserId = actorUserId!!,
                ownerEmail = actorEmail.orEmpty(),
                payload = AnnouncementSyncPayload(
                    localId = localId,
                    remoteId = remoteId,
                    courseId = course?.id,
                    title = title.trim(),
                    message = message.trim(),
                    targetAudience = targetAudience.lowercase(),
                    status = status.lowercase(),
                    publishedAtMs = publishedAt,
                    updatedAtMs = now
                ),
                isCreate = true
            )
        }
        LmsResult.Success(Unit)
    }

    suspend fun updateAnnouncement(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        id: Int,
        title: String,
        message: String,
        targetAudience: String,
        courseId: String?,
        status: String
    ): LmsResult<Unit> = withContext(Dispatchers.IO) {
        val existing = announcementDao.getAnnouncementByIdOnce(id)
            ?: return@withContext LmsResult.Failure("Announcement not found.", LmsErrorCode.NOT_FOUND)
        val existingCourse = existing.courseId?.let { courseDao.getCourseByIdOnce(it) }
        if (!LmsAuthorization.canManageAnnouncement(actorRole, actorUserId, actorEmail, existing, existingCourse)) {
            return@withContext LmsResult.Failure("Not authorized to edit this announcement.", LmsErrorCode.UNAUTHORIZED)
        }
        val newCourse = courseId?.let { courseDao.getCourseByIdOnce(it) }
        val now = System.currentTimeMillis()
        val remoteId = existing.remoteId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val queued = syncEnqueuer != null && !actorUserId.isNullOrBlank()
        val publishedAt = if (status.equals(AnnouncementStatus.PUBLISHED, ignoreCase = true)) (existing.publishedAt ?: now) else null
        announcementDao.updateAnnouncementDetails(
            id = id,
            title = title.trim(),
            message = message.trim(),
            courseId = newCourse?.id,
            courseTitle = newCourse?.title.orEmpty(),
            targetAudience = targetAudience.lowercase(),
            status = status.lowercase(),
            publishedAt = publishedAt,
            updatedAt = now,
            syncStatus = if (queued) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
        )
        if (existing.remoteId.isNullOrBlank()) {
            announcementDao.setRemoteIdAndSyncStatus(
                id = id,
                remoteId = remoteId,
                syncStatus = if (queued) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
            )
        }
        if (queued) {
            syncEnqueuer!!.enqueueAnnouncementUpsert(
                ownerUserId = actorUserId!!,
                ownerEmail = actorEmail.orEmpty(),
                payload = AnnouncementSyncPayload(
                    localId = id,
                    remoteId = remoteId,
                    courseId = newCourse?.id,
                    title = title.trim(),
                    message = message.trim(),
                    targetAudience = targetAudience.lowercase(),
                    status = status.lowercase(),
                    publishedAtMs = publishedAt,
                    updatedAtMs = now
                ),
                isCreate = existing.remoteId.isNullOrBlank(),
                baseUpdatedAt = existing.updatedAt
            )
        }
        LmsResult.Success(Unit)
    }

    suspend fun deleteAnnouncement(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        id: Int
    ): LmsResult<Unit> = withContext(Dispatchers.IO) {
        val existing = announcementDao.getAnnouncementByIdOnce(id)
            ?: return@withContext LmsResult.Failure("Announcement not found.", LmsErrorCode.NOT_FOUND)
        val course = existing.courseId?.let { courseDao.getCourseByIdOnce(it) }
        if (!LmsAuthorization.canManageAnnouncement(actorRole, actorUserId, actorEmail, existing, course)) {
            return@withContext LmsResult.Failure("Not authorized to delete this announcement.", LmsErrorCode.UNAUTHORIZED)
        }
        announcementDao.deleteAnnouncement(id)
        if (syncEnqueuer != null && !actorUserId.isNullOrBlank() && !existing.remoteId.isNullOrBlank()) {
            syncEnqueuer.enqueueAnnouncementDelete(actorUserId, actorEmail.orEmpty(), existing.remoteId)
        }
        LmsResult.Success(Unit)
    }

    suspend fun markAsRead(id: Int) = withContext(Dispatchers.IO) { announcementDao.markAsRead(id) }
}

class LearningDashboardRepository(
    private val courseDao: CourseDao,
    private val enrollmentDao: EnrollmentDao,
    private val lessonDao: LessonDao,
    private val lessonProgressDao: LessonProgressDao,
    private val assignmentDao: AssignmentDao,
    private val announcementDao: AnnouncementDao,
    private val quizDao: QuizDao
) {
    fun observeDashboardSummary(
        userEmail: String,
        userId: String?,
        userRole: String?
    ): Flow<LearningDashboardSummary> {
        val cleanEmail = userEmail.trim().lowercase()
        val now = System.currentTimeMillis()
        return combine(
            courseDao.getAllCourses(),
            enrollmentDao.observeActiveEnrollmentsForUser(cleanEmail),
            assignmentDao.observeUpcomingDeadlinesForUser(cleanEmail, now - 86_400_000L, 5),
            announcementDao.observeRecentPublishedAnnouncements(20),
            quizDao.observeRecentAttemptsForUser(cleanEmail, 5)
        ) { courses, enrollments, deadlines, announcements, attempts ->
            val coursesById = courses.associateBy { it.id }
            val enrolledIds = enrollments.map { it.courseId }.toSet()
            val managedIds = courses.filter {
                LmsAuthorization.canManageCourse(userRole, userId, cleanEmail, it)
            }.map { it.id }.toSet()

            val enrolledCount = enrollments.size
            val completedCount = enrollments.count { it.status == EnrollmentStatus.COMPLETED || it.progress >= 1f }
            val inProgressCount = (enrolledCount - completedCount).coerceAtLeast(0)
            val avgProgress = if (enrollments.isNotEmpty()) {
                enrollments.map { it.progress.coerceIn(0f, 1f) }.average().toFloat()
            } else 0f

            val resumeEnrollment = enrollments.maxByOrNull { it.lastAccessedAt ?: it.enrolledAt }
            val resumeItem = resumeEnrollment?.let { enr ->
                val course = coursesById[enr.courseId] ?: return@let null
                val lesson = enr.lastLessonId?.let { lessonDao.getLessonByIdOnce(it) }
                    ?: lessonDao.getPublishedOrderedLessonsForCourseOnce(enr.courseId).firstOrNull()
                ResumeLearningItem(
                    course = course,
                    lesson = lesson,
                    progress = enr.progress.coerceIn(0f, 1f),
                    lastAccessedAt = enr.lastAccessedAt ?: enr.enrolledAt
                )
            }

            val visibleAnnouncements = announcements.filter {
                LmsAuthorization.canViewAnnouncement(
                    actorRole = userRole,
                    actorUserId = userId,
                    enrolledCourseIds = enrolledIds,
                    managedCourseIds = managedIds,
                    announcement = it
                )
            }.take(5)

            LearningDashboardSummary(
                enrolledCoursesCount = enrolledCount,
                inProgressCoursesCount = inProgressCount,
                completedCoursesCount = completedCount,
                overallProgress = avgProgress,
                resumeLearning = resumeItem,
                upcomingDeadlines = deadlines,
                recentAnnouncements = visibleAnnouncements,
                recentQuizAttempts = attempts
            )
        }
    }
}
