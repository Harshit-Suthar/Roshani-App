package com.example.learnhub.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUser(user: UserEntity)

    @Query("SELECT * FROM users ORDER BY id ASC LIMIT 1")
    fun getUser(): Flow<UserEntity?>

    @Query("SELECT * FROM users ORDER BY id ASC LIMIT 1")
    suspend fun getUserOnce(): UserEntity?

    @Query("SELECT * FROM users WHERE LOWER(email) = LOWER(:email) LIMIT 1")
    fun getUserByEmail(email: String): Flow<UserEntity?>

    @Query("SELECT * FROM users WHERE LOWER(email) = LOWER(:email) LIMIT 1")
    suspend fun getUserByEmailOnce(email: String): UserEntity?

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
    SET role = :newRole
    WHERE id = :userId
""")
    suspend fun updateUserRole(
        userId: Int,
        newRole: String
    )


    @Query("DELETE FROM users")
    suspend fun deleteAllUsers()
}
