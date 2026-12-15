package com.example.learnhub

import com.example.learnhub.admin.data.AdminManagementGateway
import com.example.learnhub.admin.data.AdminSettingsCacheEntity
import com.example.learnhub.admin.data.AdminSettingsDto
import com.example.learnhub.admin.data.AlertListResponseDto
import com.example.learnhub.admin.data.AnnouncementDto
import com.example.learnhub.admin.data.AnnouncementListResponseDto
import com.example.learnhub.admin.data.AuditLogCacheEntity
import com.example.learnhub.admin.data.AuditLogDto
import com.example.learnhub.admin.data.AuditLogListResponseDto
import com.example.learnhub.admin.data.BatchCacheEntity
import com.example.learnhub.admin.data.BatchDto
import com.example.learnhub.admin.data.BatchListResponseDto
import com.example.learnhub.admin.data.BatchMembershipCacheEntity
import com.example.learnhub.admin.data.CourseCategoryCacheEntity
import com.example.learnhub.admin.data.CourseCategoryDto
import com.example.learnhub.admin.data.CourseReportDto
import com.example.learnhub.admin.data.DashboardMetricsDto
import com.example.learnhub.admin.data.DashboardMetricsPayload
import com.example.learnhub.admin.data.FacultyCourseAssignmentCacheEntity
import com.example.learnhub.admin.data.FacultyCourseAssignmentDto
import com.example.learnhub.admin.data.FacultyListResponseDto
import com.example.learnhub.admin.data.FacultySummaryDto
import com.example.learnhub.admin.data.GenericStatusResponseDto
import com.example.learnhub.admin.data.ManagedUserDetailsResponseDto
import com.example.learnhub.admin.data.ManagedUserDto
import com.example.learnhub.admin.data.ManagedUserListResponseDto
import com.example.learnhub.admin.data.ManagementAlertCacheEntity
import com.example.learnhub.admin.data.ManagementAlertDto
import com.example.learnhub.admin.data.Phase4CacheDao
import com.example.learnhub.admin.data.ReportsResponseDto
import com.example.learnhub.admin.data.SettingsResponseDto
import com.example.learnhub.admin.data.StudentOversightDto
import com.example.learnhub.admin.data.StudentOversightListResponseDto
import com.example.learnhub.admin.data.UserDetailMetricsDto
import com.example.learnhub.auth.AuthBackendGateway
import com.example.learnhub.auth.AuthRoles
import com.example.learnhub.auth.BackendAdminUpdateRoleResponse
import com.example.learnhub.auth.BackendAuthSecurityService
import com.example.learnhub.auth.BackendCallResult
import com.example.learnhub.auth.BackendLoginGuardResponse
import com.example.learnhub.auth.BackendOAuthCallbackResponse
import com.example.learnhub.auth.BackendOAuthInitResponse
import com.example.learnhub.auth.BackendOtpSendResponse
import com.example.learnhub.auth.BackendOtpVerifyResponse
import com.example.learnhub.auth.BackendTokenSessionResponse
import com.example.learnhub.auth.BruteForceLockoutManager
import com.example.learnhub.auth.InMemoryKeyValueStorage
import com.example.learnhub.auth.LearnHubAuthRepository
import com.example.learnhub.data.AnnouncementDao
import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.data.CourseDao
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.CourseInput
import com.example.learnhub.data.CourseOperationResult
import com.example.learnhub.data.SupabaseCourse
import com.example.learnhub.data.SupabaseProfile
import com.example.learnhub.data.UserDao
import com.example.learnhub.data.UserEntity
import com.example.learnhub.phase3contract.CourseOversightDataSource
import com.example.learnhub.phase3contract.CourseSummaryContract
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakePhase4UserDao : UserDao {
    val state = MutableStateFlow<List<UserEntity>>(emptyList())
    private var nextId = 1

    override suspend fun insertUserInternal(user: UserEntity): Long {
        val assigned = if (user.id == 0) nextId++ else user.id
        state.value = state.value + user.copy(id = assigned)
        return assigned.toLong()
    }

    override suspend fun updateUserById(
        userId: Int,
        name: String,
        email: String,
        phone: String,
        bio: String,
        role: String,
        supabaseUserId: String?
    ): Int {
        var count = 0
        state.value = state.value.map {
            if (it.id == userId) {
                count++
                it.copy(name = name, email = email, phone = phone, bio = bio, role = role, supabaseUserId = supabaseUserId)
            } else it
        }
        return count
    }

    override fun getUserBySupabaseId(supabaseUserId: String): Flow<UserEntity?> =
        state.map { list -> list.firstOrNull { it.supabaseUserId == supabaseUserId } }

    override suspend fun getUserBySupabaseIdOnce(supabaseUserId: String): UserEntity? =
        state.value.firstOrNull { it.supabaseUserId == supabaseUserId }

    override fun getAllUsers(): Flow<List<UserEntity>> = state

    override suspend fun updateUser(userId: Int, name: String, phone: String, bio: String, role: String) {
        state.value = state.value.map {
            if (it.id == userId) it.copy(name = name, phone = phone, bio = bio, role = role) else it
        }
    }

    override suspend fun updateUserRole(userId: Int, newRole: String, updatedAt: Long) {
        state.value = state.value.map {
            if (it.id == userId) it.copy(role = newRole, lastUpdatedAt = updatedAt) else it
        }
    }

    override suspend fun updateUserAccountStatusBySupabaseId(
        supabaseUserId: String,
        accountStatus: String,
        updatedAt: Long
    ) {
        state.value = state.value.map {
            if (it.supabaseUserId == supabaseUserId) {
                it.copy(accountStatus = accountStatus, lastUpdatedAt = updatedAt)
            } else it
        }
    }

    override suspend fun updateUserProfileFieldsBySupabaseId(
        supabaseUserId: String,
        name: String,
        phone: String,
        bio: String,
        updatedAt: Long
    ) {
        state.value = state.value.map {
            if (it.supabaseUserId == supabaseUserId) {
                it.copy(name = name, phone = phone, bio = bio, lastUpdatedAt = updatedAt)
            } else it
        }
    }

    override fun getUsersByRoles(roles: List<String>): Flow<List<UserEntity>> =
        state.map { list -> list.filter { it.role in roles } }

    override suspend fun deleteAllUsers() {
        state.value = emptyList()
    }
}

