package com.example.learnhub.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AnnouncementDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAnnouncement(
        announcement: AnnouncementEntity
    )

    @Query("""
        SELECT * FROM announcements
        ORDER BY date DESC
    """)
    fun getAllAnnouncements(): Flow<List<AnnouncementEntity>>

    @Query("""
        SELECT * FROM announcements
        WHERE isRead = 0
        ORDER BY date DESC
    """)
    fun getUnreadAnnouncements(): Flow<List<AnnouncementEntity>>

    @Query("""
        UPDATE announcements
        SET isRead = 1
        WHERE id = :announcementId
    """)
    suspend fun markAsRead(announcementId: Int)

    @Query("""
        UPDATE announcements
        SET isRead = 1
        WHERE isRead = 0
    """)
    suspend fun markAllAsRead()

    @Query("""
        DELETE FROM announcements
        WHERE id = :announcementId
    """)
    suspend fun deleteAnnouncement(announcementId: Int)

    @Query("""
        SELECT COUNT(*) FROM announcements
        WHERE isRead = 0
    """)
    fun getUnreadCount(): Flow<Int>

    @Query("""
        SELECT * FROM announcements
        WHERE id = :announcementId
        LIMIT 1
    """)
    suspend fun getAnnouncementByIdOnce(announcementId: Int): AnnouncementEntity?

    @Query("""
        UPDATE announcements
        SET title = :title,
            message = :message,
            courseId = :courseId,
            courseTitle = :courseTitle,
            targetAudience = :targetAudience,
            status = :status,
            publishedAt = :publishedAt,
            updatedAt = :updatedAt,
            syncStatus = :syncStatus
        WHERE id = :id
    """)
    suspend fun updateAnnouncementDetails(
        id: Int,
        title: String,
        message: String,
        courseId: String?,
        courseTitle: String,
        targetAudience: String,
        status: String,
        publishedAt: Long?,
        updatedAt: Long = System.currentTimeMillis(),
        syncStatus: String = "LOCAL_ONLY"
    ): Int

    @Query("""
        SELECT * FROM announcements
        WHERE (:publishedOnly = 0 OR status = 'published')
          AND (:audience IS NULL OR targetAudience = :audience)
          AND (:courseId IS NULL OR courseId = :courseId)
          AND (
              :query = ''
              OR LOWER(title) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(message) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(courseTitle) LIKE '%' || LOWER(:query) || '%'
          )
        ORDER BY COALESCE(publishedAt, date) DESC, id DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun searchAnnouncementsPaged(
        query: String = "",
        audience: String? = null,
        courseId: String? = null,
        publishedOnly: Boolean = false,
        limit: Int = 20,
        offset: Int = 0
    ): List<AnnouncementEntity>

    @Query("""
        SELECT * FROM announcements
        WHERE status = 'published'
        ORDER BY COALESCE(publishedAt, date) DESC, id DESC
        LIMIT :limit
    """)
    fun observeRecentPublishedAnnouncements(limit: Int = 5): Flow<List<AnnouncementEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAnnouncementReturningId(announcement: AnnouncementEntity): Long

    @Query("SELECT * FROM announcements WHERE remoteId = :remoteId LIMIT 1")
    suspend fun getByRemoteIdOnce(remoteId: String): AnnouncementEntity?

    @Query("UPDATE announcements SET remoteId = :remoteId, syncStatus = :syncStatus WHERE id = :id")
    suspend fun setRemoteIdAndSyncStatus(id: Int, remoteId: String, syncStatus: String)

    @Query("UPDATE announcements SET syncStatus = :syncStatus WHERE remoteId = :remoteId")
    suspend fun updateSyncStatusByRemoteId(remoteId: String, syncStatus: String)

    @Query("DELETE FROM announcements WHERE remoteId = :remoteId")
    suspend fun deleteByRemoteId(remoteId: String)

    @Query("DELETE FROM announcements WHERE syncStatus = 'SYNCED'")
    suspend fun deleteSyncedAnnouncements()
}
