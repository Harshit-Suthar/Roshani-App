package com.example.learnhub.admin.data

import com.example.learnhub.BuildConfig
import com.example.learnhub.auth.BackendCallResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

@Serializable
data class DashboardMetricsPayload(
    val role: String = "",
    val scope: String = "",
    val dateRangeDays: Int = 0,
    val metrics: DashboardMetricsDto = DashboardMetricsDto()
)

@Serializable
data class DashboardMetricsDto(
    // Admin org-wide metrics
    val totalUsers: Int = 0,
    val activeUsers: Int = 0,
    val suspendedUsers: Int = 0,
    val totalFaculty: Int = 0,
    val totalStudents: Int = 0,
    val totalCourses: Int = 0,
    val publishedCourses: Int = 0,
    val archivedCourses: Int = 0,
    val totalEnrollments: Int = 0,
    val averageProgressPercent: Double = 0.0,
    val quizAttemptsCount: Int = 0,
    val averageQuizScorePercent: Double = 0.0,
    val activeBatches: Int = 0,
    val unreadAlerts: Int = 0,
    val recentAuditEvents: Int = 0,
    // Faculty scoped metrics
    val assignedCoursesCount: Int = 0,
    val assignedBatchesCount: Int = 0,
    val enrolledStudentsCount: Int = 0,
    val totalEnrollmentsCount: Int = 0,
    val averageCourseProgressPercent: Double = 0.0,
    val courseAnnouncementsCount: Int = 0,
    val unreadAlertsCount: Int = 0
)

@Serializable
data class ManagedUserListResponseDto(
    val items: List<ManagedUserDto> = emptyList(),
    val page: Int = 0,
    val pageSize: Int = 20,
    val totalCount: Int = 0,
    val hasMore: Boolean = false
)

@Serializable
data class ManagedUserDto(
    val id: String = "",
    val fullName: String = "",
    val email: String = "",
    val phone: String = "",
    val bio: String = "",
    val role: String = "Student",
    val accountStatus: String = "ACTIVE",
    val statusReason: String? = null,
    val statusUpdatedAt: String? = null,
    val createdAt: String? = null,
    val lastSignInAt: String? = null,
    val emailVerified: Boolean = false,
    val enrollmentCount: Int = 0
)

@Serializable
data class ManagedUserDetailsResponseDto(
    val user: ManagedUserDto = ManagedUserDto(),
    val enrollments: List<UserEnrollmentDetailDto> = emptyList(),
    val metrics: UserDetailMetricsDto = UserDetailMetricsDto()
)

@Serializable
data class UserEnrollmentDetailDto(
    val id: String = "",
    val courseId: String = "",
    val courseTitle: String = "",
    val progress: Double = 0.0,
    val enrolledAt: String = ""
)

@Serializable
data class UserDetailMetricsDto(
    val enrolledCoursesCount: Int = 0,
    val completedLessonsCount: Int = 0,
    val quizAttemptsCount: Int = 0,
    val averageQuizPercentage: Double? = null
)

@Serializable
data class FacultyListResponseDto(
    val items: List<FacultySummaryDto> = emptyList()
)

@Serializable
data class FacultySummaryDto(
    val id: String = "",
    val fullName: String = "",
    val phone: String = "",
    val bio: String = "",
    val role: String = "Faculty",
    val accountStatus: String = "ACTIVE",
    val assignedCoursesCount: Int = 0,
    val totalStudentsCount: Int = 0,
    val assignedCourses: List<FacultyCourseAssignmentDto> = emptyList()
)

@Serializable
data class FacultyCourseAssignmentDto(
    val assignmentId: String = "",
    val courseId: String = "",
    val courseTitle: String = "",
    val category: String = "",
    val assignmentRole: String = "PRIMARY",
    val assignedAt: String = ""
)

@Serializable
data class StudentOversightListResponseDto(
    val items: List<StudentOversightDto> = emptyList(),
    val page: Int = 0,
    val pageSize: Int = 20,
    val totalCount: Int = 0,
    val hasMore: Boolean = false
)

@Serializable
data class StudentOversightDto(
    val userId: String = "",
    val fullName: String = "",
    val accountStatus: String = "ACTIVE",
    val enrolledCoursesCount: Int = 0,
    val averageProgressPercent: Double = 0.0,
    val completedLessonsCount: Int = 0,
    val quizAttemptsCount: Int = 0,
    val averageQuizPercent: Double? = null,
    val lastActivityAt: String? = null,
    val isInactive: Boolean = false
)

