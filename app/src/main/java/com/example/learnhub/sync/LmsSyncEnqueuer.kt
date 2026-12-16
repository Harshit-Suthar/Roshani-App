package com.example.learnhub.sync

import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.phase3.AssignmentEntity
import com.example.learnhub.data.phase3.CourseSectionEntity
import com.example.learnhub.data.phase3.LessonEntity
import com.example.learnhub.data.phase3.QuizEntity

/**
 * Abstraction for enqueuing durable cloud sync operations from LMS repositories.
 * Implemented by [SyncEngine] in production and by lightweight fakes in JVM unit tests.
 */
interface LmsSyncEnqueuer {
    suspend fun enqueueCourseUpsert(
        ownerUserId: String,
        ownerEmail: String,
        course: CourseEntity,
        isCreate: Boolean,
        baseUpdatedAt: Long? = course.updatedAt
    ): SyncOperationEntity

    suspend fun enqueueCourseDelete(
        ownerUserId: String,
        ownerEmail: String,
        courseId: String
    ): SyncOperationEntity

    suspend fun enqueueSectionUpsert(
        ownerUserId: String,
        ownerEmail: String,
        section: CourseSectionEntity,
        isCreate: Boolean,
        baseUpdatedAt: Long? = section.updatedAt
    ): SyncOperationEntity

    suspend fun enqueueSectionDelete(
        ownerUserId: String,
        ownerEmail: String,
        sectionId: String
    ): SyncOperationEntity

    suspend fun enqueueLessonUpsert(
        ownerUserId: String,
        ownerEmail: String,
        lesson: LessonEntity,
        isCreate: Boolean,
        baseUpdatedAt: Long? = lesson.updatedAt
    ): SyncOperationEntity

    suspend fun enqueueLessonDelete(
        ownerUserId: String,
        ownerEmail: String,
        lessonId: String
    ): SyncOperationEntity

    suspend fun enqueueResourceUpsert(
        ownerUserId: String,
        ownerEmail: String,
        resource: LessonResourceSyncPayload
    ): SyncOperationEntity

    suspend fun enqueueResourceDelete(
        ownerUserId: String,
        ownerEmail: String,
        resourceId: String
    ): SyncOperationEntity

    suspend fun enqueueEnrollmentAction(
        ownerUserId: String,
        ownerEmail: String,
        payload: EnrollmentSyncPayload
    ): SyncOperationEntity

    suspend fun enqueueLessonProgress(
        ownerUserId: String,
        ownerEmail: String,
        payload: LessonProgressSyncPayload
    ): SyncOperationEntity

    suspend fun enqueueQuizUpsert(
        ownerUserId: String,
        ownerEmail: String,
        quiz: QuizEntity,
        isCreate: Boolean,
        baseUpdatedAt: Long? = quiz.updatedAt
    ): SyncOperationEntity

    suspend fun enqueueQuizQuestionUpsert(
        ownerUserId: String,
        ownerEmail: String,
        payload: QuizQuestionSyncPayload
    ): SyncOperationEntity

    suspend fun enqueueQuizQuestionDelete(
        ownerUserId: String,
        ownerEmail: String,
        questionId: String
    ): SyncOperationEntity

    suspend fun enqueueQuizAttemptSubmit(
        ownerUserId: String,
        ownerEmail: String,
        payload: QuizAttemptSubmitPayload
    ): SyncOperationEntity

    suspend fun enqueueAssignmentUpsert(
        ownerUserId: String,
        ownerEmail: String,
        assignment: AssignmentEntity,
        isCreate: Boolean,
        baseUpdatedAt: Long? = assignment.updatedAt
    ): SyncOperationEntity

    suspend fun enqueueAssignmentSubmission(
        ownerUserId: String,
        ownerEmail: String,
        payload: AssignmentSubmissionSyncPayload,
        isCreate: Boolean = true
    ): SyncOperationEntity

    suspend fun enqueueGradeSubmission(
        ownerUserId: String,
        ownerEmail: String,
        payload: GradeSubmissionSyncPayload
    ): SyncOperationEntity

    suspend fun enqueueAnnouncementUpsert(
        ownerUserId: String,
        ownerEmail: String,
        payload: AnnouncementSyncPayload,
        isCreate: Boolean,
        baseUpdatedAt: Long? = payload.updatedAtMs
    ): SyncOperationEntity

    suspend fun enqueueAnnouncementDelete(
        ownerUserId: String,
        ownerEmail: String,
        remoteId: String
    ): SyncOperationEntity
}
