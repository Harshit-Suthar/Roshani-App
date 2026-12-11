package com.example.learnhub.data

import androidx.room.withTransaction
import org.json.JSONArray

class LegacyReconciliationRepository(
    private val database: LearnHubDatabase
) {

    private val legacyUnresolvedDao = database.legacyUnresolvedDao()
    private val userDao = database.userDao()
    private val courseDao = database.courseDao()
    private val enrollmentDao = database.enrollmentDao()
    private val lessonProgressDao = database.lessonProgressDao()

    suspend fun reconcileUnresolvedEnrollment(
        legacyId: Long,
        selectedUserSupabaseId: String,
        selectedCourseId: String,
        resolvedAt: Long = System.currentTimeMillis()
    ): EnrollmentEntity {
        val normalizedSupabaseId = selectedUserSupabaseId.trim()
        require(normalizedSupabaseId.isNotEmpty()) {
            "Explicit authenticated user selection with a valid Supabase UUID is required."
        }
        val normalizedCourseId = selectedCourseId.trim()
        require(normalizedCourseId.isNotEmpty()) {
            "Explicit target course UUID is required."
        }

        return database.withTransaction {
            val legacy = legacyUnresolvedDao.getUnresolvedEnrollmentByIdOnce(legacyId)
                ?: throw IllegalArgumentException("Unresolved enrollment id=$legacyId was not found.")
            check(legacy.resolutionStatus == STATUS_PENDING) {
                "Unresolved enrollment id=$legacyId is already ${legacy.resolutionStatus}."
            }

            val selectedUser = userDao.getUserBySupabaseIdOnce(normalizedSupabaseId)
                ?: throw IllegalArgumentException(
                    "No authenticated user found for Supabase UUID=$normalizedSupabaseId."
                )
            val targetEmail = selectedUser.email.trim().lowercase()
            require(targetEmail.isNotEmpty()) {
                "Selected user account has no valid email address."
            }

            val selectedCourse = courseDao.getCourseByIdOnce(normalizedCourseId)
                ?: throw IllegalArgumentException(
                    "Target course UUID=$normalizedCourseId does not exist."
                )

            val candidateIds = parseCandidateCourseIds(legacy.candidateCourseIds)
            if (legacy.resolutionReason == REASON_AMBIGUOUS_TITLE && candidateIds.isNotEmpty()) {
                require(selectedCourse.id in candidateIds) {
                    "Course UUID=${selectedCourse.id} is not in candidateCourseIds=$candidateIds for ambiguous enrollment id=$legacyId."
                }
            }

            val targetEnrollment = EnrollmentEntity(
                userEmail = targetEmail,
                courseId = selectedCourse.id,
                progress = legacy.progress,
                enrolledAt = legacy.enrolledAt
            )
            enrollmentDao.insertEnrollment(targetEnrollment)

            val updatedRows = legacyUnresolvedDao.markUnresolvedEnrollmentResolved(
                id = legacy.id,
                claimedByUserEmail = targetEmail,
                claimedBySupabaseUserId = normalizedSupabaseId,
                resolvedCourseId = selectedCourse.id,
                resolvedAt = resolvedAt
            )
            check(updatedRows == 1) {
                "Failed to mark unresolved enrollment id=$legacyId as RESOLVED."
            }

            enrollmentDao.getEnrollmentsForUserAndCourseOnce(
                userEmail = targetEmail,
                courseId = selectedCourse.id
            ).first()
        }
    }

    suspend fun discardUnresolvedEnrollment(
        legacyId: Long,
        resolvedAt: Long = System.currentTimeMillis()
    ) {
        database.withTransaction {
            val legacy = legacyUnresolvedDao.getUnresolvedEnrollmentByIdOnce(legacyId)
                ?: throw IllegalArgumentException("Unresolved enrollment id=$legacyId was not found.")
            check(legacy.resolutionStatus == STATUS_PENDING) {
                "Unresolved enrollment id=$legacyId is already ${legacy.resolutionStatus}."
            }

            val updatedRows = legacyUnresolvedDao.markUnresolvedEnrollmentDiscarded(
                id = legacy.id,
                resolvedAt = resolvedAt
            )
            check(updatedRows == 1) {
                "Failed to mark unresolved enrollment id=$legacyId as DISCARDED."
            }
        }
    }

    suspend fun reconcileUnresolvedLessonProgress(
        legacyId: Long,
        selectedUserSupabaseId: String,
        selectedCourseId: String,
        resolvedAt: Long = System.currentTimeMillis()
    ): LessonProgressEntity {
        val normalizedSupabaseId = selectedUserSupabaseId.trim()
        require(normalizedSupabaseId.isNotEmpty()) {
            "Explicit authenticated user selection with a valid Supabase UUID is required."
        }
        val normalizedCourseId = selectedCourseId.trim()
        require(normalizedCourseId.isNotEmpty()) {
            "Explicit target course UUID is required."
        }

        return database.withTransaction {
            val legacy = legacyUnresolvedDao.getUnresolvedLessonProgressByIdOnce(legacyId)
                ?: throw IllegalArgumentException("Unresolved lesson progress id=$legacyId was not found.")
            check(legacy.resolutionStatus == STATUS_PENDING) {
                "Unresolved lesson progress id=$legacyId is already ${legacy.resolutionStatus}."
            }

            val selectedUser = userDao.getUserBySupabaseIdOnce(normalizedSupabaseId)
                ?: throw IllegalArgumentException(
                    "No authenticated user found for Supabase UUID=$normalizedSupabaseId."
                )
            val targetEmail = selectedUser.email.trim().lowercase()
            require(targetEmail.isNotEmpty()) {
                "Selected user account has no valid email address."
            }

            val selectedCourse = courseDao.getCourseByIdOnce(normalizedCourseId)
                ?: throw IllegalArgumentException(
                    "Target course UUID=$normalizedCourseId does not exist."
                )

            val candidateIds = parseCandidateCourseIds(legacy.candidateCourseIds)
            if (legacy.resolutionReason == REASON_AMBIGUOUS_TITLE && candidateIds.isNotEmpty()) {
                require(selectedCourse.id in candidateIds) {
                    "Course UUID=${selectedCourse.id} is not in candidateCourseIds=$candidateIds for ambiguous lesson progress id=$legacyId."
                }
            }

            val targetProgress = LessonProgressEntity(
                userEmail = targetEmail,
                courseId = selectedCourse.id,
                lessonId = legacy.lessonId,
                lessonTitle = legacy.lessonTitle,
                completed = legacy.completed
            )
            lessonProgressDao.markLessonCompleted(targetProgress)

            val updatedRows = legacyUnresolvedDao.markUnresolvedLessonProgressResolved(
                id = legacy.id,
                claimedByUserEmail = targetEmail,
                claimedBySupabaseUserId = normalizedSupabaseId,
                resolvedCourseId = selectedCourse.id,
                resolvedAt = resolvedAt
            )
            check(updatedRows == 1) {
                "Failed to mark unresolved lesson progress id=$legacyId as RESOLVED."
            }

            lessonProgressDao.getLessonProgressForUserCourseAndLessonOnce(
                userEmail = targetEmail,
                courseId = selectedCourse.id,
                lessonId = legacy.lessonId
            ).first()
        }
    }

    suspend fun discardUnresolvedLessonProgress(
        legacyId: Long,
        resolvedAt: Long = System.currentTimeMillis()
    ) {
        database.withTransaction {
            val legacy = legacyUnresolvedDao.getUnresolvedLessonProgressByIdOnce(legacyId)
                ?: throw IllegalArgumentException("Unresolved lesson progress id=$legacyId was not found.")
            check(legacy.resolutionStatus == STATUS_PENDING) {
                "Unresolved lesson progress id=$legacyId is already ${legacy.resolutionStatus}."
            }

            val updatedRows = legacyUnresolvedDao.markUnresolvedLessonProgressDiscarded(
                id = legacy.id,
                resolvedAt = resolvedAt
            )
            check(updatedRows == 1) {
                "Failed to mark unresolved lesson progress id=$legacyId as DISCARDED."
            }
        }
    }

    companion object {
        const val STATUS_PENDING = "PENDING"
        const val STATUS_RESOLVED = "RESOLVED"
        const val STATUS_DISCARDED = "DISCARDED"
        const val REASON_AMBIGUOUS_TITLE = "AMBIGUOUS_TITLE"

        fun parseCandidateCourseIds(candidateCourseIdsJson: String?): List<String> {
            val trimmed = candidateCourseIdsJson?.trim() ?: return emptyList()
            if (trimmed.isEmpty()) return emptyList()
            return try {
                val jsonArray = JSONArray(trimmed)
                buildList {
                    for (i in 0 until jsonArray.length()) {
                        val candidate = jsonArray.optString(i).trim()
                        if (candidate.isNotEmpty()) {
                            add(candidate)
                        }
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
