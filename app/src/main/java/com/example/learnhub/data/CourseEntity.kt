package com.example.learnhub.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "courses")
data class CourseEntity(

    @PrimaryKey
    val title: String,

    val instructor: String,

    val description: String,

    val duration: String,

    val category: String,

    val progress: Float = 0f
)
