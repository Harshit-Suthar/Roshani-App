package com.example.learnhub.data.phase3

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.learnhub.data.CourseEntity
import java.util.UUID

@Entity(
    tableName = "course_sections",
    indices = [
        Index(value = ["courseId", "sortOrder"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = CourseEntity::class,
            parentColumns = ["id"],
            childColumns = ["courseId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        )
    ]
)
data class CourseSectionEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val courseId: String,
    val title: String,
    val description: String = "",
    val sortOrder: Int = 0,
    val isPublished: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = "LOCAL_ONLY"
)

@Entity(
    tableName = "lessons",
    indices = [
        Index(value = ["courseId", "sectionId", "sortOrder"]),
        Index(value = ["sectionId", "sortOrder"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = CourseEntity::class,
            parentColumns = ["id"],
            childColumns = ["courseId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = CourseSectionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sectionId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        )
    ]
)
data class LessonEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val courseId: String,
    val sectionId: String,
    val legacyLessonNumber: Int? = null,
    val title: String,
    val description: String = "",
    val lessonType: String = "video",
    val content: String = "",
    val mediaUrl: String? = null,
    val duration: String = "",
    val sortOrder: Int = 0,
    val isPublished: Boolean = true,
    val isPreview: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = "LOCAL_ONLY"
)

@Entity(
    tableName = "lesson_resources",
    indices = [
        Index(value = ["lessonId", "sortOrder"]),
        Index(value = ["courseId"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = LessonEntity::class,
            parentColumns = ["id"],
            childColumns = ["lessonId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = CourseEntity::class,
            parentColumns = ["id"],
            childColumns = ["courseId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        )
    ]
)
data class LessonResourceEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val lessonId: String,
    val courseId: String,
    val title: String,
    val resourceType: String = "link",
    val url: String,
    val mimeType: String? = null,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = "LOCAL_ONLY"
)

@Entity(
    tableName = "quizzes",
    indices = [
        Index(value = ["courseId", "isPublished"]),
        Index(value = ["lessonId"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = CourseEntity::class,
            parentColumns = ["id"],
            childColumns = ["courseId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = LessonEntity::class,
            parentColumns = ["id"],
            childColumns = ["lessonId"],
            onDelete = ForeignKey.SET_NULL,
            onUpdate = ForeignKey.CASCADE
        )
    ]
)
data class QuizEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val courseId: String,
    val lessonId: String? = null,
    val title: String,
    val instructions: String = "",
    val passingPercentage: Float = 60f,
    val maxAttempts: Int = 3,
    val isPublished: Boolean = false,
    val availableFrom: Long? = null,
    val availableUntil: Long? = null,
    val createdByUserId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = "LOCAL_ONLY"
)

@Entity(
    tableName = "quiz_questions",
    indices = [
        Index(value = ["quizId", "sortOrder"]),
        Index(value = ["courseId"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = QuizEntity::class,
            parentColumns = ["id"],
            childColumns = ["quizId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        )
    ]
)
data class QuizQuestionEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val quizId: String,
    val courseId: String,
    val questionText: String,
    val questionType: String = "multiple_choice",
    val explanation: String = "",
    val points: Int = 1,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = "LOCAL_ONLY"
)

@Entity(
    tableName = "quiz_options",
    indices = [
        Index(value = ["questionId", "sortOrder"]),
        Index(value = ["courseId"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = QuizQuestionEntity::class,
            parentColumns = ["id"],
            childColumns = ["questionId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        )
    ]
)
data class QuizOptionEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val questionId: String,
    val courseId: String,
    val optionText: String,
    /**
     * Nullable for student-synced rows because Supabase revokes SELECT on is_correct
     * from student direct queries. Never expose to student UI prior to submission.
     */
    val isCorrect: Boolean? = null,
    val sortOrder: Int = 0
)

@Entity(
    tableName = "quiz_attempts",
    indices = [
        Index(value = ["userEmail", "quizId", "startedAt"]),
        Index(value = ["courseId", "userEmail"]),
        Index(value = ["quizId"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = QuizEntity::class,
            parentColumns = ["id"],
            childColumns = ["quizId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = CourseEntity::class,
            parentColumns = ["id"],
            childColumns = ["courseId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        )
    ]
)
data class QuizAttemptEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val quizId: String,
    val courseId: String,
    val userEmail: String,
    val userId: String? = null,
    val status: String = "submitted",
    val totalQuestions: Int = 0,
    val correctAnswers: Int = 0,
    val incorrectAnswers: Int = 0,
    val unanswered: Int = 0,
    val scorePoints: Int = 0,
    val maxPoints: Int = 0,
    val percentage: Float = 0f,
    val passed: Boolean = false,
    val startedAt: Long = System.currentTimeMillis(),
    val submittedAt: Long? = null,
    val syncStatus: String = "LOCAL_ONLY"
)

@Entity(
    tableName = "quiz_answers",
    indices = [
        Index(value = ["attemptId", "questionId"], unique = true),
        Index(value = ["questionId"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = QuizAttemptEntity::class,
            parentColumns = ["id"],
            childColumns = ["attemptId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = QuizQuestionEntity::class,
            parentColumns = ["id"],
            childColumns = ["questionId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        )
    ]
)
data class QuizAnswerEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val attemptId: String,
    val questionId: String,
    val selectedOptionId: String? = null,
    val isCorrect: Boolean = false
)

@Entity(
    tableName = "assignments",
    indices = [
        Index(value = ["courseId", "isPublished", "dueAt"]),
        Index(value = ["lessonId"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = CourseEntity::class,
            parentColumns = ["id"],
            childColumns = ["courseId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = LessonEntity::class,
            parentColumns = ["id"],
            childColumns = ["lessonId"],
            onDelete = ForeignKey.SET_NULL,
            onUpdate = ForeignKey.CASCADE
        )
    ]
)
data class AssignmentEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val courseId: String,
    val lessonId: String? = null,
    val title: String,
    val description: String = "",
    val dueAt: Long? = null,
    val maxScore: Int = 100,
    val isPublished: Boolean = false,
    val createdByUserId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = "LOCAL_ONLY"
)

@Entity(
    tableName = "assignment_submissions",
    indices = [
        Index(value = ["assignmentId", "userEmail", "submittedAt"]),
        Index(value = ["courseId", "status"]),
        Index(value = ["userEmail"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = AssignmentEntity::class,
            parentColumns = ["id"],
            childColumns = ["assignmentId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = CourseEntity::class,
            parentColumns = ["id"],
            childColumns = ["courseId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        )
    ]
)
data class AssignmentSubmissionEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val assignmentId: String,
    val courseId: String,
    val userEmail: String,
    val userId: String? = null,
    val submissionText: String = "",
    val attachmentUrl: String? = null,
    val attachmentName: String? = null,
    val status: String = "submitted",
    val score: Int? = null,
    val feedback: String? = null,
    val gradedByUserId: String? = null,
    val submittedAt: Long = System.currentTimeMillis(),
    val gradedAt: Long? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = "LOCAL_ONLY"
)
