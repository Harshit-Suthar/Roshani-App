package com.example.learnhub.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "courses",
    indices = [Index(value = ["title"])]
)
data class CourseEntity(

    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),

    val title: String,

    val instructor: String,

    val description: String,

    val duration: String,

    val category: String,

    val createdAt: String? = null,

    val isArchived: Boolean = false,

    val archivedAt: Long? = null,

    val syncSource: String = "LEGACY_LOCAL",

    val status: String = "published",

    val thumbnailUrl: String? = null,

    val instructorId: String? = null,

    val enrollmentType: String = "open",

    val updatedAt: Long? = null
)
