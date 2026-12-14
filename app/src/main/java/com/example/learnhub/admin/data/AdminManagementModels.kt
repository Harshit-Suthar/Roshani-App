package com.example.learnhub.admin.data

data class AdminDashboardSnapshot(
    val isFromCache: Boolean = false,
    val cacheNotice: String? = null,
    val dateRangeDays: Int = 30,
    val metrics: DashboardMetricsDto = DashboardMetricsDto()
)

data class FacultyDashboardSnapshot(
    val isFromCache: Boolean = false,
    val cacheNotice: String? = null,
    val dateRangeDays: Int = 30,
    val metrics: DashboardMetricsDto = DashboardMetricsDto(),
    val assignedCourses: List<FacultyCourseAssignmentDto> = emptyList()
)

data class PagedResult<T>(
    val items: List<T> = emptyList(),
    val page: Int = 0,
    val pageSize: Int = 20,
    val totalCount: Int = 0,
    val hasMore: Boolean = false,
    val isFromCache: Boolean = false,
    val cacheNotice: String? = null
)

sealed interface ManagementOperationResult<out T> {
    data class Success<T>(val data: T, val isFromCache: Boolean = false, val notice: String? = null) :
        ManagementOperationResult<T>

    data class Failure(val message: String, val isPermissionDenied: Boolean = false) :
        ManagementOperationResult<Nothing>
}
