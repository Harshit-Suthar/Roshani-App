package com.example.learnhub

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.phase3.AssignmentEntity
import com.example.learnhub.data.phase3.LessonEntity
import com.example.learnhub.data.phase3.QuizAttemptEntity
import com.example.learnhub.lms.LearningDashboardSummary
import com.example.learnhub.lms.ResumeLearningItem
import com.example.learnhub.ui.lms.LearningDashboardSection
import com.example.learnhub.ui.theme.LearnHubTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LearningDashboardTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun loadingState_showsLoadingMessage() {
        composeRule.setContent {
            LearnHubTheme {
                LearningDashboardSection(summary = null, isLoading = true)
            }
        }

        composeRule.onNodeWithText("LEARNING OVERVIEW").assertIsDisplayed()
        composeRule.onNodeWithText("Loading learning summary...").assertIsDisplayed()
    }

    @Test
    fun errorState_displaysErrorMessage() {
        composeRule.setContent {
            LearnHubTheme {
                LearningDashboardSection(
                    summary = null,
                    isLoading = false,
                    errorMessage = "Unable to load learning summary"
                )
            }
        }

        composeRule.onNodeWithText("Unable to load learning summary").assertIsDisplayed()
    }

    @Test
    fun emptyState_displaysEmptyPlaceholders() {
        composeRule.setContent {
            LearnHubTheme {
                LearningDashboardSection(
                    summary = LearningDashboardSummary(),
                    isLoading = false
                )
            }
        }

        composeRule.onNodeWithText("No upcoming assignment deadlines.").assertIsDisplayed()
        composeRule.onNodeWithText("No recent announcements.").assertIsDisplayed()
        composeRule.onNodeWithText("No quiz attempts yet.").assertIsDisplayed()
    }

    @Test
    fun populatedSummary_rendersAllSectionsAndTriggersCallbacks() {
        val course = CourseEntity(
            id = "course-1",
            title = "Kotlin Architecture",
            instructor = "Prof. Rao",
            description = "Deep dive",
            duration = "4 Weeks",
            category = "Android"
        )
        val lesson = LessonEntity(
            id = "lesson-1",
            courseId = course.id,
            sectionId = "sec-1",
            title = "Coroutines in Depth"
        )
        val summary = LearningDashboardSummary(
            enrolledCoursesCount = 2,
            inProgressCoursesCount = 1,
            completedCoursesCount = 1,
            overallProgress = 0.75f,
            resumeLearning = ResumeLearningItem(
                course = course,
                lesson = lesson,
                progress = 0.5f,
                lastAccessedAt = System.currentTimeMillis()
            ),
            upcomingDeadlines = listOf(
                AssignmentEntity(
                    id = "assign-1",
                    courseId = course.id,
                    title = "Milestone 1 Submission",
                    dueAt = System.currentTimeMillis() + 86_400_000L,
                    isPublished = true
                )
            ),
            recentAnnouncements = listOf(
                AnnouncementEntity(
                    id = 10,
                    title = "Live Q&A Session",
                    message = "Friday at 5 PM",
                    status = "published"
                )
            ),
            recentQuizAttempts = listOf(
                QuizAttemptEntity(
                    id = "att-1",
                    quizId = "quiz-1",
                    courseId = course.id,
                    userEmail = "student@learnhub.com",
                    scorePoints = 8,
                    maxPoints = 10,
                    percentage = 80f,
                    passed = true
                )
            )
        )

        var resumedCourseId: String? = null
        var resumedLessonId: String? = null
        var openedAnnouncements = false
        var openedAssignmentCourseId: String? = null

        composeRule.setContent {
            LearnHubTheme {
                LearningDashboardSection(
                    summary = summary,
                    isLoading = false,
                    onResumeLesson = { c, l ->
                        resumedCourseId = c.id
                        resumedLessonId = l?.id
                    },
                    onOpenAnnouncements = { openedAnnouncements = true },
                    onOpenAssignmentCourse = { openedAssignmentCourseId = it }
                )
            }
        }

        composeRule.onNodeWithText("75%").assertIsDisplayed()
        composeRule.onNodeWithText("Kotlin Architecture").assertIsDisplayed()
        composeRule.onNodeWithText("Coroutines in Depth").assertIsDisplayed()
        composeRule.onNodeWithText("Milestone 1 Submission").assertIsDisplayed()
        composeRule.onNodeWithText("Live Q&A Session").assertIsDisplayed()
        composeRule.onNodeWithText("80% Pass").assertIsDisplayed()

        composeRule.onNodeWithText("Resume").performClick()
        composeRule.onNodeWithText("Open").performClick()
        composeRule.onNodeWithText("View All").performClick()

        assertEquals("course-1", resumedCourseId)
        assertEquals("lesson-1", resumedLessonId)
        assertEquals("course-1", openedAssignmentCourseId)
        assertTrue(openedAnnouncements)
    }
}
