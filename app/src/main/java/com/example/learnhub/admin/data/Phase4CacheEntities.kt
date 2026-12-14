package com.example.learnhub.admin.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "faculty_course_assignments_cache",
    indices = [
        Index(value = ["facultyUserId"]),
        Index(value = ["courseId"])
    ]
)
data class FacultyCourseAssignmentCacheEntity(
    @PrimaryKey
    val id: String,
    val facultyUserId: String,
    val facultyName: String,
    val facultyRole: String,
    val courseId: String,
    val courseTitle: String,
    val courseCategory: String,
    val assignmentRole: String = "PRIMARY",
    val isActive: Boolean = true,
    val assignedAt: String = "",
    val cachedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "batches_cache",
    indices = [
        Index(value = ["courseId"]),
        Index(value = ["code"], unique = true)
    ]
)
data class BatchCacheEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val code: String,
    val courseId: String,
    val courseTitle: String,
    val academicTerm: String,
    val status: String = "ACTIVE",
    val maxCapacity: Int? = null,
    val studentCount: Int = 0,
    val facultyCount: Int = 0,
    val cachedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "batch_memberships_cache",
    indices = [
        Index(value = ["batchId"]),
        Index(value = ["userId"])
    ]
)
data class BatchMembershipCacheEntity(
    @PrimaryKey
    val id: String,
    val batchId: String,
    val userId: String,
    val memberRole: String,
    val isActive: Boolean = true,
    val joinedAt: String = "",
    val cachedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "course_categories_cache",
    indices = [
        Index(value = ["name"], unique = true)
    ]
)
data class CourseCategoryCacheEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val description: String = "",
    val isActive: Boolean = true,
    val sortOrder: Int = 0,
    val cachedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "admin_settings_cache")
data class AdminSettingsCacheEntity(
    @PrimaryKey
    val settingKey: String = "default",
    val organizationName: String = "Roshani Technologies",
    val academicYear: String = "2026-2027",
    val defaultEnrollmentPolicy: String = "OPEN",
    val inAppAlertsEnabled: Boolean = true,
    val emailNotificationsEnabled: Boolean = true,
    val defaultMaxBatchSize: Int = 60,
    val maintenanceMode: Boolean = false,
    val updatedAt: String = "",
    val cachedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "audit_logs_cache",
    indices = [
        Index(value = ["createdAt"]),
        Index(value = ["eventType"])
    ]
)
data class AuditLogCacheEntity(
    @PrimaryKey
    val id: String,
    val actorUserId: String? = null,
    val targetUserId: String? = null,
    val eventType: String,
    val status: String,
    val metadataJson: String = "{}",
    val createdAt: String,
    val cachedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "management_alerts_cache",
    indices = [
        Index(value = ["isRead"]),
        Index(value = ["createdAt"])
    ]
)
data class ManagementAlertCacheEntity(
    @PrimaryKey
    val id: String,
    val title: String,
    val message: String,
    val alertType: String,
    val severity: String,
    val targetRole: String? = null,
    val recipientUserId: String? = null,
    val courseId: String? = null,
    val batchId: String? = null,
    val isRead: Boolean = false,
    val createdAt: String,
    val cachedAt: Long = System.currentTimeMillis()
)
