package com.example.learnhub

data class Announcement(
    val id: Int = 0,
    val title: String,
    val message: String,
    val courseTitle: String = "",
    val date: Long = System.currentTimeMillis(),
    val isRead: Boolean = false
)