@Serializable
data class BatchListResponseDto(
    val items: List<BatchDto> = emptyList()
)

@Serializable
data class BatchDto(
    val id: String = "",
    val name: String = "",
    val code: String = "",
    val courseId: String = "",
    val courseTitle: String = "",
    val academicTerm: String = "",
    val status: String = "ACTIVE",
    val maxCapacity: Int? = null,
    val studentCount: Int = 0,
    val facultyCount: Int = 0,
    val createdAt: String = ""
)

@Serializable
data class AnnouncementListResponseDto(
    val items: List<AnnouncementDto> = emptyList()
)

@Serializable
data class AnnouncementDto(
    val id: String = "",
    val title: String = "",
    val message: String = "",
    val courseId: String? = null,
    val createdBy: String? = null,
    val createdAt: String = "",
    val audienceScope: String = "GLOBAL",
    val targetRole: String? = null,
    val batchId: String? = null,
    val isPublished: Boolean = true
)

@Serializable
data class ReportsResponseDto(
    val scope: String = "",
    val dateRangeDays: Int = 0,
    val courseReports: List<CourseReportDto> = emptyList(),
    val page: Int = 0,
    val pageSize: Int = 20,
    val totalCount: Int = 0,
    val hasMore: Boolean = false,
    val definitions: Map<String, String> = emptyMap()
)

@Serializable
data class CourseReportDto(
    val courseId: String = "",
    val title: String = "",
    val category: String = "",
    val instructor: String = "",
    val enrollmentsCount: Int = 0,
    val averageProgressPercent: Double = 0.0,
    val completionRatePercent: Double = 0.0,
    val completedLessonsCount: Int = 0,
    val quizAttemptsCount: Int = 0,
    val averageQuizScorePercent: Double? = null
)

@Serializable
data class AuditLogListResponseDto(
    val items: List<AuditLogDto> = emptyList(),
    val page: Int = 0,
    val pageSize: Int = 25,
    val totalCount: Int = 0,
    val hasMore: Boolean = false
)

@Serializable
data class AuditLogDto(
    val id: String = "",
    val actorUserId: String? = null,
    val targetUserId: String? = null,
    val eventType: String = "",
    val status: String = "",
    val metadata: JsonObject? = null,
    val createdAt: String = ""
)

@Serializable
data class AlertListResponseDto(
    val items: List<ManagementAlertDto> = emptyList()
)

@Serializable
data class ManagementAlertDto(
    val id: String = "",
    val title: String = "",
    val message: String = "",
    @kotlinx.serialization.SerialName("alert_type") val alertType: String = "SYSTEM",
    val severity: String = "INFO",
    @kotlinx.serialization.SerialName("target_role") val targetRole: String? = null,
    @kotlinx.serialization.SerialName("recipient_user_id") val recipientUserId: String? = null,
    @kotlinx.serialization.SerialName("course_id") val courseId: String? = null,
    @kotlinx.serialization.SerialName("batch_id") val batchId: String? = null,
    @kotlinx.serialization.SerialName("is_read") val isRead: Boolean = false,
    @kotlinx.serialization.SerialName("created_at") val createdAt: String = ""
)

@Serializable
data class SettingsResponseDto(
    val settings: AdminSettingsDto? = null,
    val categories: List<CourseCategoryDto> = emptyList()
)

@Serializable
data class AdminSettingsDto(
    @kotlinx.serialization.SerialName("setting_key") val settingKey: String = "default",
    @kotlinx.serialization.SerialName("organization_name") val organizationName: String = "Roshani Technologies",
    @kotlinx.serialization.SerialName("academic_year") val academicYear: String = "2026-2027",
    @kotlinx.serialization.SerialName("default_enrollment_policy") val defaultEnrollmentPolicy: String = "OPEN",
    @kotlinx.serialization.SerialName("in_app_alerts_enabled") val inAppAlertsEnabled: Boolean = true,
    @kotlinx.serialization.SerialName("email_notifications_enabled") val emailNotificationsEnabled: Boolean = true,
    @kotlinx.serialization.SerialName("default_max_batch_size") val defaultMaxBatchSize: Int = 60,
    @kotlinx.serialization.SerialName("maintenance_mode") val maintenanceMode: Boolean = false,
    @kotlinx.serialization.SerialName("updated_at") val updatedAt: String = ""
)