class FakePhase4CourseDao : CourseDao {
    val state = MutableStateFlow<List<CourseEntity>>(emptyList())

    override suspend fun insertCourse(course: CourseEntity) {
        state.value = state.value.filterNot { it.id == course.id } + course
    }

    override suspend fun insertCourseIfNotExists(course: CourseEntity) {
        if (state.value.none { it.id == course.id }) {
            state.value = state.value + course
        }
    }

    override suspend fun updateCloudCourseMetadata(
        courseId: String,
        title: String,
        instructor: String,
        description: String,
        duration: String,
        category: String,
        createdAt: String?,
        syncSource: String,
        status: String?,
        thumbnailUrl: String?,
        instructorId: String?,
        enrollmentType: String?,
        updatedAt: Long?
    ): Int {
        var count = 0
        state.value = state.value.map {
            if (it.id == courseId) {
                count++
                it.copy(
                    title = title,
                    instructor = instructor,
                    description = description,
                    duration = duration,
                    category = category,
                    createdAt = createdAt,
                    syncSource = syncSource,
                    status = status ?: it.status,
                    thumbnailUrl = thumbnailUrl ?: it.thumbnailUrl,
                    instructorId = instructorId ?: it.instructorId,
                    enrollmentType = enrollmentType ?: it.enrollmentType,
                    updatedAt = updatedAt ?: it.updatedAt
                )
            } else it
        }
        return count
    }

    override suspend fun getAllCoursesOnce(): List<CourseEntity> = state.value

    override fun getAllCourses(): Flow<List<CourseEntity>> = state.map { list -> list.filter { !it.isArchived } }
    override suspend fun getCourseByIdOnce(courseId: String): CourseEntity? = state.value.firstOrNull { it.id == courseId }
    override suspend fun getCourseByTitleOnce(title: String): CourseEntity? = state.value.firstOrNull { it.title == title }
    override suspend fun countCoursesByTitle(title: String): Int = state.value.count { it.title == title }
    override suspend fun deleteCourse(course: CourseEntity) {
        state.value = state.value.filterNot { it.id == course.id }
    }
    override fun getAllCoursesForManagement(): Flow<List<CourseEntity>> = state
    override suspend fun archiveCourse(courseId: String, archivedAt: Long, updatedAt: Long?) {
        state.value = state.value.map {
            if (it.id == courseId) it.copy(isArchived = true, archivedAt = archivedAt, updatedAt = updatedAt ?: it.updatedAt) else it
        }
    }
    override suspend fun restoreCourse(courseId: String, updatedAt: Long?) {
        state.value = state.value.map {
            if (it.id == courseId) it.copy(isArchived = false, archivedAt = null, updatedAt = updatedAt ?: it.updatedAt) else it
        }
    }
    override suspend fun updateCourseDetailsById(
        courseId: String,
        title: String,
        instructor: String,
        description: String,
        duration: String,
        category: String,
        updatedAt: Long
    ) {
        state.value = state.value.map {
            if (it.id == courseId) it.copy(title = title, instructor = instructor, description = description, duration = duration, category = category, updatedAt = updatedAt) else it
        }
    }
    override suspend fun deleteLessonProgressForCourse(courseId: String) {}
    override suspend fun deleteQuizResultsForCourse(courseId: String) {}
    override suspend fun deleteEnrollmentsForCourse(courseId: String) {}
    override suspend fun clearAnnouncementCourseIds(courseId: String) {}
    override suspend fun countCourseDeletionBlockers(courseId: String): Int = 0
    override suspend fun deleteCourseById(courseId: String) {
        state.value = state.value.filterNot { it.id == courseId }
    }
    override suspend fun updateCourseMetadataV13(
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
        updatedAt: Long
    ) {
        state.value = state.value.map {
            if (it.id == courseId) {
                it.copy(
                    title = title,
                    instructor = instructor,
                    description = description,
                    duration = duration,
                    category = category,
                    status = status,
                    thumbnailUrl = thumbnailUrl,
                    instructorId = instructorId,
                    enrollmentType = enrollmentType,
                    updatedAt = updatedAt
                )
            } else it
        }
    }
    override suspend fun updateCourseStatus(courseId: String, status: String, updatedAt: Long) {
        state.value = state.value.map {
            if (it.id == courseId) it.copy(status = status, updatedAt = updatedAt) else it
        }
    }
    override fun observeCategories(publishedOnly: Boolean): Flow<List<String>> {
        return state.map { list ->
            list.filter { !it.isArchived && (!publishedOnly || it.status == "published") }
                .map { it.category }
                .distinct()
                .sorted()
        }
    }
    override suspend fun searchCoursesPaged(
        query: String,
        category: String?,
        status: String?,
        includeArchived: Boolean,
        limit: Int,
        offset: Int
    ): List<CourseEntity> {
        val q = query.trim().lowercase()
        return state.value.filter { c ->
            (includeArchived || !c.isArchived) &&
                (status == null || c.status == status) &&
                (category == null || c.category.trim().equals(category.trim(), ignoreCase = true)) &&
                (q.isEmpty() || c.title.lowercase().contains(q) || c.description.lowercase().contains(q) ||
                    c.instructor.lowercase().contains(q) || c.category.lowercase().contains(q))
        }.drop(offset).take(limit)
    }
    override suspend fun countCoursesMatching(
        query: String,
        category: String?,
        status: String?,
        includeArchived: Boolean
    ): Int = searchCoursesPaged(query, category, status, includeArchived, Int.MAX_VALUE, 0).size
}

