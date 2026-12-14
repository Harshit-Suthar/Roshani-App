package com.example.learnhub.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertUserInternal(user: UserEntity): Long

    @Query("""
        UPDATE users
        SET name = :name,
            email = :email,
            phone = :phone,
            bio = :bio,
            role = :role,
            supabaseUserId = :supabaseUserId
        WHERE id = :userId
    """)
    suspend fun updateUserById(
        userId: Int,
        name: String,
        email: String,
        phone: String,
        bio: String,
        role: String,
        supabaseUserId: String?
    ): Int

    @Transaction
    suspend fun upsertUserBySupabaseId(user: UserEntity): Long {
        val normalizedEmail = user.email.trim().lowercase()
        val normalizedSupabaseUserId = user.supabaseUserId?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException(
                "supabaseUserId must not be null or blank when linking an authenticated Supabase account."
            )

        val existing = getUserBySupabaseIdOnce(normalizedSupabaseUserId)
        return if (existing == null) {
            insertUserInternal(
                user.copy(
                    id = 0,
                    email = normalizedEmail,
                    supabaseUserId = normalizedSupabaseUserId
                )
            )
        } else {
            updateUserById(
                userId = existing.id,
                name = user.name,
                email = normalizedEmail,
                phone = user.phone,
                bio = user.bio,
                role = user.role,
                supabaseUserId = normalizedSupabaseUserId
            )
            existing.id.toLong()
        }
    }

    @Transaction
    suspend fun insertUser(user: UserEntity) {
        val normalizedEmail = user.email.trim().lowercase()
        val normalizedSupabaseUserId = user.supabaseUserId?.trim()?.takeIf { it.isNotEmpty() }

        if (normalizedSupabaseUserId != null) {
            if (user.id == 0) {
                upsertUserBySupabaseId(
                    user.copy(
                        email = normalizedEmail,
                        supabaseUserId = normalizedSupabaseUserId
                    )
                )
            } else {
                val updatedRows = updateUserById(
                    userId = user.id,
                    name = user.name,
                    email = normalizedEmail,
                    phone = user.phone,
                    bio = user.bio,
                    role = user.role,
                    supabaseUserId = normalizedSupabaseUserId
                )
                if (updatedRows == 0) {
                    insertUserInternal(
                        user.copy(
                            email = normalizedEmail,
                            supabaseUserId = normalizedSupabaseUserId
                        )
                    )
                }
            }
        } else {
            val normalizedUser = user.copy(
                email = normalizedEmail,
                supabaseUserId = null
            )
            if (normalizedUser.id == 0) {
                insertUserInternal(normalizedUser)
            } else {
                val updatedRows = updateUserById(
                    userId = normalizedUser.id,
                    name = normalizedUser.name,
                    email = normalizedUser.email,
                    phone = normalizedUser.phone,
                    bio = normalizedUser.bio,
                    role = normalizedUser.role,
                    supabaseUserId = null
                )
                if (updatedRows == 0) {
                    insertUserInternal(normalizedUser)
                }
            }
        }
    }

    @Query("SELECT * FROM users WHERE supabaseUserId = :supabaseUserId LIMIT 1")
    fun getUserBySupabaseId(supabaseUserId: String): Flow<UserEntity?>

    @Query("SELECT * FROM users WHERE supabaseUserId = :supabaseUserId LIMIT 1")
    suspend fun getUserBySupabaseIdOnce(supabaseUserId: String): UserEntity?

    @Query("SELECT * FROM users ORDER BY id ASC")
    fun getAllUsers(): Flow<List<UserEntity>>

    @Query("""
    UPDATE users
    SET name = :name,
        phone = :phone,
        bio = :bio,
        role = :role
    WHERE id = :userId
""")
    suspend fun updateUser(
        userId: Int,
        name: String,
        phone: String,
        bio: String,
        role: String
    )


    @Query("""
    UPDATE users
    SET role = :newRole,
        lastUpdatedAt = :updatedAt
    WHERE id = :userId
""")
    suspend fun updateUserRole(
        userId: Int,
        newRole: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("""
    UPDATE users
    SET accountStatus = :accountStatus,
        lastUpdatedAt = :updatedAt
    WHERE supabaseUserId = :supabaseUserId
""")
    suspend fun updateUserAccountStatusBySupabaseId(
        supabaseUserId: String,
        accountStatus: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("""
    UPDATE users
    SET name = :name,
        phone = :phone,
        bio = :bio,
        lastUpdatedAt = :updatedAt
    WHERE supabaseUserId = :supabaseUserId
""")
    suspend fun updateUserProfileFieldsBySupabaseId(
        supabaseUserId: String,
        name: String,
        phone: String,
        bio: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("SELECT * FROM users WHERE role IN (:roles) ORDER BY name ASC")
    fun getUsersByRoles(roles: List<String>): Flow<List<UserEntity>>

    @Query("DELETE FROM users")
    suspend fun deleteAllUsers()
}
