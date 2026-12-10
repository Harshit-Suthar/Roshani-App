
package com.example.learnhub

data class User(
    val id: Int = 0,
    val name: String,
    val email: String,
    val phone: String = "",
    val bio: String = "",
    val role: String = "Student"
)
