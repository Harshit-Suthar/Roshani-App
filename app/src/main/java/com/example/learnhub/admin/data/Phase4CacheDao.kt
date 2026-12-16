package com.example.learnhub.admin.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface Phase4CacheDao {

    // Faculty Course Assignments Cache
    @Query("SELECT * FROM faculty_course_assignments_cache WHERE isActive = 1 ORDER BY facultyName ASC, courseTitle ASC")
    fun observeActiveFacultyAssignments(): Flow<List<FacultyCourseAssignmentCacheEntity>>

    @Query("SELECT * FROM faculty_course_assignments_cache WHERE isActive = 1 ORDER BY facultyName ASC, courseTitle ASC")
    suspend fun getActiveFacultyAssignmentsOnce(): List<FacultyCourseAssignmentCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFacultyAssignments(items: List<FacultyCourseAssignmentCacheEntity>)

    @Query("DELETE FROM faculty_course_assignments_cache")
    suspend fun clearFacultyAssignments()

    @Transaction
    suspend fun replaceFacultyAssignments(items: List<FacultyCourseAssignmentCacheEntity>) {
        clearFacultyAssignments()
        if (items.isNotEmpty()) {
            insertFacultyAssignments(items)
        }
    }

    // Batches Cache
    @Query("SELECT * FROM batches_cache ORDER BY status ASC, name ASC")
    fun observeBatches(): Flow<List<BatchCacheEntity>>

    @Query("SELECT * FROM batches_cache ORDER BY status ASC, name ASC")
    suspend fun getBatchesOnce(): List<BatchCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBatches(items: List<BatchCacheEntity>)

    @Query("DELETE FROM batches_cache")
    suspend fun clearBatches()

    @Transaction
    suspend fun replaceBatches(items: List<BatchCacheEntity>) {
        clearBatches()
        if (items.isNotEmpty()) {
            insertBatches(items)
        }
    }

    // Batch Memberships Cache
    @Query("SELECT * FROM batch_memberships_cache WHERE batchId = :batchId AND isActive = 1")
    suspend fun getBatchMembersOnce(batchId: String): List<BatchMembershipCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBatchMemberships(items: List<BatchMembershipCacheEntity>)

    @Query("DELETE FROM batch_memberships_cache")
    suspend fun clearBatchMemberships()

    @Transaction
    suspend fun replaceBatchMemberships(items: List<BatchMembershipCacheEntity>) {
        clearBatchMemberships()
        if (items.isNotEmpty()) {
            insertBatchMemberships(items)
        }
    }

    // Course Categories Cache
    @Query("SELECT * FROM course_categories_cache ORDER BY sortOrder ASC, name ASC")
    fun observeCategories(): Flow<List<CourseCategoryCacheEntity>>

    @Query("SELECT * FROM course_categories_cache ORDER BY sortOrder ASC, name ASC")
    suspend fun getCategoriesOnce(): List<CourseCategoryCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(items: List<CourseCategoryCacheEntity>)

    @Query("DELETE FROM course_categories_cache")
    suspend fun clearCategories()

    @Transaction
    suspend fun replaceCategories(items: List<CourseCategoryCacheEntity>) {
        clearCategories()
        if (items.isNotEmpty()) {
            insertCategories(items)
        }
    }

    // Admin Settings Cache
    @Query("SELECT * FROM admin_settings_cache WHERE settingKey = 'default' LIMIT 1")
    suspend fun getSettingsOnce(): AdminSettingsCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: AdminSettingsCacheEntity)

    // Audit Logs Cache
    @Query("SELECT * FROM audit_logs_cache ORDER BY createdAt DESC LIMIT :limit")
    suspend fun getAuditLogsOnce(limit: Int = 100): List<AuditLogCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAuditLogs(items: List<AuditLogCacheEntity>)

    @Query("DELETE FROM audit_logs_cache")
    suspend fun clearAuditLogs()

    @Transaction
    suspend fun replaceAuditLogs(items: List<AuditLogCacheEntity>) {
        clearAuditLogs()
        if (items.isNotEmpty()) {
            insertAuditLogs(items)
        }
    }

    // Management Alerts Cache
    @Query("SELECT * FROM management_alerts_cache ORDER BY createdAt DESC")
    fun observeAlerts(): Flow<List<ManagementAlertCacheEntity>>

    @Query("SELECT * FROM management_alerts_cache ORDER BY createdAt DESC")
    suspend fun getAlertsOnce(): List<ManagementAlertCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlerts(items: List<ManagementAlertCacheEntity>)

    @Query("DELETE FROM management_alerts_cache")
    suspend fun clearAlerts()

    @Transaction
    suspend fun replaceAlerts(items: List<ManagementAlertCacheEntity>) {
        clearAlerts()
        if (items.isNotEmpty()) {
            insertAlerts(items)
        }
    }

    @Query("DELETE FROM admin_settings_cache")
    suspend fun clearSettings()

    @Query("UPDATE management_alerts_cache SET isRead = 1 WHERE id = :alertId")
    suspend fun markAlertRead(alertId: String)

    @Transaction
    suspend fun clearAllCaches() {
        clearFacultyAssignments()
        clearBatches()
        clearBatchMemberships()
        clearCategories()
        clearSettings()
        clearAuditLogs()
        clearAlerts()
    }
}
