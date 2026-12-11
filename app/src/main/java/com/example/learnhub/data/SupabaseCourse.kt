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

data class CourseInput(
    val title: String,
    val instructor: String,
    val description: String,
    val duration: String,
    val category: String
)

@Serializable
internal data class SupabaseCourseCreatePayload(
    @SerialName("title")
    val title: String,

    @SerialName("instructor")
    val instructor: String,

    @SerialName("description")
    val description: String,

    @SerialName("duration")
    val duration: String,

    @SerialName("category")
    val category: String
)

@Serializable
internal data class SupabaseCourseCreateWithIdPayload(
    @SerialName("id")
    val id: String,

    @SerialName("title")
    val title: String,

    @SerialName("instructor")
    val instructor: String,

    @SerialName("description")
    val description: String,

    @SerialName("duration")
    val duration: String,

    @SerialName("category")
    val category: String
)