@Serializable
data class CourseCategoryDto(
    val id: String = "",
    val name: String = "",
    val description: String = "",
    @kotlinx.serialization.SerialName("is_active") val isActive: Boolean = true,
    @kotlinx.serialization.SerialName("sort_order") val sortOrder: Int = 0
)

@Serializable
data class GenericStatusResponseDto(
    val updated: Boolean = false,
    val saved: Boolean = false,
    val assigned: Boolean = false,
    val unassigned: Boolean = false,
    val removed: Boolean = false,
    val deleted: Boolean = false,
    val created: Boolean = false
)

@Serializable
private data class AdminErrorEnvelopeDto(
    val error: AdminErrorDetailDto? = null
)

@Serializable
private data class AdminErrorDetailDto(
    val code: String = "",
    val message: String = ""
)

interface AdminManagementGateway {
    suspend fun fetchDashboardMetrics(accessToken: String, dateRangeDays: Int): BackendCallResult<DashboardMetricsPayload>
    suspend fun listUsers(
        accessToken: String,
        query: String,
        roleFilter: String,
        statusFilter: String,
        page: Int,
        pageSize: Int
    ): BackendCallResult<ManagedUserListResponseDto>

    suspend fun getUserDetails(accessToken: String, targetUserId: String): BackendCallResult<ManagedUserDetailsResponseDto>

    suspend fun updateUserProfile(
        accessToken: String,
        targetUserId: String,
        fullName: String,
        phone: String,
        bio: String
    ): BackendCallResult<GenericStatusResponseDto>

    suspend fun setUserAccountStatus(
        accessToken: String,
        targetUserId: String,
        accountStatus: String,
        reason: String
    ): BackendCallResult<GenericStatusResponseDto>

    suspend fun listFaculty(accessToken: String, query: String): BackendCallResult<FacultyListResponseDto>

    suspend fun assignFacultyCourse(
        accessToken: String,
        facultyUserId: String,
        courseId: String,
        assignmentRole: String
    ): BackendCallResult<GenericStatusResponseDto>

    suspend fun unassignFacultyCourse(
        accessToken: String,
        facultyUserId: String,
        courseId: String
    ): BackendCallResult<GenericStatusResponseDto>

    suspend fun listStudents(
        accessToken: String,
        query: String,
        courseId: String?,
        batchId: String?,
        page: Int,
        pageSize: Int
    ): BackendCallResult<StudentOversightListResponseDto>

    suspend fun setCourseOversight(
        accessToken: String,
        courseId: String,
        publicationStatus: String,
        ownerFacultyId: String?,
        oversightNotes: String?
    ): BackendCallResult<GenericStatusResponseDto>

    suspend fun listBatches(accessToken: String): BackendCallResult<BatchListResponseDto>

    suspend fun saveBatch(
        accessToken: String,
        batchId: String?,
        name: String,
        code: String,
        courseId: String,
        academicTerm: String,
        status: String,
        maxCapacity: Int?
    ): BackendCallResult<GenericStatusResponseDto>

    suspend fun assignBatchMember(
        accessToken: String,
        batchId: String,
        userId: String,
        memberRole: String
    ): BackendCallResult<GenericStatusResponseDto>

    suspend fun removeBatchMember(
        accessToken: String,
        batchId: String,
        userId: String
    ): BackendCallResult<GenericStatusResponseDto>

    suspend fun listAnnouncements(accessToken: String): BackendCallResult<AnnouncementListResponseDto>

    suspend fun saveAnnouncement(
        accessToken: String,
        announcementId: String?,
        title: String,
        message: String,
        courseId: String?,
        batchId: String?,
        audienceScope: String,
        targetRole: String?,
        isPublished: Boolean
    ): BackendCallResult<GenericStatusResponseDto>

    suspend fun deleteAnnouncement(
        accessToken: String,
        announcementId: String
    ): BackendCallResult<GenericStatusResponseDto>

    suspend fun getReports(
        accessToken: String,
        dateRangeDays: Int,
        courseId: String?,
        batchId: String?,
        page: Int,
        pageSize: Int
    ): BackendCallResult<ReportsResponseDto>

