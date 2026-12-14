package com.example.learnhub.lms

import com.example.learnhub.data.CourseDao
import com.example.learnhub.data.phase3.AssignmentDao
import com.example.learnhub.data.phase3.AssignmentEntity
import com.example.learnhub.data.phase3.CourseSectionDao
import com.example.learnhub.data.phase3.CourseSectionEntity
import com.example.learnhub.data.phase3.LessonDao
import com.example.learnhub.data.phase3.LessonEntity
import com.example.learnhub.data.phase3.LessonResourceDao
import com.example.learnhub.data.phase3.LessonResourceEntity
import com.example.learnhub.data.phase3.QuizDao
import com.example.learnhub.data.phase3.QuizEntity
import com.example.learnhub.data.phase3.QuizOptionEntity
import com.example.learnhub.data.phase3.QuizQuestionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * One-time local seed helper so existing demo courses have real DB-backed sections,
 * lessons, resources, quizzes, and assignments instead of hardcoded UI lists.
 */
object CurriculumSeeder {

    suspend fun ensureSampleContentForCourse(
        courseDao: CourseDao,
        sectionDao: CourseSectionDao,
        lessonDao: LessonDao,
        resourceDao: LessonResourceDao,
        quizDao: QuizDao,
        assignmentDao: AssignmentDao,
        courseId: String
    ) = withContext(Dispatchers.IO) {
        val course = courseDao.getCourseByIdOnce(courseId) ?: return@withContext
        val existingSections = sectionDao.getSectionsForCourseOnce(courseId)
        if (existingSections.isNotEmpty()) return@withContext

        val sec1Id = stableUuid("section-1-$courseId")
        val sec2Id = stableUuid("section-2-$courseId")
        sectionDao.upsertSections(
            listOf(
                CourseSectionEntity(
                    id = sec1Id,
                    courseId = courseId,
                    title = "Module 1: Foundations",
                    description = "Core concepts and environment setup for ${course.title}.",
                    sortOrder = 0,
                    isPublished = true,
                    syncStatus = SyncStatus.LOCAL_ONLY
                ),
                CourseSectionEntity(
                    id = sec2Id,
                    courseId = courseId,
                    title = "Module 2: Applied Practice",
                    description = "Hands-on patterns, architecture, and real-world workflows.",
                    sortOrder = 1,
                    isPublished = true,
                    syncStatus = SyncStatus.LOCAL_ONLY
                )
            )
        )

        val l1Id = stableUuid("lesson-1-$courseId")
        val l2Id = stableUuid("lesson-2-$courseId")
        val l3Id = stableUuid("lesson-3-$courseId")
        lessonDao.upsertLessons(
            listOf(
                LessonEntity(
                    id = l1Id,
                    courseId = courseId,
                    sectionId = sec1Id,
                    legacyLessonNumber = 1,
                    title = "Introduction to ${course.title}",
                    description = "Course goals, roadmap, and how to get the most out of every module.",
                    lessonType = LessonType.TEXT,
                    content = "Welcome to ${course.title}!\n\nIn this lesson you will review the curriculum structure, key milestones, and recommended study rhythm.\n\n1. Complete each lesson in sequence.\n2. Download or open attached HTTPS reference resources.\n3. Check your understanding using the module quiz and submit the practice assignment.",
                    duration = "8 min",
                    sortOrder = 0,
                    isPublished = true,
                    isPreview = true,
                    syncStatus = SyncStatus.LOCAL_ONLY
                ),
                LessonEntity(
                    id = l2Id,
                    courseId = courseId,
                    sectionId = sec1Id,
                    legacyLessonNumber = 2,
                    title = "Core Architecture Overview",
                    description = "Understand the fundamental building blocks and best practices.",
                    lessonType = LessonType.VIDEO,
                    content = "Follow along with the walkthrough covering separation of concerns, state management, and offline-first persistence.",
                    mediaUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
                    duration = "12 min",
                    sortOrder = 1,
                    isPublished = true,
                    isPreview = false,
                    syncStatus = SyncStatus.LOCAL_ONLY
                ),
                LessonEntity(
                    id = l3Id,
                    courseId = courseId,
                    sectionId = sec2Id,
                    legacyLessonNumber = 3,
                    title = "Reference Guide & Checklist",
                    description = "Downloadable study guide and implementation checklist.",
                    lessonType = LessonType.DOCUMENT,
                    content = "Review the official documentation linked below before attempting the module quiz and assignment.",
                    mediaUrl = "https://developer.android.com/docs",
                    duration = "10 min",
                    sortOrder = 0,
                    isPublished = true,
                    isPreview = false,
                    syncStatus = SyncStatus.LOCAL_ONLY
                )
            )
        )

        resourceDao.upsertResource(
            LessonResourceEntity(
                id = stableUuid("resource-1-$courseId"),
                lessonId = l3Id,
                courseId = courseId,
                title = "Official Android Documentation",
                resourceType = ResourceType.LINK,
                url = "https://developer.android.com/docs",
                mimeType = "text/html",
                sortOrder = 0,
                syncStatus = SyncStatus.LOCAL_ONLY
            )
        )

        val quizId = stableUuid("quiz-1-$courseId")
        if (quizDao.getQuizByIdOnce(quizId) == null) {
            quizDao.upsertQuiz(
                QuizEntity(
                    id = quizId,
                    courseId = courseId,
                    lessonId = l3Id,
                    title = "${course.title} Checkpoint Quiz",
                    instructions = "Answer all questions to verify your understanding of the foundational module.",
                    passingPercentage = 60f,
                    maxAttempts = 3,
                    isPublished = true,
                    syncStatus = SyncStatus.LOCAL_ONLY
                )
            )
            val q1Id = stableUuid("q1-$quizId")
            val q2Id = stableUuid("q2-$quizId")
            quizDao.upsertQuestions(
                listOf(
                    QuizQuestionEntity(
                        id = q1Id,
                        quizId = quizId,
                        courseId = courseId,
                        questionText = "Which architectural benefit comes from separating UI from data repositories?",
                        questionType = QuestionType.MULTIPLE_CHOICE,
                        explanation = "Separation of concerns improves testability, maintainability, and offline resilience.",
                        points = 2,
                        sortOrder = 0,
                        syncStatus = SyncStatus.LOCAL_ONLY
                    ),
                    QuizQuestionEntity(
                        id = q2Id,
                        quizId = quizId,
                        courseId = courseId,
                        questionText = "Offline-first apps cache data locally so learners can read lessons without constant connectivity.",
                        questionType = QuestionType.TRUE_FALSE,
                        explanation = "Local Room storage keeps content readable offline and syncs when online.",
                        points = 1,
                        sortOrder = 1,
                        syncStatus = SyncStatus.LOCAL_ONLY
                    )
                )
            )
            quizDao.upsertOptions(
                listOf(
                    QuizOptionEntity(stableUuid("q1-o1-$quizId"), q1Id, courseId, "Better testability and maintainability", true, 0),
                    QuizOptionEntity(stableUuid("q1-o2-$quizId"), q1Id, courseId, "Slower builds by default", false, 1),
                    QuizOptionEntity(stableUuid("q1-o3-$quizId"), q1Id, courseId, "Removes need for data validation", false, 2),
                    QuizOptionEntity(stableUuid("q2-o1-$quizId"), q2Id, courseId, "True", true, 0),
                    QuizOptionEntity(stableUuid("q2-o2-$quizId"), q2Id, courseId, "False", false, 1)
                )
            )
        }

        val assignmentId = stableUuid("assign-1-$courseId")
        if (assignmentDao.getAssignmentByIdOnce(assignmentId) == null) {
            assignmentDao.upsertAssignment(
                AssignmentEntity(
                    id = assignmentId,
                    courseId = courseId,
                    lessonId = l3Id,
                    title = "Module 1 Reflection & Summary",
                    description = "Submit a short summary of the key concepts covered in Module 1 and optionally attach an HTTPS link to your notes or demo repo.",
                    dueAt = System.currentTimeMillis() + 7L * 24L * 60L * 60L * 1000L,
                    maxScore = 100,
                    isPublished = true,
                    syncStatus = SyncStatus.LOCAL_ONLY
                )
            )
        }
    }

    private fun stableUuid(seed: String): String =
        UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString()
}
