package com.example.learnhub

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.learnhub.data.CourseCatalogue
import com.example.learnhub.data.CourseCatalogueCategory
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.EnrollmentEntity
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.LessonProgressEntity
import com.example.learnhub.ui.theme.LearnHubTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CourseCatalogueInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: LearnHubDatabase
    private lateinit var prefsName: String

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(
            context,
            LearnHubDatabase::class.java
        ).build()
        prefsName = "test_catalogue_${UUID.randomUUID()}"
    }

    @After
    fun tearDown() {
        database.close()
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun seeding_populatesAll65CoursesAcrossExactCategoriesWithUniqueUuidsAndDescriptions() = runBlocking {
        val report = seedSampleDataIfNeeded(
            context = context,
            courseDao = database.courseDao(),
            announcementDao = database.announcementDao(),
            preferencesName = prefsName
        )

        assertEquals(65, report.insertedCount)
        assertEquals(0, report.existingMatchedCount)
        assertEquals(0, report.conflicts.size)

        val stored = database.courseDao().getAllCoursesOnce()
        assertEquals(65, stored.size)
        assertEquals(30, stored.count { it.category == CourseCatalogueCategory.PDM.id })
        assertEquals(30, stored.count { it.category == CourseCatalogueCategory.AEC.id })
        assertEquals(5, stored.count { it.category == CourseCatalogueCategory.PRO.id })

        // Verify unique UUIDs, zero blank descriptions, zero duplicates per (category, title)
        assertEquals(65, stored.map { it.id }.toSet().size)
        assertTrue(stored.all { runCatching { UUID.fromString(it.id) }.isSuccess })
        assertTrue(stored.all { it.description.isNotBlank() && it.instructor.isNotBlank() && it.duration.isNotBlank() })
        assertEquals(
            65,
            stored.map { it.category to it.title.trim().lowercase() }.toSet().size
        )

        // Verify exact match with source-of-truth catalogue
        val storedById = stored.associateBy { it.id }
        for (expected in CourseCatalogue.allCourses) {
            val actual = storedById[expected.id]
            assertNotNull("Missing seeded course ${expected.title}", actual)
            assertEquals(expected.title, actual!!.title)
            assertEquals(expected.description, actual.description)
            assertEquals(expected.category.id, actual.category)
        }

        // Verify both Autodesk Infraworks entries exist in PDM and AEC with distinct UUIDs & descriptions
        val infraworks = stored.filter { it.title == "Autodesk Infraworks" }
        assertEquals(2, infraworks.size)
        val pdmInfra = infraworks.first { it.category == "PDM" }
        val aecInfra = infraworks.first { it.category == "AEC" }
        assertNotEquals(pdmInfra.id, aecInfra.id)
        assertNotEquals(pdmInfra.description, aecInfra.description)
    }

    @Test
    fun seeding_isIdempotentAndPreservesExistingCoursesEnrollmentsAndProgress() = runBlocking {
        val courseDao = database.courseDao()
        val enrollmentDao = database.enrollmentDao()
        val progressDao = database.lessonProgressDao()

        val legacyCourseId = "legacy-custom-course-uuid"
        courseDao.insertCourse(
            CourseEntity(
                id = legacyCourseId,
                title = "Legacy Custom Workshop",
                instructor = "Dr. Legacy",
                description = "Pre-existing course before catalogue update",
                duration = "4 Weeks",
                category = "Legacy"
            )
        )
        enrollmentDao.insertEnrollment(
            EnrollmentEntity(
                userEmail = "student@learnhub.com",
                courseId = legacyCourseId
            )
        )
        progressDao.markLessonCompleted(
            LessonProgressEntity(
                userEmail = "student@learnhub.com",
                courseId = legacyCourseId,
                lessonId = 1,
                lessonTitle = "Legacy Lesson 1"
            )
        )

        val firstReport = seedSampleDataIfNeeded(
            context = context,
            courseDao = courseDao,
            announcementDao = database.announcementDao(),
            preferencesName = prefsName
        )
        assertEquals(65, firstReport.insertedCount)

        // Customize one seeded course and re-run seeding (simulating restart / upgrade)
        val navNirman = courseDao.getAllCoursesOnce().first { it.title == "Nav-Nirman" }
        courseDao.insertCourse(navNirman.copy(description = "Admin customized description"))

        val secondReport = seedSampleDataIfNeeded(
            context = context,
            courseDao = courseDao,
            announcementDao = database.announcementDao(),
            preferencesName = prefsName
        )

        assertEquals(0, secondReport.insertedCount)
        assertEquals(64, secondReport.existingMatchedCount)
        assertEquals(1, secondReport.conflicts.size)
        assertEquals(navNirman.id, secondReport.conflicts.first().existingCourseId)

        // Verify modified course was NOT overwritten and legacy course + enrollment + progress remain intact
        val afterSecondRun = courseDao.getAllCoursesOnce()
        assertEquals(66, afterSecondRun.size)
        assertEquals(
            "Admin customized description",
            courseDao.getCourseByIdOnce(navNirman.id)?.description
        )
        assertNotNull(courseDao.getCourseByIdOnce(legacyCourseId))
        assertEquals(1, enrollmentDao.getEnrolledCourseIds("student@learnhub.com").first().size)
        assertEquals(listOf(1), progressDao.getCompletedLessonIds("student@learnhub.com", legacyCourseId).first())
    }

    @Test
    fun courseCatalogueScreen_displaysAll3Tabs_switchesCategories_searches_andOpensCourseDetails() {
        val uiCourses = runBlocking {
            seedSampleDataIfNeeded(
                context = context,
                courseDao = database.courseDao(),
                announcementDao = database.announcementDao(),
                preferencesName = prefsName
            )
            database.courseDao().getAllCoursesOnce().map { entity ->
                Course(
                    id = entity.id,
                    title = entity.title,
                    instructor = entity.instructor,
                    description = entity.description,
                    duration = entity.duration,
                    category = entity.category
                )
            }
        }

        var selectedCourse: Course? = null

        composeRule.setContent {
            LearnHubTheme {
                CourseCatalogueScreen(
                    courses = uiCourses,
                    enrolledCourseIds = emptySet(),
                    isLoading = false,
                    onCourseSelected = { selectedCourse = it },
                    onBack = {}
                )
            }
        }

        // All 3 category tabs are displayed with exact names and counts
        composeRule.onNodeWithText("PDM • 30").assertIsDisplayed()
        composeRule.onNodeWithText("AEC • 30").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("PRO • 5").performScrollTo().assertIsDisplayed()

        // Default tab is PDM
        composeRule.onNodeWithText("PDM • 30").performScrollTo().performClick()
        composeRule.onNodeWithText(CourseCatalogueCategory.PDM.description).assertIsDisplayed()
        composeRule.onNodeWithText("30 Courses").assertIsDisplayed()
        composeRule.onNodeWithText("AutoCAD Mechanical").assertIsDisplayed()

        // Switch to AEC tab
        composeRule.onNodeWithText("AEC • 30").performScrollTo().performClick()
        composeRule.onNodeWithText(CourseCatalogueCategory.AEC.description).assertIsDisplayed()
        composeRule.onNodeWithText("30 Courses").assertIsDisplayed()
        composeRule.onNodeWithText("Autodesk AutoCAD").assertIsDisplayed()

        // Switch to PRO tab
        composeRule.onNodeWithText("PRO • 5").performScrollTo().performClick()
        composeRule.onNodeWithText(CourseCatalogueCategory.PRO.description).assertIsDisplayed()
        composeRule.onNodeWithText("5 Courses").assertIsDisplayed()
        composeRule.onNodeWithText("Nav-Nirman").assertIsDisplayed()

        val expectedCodeYodha = CourseCatalogue.proCourses.first { it.title == "Code Yodha" }
        composeRule.onNodeWithText("Search courses in PRO...").performTextInput("Code Yodha")
        composeRule.onNodeWithText("1 Courses").assertIsDisplayed()
        composeRule.onNodeWithText(expectedCodeYodha.description).performClick()

        val clicked = selectedCourse
        assertNotNull(clicked)
        assertEquals(expectedCodeYodha.id, clicked!!.id)
        assertEquals(expectedCodeYodha.description, clicked.description)
        assertEquals("PRO", clicked.category)
    }

    @Test
    fun courseDetailsAndLearning_enrollAndProgressPreservedWithCatalogueUuids() {
        val navNirmanEntity = runBlocking {
            seedSampleDataIfNeeded(
                context = context,
                courseDao = database.courseDao(),
                announcementDao = database.announcementDao(),
                preferencesName = prefsName
            )
            database.courseDao().getAllCoursesOnce().first { it.title == "Nav-Nirman" }
        }
        val navNirmanCourse = Course(
            id = navNirmanEntity.id,
            title = navNirmanEntity.title,
            instructor = navNirmanEntity.instructor,
            description = navNirmanEntity.description,
            duration = navNirmanEntity.duration,
            category = navNirmanEntity.category
        )

        var enrolledState by mutableStateOf(false)
        var startedLearning by mutableStateOf(false)

        composeRule.setContent {
            LearnHubTheme {
                CourseDetailsScreen(
                    course = navNirmanCourse,
                    isEnrolled = enrolledState,
                    onEnroll = {
                        runBlocking {
                            database.enrollmentDao().insertEnrollment(
                                EnrollmentEntity(
                                    userEmail = "learner@roshani.edu",
                                    courseId = navNirmanCourse.id
                                )
                            )
                        }
                        enrolledState = true
                    },
                    onStartLearning = {
                        runBlocking {
                            database.lessonProgressDao().markLessonCompleted(
                                LessonProgressEntity(
                                    userEmail = "learner@roshani.edu",
                                    courseId = navNirmanCourse.id,
                                    lessonId = 1,
                                    lessonTitle = "Introduction to Nav-Nirman"
                                )
                            )
                        }
                        startedLearning = true
                    },
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithText("Nav-Nirman").assertIsDisplayed()
        composeRule.onNodeWithText("Professional Courses (PRO) • 8 Weeks").assertIsDisplayed()
        composeRule.onNodeWithText("ENROLL NOW").performClick()

        composeRule.runOnIdle {
            assertTrue(enrolledState)
        }
        composeRule.onNodeWithText("START LEARNING").assertIsDisplayed().performClick()

        composeRule.runOnIdle {
            assertTrue(startedLearning)
        }

        // Re-seed after enrollment + progress and confirm both persist with exact catalogue UUID
        runBlocking {
            seedSampleDataIfNeeded(
                context = context,
                courseDao = database.courseDao(),
                announcementDao = database.announcementDao(),
                preferencesName = prefsName
            )
            val enrolledIds = database.enrollmentDao().getEnrolledCourseIds("learner@roshani.edu").first()
            val completedLessons = database.lessonProgressDao()
                .getCompletedLessonIds("learner@roshani.edu", navNirmanCourse.id)
                .first()
            assertEquals(listOf(navNirmanCourse.id), enrolledIds)
            assertEquals(listOf(1), completedLessons)
        }
    }

    @Test
    fun courseManagementScreen_addAndEditCourseWithCatalogueCategoryChip() {
        val courses = runBlocking {
            seedSampleDataIfNeeded(
                context = context,
                courseDao = database.courseDao(),
                announcementDao = database.announcementDao(),
                preferencesName = prefsName
            )
            database.courseDao().getAllCoursesOnce()
        }

        var addedTuple: List<String>? = null
        var updatedTuple: List<String>? = null

        composeRule.setContent {
            LearnHubTheme {
                CourseManagementScreen(
                    courses = courses,
                    onAddCourse = { title, instructor, description, duration, category ->
                        addedTuple = listOf(title, instructor, description, duration, category)
                    },
                    onUpdateCourse = { id, title, instructor, description, duration, category ->
                        updatedTuple = listOf(id, title, instructor, description, duration, category)
                    },
                    onArchiveCourse = {},
                    onRestoreCourse = {},
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithText("65 of 65 courses").assertIsDisplayed()

        // Add a new course using the PRO category chip
        composeRule.onNodeWithText("+").performClick()
        composeRule.onNodeWithText("Course Title").performTextInput("Industrial Robotics")
        composeRule.onNodeWithText("Instructor").performTextInput("Roshani Technologies")
        composeRule.onNodeWithText("Description").performTextInput("Hands-on robotics programming.")
        composeRule.onNodeWithText("Duration").performTextInput("6 Weeks")
        composeRule.onNodeWithText("PRO").performClick()
        composeRule.onNodeWithText("Save").performClick()

        composeRule.runOnIdle {
            assertEquals(
                listOf(
                    "Industrial Robotics",
                    "Roshani Technologies",
                    "Hands-on robotics programming.",
                    "6 Weeks",
                    "PRO"
                ),
                addedTuple
            )
        }

        // Filter to a single course and verify Edit preserves its UUID
        composeRule.onNodeWithText("Search courses").performTextInput("Code Yodha")
        composeRule.onNodeWithText("1 of 65 courses").assertIsDisplayed()
        composeRule.onNodeWithText("Edit").performClick()
        composeRule.onNodeWithText("Save").performClick()

        val expectedCodeYodhaId = CourseCatalogue.proCourses.first { it.title == "Code Yodha" }.id
        composeRule.runOnIdle {
            val captured = updatedTuple
            assertNotNull(captured)
            assertEquals(expectedCodeYodhaId, captured!![0])
            assertEquals("Code Yodha", captured[1])
            assertEquals("PRO", captured[5])
        }
    }
}