class FakePhase4AnnouncementDao : AnnouncementDao {
    val state = MutableStateFlow<List<AnnouncementEntity>>(emptyList())

    override suspend fun insertAnnouncement(announcement: AnnouncementEntity) {
        state.value = state.value + announcement
    }
    override fun getAllAnnouncements(): Flow<List<AnnouncementEntity>> = state
    override fun getUnreadAnnouncements(): Flow<List<AnnouncementEntity>> = state.map { list -> list.filter { !it.isRead } }
    override suspend fun markAsRead(announcementId: Int) {
        state.value = state.value.map { if (it.id == announcementId) it.copy(isRead = true) else it }
    }
    override suspend fun markAllAsRead() {
        state.value = state.value.map { it.copy(isRead = true) }
    }
    override suspend fun deleteAnnouncement(announcementId: Int) {
        state.value = state.value.filterNot { it.id == announcementId }
    }
    override fun getUnreadCount(): Flow<Int> = state.map { list -> list.count { !it.isRead } }
    override suspend fun getAnnouncementByIdOnce(announcementId: Int): AnnouncementEntity? =
        state.value.firstOrNull { it.id == announcementId }
    override suspend fun updateAnnouncementDetails(
        id: Int,
        title: String,
        message: String,
        courseId: String?,
        courseTitle: String,
        targetAudience: String,
        status: String,
        publishedAt: Long?,
        updatedAt: Long,
        syncStatus: String
    ): Int {
        var count = 0
        state.value = state.value.map {
            if (it.id == id) {
                count++
                it.copy(
                    title = title,
                    message = message,
                    courseId = courseId,
                    courseTitle = courseTitle,
                    targetAudience = targetAudience,
                    status = status,
                    publishedAt = publishedAt,
                    updatedAt = updatedAt,
                    syncStatus = syncStatus
                )
            } else it
        }
        return count
    }
    override suspend fun searchAnnouncementsPaged(
        query: String,
        audience: String?,
        courseId: String?,
        publishedOnly: Boolean,
        limit: Int,
        offset: Int
    ): List<AnnouncementEntity> {
        val q = query.trim().lowercase()
        return state.value.filter { a ->
            (!publishedOnly || a.status == "published") &&
                (audience == null || a.targetAudience == audience) &&
                (courseId == null || a.courseId == courseId) &&
                (q.isEmpty() || a.title.lowercase().contains(q) || a.message.lowercase().contains(q) || a.courseTitle.lowercase().contains(q))
        }.drop(offset).take(limit)
    }
    override fun observeRecentPublishedAnnouncements(limit: Int): Flow<List<AnnouncementEntity>> =
        state.map { list -> list.filter { it.status == "published" }.take(limit) }

    override suspend fun insertAnnouncementReturningId(announcement: AnnouncementEntity): Long {
        val nextId = if (announcement.id > 0) announcement.id else (state.value.maxOfOrNull { it.id } ?: 0) + 1
        state.value = state.value + announcement.copy(id = nextId)
        return nextId.toLong()
    }

    override suspend fun getByRemoteIdOnce(remoteId: String): AnnouncementEntity? =
        state.value.firstOrNull { it.remoteId == remoteId }

    override suspend fun setRemoteIdAndSyncStatus(id: Int, remoteId: String, syncStatus: String) {
        state.value = state.value.map { if (it.id == id) it.copy(remoteId = remoteId, syncStatus = syncStatus) else it }
    }

    override suspend fun updateSyncStatusByRemoteId(remoteId: String, syncStatus: String) {
        state.value = state.value.map { if (it.remoteId == remoteId) it.copy(syncStatus = syncStatus) else it }
    }

    override suspend fun deleteByRemoteId(remoteId: String) {
        state.value = state.value.filterNot { it.remoteId == remoteId }
    }

    override suspend fun deleteSyncedAnnouncements() {
        state.value = state.value.filterNot { it.syncStatus == "SYNCED" }
    }
}

