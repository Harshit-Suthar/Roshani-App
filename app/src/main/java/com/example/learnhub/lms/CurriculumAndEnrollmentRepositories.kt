package com.example.learnhub.lms

import com.example.learnhub.data.CourseDao
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.EnrollmentDao
import com.example.learnhub.data.EnrollmentEntity
import com.example.learnhub.data.LessonProgressDao
import com.example.learnhub.data.LessonProgressEntity
import com.example.learnhub.data.phase3.CourseSectionDao
import com.example.learnhub.data.phase3.CourseSectionEntity
import com.example.learnhub.data.phase3.LessonDao
import com.example.learnhub.data.phase3.LessonEntity
import com.example.learnhub.data.phase3.LessonResourceDao
import com.example.learnhub.data.phase3.LessonResourceEntity
import com.example.learnhub.data.phase3.LmsRemoteDataSource
import com.example.learnhub.sync.EnrollmentSyncPayload
import com.example.learnhub.sync.LessonProgressSyncPayload
import com.example.learnhub.sync.LessonResourceSyncPayload
import com.example.learnhub.sync.LmsSyncEnqueuer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.UUID

class CourseCatalogRepository(
    private val courseDao: CourseDao,
    private val syncEnqueuer: LmsSyncEnqueuer? = null
) {
    fun observeCategories(publishedOnly: Boolean = true): Flow<List<String>> =
        courseDao.observeCategories(publishedOnly)

    fun observeAllForManagement(): Flow<List<CourseEntity>> =
        courseDao.getAllCoursesForManagement()

    suspend fun searchCourses(
        query: String = "",
        category: String? = null,
        status: String? = null,
        includeArchived: Boolean = false,
        page: Int = 0,
        pageSize: Int = 20
    ): PageResult<CourseEntity> = withContext(Dispatchers.IO) {
        val safePage = page.coerceAtLeast(0)
        val safeSize = pageSize.coerceIn(1, 100)
        val rows = courseDao.searchCoursesPaged(
            query = query.trim(),
            category = category?.takeIf { it.isNotBlank() && !it.equals("All", ignoreCase = true) },
            status = status?.takeIf { it.isNotBlank() && !it.equals("All", ignoreCase = true) },
            includeArchived = includeArchived,
            limit = safeSize + 1,
            offset = safePage * safeSize
        )
        val hasMore = rows.size > safeSize
        PageResult(
            items = if (hasMore) rows.take(safeSize) else rows,
            page = safePage,
            pageSize = safeSize,
            hasMore = hasMore
        )
    }

    suspend fun updateCourseMetadata(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        courseId: String,
        title: String,
        instructor: String,
        description: String,
        duration: String,
        category: String,
        status: String,
        thumbnailUrl: String?,
        enrollmentType: String
    ): LmsResult<Unit> = withContext(Dispatchers.IO) {
        val course = courseDao.getCourseByIdOnce(courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canManageCourse(actorRole, actorUserId, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to update this course.", LmsErrorCode.UNAUTHORIZED)
        }
        if (title.isBlank()) return@withContext LmsResult.Failure("Title cannot be empty.", LmsErrorCode.VALIDATION)
        if (!CourseStatus.isValid(status)) {
            return@withContext LmsResult.Failure("Invalid course status '$status'.", LmsErrorCode.VALIDATION)
        }
        if (!EnrollmentType.isValid(enrollmentType)) {
            return@withContext LmsResult.Failure("Invalid enrollment type '$enrollmentType'.", LmsErrorCode.VALIDATION)
        }
        val validatedThumb = when (val r = HttpsUrlValidator.validateOptional(thumbnailUrl, "Thumbnail URL")) {
            is LmsResult.Success -> r.data
            is LmsResult.Failure -> return@withContext r
        }
        val now = System.currentTimeMillis()
        val resolvedInstructorId = course.instructorId ?: actorUserId
        courseDao.updateCourseMetadataV13(
            courseId = courseId,
            title = title.trim(),
            instructor = instructor.trim(),
            description = description.trim(),
            duration = duration.trim(),
            category = category.trim(),
            status = status.lowercase(),
            thumbnailUrl = validatedThumb,
            instructorId = resolvedInstructorId,
            enrollmentType = enrollmentType.lowercase(),
            updatedAt = now
        )
        if (syncEnqueuer != null && !actorUserId.isNullOrBlank()) {
            val updatedEntity = course.copy(
                title = title.trim(),
                instructor = instructor.trim(),
                description = description.trim(),
                duration = duration.trim(),
                category = category.trim(),
                status = status.lowercase(),
                thumbnailUrl = validatedThumb,
                instructorId = resolvedInstructorId,
                enrollmentType = enrollmentType.lowercase(),
                updatedAt = now
            )
            syncEnqueuer.enqueueCourseUpsert(
                ownerUserId = actorUserId,
                ownerEmail = actorEmail.orEmpty(),
                course = updatedEntity,
                isCreate = false,
                baseUpdatedAt = course.updatedAt
            )
        }
        LmsResult.Success(Unit)
    }

    suspend fun setCourseStatus(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        courseId: String,
        status: String
    ): LmsResult<Unit> = withContext(Dispatchers.IO) {
        val course = courseDao.getCourseByIdOnce(courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canManageCourse(actorRole, actorUserId, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to change course status.", LmsErrorCode.UNAUTHORIZED)
        }
        if (!CourseStatus.isValid(status)) {
            return@withContext LmsResult.Failure("Invalid course status '$status'.", LmsErrorCode.VALIDATION)
        }
        val now = System.currentTimeMillis()
        courseDao.updateCourseStatus(courseId, status.lowercase(), now)
        if (syncEnqueuer != null && !actorUserId.isNullOrBlank()) {
            syncEnqueuer.enqueueCourseUpsert(
                ownerUserId = actorUserId,
                ownerEmail = actorEmail.orEmpty(),
                course = course.copy(status = status.lowercase(), updatedAt = now),
                isCreate = false,
                baseUpdatedAt = course.updatedAt
            )
        }
        LmsResult.Success(Unit)
    }
}

class CurriculumRepository(
    private val courseDao: CourseDao,
    private val sectionDao: CourseSectionDao,
    private val lessonDao: LessonDao,
    private val resourceDao: LessonResourceDao,
    private val lessonProgressDao: LessonProgressDao,
    private val enrollmentDao: EnrollmentDao,
    private val remoteDataSource: LmsRemoteDataSource? = null,
    private val syncEnqueuer: LmsSyncEnqueuer? = null
) {
    fun observeSections(courseId: String, includeUnpublished: Boolean): Flow<List<CourseSectionEntity>> =
        if (includeUnpublished) sectionDao.observeSectionsForCourse(courseId)
        else sectionDao.observePublishedSectionsForCourse(courseId)

    fun observeLessons(courseId: String, includeUnpublished: Boolean): Flow<List<LessonEntity>> =
        if (includeUnpublished) lessonDao.observeLessonsForCourse(courseId)
        else lessonDao.observePublishedLessonsForCourse(courseId)

    fun observeResourcesForLesson(lessonId: String): Flow<List<LessonResourceEntity>> =
        resourceDao.observeResourcesForLesson(lessonId)

    fun observeCompletedLessonUuids(userEmail: String, courseId: String): Flow<List<String>> =
        lessonProgressDao.observeCompletedLessonUuids(userEmail.trim().lowercase(), courseId)

    suspend fun getOrderedLessons(courseId: String, includeUnpublished: Boolean): List<LessonEntity> =
        withContext(Dispatchers.IO) {
            if (includeUnpublished) lessonDao.getOrderedLessonsForCourseOnce(courseId)
            else lessonDao.getPublishedOrderedLessonsForCourseOnce(courseId)
        }

    suspend fun saveSection(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        courseId: String,
        sectionId: String? = null,
        title: String,
        description: String = "",
        isPublished: Boolean = true
    ): LmsResult<CourseSectionEntity> = withContext(Dispatchers.IO) {
        val course = courseDao.getCourseByIdOnce(courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canManageCurriculum(actorRole, actorUserId, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to manage curriculum.", LmsErrorCode.UNAUTHORIZED)
        }
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            return@withContext LmsResult.Failure("Section title cannot be empty.", LmsErrorCode.VALIDATION)
        }
        val existing = sectionId?.let { sectionDao.getSectionByIdOnce(it) }
        val existingSections = sectionDao.getSectionsForCourseOnce(courseId)
        val queued = syncEnqueuer != null && !actorUserId.isNullOrBlank()
        val entity = CourseSectionEntity(
            id = existing?.id ?: sectionId ?: UUID.randomUUID().toString(),
            courseId = courseId,
            title = cleanTitle,
            description = description.trim(),
            sortOrder = existing?.sortOrder ?: existingSections.size,
            isPublished = isPublished,
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            syncStatus = if (queued) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
        )
        sectionDao.upsertSection(entity)
        if (queued) {
            syncEnqueuer.enqueueSectionUpsert(
                ownerUserId = actorUserId,
                ownerEmail = actorEmail.orEmpty(),
                section = entity,
                isCreate = existing == null,
                baseUpdatedAt = existing?.updatedAt
            )
        }
        LmsResult.Success(entity)
    }

    suspend fun reorderSections(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        courseId: String,
        orderedIds: List<String>
    ): LmsResult<Unit> = withContext(Dispatchers.IO) {
        val course = courseDao.getCourseByIdOnce(courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canManageCurriculum(actorRole, actorUserId, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to reorder sections.", LmsErrorCode.UNAUTHORIZED)
        }
        sectionDao.reorderSections(orderedIds)
        if (syncEnqueuer != null && !actorUserId.isNullOrBlank()) {
            orderedIds.forEachIndexed { idx, id ->
                sectionDao.getSectionByIdOnce(id)?.let { sec ->
                    syncEnqueuer.enqueueSectionUpsert(
                        ownerUserId = actorUserId,
                        ownerEmail = actorEmail.orEmpty(),
                        section = sec.copy(sortOrder = idx),
                        isCreate = false,
                        baseUpdatedAt = sec.updatedAt
                    )
                }
            }
        }
        LmsResult.Success(Unit)
    }

    suspend fun deleteSection(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        courseId: String,
        sectionId: String
    ): LmsResult<Unit> = withContext(Dispatchers.IO) {
        val course = courseDao.getCourseByIdOnce(courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canManageCurriculum(actorRole, actorUserId, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to delete section.", LmsErrorCode.UNAUTHORIZED)
        }
        sectionDao.deleteSectionById(sectionId)
        if (syncEnqueuer != null && !actorUserId.isNullOrBlank()) {
            syncEnqueuer.enqueueSectionDelete(actorUserId, actorEmail.orEmpty(), sectionId)
        }
        LmsResult.Success(Unit)
    }

    suspend fun saveLesson(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        courseId: String,
        sectionId: String,
        lessonId: String? = null,
        title: String,
        description: String = "",
        lessonType: String = LessonType.VIDEO,
        content: String = "",
        mediaUrl: String? = null,
        duration: String = "",
        isPublished: Boolean = true,
        isPreview: Boolean = false
    ): LmsResult<LessonEntity> = withContext(Dispatchers.IO) {
        val course = courseDao.getCourseByIdOnce(courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canManageCurriculum(actorRole, actorUserId, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to manage lessons.", LmsErrorCode.UNAUTHORIZED)
        }
        sectionDao.getSectionByIdOnce(sectionId)
            ?: return@withContext LmsResult.Failure("Section not found.", LmsErrorCode.NOT_FOUND)
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            return@withContext LmsResult.Failure("Lesson title cannot be empty.", LmsErrorCode.VALIDATION)
        }
        if (!LessonType.isValid(lessonType)) {
            return@withContext LmsResult.Failure("Invalid lesson type '$lessonType'.", LmsErrorCode.VALIDATION)
        }
        val validMediaUrl = when (val r = HttpsUrlValidator.validateOptional(mediaUrl, "Media URL")) {
            is LmsResult.Success -> r.data
            is LmsResult.Failure -> return@withContext r
        }
        val existing = lessonId?.let { lessonDao.getLessonByIdOnce(it) }
        val existingInSection = lessonDao.getOrderedLessonsForCourseOnce(courseId).filter { it.sectionId == sectionId }
        val queued = syncEnqueuer != null && !actorUserId.isNullOrBlank()
        val entity = LessonEntity(
            id = existing?.id ?: lessonId ?: UUID.randomUUID().toString(),
            courseId = courseId,
            sectionId = sectionId,
            legacyLessonNumber = existing?.legacyLessonNumber ?: (lessonDao.getOrderedLessonsForCourseOnce(courseId).size + 1),
            title = cleanTitle,
            description = description.trim(),
            lessonType = lessonType.lowercase(),
            content = content,
            mediaUrl = validMediaUrl,
            duration = duration.trim(),
            sortOrder = existing?.sortOrder ?: existingInSection.size,
            isPublished = isPublished,
            isPreview = isPreview,
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            syncStatus = if (queued) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
        )
        lessonDao.upsertLesson(entity)
        if (queued) {
            syncEnqueuer!!.enqueueLessonUpsert(
                ownerUserId = actorUserId!!,
                ownerEmail = actorEmail.orEmpty(),
                lesson = entity,
                isCreate = existing == null,
                baseUpdatedAt = existing?.updatedAt
            )
        }
        LmsResult.Success(entity)
    }

    suspend fun reorderLessons(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        courseId: String,
        orderedIds: List<String>
    ): LmsResult<Unit> = withContext(Dispatchers.IO) {
        val course = courseDao.getCourseByIdOnce(courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canManageCurriculum(actorRole, actorUserId, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to reorder lessons.", LmsErrorCode.UNAUTHORIZED)
        }
        lessonDao.reorderLessons(orderedIds)
        if (syncEnqueuer != null && !actorUserId.isNullOrBlank()) {
            orderedIds.forEachIndexed { idx, id ->
                lessonDao.getLessonByIdOnce(id)?.let { les ->
                    syncEnqueuer.enqueueLessonUpsert(
                        ownerUserId = actorUserId,
                        ownerEmail = actorEmail.orEmpty(),
                        lesson = les.copy(sortOrder = idx),
                        isCreate = false,
                        baseUpdatedAt = les.updatedAt
                    )
                }
            }
        }
        LmsResult.Success(Unit)
    }

    suspend fun deleteLesson(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        courseId: String,
        lessonId: String
    ): LmsResult<Unit> = withContext(Dispatchers.IO) {
        val course = courseDao.getCourseByIdOnce(courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canManageCurriculum(actorRole, actorUserId, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to delete lesson.", LmsErrorCode.UNAUTHORIZED)
        }
        lessonDao.deleteLessonById(lessonId)
        if (syncEnqueuer != null && !actorUserId.isNullOrBlank()) {
            syncEnqueuer.enqueueLessonDelete(actorUserId, actorEmail.orEmpty(), lessonId)
        }
        LmsResult.Success(Unit)
    }

    suspend fun addResource(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        courseId: String,
        lessonId: String,
        title: String,
        resourceType: String,
        url: String,
        mimeType: String? = null
    ): LmsResult<LessonResourceEntity> = withContext(Dispatchers.IO) {
        val course = courseDao.getCourseByIdOnce(courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canManageCurriculum(actorRole, actorUserId, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to add resources.", LmsErrorCode.UNAUTHORIZED)
        }
        if (title.isBlank()) return@withContext LmsResult.Failure("Resource title cannot be empty.", LmsErrorCode.VALIDATION)
        if (!ResourceType.isValid(resourceType)) {
            return@withContext LmsResult.Failure("Invalid resource type '$resourceType'.", LmsErrorCode.VALIDATION)
        }
        val validUrl = when (val r = HttpsUrlValidator.validateRequired(url, "Resource URL")) {
            is LmsResult.Success -> r.data
            is LmsResult.Failure -> return@withContext r
        }
        val queued = syncEnqueuer != null && !actorUserId.isNullOrBlank()
        val existingCount = resourceDao.getResourcesForLessonOnce(lessonId).size
        val entity = LessonResourceEntity(
            courseId = courseId,
            lessonId = lessonId,
            title = title.trim(),
            resourceType = resourceType.lowercase(),
            url = validUrl,
            mimeType = mimeType?.trim()?.takeIf { it.isNotEmpty() },
            sortOrder = existingCount,
            syncStatus = if (queued) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
        )
        resourceDao.upsertResource(entity)
        if (queued) {
            syncEnqueuer!!.enqueueResourceUpsert(
                ownerUserId = actorUserId!!,
                ownerEmail = actorEmail.orEmpty(),
                resource = LessonResourceSyncPayload(
                    id = entity.id,
                    lessonId = entity.lessonId,
                    courseId = entity.courseId,
                    title = entity.title,
                    resourceType = entity.resourceType,
                    url = entity.url,
                    mimeType = entity.mimeType,
                    sortOrder = entity.sortOrder
                )
            )
        }
        LmsResult.Success(entity)
    }

    suspend fun deleteResource(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        courseId: String,
        resourceId: String
    ): LmsResult<Unit> = withContext(Dispatchers.IO) {
        val course = courseDao.getCourseByIdOnce(courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canManageCurriculum(actorRole, actorUserId, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to delete resources.", LmsErrorCode.UNAUTHORIZED)
        }
        resourceDao.deleteResourceById(resourceId)
        if (syncEnqueuer != null && !actorUserId.isNullOrBlank()) {
            syncEnqueuer.enqueueResourceDelete(actorUserId, actorEmail.orEmpty(), resourceId)
        }
        LmsResult.Success(Unit)
    }

    suspend fun recordLessonAccess(
        userEmail: String,
        userId: String?,
        courseId: String,
        lesson: LessonEntity
    ) = withContext(Dispatchers.IO) {
        val cleanEmail = userEmail.trim().lowercase()
        val now = System.currentTimeMillis()
        enrollmentDao.updateLastAccessedLesson(
            userEmail = cleanEmail,
            courseId = courseId,
            lastLessonId = lesson.id,
            accessedAt = now
        )
        val lessonNumber = lesson.legacyLessonNumber ?: (lesson.sortOrder + 1)
        val existing = lessonProgressDao.getProgressByLessonUuidOnce(cleanEmail, courseId, lesson.id)
        lessonProgressDao.markLessonCompletedInternal(
            LessonProgressEntity(
                userEmail = cleanEmail,
                courseId = courseId,
                lessonId = existing?.lessonId ?: lessonNumber,
                lessonTitle = lesson.title,
                completed = existing?.completed ?: false,
                userId = userId ?: existing?.userId,
                lessonUuid = lesson.id,
                lastAccessedAt = now,
                completedAt = existing?.completedAt,
                syncStatus = SyncStatus.LOCAL_ONLY
            )
        )
    }

    suspend fun setLessonCompletion(
        userEmail: String,
        userId: String?,
        courseId: String,
        lesson: LessonEntity,
        completed: Boolean
    ): Float = withContext(Dispatchers.IO) {
        val cleanEmail = userEmail.trim().lowercase()
        val now = System.currentTimeMillis()
        val lessonNumber = lesson.legacyLessonNumber ?: (lesson.sortOrder + 1)
        val existing = lessonProgressDao.getProgressByLessonUuidOnce(cleanEmail, courseId, lesson.id)
        val resolvedCompletedAt = if (completed) (existing?.completedAt ?: now) else null
        val queued = syncEnqueuer != null && !userId.isNullOrBlank()
        lessonProgressDao.markLessonCompletedInternal(
            LessonProgressEntity(
                userEmail = cleanEmail,
                courseId = courseId,
                lessonId = existing?.lessonId ?: lessonNumber,
                lessonTitle = lesson.title,
                completed = completed,
                userId = userId ?: existing?.userId,
                lessonUuid = lesson.id,
                lastAccessedAt = now,
                completedAt = resolvedCompletedAt,
                syncStatus = if (queued) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
            )
        )
        if (queued) {
            syncEnqueuer!!.enqueueLessonProgress(
                ownerUserId = userId!!,
                ownerEmail = cleanEmail,
                payload = LessonProgressSyncPayload(
                    courseId = courseId,
                    lessonUuid = lesson.id,
                    lessonTitle = lesson.title,
                    completed = completed,
                    completedAtMs = resolvedCompletedAt,
                    lastAccessedAtMs = now
                )
            )
        }
        val totalLessons = lessonDao.countPublishedLessonsForCourse(courseId)
        val completedCount = lessonProgressDao.countCompletedDistinctOnce(cleanEmail, courseId)
        val progress = if (totalLessons > 0) (completedCount.toFloat() / totalLessons.toFloat()).coerceIn(0f, 1f) else 0f
        val enrSync = if (queued) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
        enrollmentDao.updateEnrollmentProgressV13(cleanEmail, courseId, progress, now, enrSync)
        enrollmentDao.updateLastAccessedLesson(cleanEmail, courseId, lesson.id, now, enrSync)
        progress
    }

    suspend fun syncCurriculumFromCloud(courseId: String): SyncReport = withContext(Dispatchers.IO) {
        val remote = remoteDataSource
            ?: return@withContext SyncReport("curriculum", 0, false, "Remote data source unavailable.")
        try {
            val sections = remote.fetchSections(courseId).map {
                CourseSectionEntity(
                    id = it.id,
                    courseId = it.courseId,
                    title = it.title,
                    description = it.description,
                    sortOrder = it.sortOrder,
                    isPublished = it.isPublished,
                    syncStatus = SyncStatus.SYNCED
                )
            }
            val lessons = remote.fetchLessons(courseId).map {
                LessonEntity(
                    id = it.id,
                    courseId = it.courseId,
                    sectionId = it.sectionId,
                    legacyLessonNumber = it.legacyLessonNumber,
                    title = it.title,
                    description = it.description,
                    lessonType = it.lessonType,
                    content = it.content,
                    mediaUrl = it.mediaUrl,
                    duration = it.duration,
                    sortOrder = it.sortOrder,
                    isPublished = it.isPublished,
                    isPreview = it.isPreview,
                    syncStatus = SyncStatus.SYNCED
                )
            }
            val resources = remote.fetchResources(courseId).map {
                LessonResourceEntity(
                    id = it.id,
                    lessonId = it.lessonId,
                    courseId = it.courseId,
                    title = it.title,
                    resourceType = it.resourceType,
                    url = it.url,
                    mimeType = it.mimeType,
                    sortOrder = it.sortOrder,
                    syncStatus = SyncStatus.SYNCED
                )
            }
            if (sections.isNotEmpty()) sectionDao.upsertSections(sections)
            if (lessons.isNotEmpty()) lessonDao.upsertLessons(lessons)
            if (resources.isNotEmpty()) resourceDao.upsertResources(resources)
            SyncReport("curriculum", sections.size + lessons.size + resources.size, true)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            SyncReport("curriculum", 0, false, e.message ?: "Curriculum sync failed.")
        }
    }
}

class EnrollmentRepository(
    private val courseDao: CourseDao,
    private val enrollmentDao: EnrollmentDao,
    private val remoteDataSource: LmsRemoteDataSource? = null,
    private val syncEnqueuer: LmsSyncEnqueuer? = null
) {
    fun observeEnrollmentsForUser(userEmail: String): Flow<List<EnrollmentEntity>> =
        enrollmentDao.getEnrollmentsForUser(userEmail.trim().lowercase())

    fun observeActiveEnrollmentsForUser(userEmail: String): Flow<List<EnrollmentEntity>> =
        enrollmentDao.observeActiveEnrollmentsForUser(userEmail.trim().lowercase())

    fun observeEnrollmentsForCourse(courseId: String, status: String? = null): Flow<List<EnrollmentEntity>> =
        enrollmentDao.observeEnrollmentsForCourse(courseId, status)

    suspend fun enrollUser(
        userEmail: String,
        userId: String?,
        courseId: String,
        tryRemote: Boolean = false
    ): LmsResult<EnrollmentEntity> = withContext(Dispatchers.IO) {
        val cleanEmail = userEmail.trim().lowercase()
        val course = courseDao.getCourseByIdOnce(courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        val existing = enrollmentDao.getEnrollmentOnce(cleanEmail, courseId)
        val targetStatus = when (val decision = LmsAuthorization.canEnroll(course, existing)) {
            is LmsResult.Success -> decision.data
            is LmsResult.Failure -> return@withContext decision
        }

        var finalStatus = targetStatus
        var syncStatus = SyncStatus.LOCAL_ONLY
        var needsQueue = false
        if (tryRemote && remoteDataSource != null && !userId.isNullOrBlank()) {
            try {
                val remoteResult = remoteDataSource.enrollInCourse(courseId)
                finalStatus = remoteResult.enrollmentStatus
                syncStatus = SyncStatus.SYNCED
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Keep offline-first local enrollment marked PENDING_UPLOAD and queue durable retry
                syncStatus = SyncStatus.PENDING_UPLOAD
                needsQueue = true
            }
        } else if (syncEnqueuer != null && !userId.isNullOrBlank()) {
            syncStatus = SyncStatus.PENDING_UPLOAD
            needsQueue = true
        }

        val now = System.currentTimeMillis()
        val entity = EnrollmentEntity(
            userEmail = cleanEmail,
            courseId = courseId,
            progress = existing?.progress ?: 0f,
            enrolledAt = existing?.enrolledAt ?: now,
            userId = userId ?: existing?.userId,
            status = finalStatus,
            lastAccessedAt = existing?.lastAccessedAt,
            lastLessonId = existing?.lastLessonId,
            completedAt = existing?.completedAt,
            syncStatus = syncStatus,
            updatedAt = now
        )
        if (existing == null) {
            enrollmentDao.insertEnrollmentInternal(entity)
        } else {
            enrollmentDao.updateEnrollmentStatus(cleanEmail, courseId, finalStatus, now, syncStatus)
        }
        if (needsQueue && syncEnqueuer != null && !userId.isNullOrBlank()) {
            syncEnqueuer.enqueueEnrollmentAction(
                ownerUserId = userId,
                ownerEmail = cleanEmail,
                payload = EnrollmentSyncPayload(
                    courseId = courseId,
                    targetUserId = userId,
                    targetUserEmail = cleanEmail,
                    action = "REQUEST",
                    newStatus = finalStatus
                )
            )
        }
        LmsResult.Success(entity)
    }

    suspend fun cancelOwnEnrollment(
        userEmail: String,
        courseId: String,
        userId: String? = null
    ): LmsResult<Unit> = withContext(Dispatchers.IO) {
        val cleanEmail = userEmail.trim().lowercase()
        val existing = enrollmentDao.getEnrollmentOnce(cleanEmail, courseId)
            ?: return@withContext LmsResult.Failure("Enrollment not found.", LmsErrorCode.NOT_FOUND)
        if (existing.status == EnrollmentStatus.COMPLETED) {
            return@withContext LmsResult.Failure("Completed enrollments cannot be cancelled.", LmsErrorCode.VALIDATION)
        }
        val resolvedUid = userId ?: existing.userId
        val queued = syncEnqueuer != null && !resolvedUid.isNullOrBlank()
        enrollmentDao.updateEnrollmentStatus(
            userEmail = cleanEmail,
            courseId = courseId,
            status = EnrollmentStatus.CANCELLED,
            syncStatus = if (queued) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
        )
        if (queued) {
            syncEnqueuer!!.enqueueEnrollmentAction(
                ownerUserId = resolvedUid!!,
                ownerEmail = cleanEmail,
                payload = EnrollmentSyncPayload(
                    courseId = courseId,
                    targetUserId = resolvedUid,
                    targetUserEmail = cleanEmail,
                    action = "CANCEL",
                    newStatus = EnrollmentStatus.CANCELLED
                )
            )
        }
        LmsResult.Success(Unit)
    }

    suspend fun updateEnrollmentStatusAsStaff(
        actorRole: String?,
        actorUserId: String?,
        actorEmail: String?,
        targetUserEmail: String,
        courseId: String,
        newStatus: String
    ): LmsResult<Unit> = withContext(Dispatchers.IO) {
        val course = courseDao.getCourseByIdOnce(courseId)
            ?: return@withContext LmsResult.Failure("Course not found.", LmsErrorCode.NOT_FOUND)
        if (!LmsAuthorization.canApproveEnrollment(actorRole, actorUserId, actorEmail, course)) {
            return@withContext LmsResult.Failure("Not authorized to manage enrollments for this course.", LmsErrorCode.UNAUTHORIZED)
        }
        if (!EnrollmentStatus.isValid(newStatus)) {
            return@withContext LmsResult.Failure("Invalid enrollment status '$newStatus'.", LmsErrorCode.VALIDATION)
        }
        val cleanTarget = targetUserEmail.trim().lowercase()
        val existing = enrollmentDao.getEnrollmentOnce(cleanTarget, courseId)
        val queued = syncEnqueuer != null && !actorUserId.isNullOrBlank() && !existing?.userId.isNullOrBlank()
        val updated = enrollmentDao.updateEnrollmentStatus(
            userEmail = cleanTarget,
            courseId = courseId,
            status = newStatus.lowercase(),
            syncStatus = if (queued) SyncStatus.PENDING_UPLOAD else SyncStatus.LOCAL_ONLY
        )
        if (updated == 0) {
            return@withContext LmsResult.Failure("Enrollment not found.", LmsErrorCode.NOT_FOUND)
        }
        if (queued) {
            syncEnqueuer.enqueueEnrollmentAction(
                ownerUserId = actorUserId,
                ownerEmail = actorEmail.orEmpty(),
                payload = EnrollmentSyncPayload(
                    courseId = courseId,
                    targetUserId = existing.userId,
                    targetUserEmail = cleanTarget,
                    action = "STAFF_STATUS",
                    newStatus = newStatus.lowercase()
                )
            )
        }
        LmsResult.Success(Unit)
    }
}
