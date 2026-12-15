package com.example.learnhub.admin.ui

import androidx.lifecycle.ViewModel
import com.example.learnhub.admin.data.AdminDashboardSnapshot
import com.example.learnhub.admin.data.AdminManagementRepository
import com.example.learnhub.admin.data.AdminSettingsDto
import com.example.learnhub.admin.data.AnnouncementDto
import com.example.learnhub.admin.data.AuditLogDto
import com.example.learnhub.admin.data.BatchDto
import com.example.learnhub.admin.data.CourseCategoryDto
import com.example.learnhub.admin.data.DashboardMetricsDto
import com.example.learnhub.admin.data.FacultySummaryDto
import com.example.learnhub.admin.data.ManagementAlertDto
import com.example.learnhub.admin.data.ManagementOperationResult
import com.example.learnhub.admin.data.ManagedUserDetailsResponseDto
import com.example.learnhub.admin.data.ManagedUserDto
import com.example.learnhub.admin.data.PagedResult
import com.example.learnhub.admin.data.ReportsResponseDto
import com.example.learnhub.admin.data.StudentOversightDto
import com.example.learnhub.auth.AuthRoles
import com.example.learnhub.data.CourseInput
import com.example.learnhub.phase3contract.AssignmentOversightSnapshot
import com.example.learnhub.phase3contract.CourseSummaryContract
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AdminSection(val label: String) {
    DASHBOARD("Dashboard"),
    USERS("Users"),
    FACULTY("Faculty"),
    STUDENTS("Students"),
    COURSES("Courses"),
    BATCHES("Batches"),
    ANNOUNCEMENTS("Announcements"),
    REPORTS("Reports"),
    AUDIT_LOGS("Audit Logs"),
    ALERTS("Alerts"),
    SETTINGS("Settings")
}

data class AdminWorkspaceUiState(
    val actorRole: String = AuthRoles.STUDENT,
    val actorUserId: String = "",
    val actorEmail: String = "",
    val activeSection: AdminSection = AdminSection.DASHBOARD,
    val dateRangeDays: Int = 30,
    val isLoading: Boolean = false,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val statusBanner: String? = null,
    val isFromCache: Boolean = false,
    val cacheNotice: String? = null,
    // Module A: Dashboard
    val dashboardMetrics: DashboardMetricsDto = DashboardMetricsDto(),
    // Module B: Users
    val users: PagedResult<ManagedUserDto> = PagedResult(),
    val userQuery: String = "",
    val userRoleFilter: String = "All",
    val userStatusFilter: String = "ALL",
    val selectedUserDetails: ManagedUserDetailsResponseDto? = null,
    val isUserDetailsLoading: Boolean = false,
    // Module C: Faculty
    val facultyList: List<FacultySummaryDto> = emptyList(),
    val facultyQuery: String = "",
    // Module D: Students
    val students: PagedResult<StudentOversightDto> = PagedResult(),
    val studentQuery: String = "",
    val studentCourseFilter: String? = null,
    val studentBatchFilter: String? = null,
    val assignmentSnapshot: AssignmentOversightSnapshot? = null,
    // Module E: Courses
    val courses: List<CourseSummaryContract> = emptyList(),
    // Module F: Batches
    val batches: List<BatchDto> = emptyList(),
    // Module G: Announcements
    val announcements: List<AnnouncementDto> = emptyList(),
    // Module H: Reports
    val reports: ReportsResponseDto? = null,
    val reportCourseFilter: String? = null,
    val reportBatchFilter: String? = null,
    val reportPage: Int = 0,
    // Module I: Audit Logs
    val auditLogs: PagedResult<AuditLogDto> = PagedResult(),
    val auditQuery: String = "",
    val auditEventFilter: String? = null,
    val auditStatusFilter: String? = null,
    // Module J: Management Alerts
    val alerts: List<ManagementAlertDto> = emptyList(),
    val alertsUnreadOnly: Boolean = false,
    // Module K: Settings & Categories
    val settings: AdminSettingsDto = AdminSettingsDto(),
    val categories: List<CourseCategoryDto> = emptyList()
)

