package com.example.learnhub.phase3contract

import com.example.learnhub.data.AnnouncementDao
import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.data.CourseDao
import com.example.learnhub.data.CourseInput
import com.example.learnhub.data.CourseOperationResult
import com.example.learnhub.data.EnrollmentDao
import com.example.learnhub.data.QuizResultDao
import com.example.learnhub.data.SupabaseCourse
import com.example.learnhub.data.SupabaseCourseRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomAndSupabaseCourseOversightAdapter(
    private val courseDao: CourseDao,
    private val supabaseCourseRepository: SupabaseCourseRepository = SupabaseCourseRepository()
) : CourseOversightDataSource {

    override fun observeAllCourses(): Flow<List<CourseSummaryContract>> {
        return courseDao.getAllCoursesForManagement().map { list ->
            list.map {
                CourseSummaryContract(
                    id = it.id,
                    title = it.title,
                    instructor = it.instructor,
                    description = it.description,
                    duration = it.duration,
                    category = it.category,
                    isArchived = it.isArchived,
                    syncSource = it.syncSource
                )
            }
        }
    }

    override suspend fun getCourseById(courseId: String): CourseSummaryContract? {
        val entity = courseDao.getCourseByIdOnce(courseId) ?: return null
        return CourseSummaryContract(
            id = entity.id,
            title = entity.title,
            instructor = entity.instructor,
            description = entity.description,
            duration = entity.duration,
            category = entity.category,
            isArchived = entity.isArchived,
            syncSource = entity.syncSource
        )
    }

    override suspend fun delegateCreateCourse(input: CourseInput): CourseOperationResult<SupabaseCourse> {
        return supabaseCourseRepository.createCourse(input = input, courseDao = courseDao)
    }

    override suspend fun delegateUpdateCourse(
        courseId: String,
        input: CourseInput
    ): CourseOperationResult<SupabaseCourse> {
        return supabaseCourseRepository.updateCourse(
            courseId = courseId,
            input = input,
            courseDao = courseDao
        )
    }

    override suspend fun delegateLocalArchiveCourse(courseId: String): Result<Unit> {
        return try {
            courseDao.archiveCourse(courseId)
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun delegateLocalRestoreCourse(courseId: String): Result<Unit> {
        return try {
            courseDao.restoreCourse(courseId)
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

class RoomEnrollmentOversightAdapter(
    private val enrollmentDao: EnrollmentDao
) : EnrollmentOversightDataSource {

    override fun observeEnrollmentsForCourses(
        courseIds: Set<String>
    ): Flow<List<StudentEnrollmentSummaryContract>> {
        // EnrollmentDao only exposes per-user Flow; full multi-course metrics come from Supabase Edge Functions.
        return enrollmentDao.getEnrollmentsForUser("").map { emptyList() }
    }

    override suspend fun getLocalEnrollmentCountForCourse(courseId: String): Int = 0
}

class RoomLearningProgressAdapter(
    private val quizResultDao: QuizResultDao
) : LearningProgressDataSource {
    override fun observeQuizResults(): Flow<List<QuizPerformanceSummaryContract>> {
        return quizResultDao.getAllQuizResults().map { rows ->
            rows.groupBy { it.userEmail.trim().lowercase() to (it.courseId ?: "") }
                .filterKeys { it.first.isNotBlank() && it.second.isNotBlank() }
                .map { (key, attempts) ->
                    val avg = if (attempts.isNotEmpty()) {
                        attempts.map { it.percentage }.average().toFloat()
                    } else 0f
                    QuizPerformanceSummaryContract(
                        userEmail = key.first,
                        courseId = key.second,
                        attemptsCount = attempts.size,
                        averagePercentage = avg
                    )
                }
        }
    }
}

class DeferredPhase3AssignmentOversightAdapter : AssignmentOversightDataSource {
    override suspend fun fetchAssignmentSummaries(courseIds: Set<String>): Result<AssignmentOversightSnapshot> {
        return Result.success(
            AssignmentOversightSnapshot(
                isPhase3ModuleConnected = false,
                statusNote = "Assignment submission tracking is deferred to Phase 3 integration.",
                items = emptyList()
            )
        )
    }
}

class RoomAnnouncementAdministrationAdapter(
    private val announcementDao: AnnouncementDao
) : AnnouncementAdministrationDataSource {
    override fun observeLocalAnnouncements(): Flow<List<AnnouncementEntity>> {
        return announcementDao.getAllAnnouncements()
    }

    override suspend fun saveLocalAnnouncement(input: ManagedAnnouncementInput): Result<Unit> {
        return try {
            announcementDao.insertAnnouncement(
                AnnouncementEntity(
                    title = input.title.trim(),
                    message = input.message.trim(),
                    courseId = input.courseId,
                    courseTitle = input.courseTitle.trim()
                )
            )
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
