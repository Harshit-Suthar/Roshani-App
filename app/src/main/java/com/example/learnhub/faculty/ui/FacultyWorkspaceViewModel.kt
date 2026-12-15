package com.example.learnhub.faculty.ui

import androidx.lifecycle.ViewModel
import com.example.learnhub.admin.data.AdminManagementRepository
import com.example.learnhub.admin.data.AnnouncementDto
import com.example.learnhub.admin.data.BatchDto
import com.example.learnhub.admin.data.DashboardMetricsDto
import com.example.learnhub.admin.data.FacultyCourseAssignmentDto
import com.example.learnhub.admin.data.ManagementAlertDto
import com.example.learnhub.admin.data.ManagementOperationResult
import com.example.learnhub.admin.data.PagedResult
import com.example.learnhub.admin.data.ReportsResponseDto
import com.example.learnhub.admin.data.StudentOversightDto
import com.example.learnhub.auth.AuthRoles
import com.example.learnhub.phase3contract.AssignmentOversightSnapshot
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class FacultySection(val label: String) {
    DASHBOARD("Dashboard"),
    MY_COURSES("My Courses"),
    STUDENTS("Students"),
    BATCHES("Batches"),
    ANNOUNCEMENTS("Announcements"),
    REPORTS("Reports"),
    ALERTS("Alerts")
}

data class FacultyWorkspaceUiState(
    val actorRole: String = AuthRoles.STUDENT,
    val actorUserId: String = "",
    val actorEmail: String = "",
    val activeSection: FacultySection = FacultySection.DASHBOARD,
    val dateRangeDays: Int = 30,
    val isLoading: Boolean = false,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val statusBanner: String? = null,
    val isFromCache: Boolean = false,
    val cacheNotice: String? = null,
    val dashboardMetrics: DashboardMetricsDto = DashboardMetricsDto(),
    val assignedCourses: List<FacultyCourseAssignmentDto> = emptyList(),
    val students: PagedResult<StudentOversightDto> = PagedResult(),
    val studentQuery: String = "",
    val selectedCourseFilter: String? = null,
    val selectedBatchFilter: String? = null,
    val assignmentSnapshot: AssignmentOversightSnapshot? = null,
    val batches: List<BatchDto> = emptyList(),
    val announcements: List<AnnouncementDto> = emptyList(),
    val reports: ReportsResponseDto? = null,
    val alerts: List<ManagementAlertDto> = emptyList(),
    val alertsUnreadOnly: Boolean = false
)

class FacultyWorkspaceViewModel(
    private val repository: AdminManagementRepository,
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : ViewModel() {

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val _uiState = MutableStateFlow(FacultyWorkspaceUiState())
    val uiState: StateFlow<FacultyWorkspaceUiState> = _uiState.asStateFlow()

    fun configureActor(role: String, userId: String, email: String) {
        if (!scope.isActive) return
        if (userId.isBlank() && email.isBlank()) {
            _uiState.value = FacultyWorkspaceUiState()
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
        val canEnter = AuthRoles.canAccessFacultyWorkspace(normalizedRole) || AuthRoles.isAdmin(normalizedRole)
        if (changed && canEnter) {
            refreshActiveSection()
        }
    }

    fun selectSection(section: FacultySection) {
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
            FacultySection.DASHBOARD -> loadDashboard()
            FacultySection.REPORTS -> loadReports(page = 0)
            else -> loadDashboard()
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, statusBanner = null) }
    }

    fun refreshActiveSection() {
        val state = _uiState.value
        if (!AuthRoles.canAccessFacultyWorkspace(state.actorRole) && !AuthRoles.isAdmin(state.actorRole)) {
            _uiState.update { it.copy(errorMessage = "Faculty or Instructor role is required.") }
            return
        }
        when (state.activeSection) {
            FacultySection.DASHBOARD -> loadDashboard()
            FacultySection.MY_COURSES -> loadDashboard()
            FacultySection.STUDENTS -> {
                if (state.assignedCourses.isEmpty()) loadDashboard()
                loadBatches()
                loadStudents(page = state.students.page)
            }
            FacultySection.BATCHES -> loadBatches()
            FacultySection.ANNOUNCEMENTS -> {
                if (state.assignedCourses.isEmpty()) loadDashboard()
                loadBatches()
                loadAnnouncements()
            }
            FacultySection.REPORTS -> {
                loadBatches()
                loadReports(page = 0)
            }
            FacultySection.ALERTS -> loadAlerts()
        }
    }

    fun loadDashboard() {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.loadFacultyDashboard(state.actorRole, state.actorUserId, state.dateRangeDays)) {
                is ManagementOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            dashboardMetrics = res.data.metrics,
                            assignedCourses = res.data.assignedCourses,
                            isFromCache = res.data.isFromCache,
                            cacheNotice = res.data.cacheNotice
                        )
                    }
                }
                is ManagementOperationResult.Failure -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun updateStudentFilters(
        query: String? = null,
        courseId: String? = null,
        batchId: String? = null,
        clearCourse: Boolean = false,
        clearBatch: Boolean = false
    ) {
        _uiState.update {
            it.copy(
                studentQuery = query ?: it.studentQuery,
                selectedCourseFilter = if (clearCourse) null else (courseId ?: it.selectedCourseFilter),
                selectedBatchFilter = if (clearBatch) null else (batchId ?: it.selectedBatchFilter)
            )
        }
        loadStudents(page = 0)
    }

    fun loadStudents(page: Int = 0) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val assignedIds = state.assignedCourses.map { it.courseId }.toSet()
            val assignmentSnap = repository.loadAssignmentPlaceholder(assignedIds)
            when (
                val res = repository.loadStudentsOversight(
                    actorRole = state.actorRole,
                    query = state.studentQuery,
                    courseId = state.selectedCourseFilter,
                    batchId = state.selectedBatchFilter,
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

    fun saveScopedAnnouncement(
        announcementId: String?,
        title: String,
        message: String,
        courseId: String?,
        batchId: String?,
        audienceScope: String,
        isPublished: Boolean
    ) {
        val state = _uiState.value
        if (audienceScope.equals("GLOBAL", ignoreCase = true) || audienceScope.equals("ROLE", ignoreCase = true)) {
            _uiState.update {
                it.copy(errorMessage = "Faculty can only publish course-scoped or batch-scoped announcements.")
            }
            return
        }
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
                    targetRole = null,
                    isPublished = isPublished
                )
            ) {
                is ManagementOperationResult.Success -> {
                    _uiState.update { it.copy(isSubmitting = false, statusBanner = "Course announcement saved.") }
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

    fun loadReports(page: Int = 0) {
        val state = _uiState.value
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (
                val res = repository.loadReports(
                    actorRole = state.actorRole,
                    dateRangeDays = state.dateRangeDays,
                    courseId = state.selectedCourseFilter,
                    batchId = state.selectedBatchFilter,
                    page = page
                )
            ) {
                is ManagementOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            reports = res.data,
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

    fun dispose() {
        onCleared()
    }

    override fun onCleared() {
        super.onCleared()
        scope.cancel()
    }
}