class FakePhase4CacheDao : Phase4CacheDao {
    val facultyAssignments = MutableStateFlow<List<FacultyCourseAssignmentCacheEntity>>(emptyList())
    val batches = MutableStateFlow<List<BatchCacheEntity>>(emptyList())
    val batchMemberships = MutableStateFlow<List<BatchMembershipCacheEntity>>(emptyList())
    val categories = MutableStateFlow<List<CourseCategoryCacheEntity>>(emptyList())
    var settings: AdminSettingsCacheEntity? = null
    val auditLogs = MutableStateFlow<List<AuditLogCacheEntity>>(emptyList())
    val alerts = MutableStateFlow<List<ManagementAlertCacheEntity>>(emptyList())

    override fun observeActiveFacultyAssignments(): Flow<List<FacultyCourseAssignmentCacheEntity>> = facultyAssignments
    override suspend fun getActiveFacultyAssignmentsOnce(): List<FacultyCourseAssignmentCacheEntity> = facultyAssignments.value
    override suspend fun insertFacultyAssignments(items: List<FacultyCourseAssignmentCacheEntity>) {
        facultyAssignments.value = facultyAssignments.value + items
    }
    override suspend fun clearFacultyAssignments() {
        facultyAssignments.value = emptyList()
    }

    override fun observeBatches(): Flow<List<BatchCacheEntity>> = batches
    override suspend fun getBatchesOnce(): List<BatchCacheEntity> = batches.value
    override suspend fun insertBatches(items: List<BatchCacheEntity>) {
        batches.value = batches.value + items
    }
    override suspend fun clearBatches() {
        batches.value = emptyList()
    }

    override suspend fun getBatchMembersOnce(batchId: String): List<BatchMembershipCacheEntity> =
        batchMemberships.value.filter { it.batchId == batchId && it.isActive }
    override suspend fun insertBatchMemberships(items: List<BatchMembershipCacheEntity>) {
        batchMemberships.value = batchMemberships.value + items
    }
    override suspend fun clearBatchMemberships() {
        batchMemberships.value = emptyList()
    }

    override fun observeCategories(): Flow<List<CourseCategoryCacheEntity>> = categories
    override suspend fun getCategoriesOnce(): List<CourseCategoryCacheEntity> = categories.value
    override suspend fun insertCategories(items: List<CourseCategoryCacheEntity>) {
        categories.value = categories.value + items
    }
    override suspend fun clearCategories() {
        categories.value = emptyList()
    }

    override suspend fun getSettingsOnce(): AdminSettingsCacheEntity? = settings
    override suspend fun upsertSettings(settings: AdminSettingsCacheEntity) {
        this.settings = settings
    }
    override suspend fun clearSettings() {
        this.settings = null
    }

    override suspend fun getAuditLogsOnce(limit: Int): List<AuditLogCacheEntity> = auditLogs.value.take(limit)
    override suspend fun insertAuditLogs(items: List<AuditLogCacheEntity>) {
        auditLogs.value = auditLogs.value + items
    }
    override suspend fun clearAuditLogs() {
        auditLogs.value = emptyList()
    }

    override fun observeAlerts(): Flow<List<ManagementAlertCacheEntity>> = alerts
    override suspend fun getAlertsOnce(): List<ManagementAlertCacheEntity> = alerts.value
    override suspend fun insertAlerts(items: List<ManagementAlertCacheEntity>) {
        alerts.value = alerts.value + items
    }
    override suspend fun clearAlerts() {
        alerts.value = emptyList()
    }
    override suspend fun markAlertRead(alertId: String) {
        alerts.value = alerts.value.map { if (it.id == alertId) it.copy(isRead = true) else it }
    }
}

