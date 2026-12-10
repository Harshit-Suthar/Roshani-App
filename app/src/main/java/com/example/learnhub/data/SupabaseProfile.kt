package com.example.learnhub.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SupabaseProfile(

    @SerialName("id")
    val id: String,

    @SerialName("full_name")
    val fullName: String = "",

    @SerialName("phone")
    val phone: String? = null,

    @SerialName("bio")
    val bio: String? = null,

    @SerialName("role")
    val role: String = "Student"
)
