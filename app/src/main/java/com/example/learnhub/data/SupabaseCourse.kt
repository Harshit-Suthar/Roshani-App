package com.example.learnhub.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SupabaseCourse(

    @SerialName("id")
    val id: String = "",

    @SerialName("title")
    val title: String = "",

    @SerialName("instructor")
    val instructor: String = "",

    @SerialName("description")
    val description: String = "",

    @SerialName("duration")
    val duration: String = "",

    @SerialName("category")
    val category: String = "",

    @SerialName("created_at")
    val createdAt: String? = null
)
