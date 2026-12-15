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
    val createdAt: String? = null,

    @SerialName("status")
    val status: String? = null,

    @SerialName("thumbnail_url")
    val thumbnailUrl: String? = null,

    @SerialName("instructor_id")
    val instructorId: String? = null,

    @SerialName("enrollment_type")
    val enrollmentType: String? = null,

    @SerialName("updated_at")
    val updatedAt: String? = null
)

data class CourseInput(
    val title: String,
    val instructor: String,
    val description: String,
    val duration: String,
    val category: String
)

data class CoursePhase3Input(
    val title: String,
    val instructor: String,
    val description: String,
    val duration: String,
    val category: String,
    val status: String = "published",
    val thumbnailUrl: String? = null,
    val instructorId: String? = null,
    val enrollmentType: String = "open"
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

@Serializable
internal data class SupabaseCoursePhase3CreatePayload(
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
    val category: String,
    @SerialName("status")
    val status: String = "published",
    @SerialName("thumbnail_url")
    val thumbnailUrl: String? = null,
    @SerialName("instructor_id")
    val instructorId: String? = null,
    @SerialName("enrollment_type")
    val enrollmentType: String = "open"
)
