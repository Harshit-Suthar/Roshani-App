package com.example.learnhub.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "users",
    indices = [
        Index(value = ["supabaseUserId"], unique = true)
    ]
)
data class UserEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val name: String,
    val email: String,
    val phone: String = "",
    val bio: String = "",
    val role: String = "Student",
    val supabaseUserId: String? = null,
    val accountStatus: String = "ACTIVE",
    val lastUpdatedAt: Long = 0L
)