    suspend fun listAuditLogs(
        accessToken: String,
        query: String,
        eventType: String?,
        statusFilter: String?,
        dateRangeDays: Int,
        page: Int,
        pageSize: Int
    ): BackendCallResult<AuditLogListResponseDto>

    suspend fun listAlerts(accessToken: String): BackendCallResult<AlertListResponseDto>

    suspend fun markAlertRead(accessToken: String, alertId: String): BackendCallResult<GenericStatusResponseDto>

    suspend fun createAlert(
        accessToken: String,
        title: String,
        message: String,
        alertType: String,
        severity: String,
        targetRole: String?,
        courseId: String?,
        batchId: String?
    ): BackendCallResult<GenericStatusResponseDto>

    suspend fun getSettings(accessToken: String): BackendCallResult<SettingsResponseDto>

    suspend fun updateSettings(
        accessToken: String,
        organizationName: String,
        academicYear: String,
        defaultEnrollmentPolicy: String,
        inAppAlertsEnabled: Boolean,
        emailNotificationsEnabled: Boolean,
        defaultMaxBatchSize: Int,
        maintenanceMode: Boolean
    ): BackendCallResult<GenericStatusResponseDto>

    suspend fun saveCourseCategory(
        accessToken: String,
        name: String,
        description: String,
        isActive: Boolean,
        sortOrder: Int
    ): BackendCallResult<GenericStatusResponseDto>
}

