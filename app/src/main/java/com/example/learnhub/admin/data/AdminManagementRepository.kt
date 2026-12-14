package com.example.learnhub.admin.data

import com.example.learnhub.auth.AuthRoles
import com.example.learnhub.auth.BackendCallResult
import com.example.learnhub.auth.LearnHubAuthRepository
import com.example.learnhub.data.AnnouncementDao
import com.example.learnhub.data.CourseDao
import com.example.learnhub.data.CourseInput
import com.example.learnhub.data.CourseOperationResult
import com.example.learnhub.data.UserDao
import com.example.learnhub.data.UserEntity
import com.example.learnhub.phase3contract.AssignmentOversightDataSource
import com.example.learnhub.phase3contract.AssignmentOversightSnapshot
import com.example.learnhub.phase3contract.CourseOversightDataSource
import com.example.learnhub.phase3contract.CourseSummaryContract
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class AdminManagementRepository(
    private val gateway: AdminManagementGateway,
    private val cacheDao: Phase4CacheDao,
    private val userDao: UserDao,
    private val courseDao: CourseDao,
    private val announcementDao: AnnouncementDao,
    private val courseOversight: CourseOversightDataSource,
    private val assignmentOversight: AssignmentOversightDataSource,
    private val authRepository: LearnHubAuthRepository,
    private val accessTokenProvider: () -> String?
) {
    private val json = Json { ignoreUnknownKeys = true }

    private fun requireToken(): String? = accessTokenProvider()?.trim()?.takeIf { it.isNotEmpty() }

    private fun <T> permissionDenied(message: String): ManagementOperationResult<T> =
        ManagementOperationResult.Failure(message = message, isPermissionDenied = true)

    fun observeLocalCourses(): Flow<List<CourseSummaryContract>> = courseOversight.observeAllCourses()

    suspend fun loadAssignmentPlaceholder(courseIds: Set<String>): AssignmentOversightSnapshot {
        return assignmentOversight.fetchAssignmentSummaries(courseIds).getOrElse {
            AssignmentOversightSnapshot(
                isPhase3ModuleConnected = false,
                statusNote = "Phase 3 assignment integration unavailable."
            )
        }
    }

    // -------------------------------------------------------------------------
    // Module A: Dashboards
    // -------------------------------------------------------------------------
    suspend fun loadAdminDashboard(
        actorRole: String?,
        dateRangeDays: Int = 30
    ): ManagementOperationResult<AdminDashboardSnapshot> {
        if (!AuthRoles.canAccessAdminConsole(actorRole)) {
            return permissionDenied("Admin role is required to view the Admin Dashboard.")
        }
        val token = requireToken()
        if (token != null) {
            when (val res = gateway.fetchDashboardMetrics(token, dateRangeDays)) {
                is BackendCallResult.Success -> {
                    return ManagementOperationResult.Success(
                        AdminDashboardSnapshot(
                            isFromCache = false,
                            dateRangeDays = dateRangeDays,
                            metrics = res.data.metrics
                        )
                    )
                }
                is BackendCallResult.Rejected -> {
                    return ManagementOperationResult.Failure(
                        message = res.message,
                        isPermissionDenied = res.httpStatus == 403 || res.httpStatus == 401
                    )
                }
                is BackendCallResult.Unavailable -> Unit
            }
        }

        // Offline / fallback summary derived strictly from verified local Room state
        val localUsers = userDao.getAllUsers().first()
        val localCourses = courseDao.getAllCoursesForManagement().first()
        val localBatches = cacheDao.getBatchesOnce()
        val localAlerts = cacheDao.getAlertsOnce()
        val localAudits = cacheDao.getAuditLogsOnce()

        return ManagementOperationResult.Success(
            data = AdminDashboardSnapshot(
                isFromCache = true,
                cacheNotice = "Showing cached local metrics (offline or backend function not yet deployed).",
                dateRangeDays = dateRangeDays,
                metrics = DashboardMetricsDto(
                    totalUsers = localUsers.size,
                    activeUsers = localUsers.count { it.accountStatus.equals("ACTIVE", ignoreCase = true) },
                    suspendedUsers = localUsers.count { it.accountStatus.equals("SUSPENDED", ignoreCase = true) },
                    totalFaculty = localUsers.count { AuthRoles.isFacultyOrInstructor(it.role) },
                    totalStudents = localUsers.count { AuthRoles.isStudent(it.role) },
                    totalCourses = localCourses.size,
                    publishedCourses = localCourses.count { !it.isArchived },
                    archivedCourses = localCourses.count { it.isArchived },
                    activeBatches = localBatches.count { it.status == "ACTIVE" },
                    unreadAlerts = localAlerts.count { !it.isRead },
                    recentAuditEvents = localAudits.size
                )
            ),
            isFromCache = true
        )
    }

    suspend fun loadFacultyDashboard(
        actorRole: String?,
        actorUserId: String,
        dateRangeDays: Int = 30
    ): ManagementOperationResult<FacultyDashboardSnapshot> {
        if (!AuthRoles.canAccessFacultyWorkspace(actorRole) && !AuthRoles.isAdmin(actorRole)) {
            return permissionDenied("Faculty or Instructor role is required.")
        }
        val token = requireToken()
        if (token != null) {
            val metricsRes = gateway.fetchDashboardMetrics(token, dateRangeDays)
            val facultyRes = gateway.listFaculty(token, "")
            when (metricsRes) {
                is BackendCallResult.Success -> {
                    val myAssignments = if (facultyRes is BackendCallResult.Success) {
                        facultyRes.data.items.firstOrNull { it.id == actorUserId }?.assignedCourses.orEmpty()
                    } else emptyList()
                    return ManagementOperationResult.Success(
                        FacultyDashboardSnapshot(
                            isFromCache = false,
                            dateRangeDays = dateRangeDays,
                            metrics = metricsRes.data.metrics,
                            assignedCourses = myAssignments
                        )
                    )
                }
                is BackendCallResult.Rejected -> {
                    return ManagementOperationResult.Failure(
                        message = metricsRes.message,
                        isPermissionDenied = metricsRes.httpStatus == 403 || metricsRes.httpStatus == 401
                    )
                }
                is BackendCallResult.Unavailable -> Unit
            }
        }

        val cachedAssignments = cacheDao.getActiveFacultyAssignmentsOnce()
            .filter { it.facultyUserId == actorUserId }
        val assignedCourseIds = cachedAssignments.map { it.courseId }.toSet()
        val cachedBatches = cacheDao.getBatchesOnce()
            .filter { it.courseId in assignedCourseIds }
        val cachedAlerts = cacheDao.getAlertsOnce()
            .filter { it.recipientUserId == actorUserId || it.courseId in assignedCourseIds }

        return ManagementOperationResult.Success(
            data = FacultyDashboardSnapshot(
                isFromCache = true,
                cacheNotice = "Showing cached teaching scope (offline or backend unavailable).",
                dateRangeDays = dateRangeDays,
                metrics = DashboardMetricsDto(
                    assignedCoursesCount = assignedCourseIds.size,
                    assignedBatchesCount = cachedBatches.size,
                    unreadAlertsCount = cachedAlerts.count { !it.isRead }
                ),
                assignedCourses = cachedAssignments.map {
                    FacultyCourseAssignmentDto(
                        assignmentId = it.id,
                        courseId = it.courseId,
                        courseTitle = it.courseTitle,
                        category = it.courseCategory,
                        assignmentRole = it.assignmentRole,
                        assignedAt = it.assignedAt
                    )
                }
            ),
            isFromCache = true
        )
    }

    // -------------------------------------------------------------------------
    // Module B: User Management (Admin Only)
    // -------------------------------------------------------------------------
    suspend fun loadUsers(
        actorRole: String?,
        query: String = "",
        roleFilter: String = "All",
        statusFilter: String = "ALL",
        page: Int = 0,
        pageSize: Int = 20
    ): ManagementOperationResult<PagedResult<ManagedUserDto>> {
        if (!AuthRoles.canManageUsers(actorRole)) {
            return permissionDenied("Only Administrators can list or manage users.")
        }
        val token = requireToken()
        if (token != null) {
            when (val res = gateway.listUsers(token, query, roleFilter, statusFilter, page, pageSize)) {
                is BackendCallResult.Success -> {
                    // Cache updated profile metadata into local Room safely
                    for (dto in res.data.items) {
                        if (dto.id.isNotBlank() && dto.email.isNotBlank()) {
                            userDao.upsertUserBySupabaseId(
                                UserEntity(
                                    name = dto.fullName.ifBlank { dto.email.substringBefore("@") },
                                    email = dto.email,
                                    phone = dto.phone,
                                    bio = dto.bio,
                                    role = AuthRoles.normalizeRole(dto.role),
                                    supabaseUserId = dto.id,
                                    accountStatus = dto.accountStatus,
                                    lastUpdatedAt = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                    return ManagementOperationResult.Success(
                        PagedResult(
                            items = res.data.items,
                            page = res.data.page,
                            pageSize = res.data.pageSize,
                            totalCount = res.data.totalCount,
                            hasMore = res.data.hasMore,
                            isFromCache = false
                        )
                    )
                }
                is BackendCallResult.Rejected -> {
                    return ManagementOperationResult.Failure(
                        message = res.message,
                        isPermissionDenied = res.httpStatus == 403 || res.httpStatus == 401
                    )
                }
                is BackendCallResult.Unavailable -> Unit
            }
        }

        // Local Room cache fallback
        val q = query.trim().lowercase()
        val filtered = userDao.getAllUsers().first()
            .filter { u ->
                val roleMatch = roleFilter.equals("All", ignoreCase = true) ||
                    u.role.equals(roleFilter, ignoreCase = true)
                val statusMatch = statusFilter.equals("ALL", ignoreCase = true) ||
                    u.accountStatus.equals(statusFilter, ignoreCase = true)
                val queryMatch = q.isEmpty() ||
                    u.name.lowercase().contains(q) ||
                    u.email.lowercase().contains(q) ||
                    u.role.lowercase().contains(q)
                roleMatch && statusMatch && queryMatch
            }
            .map { u ->
                ManagedUserDto(
                    id = u.supabaseUserId.orEmpty(),
                    fullName = u.name,
                    email = u.email,
                    phone = u.phone,
                    bio = u.bio,
                    role = u.role,
                    accountStatus = u.accountStatus
                )
            }
        val fromIdx = (page * pageSize).coerceAtMost(filtered.size)
        val toIdx = (fromIdx + pageSize).coerceAtMost(filtered.size)
        return ManagementOperationResult.Success(
            PagedResult(
                items = filtered.subList(fromIdx, toIdx),
                page = page,
                pageSize = pageSize,
                totalCount = filtered.size,
                hasMore = toIdx < filtered.size,
                isFromCache = true,
                cacheNotice = "Offline/local user directory shown; connect to sync Auth status."
            ),
            isFromCache = true
        )
    }

    suspend fun loadUserDetails(
        actorRole: String?,
        targetUserId: String
    ): ManagementOperationResult<ManagedUserDetailsResponseDto> {
        if (!AuthRoles.isAdmin(actorRole) && !AuthRoles.isFacultyOrInstructor(actorRole)) {
            return permissionDenied("Insufficient permissions to view user details.")
        }
        val token = requireToken() ?: return ManagementOperationResult.Failure("Authentication session required.")
        return when (val res = gateway.getUserDetails(token, targetUserId)) {
            is BackendCallResult.Success -> ManagementOperationResult.Success(res.data)
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(
                message = res.message,
                isPermissionDenied = res.httpStatus == 403 || res.httpStatus == 401
            )
            is BackendCallResult.Unavailable -> ManagementOperationResult.Failure(res.message)
        }
    }

    suspend fun updateUserRole(
        actorRole: String?,
        actorUserId: String?,
        targetUser: ManagedUserDto,
        newRole: String
    ): ManagementOperationResult<Unit> {
        if (targetUser.id.isBlank()) {
            return ManagementOperationResult.Failure("Target user does not have a verified Supabase UUID.")
        }
        if (!actorUserId.isNullOrBlank() && actorUserId.equals(targetUser.id, ignoreCase = true)) {
            return permissionDenied("Administrators cannot modify their own role.")
        }
        val localUser = userDao.getUserBySupabaseIdOnce(targetUser.id)
            ?: UserEntity(
                name = targetUser.fullName.ifBlank { targetUser.email.substringBefore("@") },
                email = targetUser.email,
                phone = targetUser.phone,
                bio = targetUser.bio,
                role = targetUser.role,
                supabaseUserId = targetUser.id,
                accountStatus = targetUser.accountStatus
            ).also {
                userDao.upsertUserBySupabaseId(it)
            }.let { userDao.getUserBySupabaseIdOnce(targetUser.id)!! }

        val res = authRepository.updateUserRole(
            actorRole = actorRole,
            targetUser = localUser,
            newRole = newRole
        )
        return res.fold(
            onSuccess = { ManagementOperationResult.Success(Unit) },
            onFailure = { err ->
                ManagementOperationResult.Failure(
                    message = err.message ?: "Failed to update role.",
                    isPermissionDenied = err is SecurityException
                )
            }
        )
    }

    suspend fun updateUserProfile(
        actorRole: String?,
        targetUserId: String,
        fullName: String,
        phone: String,
        bio: String
    ): ManagementOperationResult<Unit> {
        if (!AuthRoles.canManageUsers(actorRole)) {
            return permissionDenied("Only Administrators can update user profiles.")
        }
        val trimmedName = fullName.trim()
        if (trimmedName.length < 2) {
            return ManagementOperationResult.Failure("Full name must be at least 2 characters.")
        }
        val token = requireToken()
            ?: return ManagementOperationResult.Failure("Online authenticated session required for profile edits.")
        return when (val res = gateway.updateUserProfile(token, targetUserId, trimmedName, phone.trim(), bio.trim())) {
            is BackendCallResult.Success -> {
                userDao.updateUserProfileFieldsBySupabaseId(targetUserId, trimmedName, phone.trim(), bio.trim())
                ManagementOperationResult.Success(Unit)
            }
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
            is BackendCallResult.Unavailable -> ManagementOperationResult.Failure("Fail closed (offline): ${res.message}")
        }
    }

    suspend fun setUserAccountStatus(
        actorRole: String?,
        actorUserId: String?,
        targetUserId: String,
        accountStatus: String,
        reason: String
    ): ManagementOperationResult<Unit> {
        if (!AuthRoles.canManageUsers(actorRole)) {
            return permissionDenied("Only Administrators can suspend or reactivate accounts.")
        }
        if (!actorUserId.isNullOrBlank() && actorUserId.equals(targetUserId, ignoreCase = true)) {
            return permissionDenied("Administrators cannot suspend or alter their own account status.")
        }
        val normalizedStatus = accountStatus.trim().uppercase()
        if (normalizedStatus == "SUSPENDED" && reason.trim().length < 3) {
            return ManagementOperationResult.Failure("Please provide a reason (at least 3 characters) to suspend a user.")
        }
        val token = requireToken()
            ?: return ManagementOperationResult.Failure("Online authenticated session required to modify account status.")
        return when (val res = gateway.setUserAccountStatus(token, targetUserId, normalizedStatus, reason.trim())) {
            is BackendCallResult.Success -> {
                userDao.updateUserAccountStatusBySupabaseId(targetUserId, normalizedStatus)
                ManagementOperationResult.Success(Unit)
            }
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
            is BackendCallResult.Unavailable -> ManagementOperationResult.Failure("Fail closed (offline): ${res.message}")
        }
    }

    // -------------------------------------------------------------------------
    // Module C: Faculty Management & Assignments
    // -------------------------------------------------------------------------
    suspend fun loadFaculty(
        actorRole: String?,
        actorUserId: String,
        query: String = ""
    ): ManagementOperationResult<List<FacultySummaryDto>> {
        if (!AuthRoles.isAdmin(actorRole) && !AuthRoles.isFacultyOrInstructor(actorRole)) {
            return permissionDenied("Faculty or Admin role is required.")
        }
        val token = requireToken()
        if (token != null) {
            when (val res = gateway.listFaculty(token, query)) {
                is BackendCallResult.Success -> {
                    val cacheEntities = res.data.items.flatMap { f ->
                        f.assignedCourses.map { a ->
                            FacultyCourseAssignmentCacheEntity(
                                id = a.assignmentId.ifBlank { "${f.id}_${a.courseId}" },
                                facultyUserId = f.id,
                                facultyName = f.fullName,
                                facultyRole = f.role,
                                courseId = a.courseId,
                                courseTitle = a.courseTitle,
                                courseCategory = a.category,
                                assignmentRole = a.assignmentRole,
                                isActive = true,
                                assignedAt = a.assignedAt
                            )
                        }
                    }
                    cacheDao.replaceFacultyAssignments(cacheEntities)
                    return ManagementOperationResult.Success(res.data.items, isFromCache = false)
                }
                is BackendCallResult.Rejected -> return ManagementOperationResult.Failure(
                    res.message,
                    res.httpStatus == 403 || res.httpStatus == 401
                )
                is BackendCallResult.Unavailable -> Unit
            }
        }

        val q = query.trim().lowercase()
        val cached = cacheDao.getActiveFacultyAssignmentsOnce()
            .filter { AuthRoles.isAdmin(actorRole) || it.facultyUserId == actorUserId }
        val grouped = cached.groupBy { it.facultyUserId }
        val localFacultyUsers = userDao.getUsersByRoles(listOf(AuthRoles.FACULTY, AuthRoles.INSTRUCTOR)).first()
            .filter { AuthRoles.isAdmin(actorRole) || it.supabaseUserId == actorUserId }

        val merged = localFacultyUsers.mapNotNull { u ->
            val uid = u.supabaseUserId ?: return@mapNotNull null
            val assignments = grouped[uid].orEmpty().map {
                FacultyCourseAssignmentDto(
                    assignmentId = it.id,
                    courseId = it.courseId,
                    courseTitle = it.courseTitle,
                    category = it.courseCategory,
                    assignmentRole = it.assignmentRole,
                    assignedAt = it.assignedAt
                )
            }
            FacultySummaryDto(
                id = uid,
                fullName = u.name,
                phone = u.phone,
                bio = u.bio,
                role = u.role,
                accountStatus = u.accountStatus,
                assignedCoursesCount = assignments.size,
                assignedCourses = assignments
            )
        }.filter { q.isEmpty() || it.fullName.lowercase().contains(q) || it.role.lowercase().contains(q) }

        return ManagementOperationResult.Success(
            data = merged,
            isFromCache = true,
            notice = "Showing cached faculty assignments (offline)."
        )
    }

    suspend fun assignFacultyToCourse(
        actorRole: String?,
        facultyUserId: String,
        courseId: String,
        assignmentRole: String
    ): ManagementOperationResult<Unit> {
        if (!AuthRoles.canManageFacultyAssignments(actorRole)) {
            return permissionDenied("Only Administrators can assign faculty to courses.")
        }
        val token = requireToken() ?: return ManagementOperationResult.Failure("Online authenticated session required.")
        return when (val res = gateway.assignFacultyCourse(token, facultyUserId, courseId, assignmentRole)) {
            is BackendCallResult.Success -> ManagementOperationResult.Success(Unit)
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
            is BackendCallResult.Unavailable -> ManagementOperationResult.Failure("Fail closed (offline): ${res.message}")
        }
    }

    suspend fun unassignFacultyFromCourse(
        actorRole: String?,
        facultyUserId: String,
        courseId: String
    ): ManagementOperationResult<Unit> {
        if (!AuthRoles.canManageFacultyAssignments(actorRole)) {
            return permissionDenied("Only Administrators can remove faculty course assignments.")
        }
        val token = requireToken() ?: return ManagementOperationResult.Failure("Online authenticated session required.")
        return when (val res = gateway.unassignFacultyCourse(token, facultyUserId, courseId)) {
            is BackendCallResult.Success -> ManagementOperationResult.Success(Unit)
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
            is BackendCallResult.Unavailable -> ManagementOperationResult.Failure("Fail closed (offline): ${res.message}")
        }
    }

    // -------------------------------------------------------------------------
    // Module D: Student Oversight
    // -------------------------------------------------------------------------
    suspend fun loadStudentsOversight(
        actorRole: String?,
        query: String = "",
        courseId: String? = null,
        batchId: String? = null,
        page: Int = 0,
        pageSize: Int = 20
    ): ManagementOperationResult<PagedResult<StudentOversightDto>> {
        if (!AuthRoles.canViewStudentsOversight(actorRole)) {
            return permissionDenied("Admin or Faculty role is required for student oversight.")
        }
        val token = requireToken() ?: return ManagementOperationResult.Failure("Online authenticated session required to inspect student progress.")
        return when (val res = gateway.listStudents(token, query, courseId, batchId, page, pageSize)) {
            is BackendCallResult.Success -> ManagementOperationResult.Success(
                PagedResult(
                    items = res.data.items,
                    page = res.data.page,
                    pageSize = res.data.pageSize,
                    totalCount = res.data.totalCount,
                    hasMore = res.data.hasMore
                )
            )
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(
                res.message,
                res.httpStatus == 403 || res.httpStatus == 401
            )
            is BackendCallResult.Unavailable -> ManagementOperationResult.Failure(res.message)
        }
    }

    // -------------------------------------------------------------------------
    // Module E: Course Administration (delegates CRUD to Phase 1/3 Contract)
    // -------------------------------------------------------------------------
    suspend fun createManagedCourse(
        actorRole: String?,
        input: CourseInput
    ): ManagementOperationResult<String> {
        if (!AuthRoles.canManageCourses(actorRole)) {
            return permissionDenied("Only Administrators can create courses.")
        }
        return when (val res = courseOversight.delegateCreateCourse(input)) {
            is CourseOperationResult.Success -> ManagementOperationResult.Success(res.data.id)
            is CourseOperationResult.Failure -> ManagementOperationResult.Failure(res.error.message)
        }
    }

    suspend fun updateManagedCourse(
        actorRole: String?,
        courseId: String,
        input: CourseInput
    ): ManagementOperationResult<Unit> {
        if (!AuthRoles.canManageCourses(actorRole)) {
            return permissionDenied("Only Administrators can update courses.")
        }
        return when (val res = courseOversight.delegateUpdateCourse(courseId, input)) {
            is CourseOperationResult.Success -> ManagementOperationResult.Success(Unit)
            is CourseOperationResult.Failure -> ManagementOperationResult.Failure(res.error.message)
        }
    }

    suspend fun setCourseOversightStatus(
        actorRole: String?,
        courseId: String,
        publicationStatus: String,
        ownerFacultyId: String? = null,
        oversightNotes: String? = null
    ): ManagementOperationResult<Unit> {
        if (!AuthRoles.canManageCourses(actorRole)) {
            return permissionDenied("Only Administrators can change course oversight status.")
        }
        if (publicationStatus.equals("ARCHIVED", ignoreCase = true)) {
            courseOversight.delegateLocalArchiveCourse(courseId)
        } else if (publicationStatus.equals("PUBLISHED", ignoreCase = true)) {
            courseOversight.delegateLocalRestoreCourse(courseId)
        }
        val token = requireToken() ?: return ManagementOperationResult.Failure("Online session required to sync oversight.")
        return when (val res = gateway.setCourseOversight(token, courseId, publicationStatus, ownerFacultyId, oversightNotes)) {
            is BackendCallResult.Success -> ManagementOperationResult.Success(Unit)
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
            is BackendCallResult.Unavailable -> ManagementOperationResult.Failure("Updated local archive state; cloud oversight pending: ${res.message}")
        }
    }

    // -------------------------------------------------------------------------
    // Module F: Batch & Class Management
    // -------------------------------------------------------------------------
    suspend fun loadBatches(
        actorRole: String?,
        actorUserId: String
    ): ManagementOperationResult<List<BatchDto>> {
        if (!AuthRoles.canViewBatches(actorRole)) {
            return permissionDenied("Admin or Faculty role is required.")
        }
        val token = requireToken()
        if (token != null) {
            when (val res = gateway.listBatches(token)) {
                is BackendCallResult.Success -> {
                    cacheDao.replaceBatches(
                        res.data.items.map {
                            BatchCacheEntity(
                                id = it.id,
                                name = it.name,
                                code = it.code,
                                courseId = it.courseId,
                                courseTitle = it.courseTitle,
                                academicTerm = it.academicTerm,
                                status = it.status,
                                maxCapacity = it.maxCapacity,
                                studentCount = it.studentCount,
                                facultyCount = it.facultyCount
                            )
                        }
                    )
                    return ManagementOperationResult.Success(res.data.items)
                }
                is BackendCallResult.Rejected -> return ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
                is BackendCallResult.Unavailable -> Unit
            }
        }
        val assignedCourses = if (AuthRoles.isAdmin(actorRole)) {
            null
        } else {
            cacheDao.getActiveFacultyAssignmentsOnce().filter { it.facultyUserId == actorUserId }.map { it.courseId }.toSet()
        }
        val cached = cacheDao.getBatchesOnce()
            .filter { assignedCourses == null || it.courseId in assignedCourses }
            .map {
                BatchDto(
                    id = it.id,
                    name = it.name,
                    code = it.code,
                    courseId = it.courseId,
                    courseTitle = it.courseTitle,
                    academicTerm = it.academicTerm,
                    status = it.status,
                    maxCapacity = it.maxCapacity,
                    studentCount = it.studentCount,
                    facultyCount = it.facultyCount
                )
            }
        return ManagementOperationResult.Success(cached, isFromCache = true, notice = "Showing cached batches (offline).")
    }

    suspend fun saveBatch(
        actorRole: String?,
        batchId: String?,
        name: String,
        code: String,
        courseId: String,
        academicTerm: String,
        status: String,
        maxCapacity: Int?
    ): ManagementOperationResult<Unit> {
        if (!AuthRoles.canManageBatches(actorRole)) {
            return permissionDenied("Only Administrators can create or modify batches.")
        }
        if (name.trim().length < 2 || code.trim().length < 2 || courseId.isBlank()) {
            return ManagementOperationResult.Failure("Batch name, code, and course are required.")
        }
        val token = requireToken() ?: return ManagementOperationResult.Failure("Online authenticated session required.")
        return when (
            val res = gateway.saveBatch(token, batchId, name.trim(), code.trim().uppercase(), courseId, academicTerm.trim(), status, maxCapacity)
        ) {
            is BackendCallResult.Success -> ManagementOperationResult.Success(Unit)
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
            is BackendCallResult.Unavailable -> ManagementOperationResult.Failure("Fail closed (offline): ${res.message}")
        }
    }

    suspend fun assignBatchMember(
        actorRole: String?,
        batchId: String,
        userId: String,
        memberRole: String
    ): ManagementOperationResult<Unit> {
        if (!AuthRoles.canManageBatches(actorRole)) {
            return permissionDenied("Only Administrators can modify batch memberships.")
        }
        val token = requireToken() ?: return ManagementOperationResult.Failure("Online authenticated session required.")
        return when (val res = gateway.assignBatchMember(token, batchId, userId, memberRole)) {
            is BackendCallResult.Success -> ManagementOperationResult.Success(Unit)
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
            is BackendCallResult.Unavailable -> ManagementOperationResult.Failure("Fail closed (offline): ${res.message}")
        }
    }

    suspend fun removeBatchMember(
        actorRole: String?,
        batchId: String,
        userId: String
    ): ManagementOperationResult<Unit> {
        if (!AuthRoles.canManageBatches(actorRole)) {
            return permissionDenied("Only Administrators can remove batch memberships.")
        }
        val token = requireToken() ?: return ManagementOperationResult.Failure("Online authenticated session required.")
        return when (val res = gateway.removeBatchMember(token, batchId, userId)) {
            is BackendCallResult.Success -> ManagementOperationResult.Success(Unit)
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
            is BackendCallResult.Unavailable -> ManagementOperationResult.Failure("Fail closed (offline): ${res.message}")
        }
    }

    // -------------------------------------------------------------------------
    // Module G: Announcement Administration
    // -------------------------------------------------------------------------
    suspend fun loadAnnouncements(actorRole: String?): ManagementOperationResult<List<AnnouncementDto>> {
        if (!AuthRoles.isAdmin(actorRole) && !AuthRoles.isFacultyOrInstructor(actorRole)) {
            return permissionDenied("Admin or Faculty role is required.")
        }
        val token = requireToken()
        if (token != null) {
            when (val res = gateway.listAnnouncements(token)) {
                is BackendCallResult.Success -> return ManagementOperationResult.Success(res.data.items)
                is BackendCallResult.Rejected -> return ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
                is BackendCallResult.Unavailable -> Unit
            }
        }
        val local = announcementDao.getAllAnnouncements().first().map {
            AnnouncementDto(
                id = it.id.toString(),
                title = it.title,
                message = it.message,
                courseId = it.courseId,
                audienceScope = if (it.courseId != null) "COURSE" else "GLOBAL",
                isPublished = true
            )
        }
        return ManagementOperationResult.Success(local, isFromCache = true, notice = "Showing local cached announcements.")
    }

    suspend fun saveAnnouncement(
        actorRole: String?,
        announcementId: String?,
        title: String,
        message: String,
        courseId: String?,
        batchId: String?,
        audienceScope: String,
        targetRole: String?,
        isPublished: Boolean
    ): ManagementOperationResult<Unit> {
        val isGlobal = audienceScope.equals("GLOBAL", ignoreCase = true) || audienceScope.equals("ROLE", ignoreCase = true)
        if (!AuthRoles.canManageAnnouncements(actorRole, isGlobal)) {
            return permissionDenied("Insufficient permissions for ${audienceScope.lowercase()} announcement.")
        }
        if (title.trim().length < 2 || message.trim().length < 2) {
            return ManagementOperationResult.Failure("Title and message are required.")
        }
        val token = requireToken() ?: return ManagementOperationResult.Failure("Online authenticated session required.")
        return when (
            val res = gateway.saveAnnouncement(
                token,
                announcementId,
                title.trim(),
                message.trim(),
                courseId,
                batchId,
                audienceScope.uppercase(),
                targetRole,
                isPublished
            )
        ) {
            is BackendCallResult.Success -> ManagementOperationResult.Success(Unit)
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
            is BackendCallResult.Unavailable -> ManagementOperationResult.Failure("Fail closed (offline): ${res.message}")
        }
    }

    suspend fun deleteAnnouncement(actorRole: String?, announcementId: String): ManagementOperationResult<Unit> {
        if (!AuthRoles.isAdmin(actorRole) && !AuthRoles.isFacultyOrInstructor(actorRole)) {
            return permissionDenied("Admin or Faculty role is required.")
        }
        val token = requireToken() ?: return ManagementOperationResult.Failure("Online authenticated session required.")
        return when (val res = gateway.deleteAnnouncement(token, announcementId)) {
            is BackendCallResult.Success -> ManagementOperationResult.Success(Unit)
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
            is BackendCallResult.Unavailable -> ManagementOperationResult.Failure("Fail closed (offline): ${res.message}")
        }
    }

    // -------------------------------------------------------------------------
    // Module H: Reporting & Analytics
    // -------------------------------------------------------------------------
    suspend fun loadReports(
        actorRole: String?,
        dateRangeDays: Int = 30,
        courseId: String? = null,
        batchId: String? = null,
        page: Int = 0,
        pageSize: Int = 20
    ): ManagementOperationResult<ReportsResponseDto> {
        if (!AuthRoles.canViewReports(actorRole)) {
            return permissionDenied("Admin or Faculty role is required to view reports.")
        }
        val token = requireToken() ?: return ManagementOperationResult.Failure("Online authenticated session required to generate reports.")
        return when (val res = gateway.getReports(token, dateRangeDays, courseId, batchId, page, pageSize)) {
            is BackendCallResult.Success -> ManagementOperationResult.Success(res.data)
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
            is BackendCallResult.Unavailable -> ManagementOperationResult.Failure(res.message)
        }
    }

    // -------------------------------------------------------------------------
    // Module I: Audit Logs (Admin Only)
    // -------------------------------------------------------------------------
    suspend fun loadAuditLogs(
        actorRole: String?,
        query: String = "",
        eventType: String? = null,
        statusFilter: String? = null,
        dateRangeDays: Int = 30,
        page: Int = 0,
        pageSize: Int = 25
    ): ManagementOperationResult<PagedResult<AuditLogDto>> {
        if (!AuthRoles.canViewAuditLogs(actorRole)) {
            return permissionDenied("Only Administrators can view security and management audit logs.")
        }
        val token = requireToken()
        if (token != null) {
            when (val res = gateway.listAuditLogs(token, query, eventType, statusFilter, dateRangeDays, page, pageSize)) {
                is BackendCallResult.Success -> {
                    if (page == 0 && query.isBlank() && eventType == null && statusFilter == null) {
                        cacheDao.replaceAuditLogs(
                            res.data.items.map {
                                AuditLogCacheEntity(
                                    id = it.id,
                                    actorUserId = it.actorUserId,
                                    targetUserId = it.targetUserId,
                                    eventType = it.eventType,
                                    status = it.status,
                                    metadataJson = it.metadata?.let { m -> json.encodeToString(JsonObject.serializer(), m) } ?: "{}",
                                    createdAt = it.createdAt
                                )
                            }
                        )
                    }
                    return ManagementOperationResult.Success(
                        PagedResult(
                            items = res.data.items,
                            page = res.data.page,
                            pageSize = res.data.pageSize,
                            totalCount = res.data.totalCount,
                            hasMore = res.data.hasMore
                        )
                    )
                }
                is BackendCallResult.Rejected -> return ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
                is BackendCallResult.Unavailable -> Unit
            }
        }
        val cached = cacheDao.getAuditLogsOnce().map {
            val parsedMeta = runCatching { json.decodeFromString<JsonObject>(it.metadataJson) }.getOrNull()
            AuditLogDto(
                id = it.id,
                actorUserId = it.actorUserId,
                targetUserId = it.targetUserId,
                eventType = it.eventType,
                status = it.status,
                metadata = parsedMeta,
                createdAt = it.createdAt
            )
        }
        return ManagementOperationResult.Success(
            PagedResult(items = cached, totalCount = cached.size, isFromCache = true, cacheNotice = "Showing cached audit logs (offline)."),
            isFromCache = true
        )
    }

    // -------------------------------------------------------------------------
    // Module J: Management Alerts
    // -------------------------------------------------------------------------
    suspend fun loadAlerts(
        actorRole: String?,
        actorUserId: String
    ): ManagementOperationResult<List<ManagementAlertDto>> {
        if (!AuthRoles.isAdmin(actorRole) && !AuthRoles.isFacultyOrInstructor(actorRole)) {
            return permissionDenied("Admin or Faculty role is required.")
        }
        val token = requireToken()
        if (token != null) {
            when (val res = gateway.listAlerts(token)) {
                is BackendCallResult.Success -> {
                    cacheDao.replaceAlerts(
                        res.data.items.map {
                            ManagementAlertCacheEntity(
                                id = it.id,
                                title = it.title,
                                message = it.message,
                                alertType = it.alertType,
                                severity = it.severity,
                                targetRole = it.targetRole,
                                recipientUserId = it.recipientUserId,
                                courseId = it.courseId,
                                batchId = it.batchId,
                                isRead = it.isRead,
                                createdAt = it.createdAt
                            )
                        }
                    )
                    return ManagementOperationResult.Success(res.data.items)
                }
                is BackendCallResult.Rejected -> return ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
                is BackendCallResult.Unavailable -> Unit
            }
        }
        val cached = cacheDao.getAlertsOnce()
            .filter { AuthRoles.isAdmin(actorRole) || it.recipientUserId == actorUserId || it.targetRole == actorRole }
            .map {
                ManagementAlertDto(
                    id = it.id,
                    title = it.title,
                    message = it.message,
                    alertType = it.alertType,
                    severity = it.severity,
                    targetRole = it.targetRole,
                    recipientUserId = it.recipientUserId,
                    courseId = it.courseId,
                    batchId = it.batchId,
                    isRead = it.isRead,
                    createdAt = it.createdAt
                )
            }
        return ManagementOperationResult.Success(cached, isFromCache = true, notice = "Showing cached alerts (offline).")
    }

    suspend fun markAlertAsRead(actorRole: String?, alertId: String): ManagementOperationResult<Unit> {
        if (!AuthRoles.isAdmin(actorRole) && !AuthRoles.isFacultyOrInstructor(actorRole)) {
            return permissionDenied("Admin or Faculty role is required.")
        }
        cacheDao.markAlertRead(alertId)
        val token = requireToken() ?: return ManagementOperationResult.Success(Unit)
        return when (val res = gateway.markAlertRead(token, alertId)) {
            is BackendCallResult.Success -> ManagementOperationResult.Success(Unit)
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
            is BackendCallResult.Unavailable -> ManagementOperationResult.Success(Unit, isFromCache = true)
        }
    }

    suspend fun createAlert(
        actorRole: String?,
        title: String,
        message: String,
        alertType: String,
        severity: String,
        targetRole: String?,
        courseId: String?,
        batchId: String?
    ): ManagementOperationResult<Unit> {
        if (!AuthRoles.canCreateTargetedAlert(actorRole)) {
            return permissionDenied("Only Administrators can create targeted management alerts.")
        }
        if (title.trim().length < 2 || message.trim().length < 2) {
            return ManagementOperationResult.Failure("Alert title and message are required.")
        }
        val token = requireToken() ?: return ManagementOperationResult.Failure("Online authenticated session required.")
        return when (
            val res = gateway.createAlert(
                token,
                title.trim(),
                message.trim(),
                alertType.uppercase(),
                severity.uppercase(),
                targetRole,
                courseId,
                batchId
            )
        ) {
            is BackendCallResult.Success -> ManagementOperationResult.Success(Unit)
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
            is BackendCallResult.Unavailable -> ManagementOperationResult.Failure("Fail closed (offline): ${res.message}")
        }
    }

    // -------------------------------------------------------------------------
    // Module K: Admin Settings & Categories
    // -------------------------------------------------------------------------
    suspend fun loadSettings(actorRole: String?): ManagementOperationResult<SettingsResponseDto> {
        if (!AuthRoles.canManageSettings(actorRole)) {
            return permissionDenied("Only Administrators can access system settings.")
        }
        val token = requireToken()
        if (token != null) {
            when (val res = gateway.getSettings(token)) {
                is BackendCallResult.Success -> {
                    res.data.settings?.let { s ->
                        cacheDao.upsertSettings(
                            AdminSettingsCacheEntity(
                                settingKey = s.settingKey,
                                organizationName = s.organizationName,
                                academicYear = s.academicYear,
                                defaultEnrollmentPolicy = s.defaultEnrollmentPolicy,
                                inAppAlertsEnabled = s.inAppAlertsEnabled,
                                emailNotificationsEnabled = s.emailNotificationsEnabled,
                                defaultMaxBatchSize = s.defaultMaxBatchSize,
                                maintenanceMode = s.maintenanceMode,
                                updatedAt = s.updatedAt
                            )
                        )
                    }
                    cacheDao.replaceCategories(
                        res.data.categories.map {
                            CourseCategoryCacheEntity(
                                id = it.id,
                                name = it.name,
                                description = it.description,
                                isActive = it.isActive,
                                sortOrder = it.sortOrder
                            )
                        }
                    )
                    return ManagementOperationResult.Success(res.data)
                }
                is BackendCallResult.Rejected -> return ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
                is BackendCallResult.Unavailable -> Unit
            }
        }
        val cachedSettings = cacheDao.getSettingsOnce()
        val cachedCategories = cacheDao.getCategoriesOnce()
        return ManagementOperationResult.Success(
            SettingsResponseDto(
                settings = cachedSettings?.let {
                    AdminSettingsDto(
                        settingKey = it.settingKey,
                        organizationName = it.organizationName,
                        academicYear = it.academicYear,
                        defaultEnrollmentPolicy = it.defaultEnrollmentPolicy,
                        inAppAlertsEnabled = it.inAppAlertsEnabled,
                        emailNotificationsEnabled = it.emailNotificationsEnabled,
                        defaultMaxBatchSize = it.defaultMaxBatchSize,
                        maintenanceMode = it.maintenanceMode,
                        updatedAt = it.updatedAt
                    )
                } ?: AdminSettingsDto(),
                categories = cachedCategories.map {
                    CourseCategoryDto(
                        id = it.id,
                        name = it.name,
                        description = it.description,
                        isActive = it.isActive,
                        sortOrder = it.sortOrder
                    )
                }
            ),
            isFromCache = true,
            notice = "Showing cached settings (offline)."
        )
    }

    suspend fun saveSettings(
        actorRole: String?,
        organizationName: String,
        academicYear: String,
        defaultEnrollmentPolicy: String,
        inAppAlertsEnabled: Boolean,
        emailNotificationsEnabled: Boolean,
        defaultMaxBatchSize: Int,
        maintenanceMode: Boolean
    ): ManagementOperationResult<Unit> {
        if (!AuthRoles.canManageSettings(actorRole)) {
            return permissionDenied("Only Administrators can update system settings.")
        }
        if (organizationName.trim().length < 2 || academicYear.trim().length < 4) {
            return ManagementOperationResult.Failure("Organization name and academic year are required.")
        }
        if (defaultMaxBatchSize <= 0) {
            return ManagementOperationResult.Failure("Default max batch size must be positive.")
        }
        val token = requireToken() ?: return ManagementOperationResult.Failure("Online authenticated session required to save settings.")
        return when (
            val res = gateway.updateSettings(
                token,
                organizationName.trim(),
                academicYear.trim(),
                defaultEnrollmentPolicy,
                inAppAlertsEnabled,
                emailNotificationsEnabled,
                defaultMaxBatchSize,
                maintenanceMode
            )
        ) {
            is BackendCallResult.Success -> ManagementOperationResult.Success(Unit)
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
            is BackendCallResult.Unavailable -> ManagementOperationResult.Failure("Fail closed (offline): ${res.message}")
        }
    }

    suspend fun saveCategory(
        actorRole: String?,
        name: String,
        description: String,
        isActive: Boolean,
        sortOrder: Int
    ): ManagementOperationResult<Unit> {
        if (!AuthRoles.canManageSettings(actorRole)) {
            return permissionDenied("Only Administrators can manage course categories.")
        }
        if (name.trim().length < 2) {
            return ManagementOperationResult.Failure("Category name must be at least 2 characters.")
        }
        val token = requireToken() ?: return ManagementOperationResult.Failure("Online authenticated session required.")
        return when (val res = gateway.saveCourseCategory(token, name.trim(), description.trim(), isActive, sortOrder)) {
            is BackendCallResult.Success -> ManagementOperationResult.Success(Unit)
            is BackendCallResult.Rejected -> ManagementOperationResult.Failure(res.message, res.httpStatus == 403)
            is BackendCallResult.Unavailable -> ManagementOperationResult.Failure("Fail closed (offline): ${res.message}")
        }
    }
}