class FakeCourseOversightDataSource(
    private val courseDao: FakePhase4CourseDao
) : CourseOversightDataSource {
    override fun observeAllCourses(): Flow<List<CourseSummaryContract>> = courseDao.state.map { list ->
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

    override suspend fun getCourseById(courseId: String): CourseSummaryContract? =
        courseDao.getCourseByIdOnce(courseId)?.let {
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

    override suspend fun delegateCreateCourse(input: CourseInput): CourseOperationResult<SupabaseCourse> {
        val created = CourseEntity(
            id = "course-${courseDao.state.value.size + 1}",
            title = input.title,
            instructor = input.instructor,
            description = input.description,
            duration = input.duration,
            category = input.category
        )
        courseDao.insertCourse(created)
        return CourseOperationResult.Success(
            SupabaseCourse(
                id = created.id,
                title = created.title,
                instructor = created.instructor,
                description = created.description,
                duration = created.duration,
                category = created.category
            )
        )
    }

    override suspend fun delegateUpdateCourse(
        courseId: String,
        input: CourseInput
    ): CourseOperationResult<SupabaseCourse> {
        courseDao.updateCourseDetailsById(
            courseId = courseId,
            title = input.title,
            instructor = input.instructor,
            description = input.description,
            duration = input.duration,
            category = input.category
        )
        return CourseOperationResult.Success(
            SupabaseCourse(
                id = courseId,
                title = input.title,
                instructor = input.instructor,
                description = input.description,
                duration = input.duration,
                category = input.category
            )
        )
    }

    override suspend fun delegateLocalArchiveCourse(courseId: String): Result<Unit> {
        courseDao.archiveCourse(courseId)
        return Result.success(Unit)
    }

    override suspend fun delegateLocalRestoreCourse(courseId: String): Result<Unit> {
        courseDao.restoreCourse(courseId)
        return Result.success(Unit)
    }
}

class FakePhase4AdminGateway : AdminManagementGateway {
    var offlineMode = false
    var rejectAsForbidden = false
    val calledActions = mutableListOf<String>()

    var dashboardMetrics = DashboardMetricsDto(
        totalUsers = 25,
        activeUsers = 23,
        suspendedUsers = 2,
        totalFaculty = 4,
        totalStudents = 20,
        totalCourses = 6,
        publishedCourses = 5,
        archivedCourses = 1,
        totalEnrollments = 40,
        averageProgressPercent = 67.5,
        quizAttemptsCount = 15,
        averageQuizScorePercent = 82.0,
        activeBatches = 3,
        unreadAlerts = 2,
        recentAuditEvents = 12,
        assignedCoursesCount = 2,
        assignedBatchesCount = 1,
        enrolledStudentsCount = 12,
        totalEnrollmentsCount = 14,
        averageCourseProgressPercent = 71.0,
        courseAnnouncementsCount = 3,
        unreadAlertsCount = 1
    )

    val users = mutableListOf(
        ManagedUserDto(
            id = "admin-uuid",
            fullName = "Admin User",
            email = "admin@roshani.edu",
            role = AuthRoles.ADMIN,
            accountStatus = "ACTIVE",
            enrollmentCount = 0
        ),
        ManagedUserDto(
            id = "faculty-1-uuid",
            fullName = "Prof. Meera",
            email = "meera@roshani.edu",
            role = AuthRoles.FACULTY,
            accountStatus = "ACTIVE",
            enrollmentCount = 0
        ),
        ManagedUserDto(
            id = "student-1-uuid",
            fullName = "Riya Sharma",
            email = "riya@roshani.edu",
            role = AuthRoles.STUDENT,
            accountStatus = "ACTIVE",
            enrollmentCount = 2
        ),
        ManagedUserDto(
            id = "student-2-uuid",
            fullName = "Arjun Patel",
            email = "arjun@roshani.edu",
            role = AuthRoles.STUDENT,
            accountStatus = "SUSPENDED",
            statusReason = "Policy review",
            enrollmentCount = 1
        )
    )

    val faculty = mutableListOf(
        FacultySummaryDto(
            id = "faculty-1-uuid",
            fullName = "Prof. Meera",
            role = AuthRoles.FACULTY,
            accountStatus = "ACTIVE",
            assignedCoursesCount = 1,
            totalStudentsCount = 12,
            assignedCourses = listOf(
                FacultyCourseAssignmentDto(
                    assignmentId = "assign-1",
                    courseId = "course-1",
                    courseTitle = "Kotlin Fundamentals",
                    category = "Programming",
                    assignmentRole = "PRIMARY"
                )
            )
        )
    )

    val students = mutableListOf(
        StudentOversightDto(
            userId = "student-1-uuid",
            fullName = "Riya Sharma",
            accountStatus = "ACTIVE",
            enrolledCoursesCount = 2,
            averageProgressPercent = 75.0,
            completedLessonsCount = 8,
            quizAttemptsCount = 3,
            averageQuizPercent = 88.0,
            isInactive = false
        ),
        StudentOversightDto(
            userId = "student-2-uuid",
            fullName = "Arjun Patel",
            accountStatus = "SUSPENDED",
            enrolledCoursesCount = 1,
            averageProgressPercent = 10.0,
            completedLessonsCount = 1,
            quizAttemptsCount = 0,
            averageQuizPercent = null,
            isInactive = true
        )
    )

    val batches = mutableListOf(
        BatchDto(
            id = "batch-1",
            name = "Kotlin Fall Cohort",
            code = "KT-2026-A",
            courseId = "course-1",
            courseTitle = "Kotlin Fundamentals",
            academicTerm = "2026-2027",
            status = "ACTIVE",
            maxCapacity = 50,
            studentCount = 12,
            facultyCount = 1
        )
    )

    val announcements = mutableListOf(
        AnnouncementDto(
            id = "ann-1",
            title = "Welcome Term",
            message = "Semester begins Monday",
            audienceScope = "GLOBAL",
            isPublished = true
        ),
        AnnouncementDto(
            id = "ann-2",
            title = "Lab 1",
            message = "Submit Kotlin setup",
            courseId = "course-1",
            audienceScope = "COURSE",
            isPublished = true
        )
    )

    val auditLogs = mutableListOf(
        AuditLogDto(
            id = "audit-1",
            actorUserId = "admin-uuid",
            targetUserId = "student-2-uuid",
            eventType = "USER_SUSPENDED",
            status = "SUCCESS"
        )
    )

    val alerts = mutableListOf(
        ManagementAlertDto(
            id = "alert-1",
            title = "Account Suspended",
            message = "Review pending",
            alertType = "ACCOUNT",
            severity = "WARN",
            targetRole = AuthRoles.ADMIN,
            isRead = false
        )
    )

    var settings = AdminSettingsDto()
    val categories = mutableListOf(
        CourseCategoryDto(id = "cat-1", name = "Programming", description = "CS & Mobile", isActive = true)
    )

    private fun <T> checkAvailability(action: String, block: () -> T): BackendCallResult<T> {
        calledActions += action
        if (offlineMode) return BackendCallResult.Unavailable("Network unavailable")
        if (rejectAsForbidden) return BackendCallResult.Rejected(403, "FORBIDDEN", "Forbidden")
        return BackendCallResult.Success(block())
    }

    override suspend fun fetchDashboardMetrics(accessToken: String, dateRangeDays: Int): BackendCallResult<DashboardMetricsPayload> =
        checkAvailability("get_dashboard_metrics") {
            DashboardMetricsPayload(role = AuthRoles.ADMIN, scope = "ORG", dateRangeDays = dateRangeDays, metrics = dashboardMetrics)
        }

    override suspend fun listUsers(
        accessToken: String,
        query: String,
        roleFilter: String,
        statusFilter: String,
        page: Int,
        pageSize: Int
    ): BackendCallResult<ManagedUserListResponseDto> = checkAvailability("list_users") {
        val filtered = users.filter { u ->
            (roleFilter.equals("All", true) || u.role.equals(roleFilter, true)) &&
                (statusFilter.equals("ALL", true) || u.accountStatus.equals(statusFilter, true)) &&
                (query.isBlank() || u.fullName.contains(query, true) || u.email.contains(query, true))
        }
        ManagedUserListResponseDto(items = filtered, page = page, pageSize = pageSize, totalCount = filtered.size, hasMore = false)
    }

    override suspend fun getUserDetails(accessToken: String, targetUserId: String): BackendCallResult<ManagedUserDetailsResponseDto> =
        checkAvailability("get_user_details") {
            val u = users.firstOrNull { it.id == targetUserId } ?: ManagedUserDto(id = targetUserId)
            ManagedUserDetailsResponseDto(
                user = u,
                metrics = UserDetailMetricsDto(enrolledCoursesCount = u.enrollmentCount, completedLessonsCount = 5, quizAttemptsCount = 2, averageQuizPercentage = 85.0)
            )
        }

    override suspend fun updateUserProfile(
        accessToken: String,
        targetUserId: String,
        fullName: String,
        phone: String,
        bio: String
    ): BackendCallResult<GenericStatusResponseDto> = checkAvailability("update_user_profile") {
        val idx = users.indexOfFirst { it.id == targetUserId }
        if (idx >= 0) {
            users[idx] = users[idx].copy(fullName = fullName, phone = phone, bio = bio)
        }
        GenericStatusResponseDto(updated = true)
    }

    override suspend fun setUserAccountStatus(
        accessToken: String,
        targetUserId: String,
        accountStatus: String,
        reason: String
    ): BackendCallResult<GenericStatusResponseDto> = checkAvailability("set_user_account_status") {
        val idx = users.indexOfFirst { it.id == targetUserId }
        if (idx >= 0) {
            users[idx] = users[idx].copy(accountStatus = accountStatus, statusReason = reason)
        }
        GenericStatusResponseDto(updated = true)
    }

    override suspend fun listFaculty(accessToken: String, query: String): BackendCallResult<FacultyListResponseDto> =
        checkAvailability("list_faculty") {
            FacultyListResponseDto(
                items = faculty.filter { query.isBlank() || it.fullName.contains(query, true) }
            )
        }

    override suspend fun assignFacultyCourse(
        accessToken: String,
        facultyUserId: String,
        courseId: String,
        assignmentRole: String
    ): BackendCallResult<GenericStatusResponseDto> = checkAvailability("assign_faculty_course") {
        val idx = faculty.indexOfFirst { it.id == facultyUserId }
        if (idx >= 0) {
            val existing = faculty[idx]
            val updatedCourses = existing.assignedCourses.filterNot { it.courseId == courseId } +
                FacultyCourseAssignmentDto(
                    assignmentId = "assign-${courseId}",
                    courseId = courseId,
                    courseTitle = "Course $courseId",
                    assignmentRole = assignmentRole
                )
            faculty[idx] = existing.copy(assignedCoursesCount = updatedCourses.size, assignedCourses = updatedCourses)
        }
        GenericStatusResponseDto(assigned = true)
    }

    override suspend fun unassignFacultyCourse(
        accessToken: String,
        facultyUserId: String,
        courseId: String
    ): BackendCallResult<GenericStatusResponseDto> = checkAvailability("unassign_faculty_course") {
        val idx = faculty.indexOfFirst { it.id == facultyUserId }
        if (idx >= 0) {
            val updated = faculty[idx].assignedCourses.filterNot { it.courseId == courseId }
            faculty[idx] = faculty[idx].copy(assignedCoursesCount = updated.size, assignedCourses = updated)
        }
        GenericStatusResponseDto(unassigned = true)
    }

    override suspend fun listStudents(
        accessToken: String,
        query: String,
        courseId: String?,
        batchId: String?,
        page: Int,
        pageSize: Int
    ): BackendCallResult<StudentOversightListResponseDto> = checkAvailability("list_students") {
        val filtered = students.filter { query.isBlank() || it.fullName.contains(query, true) }
        StudentOversightListResponseDto(items = filtered, page = page, pageSize = pageSize, totalCount = filtered.size, hasMore = false)
    }

    override suspend fun setCourseOversight(
        accessToken: String,
        courseId: String,
        publicationStatus: String,
        ownerFacultyId: String?,
        oversightNotes: String?
    ): BackendCallResult<GenericStatusResponseDto> = checkAvailability("set_course_oversight") {
        GenericStatusResponseDto(saved = true)
    }

    override suspend fun listBatches(accessToken: String): BackendCallResult<BatchListResponseDto> =
        checkAvailability("list_batches") { BatchListResponseDto(items = batches.toList()) }

    override suspend fun saveBatch(
        accessToken: String,
        batchId: String?,
        name: String,
        code: String,
        courseId: String,
        academicTerm: String,
        status: String,
        maxCapacity: Int?
    ): BackendCallResult<GenericStatusResponseDto> = checkAvailability("save_batch") {
        val id = batchId ?: "batch-${batches.size + 1}"
        batches.removeAll { it.id == id }
        batches += BatchDto(
            id = id,
            name = name,
            code = code,
            courseId = courseId,
            academicTerm = academicTerm,
            status = status,
            maxCapacity = maxCapacity
        )
        GenericStatusResponseDto(saved = true)
    }

    override suspend fun assignBatchMember(
        accessToken: String,
        batchId: String,
        userId: String,
        memberRole: String
    ): BackendCallResult<GenericStatusResponseDto> = checkAvailability("assign_batch_member") {
        GenericStatusResponseDto(assigned = true)
    }

    override suspend fun removeBatchMember(
        accessToken: String,
        batchId: String,
        userId: String
    ): BackendCallResult<GenericStatusResponseDto> = checkAvailability("remove_batch_member") {
        GenericStatusResponseDto(removed = true)
    }

    override suspend fun listAnnouncements(accessToken: String): BackendCallResult<AnnouncementListResponseDto> =
        checkAvailability("list_announcements") { AnnouncementListResponseDto(items = announcements.toList()) }

    override suspend fun saveAnnouncement(
        accessToken: String,
        announcementId: String?,
        title: String,
        message: String,
        courseId: String?,
        batchId: String?,
        audienceScope: String,
        targetRole: String?,
        isPublished: Boolean
    ): BackendCallResult<GenericStatusResponseDto> = checkAvailability("save_announcement") {
        val id = announcementId ?: "ann-${announcements.size + 1}"
        announcements.removeAll { it.id == id }
        announcements += AnnouncementDto(
            id = id,
            title = title,
            message = message,
            courseId = courseId,
            batchId = batchId,
            audienceScope = audienceScope,
            targetRole = targetRole,
            isPublished = isPublished
        )
        GenericStatusResponseDto(saved = true)
    }

    override suspend fun deleteAnnouncement(
        accessToken: String,
        announcementId: String
    ): BackendCallResult<GenericStatusResponseDto> = checkAvailability("delete_announcement") {
        announcements.removeAll { it.id == announcementId }
        GenericStatusResponseDto(deleted = true)
    }

    override suspend fun getReports(
        accessToken: String,
        dateRangeDays: Int,
        courseId: String?,
        batchId: String?,
        page: Int,
        pageSize: Int
    ): BackendCallResult<ReportsResponseDto> = checkAvailability("get_reports") {
        ReportsResponseDto(
            scope = "ORG",
            dateRangeDays = dateRangeDays,
            courseReports = listOf(
                CourseReportDto(
                    courseId = "course-1",
                    title = "Kotlin Fundamentals",
                    category = "Programming",
                    instructor = "Prof. Meera",
                    enrollmentsCount = 12,
                    averageProgressPercent = 72.5,
                    completionRatePercent = 50.0,
                    completedLessonsCount = 48,
                    quizAttemptsCount = 10,
                    averageQuizScorePercent = 86.0
                )
            ),
            page = page,
            pageSize = pageSize,
            totalCount = 1,
            hasMore = false,
            definitions = mapOf("completionRatePercent" to "Percent of enrollments with progress >= 1.0")
        )
    }

    override suspend fun listAuditLogs(
        accessToken: String,
        query: String,
        eventType: String?,
        statusFilter: String?,
        dateRangeDays: Int,
        page: Int,
        pageSize: Int
    ): BackendCallResult<AuditLogListResponseDto> = checkAvailability("list_audit_logs") {
        AuditLogListResponseDto(items = auditLogs.toList(), page = page, pageSize = pageSize, totalCount = auditLogs.size)
    }

    override suspend fun listAlerts(accessToken: String): BackendCallResult<AlertListResponseDto> =
        checkAvailability("list_alerts") { AlertListResponseDto(items = alerts.toList()) }

    override suspend fun markAlertRead(accessToken: String, alertId: String): BackendCallResult<GenericStatusResponseDto> =
        checkAvailability("mark_alert_read") {
            val idx = alerts.indexOfFirst { it.id == alertId }
            if (idx >= 0) alerts[idx] = alerts[idx].copy(isRead = true)
            GenericStatusResponseDto(updated = true)
        }

    override suspend fun createAlert(
        accessToken: String,
        title: String,
        message: String,
        alertType: String,
        severity: String,
        targetRole: String?,
        courseId: String?,
        batchId: String?
    ): BackendCallResult<GenericStatusResponseDto> = checkAvailability("create_alert") {
        alerts += ManagementAlertDto(
            id = "alert-${alerts.size + 1}",
            title = title,
            message = message,
            alertType = alertType,
            severity = severity,
            targetRole = targetRole,
            courseId = courseId,
            batchId = batchId
        )
        GenericStatusResponseDto(created = true)
    }

    override suspend fun getSettings(accessToken: String): BackendCallResult<SettingsResponseDto> =
        checkAvailability("get_settings") {
            SettingsResponseDto(settings = settings, categories = categories.toList())
        }

    override suspend fun updateSettings(
        accessToken: String,
        organizationName: String,
        academicYear: String,
        defaultEnrollmentPolicy: String,
        inAppAlertsEnabled: Boolean,
        emailNotificationsEnabled: Boolean,
        defaultMaxBatchSize: Int,
        maintenanceMode: Boolean
    ): BackendCallResult<GenericStatusResponseDto> = checkAvailability("update_settings") {
        settings = settings.copy(
            organizationName = organizationName,
            academicYear = academicYear,
            defaultEnrollmentPolicy = defaultEnrollmentPolicy,
            inAppAlertsEnabled = inAppAlertsEnabled,
            emailNotificationsEnabled = emailNotificationsEnabled,
            defaultMaxBatchSize = defaultMaxBatchSize,
            maintenanceMode = maintenanceMode
        )
        GenericStatusResponseDto(saved = true)
    }

    override suspend fun saveCourseCategory(
        accessToken: String,
        name: String,
        description: String,
        isActive: Boolean,
        sortOrder: Int
    ): BackendCallResult<GenericStatusResponseDto> = checkAvailability("save_course_category") {
        categories.removeAll { it.name.equals(name, true) }
        categories += CourseCategoryDto(
            id = "cat-${categories.size + 1}",
            name = name,
            description = description,
            isActive = isActive,
            sortOrder = sortOrder
        )
        GenericStatusResponseDto(saved = true)
    }
}

@OptIn(kotlin.time.ExperimentalTime::class)
fun buildPhase4TestAuthRepository(
    userDao: UserDao,
    actorId: String = "admin-uuid",
    actorEmail: String = "admin@roshani.edu",
    rejectRoleChange: Boolean = false
): LearnHubAuthRepository {
    val storage = InMemoryKeyValueStorage()
    val lockout = BruteForceLockoutManager(storage = storage)
    val session = UserSession(
        accessToken = "test-access-token",
        refreshToken = "test-refresh-token",
        expiresIn = 3600L,
        tokenType = "bearer",
        user = UserInfo(id = actorId, email = actorEmail, aud = "authenticated")
    )

    val authGateway = object : AuthBackendGateway {
        override suspend fun signInWithEmail(email: String, password: String) = actorId to email
        override suspend fun signUpWithEmail(name: String, email: String, password: String) = actorId
        override suspend fun fetchCurrentProfile() = SupabaseProfile(id = actorId, fullName = "Actor", role = AuthRoles.ADMIN)
        override suspend fun currentSession(): UserSession = session
        override suspend fun importSession(session: UserSession) {}
        override suspend fun loadSessionFromStorage(): Boolean = true
        override suspend fun refreshCurrentSession(): UserSession = session
        override suspend fun signOut(global: Boolean) {}
    }

    val securityService = object : BackendAuthSecurityService {
        override suspend fun initGoogleOAuth(redirectUri: String, clientNonce: String, codeChallenge: String) =
            BackendCallResult.Success(BackendOAuthInitResponse("s", 1L, "https://example.com"))
        override suspend fun verifyOAuthCallback(accessToken: String, state: String, clientNonce: String, redirectUri: String) =
            BackendCallResult.Success(BackendOAuthCallbackResponse(verified = true, stateId = "state-1", provider = "google"))
        override suspend fun loginWithPasswordGuard(email: String, password: String) =
            BackendCallResult.Success(BackendLoginGuardResponse(isLocked = false))
        override suspend fun checkLoginGuard(email: String, action: String, actionType: String, bearerToken: String?) =
            BackendCallResult.Success(BackendLoginGuardResponse(isLocked = false))
        override suspend fun sendEmailOtp(email: String, purpose: String) =
            BackendCallResult.Success(BackendOtpSendResponse("c", "e", "r"))
        override suspend fun verifyEmailOtp(email: String, token: String, type: String) =
            BackendCallResult.Success(BackendOtpVerifyResponse(verified = true, userId = actorId))
        override suspend fun storeEncryptedToken(accessToken: String, refreshToken: String, provider: String) =
            BackendCallResult.Success(BackendTokenSessionResponse(tokenRecordId = "rec"))
        override suspend fun rotateEncryptedToken(
            accessToken: String,
            tokenRecordId: String,
            newRefreshToken: String,
            previousRefreshToken: String?,
            expectedRotationCount: Int?
        ) = BackendCallResult.Success(BackendTokenSessionResponse(tokenRecordId = tokenRecordId))
        override suspend fun revokeEncryptedTokens(accessToken: String, tokenRecordId: String?) =
            BackendCallResult.Success(BackendTokenSessionResponse(revoked = true))
        override suspend fun adminUpdateUserRole(accessToken: String, targetUserId: String, newRole: String) =
            if (rejectRoleChange) BackendCallResult.Rejected(403, "FORBIDDEN", "Forbidden")
            else BackendCallResult.Success(BackendAdminUpdateRoleResponse(updated = true))
    }

    return LearnHubAuthRepository(
        userDao = userDao,
        authGateway = authGateway,
        lockoutManager = lockout,
        backendSecurityService = securityService
    )
}