class SupabaseAdminManagementGateway(
    private val supabaseUrlProvider: () -> String = { BuildConfig.SUPABASE_URL.trim() },
    private val publishableKeyProvider: () -> String = { BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim() },
    private val httpClient: HttpClient = HttpClient(Android)
) : AdminManagementGateway {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Serializable
    private data class UserMgmtRequestBody(
        val action: String,
        val query: String? = null,
        val roleFilter: String? = null,
        val statusFilter: String? = null,
        val page: Int? = null,
        val pageSize: Int? = null,
        val targetUserId: String? = null,
        val fullName: String? = null,
        val phone: String? = null,
        val bio: String? = null,
        val accountStatus: String? = null,
        val reason: String? = null
    )

    @Serializable
    private data class MgmtRequestBody(
        val action: String,
        val dateRangeDays: Int? = null,
        val courseId: String? = null,
        val batchId: String? = null,
        val facultyUserId: String? = null,
        val assignmentRole: String? = null,
        val memberRole: String? = null,
        val userId: String? = null,
        val query: String? = null,
        val eventType: String? = null,
        val statusFilter: String? = null,
        val page: Int? = null,
        val pageSize: Int? = null,
        val name: String? = null,
        val code: String? = null,
        val academicTerm: String? = null,
        val status: String? = null,
        val maxCapacity: Int? = null,
        val publicationStatus: String? = null,
        val ownerFacultyId: String? = null,
        val oversightNotes: String? = null,
        val announcementId: String? = null,
        val title: String? = null,
        val message: String? = null,
        val audienceScope: String? = null,
        val targetRole: String? = null,
        val isPublished: Boolean? = null,
        val alertId: String? = null,
        val alertType: String? = null,
        val severity: String? = null,
        val organizationName: String? = null,
        val academicYear: String? = null,
        val defaultEnrollmentPolicy: String? = null,
        val inAppAlertsEnabled: Boolean? = null,
        val emailNotificationsEnabled: Boolean? = null,
        val defaultMaxBatchSize: Int? = null,
        val maintenanceMode: Boolean? = null,
        val description: String? = null,
        val isActive: Boolean? = null,
        val sortOrder: Int? = null
    )

    override suspend fun fetchDashboardMetrics(
        accessToken: String,
        dateRangeDays: Int
    ): BackendCallResult<DashboardMetricsPayload> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(action = "dashboard_metrics", dateRangeDays = dateRangeDays)
    ) { raw -> json.decodeFromString(DashboardMetricsPayload.serializer(), raw) }

    override suspend fun listUsers(
        accessToken: String,
        query: String,
        roleFilter: String,
        statusFilter: String,
        page: Int,
        pageSize: Int
    ): BackendCallResult<ManagedUserListResponseDto> = invokeUserManagement(
        accessToken = accessToken,
        body = UserMgmtRequestBody(
            action = "list_users",
            query = query,
            roleFilter = roleFilter,
            statusFilter = statusFilter,
            page = page,
            pageSize = pageSize
        )
    ) { raw -> json.decodeFromString(ManagedUserListResponseDto.serializer(), raw) }

    override suspend fun getUserDetails(
        accessToken: String,
        targetUserId: String
    ): BackendCallResult<ManagedUserDetailsResponseDto> = invokeUserManagement(
        accessToken = accessToken,
        body = UserMgmtRequestBody(action = "get_user_details", targetUserId = targetUserId)
    ) { raw -> json.decodeFromString(ManagedUserDetailsResponseDto.serializer(), raw) }

    override suspend fun updateUserProfile(
        accessToken: String,
        targetUserId: String,
        fullName: String,
        phone: String,
        bio: String
    ): BackendCallResult<GenericStatusResponseDto> = invokeUserManagement(
        accessToken = accessToken,
        body = UserMgmtRequestBody(
            action = "update_user_profile",
            targetUserId = targetUserId,
            fullName = fullName,
            phone = phone,
            bio = bio
        )
    ) { raw -> json.decodeFromString(GenericStatusResponseDto.serializer(), raw) }

    override suspend fun setUserAccountStatus(
        accessToken: String,
        targetUserId: String,
        accountStatus: String,
        reason: String
    ): BackendCallResult<GenericStatusResponseDto> = invokeUserManagement(
        accessToken = accessToken,
        body = UserMgmtRequestBody(
            action = "set_account_status",
            targetUserId = targetUserId,
            accountStatus = accountStatus,
            reason = reason
        )
    ) { raw -> json.decodeFromString(GenericStatusResponseDto.serializer(), raw) }

    override suspend fun listFaculty(
        accessToken: String,
        query: String
    ): BackendCallResult<FacultyListResponseDto> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(action = "list_faculty", query = query)
    ) { raw -> json.decodeFromString(FacultyListResponseDto.serializer(), raw) }

    override suspend fun assignFacultyCourse(
        accessToken: String,
        facultyUserId: String,
        courseId: String,
        assignmentRole: String
    ): BackendCallResult<GenericStatusResponseDto> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(
            action = "assign_faculty_course",
            facultyUserId = facultyUserId,
            courseId = courseId,
            assignmentRole = assignmentRole
        )
    ) { raw -> json.decodeFromString(GenericStatusResponseDto.serializer(), raw) }

    override suspend fun unassignFacultyCourse(
        accessToken: String,
        facultyUserId: String,
        courseId: String
    ): BackendCallResult<GenericStatusResponseDto> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(
            action = "unassign_faculty_course",
            facultyUserId = facultyUserId,
            courseId = courseId
        )
    ) { raw -> json.decodeFromString(GenericStatusResponseDto.serializer(), raw) }

    override suspend fun listStudents(
        accessToken: String,
        query: String,
        courseId: String?,
        batchId: String?,
        page: Int,
        pageSize: Int
    ): BackendCallResult<StudentOversightListResponseDto> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(
            action = "list_students",
            query = query,
            courseId = courseId,
            batchId = batchId,
            page = page,
            pageSize = pageSize
        )
    ) { raw -> json.decodeFromString(StudentOversightListResponseDto.serializer(), raw) }

    override suspend fun setCourseOversight(
        accessToken: String,
        courseId: String,
        publicationStatus: String,
        ownerFacultyId: String?,
        oversightNotes: String?
    ): BackendCallResult<GenericStatusResponseDto> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(
            action = "set_course_oversight",
            courseId = courseId,
            publicationStatus = publicationStatus,
            ownerFacultyId = ownerFacultyId,
            oversightNotes = oversightNotes
        )
    ) { raw -> json.decodeFromString(GenericStatusResponseDto.serializer(), raw) }

    override suspend fun listBatches(accessToken: String): BackendCallResult<BatchListResponseDto> =
        invokeManagement(accessToken = accessToken, body = MgmtRequestBody(action = "list_batches")) { raw ->
            json.decodeFromString(BatchListResponseDto.serializer(), raw)
        }

    override suspend fun saveBatch(
        accessToken: String,
        batchId: String?,
        name: String,
        code: String,
        courseId: String,
        academicTerm: String,
        status: String,
        maxCapacity: Int?
    ): BackendCallResult<GenericStatusResponseDto> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(
            action = "save_batch",
            batchId = batchId,
            name = name,
            code = code,
            courseId = courseId,
            academicTerm = academicTerm,
            status = status,
            maxCapacity = maxCapacity
        )
    ) { raw -> json.decodeFromString(GenericStatusResponseDto.serializer(), raw) }

    override suspend fun assignBatchMember(
        accessToken: String,
        batchId: String,
        userId: String,
        memberRole: String
    ): BackendCallResult<GenericStatusResponseDto> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(
            action = "assign_batch_member",
            batchId = batchId,
            userId = userId,
            memberRole = memberRole
        )
    ) { raw -> json.decodeFromString(GenericStatusResponseDto.serializer(), raw) }

    override suspend fun removeBatchMember(
        accessToken: String,
        batchId: String,
        userId: String
    ): BackendCallResult<GenericStatusResponseDto> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(
            action = "remove_batch_member",
            batchId = batchId,
            userId = userId
        )
    ) { raw -> json.decodeFromString(GenericStatusResponseDto.serializer(), raw) }

    override suspend fun listAnnouncements(accessToken: String): BackendCallResult<AnnouncementListResponseDto> =
        invokeManagement(accessToken = accessToken, body = MgmtRequestBody(action = "list_announcements")) { raw ->
            json.decodeFromString(AnnouncementListResponseDto.serializer(), raw)
        }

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
    ): BackendCallResult<GenericStatusResponseDto> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(
            action = "save_announcement",
            announcementId = announcementId,
            title = title,
            message = message,
            courseId = courseId,
            batchId = batchId,
            audienceScope = audienceScope,
            targetRole = targetRole,
            isPublished = isPublished
        )
    ) { raw -> json.decodeFromString(GenericStatusResponseDto.serializer(), raw) }

    override suspend fun deleteAnnouncement(
        accessToken: String,
        announcementId: String
    ): BackendCallResult<GenericStatusResponseDto> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(action = "delete_announcement", announcementId = announcementId)
    ) { raw -> json.decodeFromString(GenericStatusResponseDto.serializer(), raw) }

    override suspend fun getReports(
        accessToken: String,
        dateRangeDays: Int,
        courseId: String?,
        batchId: String?,
        page: Int,
        pageSize: Int
    ): BackendCallResult<ReportsResponseDto> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(
            action = "get_reports",
            dateRangeDays = dateRangeDays,
            courseId = courseId,
            batchId = batchId,
            page = page,
            pageSize = pageSize
        )
    ) { raw -> json.decodeFromString(ReportsResponseDto.serializer(), raw) }

    override suspend fun listAuditLogs(
        accessToken: String,
        query: String,
        eventType: String?,
        statusFilter: String?,
        dateRangeDays: Int,
        page: Int,
        pageSize: Int
    ): BackendCallResult<AuditLogListResponseDto> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(
            action = "list_audit_logs",
            query = query,
            eventType = eventType,
            statusFilter = statusFilter,
            dateRangeDays = dateRangeDays,
            page = page,
            pageSize = pageSize
        )
    ) { raw -> json.decodeFromString(AuditLogListResponseDto.serializer(), raw) }

    override suspend fun listAlerts(accessToken: String): BackendCallResult<AlertListResponseDto> =
        invokeManagement(accessToken = accessToken, body = MgmtRequestBody(action = "list_alerts")) { raw ->
            json.decodeFromString(AlertListResponseDto.serializer(), raw)
        }

    override suspend fun markAlertRead(
        accessToken: String,
        alertId: String
    ): BackendCallResult<GenericStatusResponseDto> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(action = "mark_alert_read", alertId = alertId)
    ) { raw -> json.decodeFromString(GenericStatusResponseDto.serializer(), raw) }

    override suspend fun createAlert(
        accessToken: String,
        title: String,
        message: String,
        alertType: String,
        severity: String,
        targetRole: String?,
        courseId: String?,
        batchId: String?
    ): BackendCallResult<GenericStatusResponseDto> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(
            action = "create_alert",
            title = title,
            message = message,
            alertType = alertType,
            severity = severity,
            targetRole = targetRole,
            courseId = courseId,
            batchId = batchId
        )
    ) { raw -> json.decodeFromString(GenericStatusResponseDto.serializer(), raw) }

    override suspend fun getSettings(accessToken: String): BackendCallResult<SettingsResponseDto> =
        invokeManagement(accessToken = accessToken, body = MgmtRequestBody(action = "get_settings")) { raw ->
            json.decodeFromString(SettingsResponseDto.serializer(), raw)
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
    ): BackendCallResult<GenericStatusResponseDto> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(
            action = "update_settings",
            organizationName = organizationName,
            academicYear = academicYear,
            defaultEnrollmentPolicy = defaultEnrollmentPolicy,
            inAppAlertsEnabled = inAppAlertsEnabled,
            emailNotificationsEnabled = emailNotificationsEnabled,
            defaultMaxBatchSize = defaultMaxBatchSize,
            maintenanceMode = maintenanceMode
        )
    ) { raw -> json.decodeFromString(GenericStatusResponseDto.serializer(), raw) }

    override suspend fun saveCourseCategory(
        accessToken: String,
        name: String,
        description: String,
        isActive: Boolean,
        sortOrder: Int
    ): BackendCallResult<GenericStatusResponseDto> = invokeManagement(
        accessToken = accessToken,
        body = MgmtRequestBody(
            action = "save_course_category",
            name = name,
            description = description,
            isActive = isActive,
            sortOrder = sortOrder
        )
    ) { raw -> json.decodeFromString(GenericStatusResponseDto.serializer(), raw) }

    private suspend fun <T> invokeUserManagement(
        accessToken: String,
        body: UserMgmtRequestBody,
        decoder: (String) -> T
    ): BackendCallResult<T> = invokeEdgeFunction(
        functionName = "admin-user-management",
        accessToken = accessToken,
        bodyJson = json.encodeToString(UserMgmtRequestBody.serializer(), body),
        decoder = decoder
    )

    private suspend fun <T> invokeManagement(
        accessToken: String,
        body: MgmtRequestBody,
        decoder: (String) -> T
    ): BackendCallResult<T> = invokeEdgeFunction(
        functionName = "admin-management",
        accessToken = accessToken,
        bodyJson = json.encodeToString(MgmtRequestBody.serializer(), body),
        decoder = decoder
    )

    private suspend fun <T> invokeEdgeFunction(
        functionName: String,
        accessToken: String,
        bodyJson: String,
        decoder: (String) -> T
    ): BackendCallResult<T> = withContext(Dispatchers.IO) {
        if (accessToken.isBlank()) {
            return@withContext BackendCallResult.Rejected(
                httpStatus = 401,
                code = "MISSING_TOKEN",
                message = "Authenticated session token is required."
            )
        }
        val baseUrl = supabaseUrlProvider().trimEnd('/')
        val publishableKey = publishableKeyProvider()
        val validationError = runCatching {
            com.example.learnhub.SupabaseEnvironment.validateClientConfig(
                appEnv = BuildConfig.APP_ENV,
                projectRef = BuildConfig.SUPABASE_PROJECT_REF,
                supabaseUrl = baseUrl,
                publishableKey = publishableKey
            )
        }.exceptionOrNull()
        if (validationError != null) {
            return@withContext BackendCallResult.Unavailable(
                validationError.message ?: "Supabase configuration is invalid."
            )
        }

        try {
            val response = httpClient.post("$baseUrl/functions/v1/$functionName") {
                contentType(ContentType.Application.Json)
                header("apikey", publishableKey)
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                setBody(bodyJson)
            }
            val raw = response.bodyAsText()
            val status = response.status.value
            when {
                status in 200..299 -> BackendCallResult.Success(decoder(raw))
                status == 404 -> BackendCallResult.Unavailable("Edge Function '$functionName' is not deployed yet (404).")
                else -> {
                    val parsed = runCatching {
                        json.decodeFromString(AdminErrorEnvelopeDto.serializer(), raw)
                    }.getOrNull()
                    BackendCallResult.Rejected(
                        httpStatus = status,
                        code = parsed?.error?.code?.takeIf { it.isNotBlank() } ?: "HTTP_$status",
                        message = parsed?.error?.message?.takeIf { it.isNotBlank() }
                            ?: raw.ifBlank { "Request rejected ($status)." }
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            BackendCallResult.Unavailable(e.message ?: "Network unavailable.")
        }
    }
}