class AdminWorkspaceViewModel(
    private val repository: AdminManagementRepository,
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : ViewModel() {

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val _uiState = MutableStateFlow(AdminWorkspaceUiState())
    val uiState: StateFlow<AdminWorkspaceUiState> = _uiState.asStateFlow()

    private var observeCoursesJob: Job? = null

    fun configureActor(role: String, userId: String, email: String) {
        if (!scope.isActive) return
        if (userId.isBlank() && email.isBlank()) {
            observeCoursesJob?.cancel()
            observeCoursesJob = null
            _uiState.update { current ->
                AdminWorkspaceUiState(courses = current.courses)
            }
            return
        }
        val normalizedRole = AuthRoles.normalizeRole(role)
        val changed = _uiState.value.actorRole != normalizedRole ||
            _uiState.value.actorUserId != userId ||
            _uiState.value.actorEmail != email
        _uiState.update {
            it.copy(
                actorRole = normalizedRole,
                actorUserId = userId,
                actorEmail = email
            )
        }
        if (observeCoursesJob?.isActive != true) {
            observeCoursesJob = scope.launch {
                repository.observeLocalCourses().collect { localCourses ->
                    _uiState.update { it.copy(courses = localCourses) }
                }
            }
        }
        if (changed && AuthRoles.canAccessAdminConsole(normalizedRole)) {
            refreshActiveSection()
        }
    }

    fun selectSection(section: AdminSection) {
        _uiState.update {
            it.copy(
                activeSection = section,
                errorMessage = null,
                statusBanner = null
            )
        }
        refreshActiveSection()
    }

    fun setDateRangeDays(days: Int) {
        _uiState.update { it.copy(dateRangeDays = days) }
        when (_uiState.value.activeSection) {
            AdminSection.DASHBOARD -> loadDashboard()
            AdminSection.REPORTS -> loadReports(page = 0)
            AdminSection.AUDIT_LOGS -> loadAuditLogs(page = 0)
            else -> loadDashboard()
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, statusBanner = null) }
    }

    fun refreshActiveSection() {
        val state = _uiState.value
        if (!AuthRoles.canAccessAdminConsole(state.actorRole)) {
            _uiState.update { it.copy(errorMessage = "Administrator access required.") }
            return
        }
        when (state.activeSection) {
            AdminSection.DASHBOARD -> loadDashboard()
            AdminSection.USERS -> loadUsers(page = state.users.page)
            AdminSection.FACULTY -> {
                loadFaculty()
                // Also ensure batches/courses context if needed
            }
            AdminSection.STUDENTS -> loadStudentsOversight(page = state.students.page)
            AdminSection.COURSES -> {
                loadFaculty()
                loadSettings()
            }
            AdminSection.BATCHES -> loadBatches()
            AdminSection.ANNOUNCEMENTS -> {
                loadAnnouncements()
                loadBatches()
            }
            AdminSection.REPORTS -> {
                loadBatches()
                loadReports(page = state.reportPage)
            }
            AdminSection.AUDIT_LOGS -> loadAuditLogs(page = state.auditLogs.page)
            AdminSection.ALERTS -> {
                loadAlerts()
                loadBatches()
            }
            AdminSection.SETTINGS -> loadSettings()
        }
    }

    // -------------------------------------------------------------------------
    // Module A: Dashboard
    // -------------------------------------------------------------------------
    fun loadDashboard() {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.loadAdminDashboard(state.actorRole, state.dateRangeDays)) {
                is ManagementOperationResult.Success -> {
                    val snapshot: AdminDashboardSnapshot = res.data
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            dashboardMetrics = snapshot.metrics,
                            isFromCache = snapshot.isFromCache,
                            cacheNotice = snapshot.cacheNotice
                        )
                    }
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Module B: Users
    // -------------------------------------------------------------------------
    fun updateUserFilters(query: String? = null, roleFilter: String? = null, statusFilter: String? = null) {
        _uiState.update {
            it.copy(
                userQuery = query ?: it.userQuery,
                userRoleFilter = roleFilter ?: it.userRoleFilter,
                userStatusFilter = statusFilter ?: it.userStatusFilter
            )
        }
        loadUsers(page = 0)
    }

    fun loadUsers(page: Int = 0) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (
                val res = repository.loadUsers(
                    actorRole = state.actorRole,
                    query = state.userQuery,
                    roleFilter = state.userRoleFilter,
                    statusFilter = state.userStatusFilter,
                    page = page
                )
            ) {
                is ManagementOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            users = res.data,
                            isFromCache = res.isFromCache || res.data.isFromCache,
                            cacheNotice = res.data.cacheNotice ?: res.notice
                        )
                    }
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun openUserDetails(targetUserId: String) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isUserDetailsLoading = true, errorMessage = null) }
            when (val res = repository.loadUserDetails(state.actorRole, targetUserId)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isUserDetailsLoading = false,
                            selectedUserDetails = res.data
                        )
                    }
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isUserDetailsLoading = false,
                            errorMessage = res.message
                        )
                    }
                }
            }
        }
    }

    fun dismissUserDetails() {
        _uiState.update { it.copy(selectedUserDetails = null) }
    }

    fun updateUserRole(targetUser: ManagedUserDto, newRole: String) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusBanner = null) }
            when (val res = repository.updateUserRole(state.actorRole, state.actorUserId, targetUser, newRole)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            statusBanner = "Updated ${targetUser.email} role to $newRole."
                        )
                    }
                    loadUsers(page = state.users.page)
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun updateUserProfile(targetUserId: String, fullName: String, phone: String, bio: String) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusBanner = null) }
            when (val res = repository.updateUserProfile(state.actorRole, targetUserId, fullName, phone, bio)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            statusBanner = "Updated user profile details."
                        )
                    }
                    loadUsers(page = state.users.page)
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun setUserAccountStatus(targetUserId: String, accountStatus: String, reason: String) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusBanner = null) }
            when (
                val res = repository.setUserAccountStatus(
                    actorRole = state.actorRole,
                    actorUserId = state.actorUserId,
                    targetUserId = targetUserId,
                    accountStatus = accountStatus,
                    reason = reason
                )
            ) {
                is ManagementOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            statusBanner = "Account status updated to $accountStatus."
                        )
                    }
                    loadUsers(page = state.users.page)
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Module C: Faculty Management
    // -------------------------------------------------------------------------
    fun updateFacultyQuery(query: String) {
        _uiState.update { it.copy(facultyQuery = query) }
        loadFaculty()
    }

    fun loadFaculty() {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.loadFaculty(state.actorRole, state.actorUserId, state.facultyQuery)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            facultyList = res.data,
                            isFromCache = res.isFromCache,
                            cacheNotice = res.notice
                        )
                    }
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun assignFacultyToCourse(facultyUserId: String, courseId: String, assignmentRole: String) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusBanner = null) }
            when (val res = repository.assignFacultyToCourse(state.actorRole, facultyUserId, courseId, assignmentRole)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update { it.copy(isSubmitting = false, statusBanner = "Faculty assigned to course.") }
                    loadFaculty()
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun unassignFacultyFromCourse(facultyUserId: String, courseId: String) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusBanner = null) }
            when (val res = repository.unassignFacultyFromCourse(state.actorRole, facultyUserId, courseId)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update { it.copy(isSubmitting = false, statusBanner = "Removed faculty course assignment.") }
                    loadFaculty()
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Module D: Student Oversight
    // -------------------------------------------------------------------------
    fun updateStudentFilters(query: String? = null, courseId: String? = null, batchId: String? = null, clearCourse: Boolean = false, clearBatch: Boolean = false) {
        _uiState.update {
            it.copy(
                studentQuery = query ?: it.studentQuery,
                studentCourseFilter = if (clearCourse) null else (courseId ?: it.studentCourseFilter),
                studentBatchFilter = if (clearBatch) null else (batchId ?: it.studentBatchFilter)
            )
        }
        loadStudentsOversight(page = 0)
    }

    fun loadStudentsOversight(page: Int = 0) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val courseIds = state.courses.map { it.id }.toSet()
            val assignmentSnap = repository.loadAssignmentPlaceholder(courseIds)
            when (
                val res = repository.loadStudentsOversight(
                    actorRole = state.actorRole,
                    query = state.studentQuery,
                    courseId = state.studentCourseFilter,
                    batchId = state.studentBatchFilter,
                    page = page
                )
            ) {
                is ManagementOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            students = res.data,
                            assignmentSnapshot = assignmentSnap,
                            isFromCache = false,
                            cacheNotice = null
                        )
                    }
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            assignmentSnapshot = assignmentSnap,
                            errorMessage = res.message
                        )
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Module E: Course Oversight
    // -------------------------------------------------------------------------
    fun createCourse(title: String, instructor: String, description: String, duration: String, category: String) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusBanner = null) }
            val input = CourseInput(title = title, instructor = instructor, description = description, duration = duration, category = category)
            when (val res = repository.createManagedCourse(state.actorRole, input)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update { it.copy(isSubmitting = false, statusBanner = "Course created.") }
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun updateCourse(courseId: String, title: String, instructor: String, description: String, duration: String, category: String) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusBanner = null) }
            val input = CourseInput(title = title, instructor = instructor, description = description, duration = duration, category = category)
            when (val res = repository.updateManagedCourse(state.actorRole, courseId, input)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update { it.copy(isSubmitting = false, statusBanner = "Course updated.") }
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun setCourseOversightStatus(
        courseId: String,
        publicationStatus: String,
        ownerFacultyId: String? = null,
        oversightNotes: String? = null
    ) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusBanner = null) }
            when (val res = repository.setCourseOversightStatus(state.actorRole, courseId, publicationStatus, ownerFacultyId, oversightNotes)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update { it.copy(isSubmitting = false, statusBanner = "Course oversight updated ($publicationStatus).") }
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Module F: Batches
    // -------------------------------------------------------------------------
    fun loadBatches() {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.loadBatches(state.actorRole, state.actorUserId)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            batches = res.data,
                            isFromCache = res.isFromCache,
                            cacheNotice = res.notice
                        )
                    }
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun saveBatch(
        batchId: String?,
        name: String,
        code: String,
        courseId: String,
        academicTerm: String,
        status: String,
        maxCapacity: Int?
    ) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusBanner = null) }
            when (val res = repository.saveBatch(state.actorRole, batchId, name, code, courseId, academicTerm, status, maxCapacity)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update { it.copy(isSubmitting = false, statusBanner = "Batch saved.") }
                    loadBatches()
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun assignBatchMember(batchId: String, userId: String, memberRole: String) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusBanner = null) }
            when (val res = repository.assignBatchMember(state.actorRole, batchId, userId, memberRole)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update { it.copy(isSubmitting = false, statusBanner = "Member assigned to batch.") }
                    loadBatches()
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun removeBatchMember(batchId: String, userId: String) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusBanner = null) }
            when (val res = repository.removeBatchMember(state.actorRole, batchId, userId)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update { it.copy(isSubmitting = false, statusBanner = "Member removed from batch.") }
                    loadBatches()
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Module G: Announcements
    // -------------------------------------------------------------------------
    fun loadAnnouncements() {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.loadAnnouncements(state.actorRole)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            announcements = res.data,
                            isFromCache = res.isFromCache,
                            cacheNotice = res.notice
                        )
                    }
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun saveAnnouncement(
        announcementId: String?,
        title: String,
        message: String,
        courseId: String?,
        batchId: String?,
        audienceScope: String,
        targetRole: String?,
        isPublished: Boolean
    ) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusBanner = null) }
            when (
                val res = repository.saveAnnouncement(
                    actorRole = state.actorRole,
                    announcementId = announcementId,
                    title = title,
                    message = message,
                    courseId = courseId,
                    batchId = batchId,
                    audienceScope = audienceScope,
                    targetRole = targetRole,
                    isPublished = isPublished
                )
            ) {
                is ManagementOperationResult.Success -> {
                    _uiState.update { it.copy(isSubmitting = false, statusBanner = "Announcement saved.") }
                    loadAnnouncements()
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun deleteAnnouncement(announcementId: String) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusBanner = null) }
            when (val res = repository.deleteAnnouncement(state.actorRole, announcementId)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update { it.copy(isSubmitting = false, statusBanner = "Announcement deleted.") }
                    loadAnnouncements()
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Module H: Reports & Analytics
    // -------------------------------------------------------------------------
    fun updateReportFilters(courseId: String? = null, batchId: String? = null, clearCourse: Boolean = false, clearBatch: Boolean = false) {
        _uiState.update {
            it.copy(
                reportCourseFilter = if (clearCourse) null else (courseId ?: it.reportCourseFilter),
                reportBatchFilter = if (clearBatch) null else (batchId ?: it.reportBatchFilter)
            )
        }
        loadReports(page = 0)
    }

    fun loadReports(page: Int = 0) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (
                val res = repository.loadReports(
                    actorRole = state.actorRole,
                    dateRangeDays = state.dateRangeDays,
                    courseId = state.reportCourseFilter,
                    batchId = state.reportBatchFilter,
                    page = page
                )
            ) {
                is ManagementOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            reports = res.data,
                            reportPage = page,
                            isFromCache = false,
                            cacheNotice = null
                        )
                    }
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Module I: Audit Logs
    // -------------------------------------------------------------------------
    fun updateAuditFilters(
        query: String? = null,
        eventType: String? = null,
        statusFilter: String? = null,
        clearEvent: Boolean = false,
        clearStatus: Boolean = false
    ) {
        _uiState.update {
            it.copy(
                auditQuery = query ?: it.auditQuery,
                auditEventFilter = if (clearEvent) null else (eventType ?: it.auditEventFilter),
                auditStatusFilter = if (clearStatus) null else (statusFilter ?: it.auditStatusFilter)
            )
        }
        loadAuditLogs(page = 0)
    }

    fun loadAuditLogs(page: Int = 0) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (
                val res = repository.loadAuditLogs(
                    actorRole = state.actorRole,
                    query = state.auditQuery,
                    eventType = state.auditEventFilter,
                    statusFilter = state.auditStatusFilter,
                    dateRangeDays = state.dateRangeDays,
                    page = page
                )
            ) {
                is ManagementOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            auditLogs = res.data,
                            isFromCache = res.isFromCache || res.data.isFromCache,
                            cacheNotice = res.data.cacheNotice ?: res.notice
                        )
                    }
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Module J: Management Alerts
    // -------------------------------------------------------------------------
    fun toggleUnreadAlertsOnly(unreadOnly: Boolean) {
        _uiState.update { it.copy(alertsUnreadOnly = unreadOnly) }
    }

    fun loadAlerts() {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.loadAlerts(state.actorRole, state.actorUserId)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            alerts = res.data,
                            isFromCache = res.isFromCache,
                            cacheNotice = res.notice
                        )
                    }
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun markAlertRead(alertId: String) {
        val state = _uiState.value
        scope.launch {
            when (val res = repository.markAlertAsRead(state.actorRole, alertId)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update { current ->
                        current.copy(
                            alerts = current.alerts.map { if (it.id == alertId) it.copy(isRead = true) else it }
                        )
                    }
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(errorMessage = res.message) }
                }
            }
        }
    }

    fun createAlert(
        title: String,
        message: String,
        alertType: String,
        severity: String,
        targetRole: String?,
        courseId: String?,
        batchId: String?
    ) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusBanner = null) }
            when (
                val res = repository.createAlert(
                    actorRole = state.actorRole,
                    title = title,
                    message = message,
                    alertType = alertType,
                    severity = severity,
                    targetRole = targetRole,
                    courseId = courseId,
                    batchId = batchId
                )
            ) {
                is ManagementOperationResult.Success -> {
                    _uiState.update { it.copy(isSubmitting = false, statusBanner = "In-app management alert dispatched.") }
                    loadAlerts()
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Module K: Settings & Categories
    // -------------------------------------------------------------------------
    fun loadSettings() {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.loadSettings(state.actorRole)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            settings = res.data.settings ?: AdminSettingsDto(),
                            categories = res.data.categories,
                            isFromCache = res.isFromCache,
                            cacheNotice = res.notice
                        )
                    }
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun saveSettings(
        organizationName: String,
        academicYear: String,
        defaultEnrollmentPolicy: String,
        inAppAlertsEnabled: Boolean,
        emailNotificationsEnabled: Boolean,
        defaultMaxBatchSize: Int,
        maintenanceMode: Boolean
    ) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusBanner = null) }
            when (
                val res = repository.saveSettings(
                    actorRole = state.actorRole,
                    organizationName = organizationName,
                    academicYear = academicYear,
                    defaultEnrollmentPolicy = defaultEnrollmentPolicy,
                    inAppAlertsEnabled = inAppAlertsEnabled,
                    emailNotificationsEnabled = emailNotificationsEnabled,
                    defaultMaxBatchSize = defaultMaxBatchSize,
                    maintenanceMode = maintenanceMode
                )
            ) {
                is ManagementOperationResult.Success -> {
                    _uiState.update { it.copy(isSubmitting = false, statusBanner = "Settings saved.") }
                    loadSettings()
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun saveCategory(name: String, description: String, isActive: Boolean, sortOrder: Int) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null, statusBanner = null) }
            when (val res = repository.saveCategory(state.actorRole, name, description, isActive, sortOrder)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update { it.copy(isSubmitting = false, statusBanner = "Category saved.") }
                    loadSettings()
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun dispose() {
        onCleared()
    }

    override fun onCleared() {
        super.onCleared()
        observeCoursesJob?.cancel()
        observeCoursesJob = null
        scope.cancel()
    }
}
