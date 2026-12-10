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
}
