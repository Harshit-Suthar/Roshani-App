package com.example.learnhub

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.learnhub.admin.data.BatchCacheEntity
import com.example.learnhub.admin.data.FacultyCourseAssignmentCacheEntity
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.UserEntity
import com.example.learnhub.ui.theme.LearnHubTheme
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Phase4RoleAndDashboardUiTest {

    val composeRule = createComposeRule()

    private lateinit var database: LearnHubDatabase

    private val databaseRule = object : ExternalResource() {
        override fun before() {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            database = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java).build()
        }

        override fun after() {
            if (::database.isInitialized) {
                database.close()
            }
        }
    }

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(databaseRule).around(composeRule)

    private val adminEmail = "phase4_admin@learnhub.com"
    private val facultyEmail = "phase4_faculty@learnhub.com"
    private val instructorEmail = "phase4_instructor@learnhub.com"
    private val studentEmail = "phase4_student@learnhub.com"

    private val adminId = "phase4-admin-uuid"
    private val facultyId = "phase4-faculty-uuid"
    private val instructorId = "phase4-instructor-uuid"
    private val studentId = "phase4-student-uuid"

    @Before
    fun setUp() {
        runBlocking {
            val userDao = database.userDao()
            userDao.insertUser(UserEntity(name = "Phase4 Admin", email = adminEmail, role = "Admin", supabaseUserId = adminId))
            userDao.insertUser(UserEntity(name = "Phase4 Faculty", email = facultyEmail, role = "Faculty", supabaseUserId = facultyId))
            userDao.insertUser(UserEntity(name = "Phase4 Instructor", email = instructorEmail, role = "Instructor", supabaseUserId = instructorId))
            userDao.insertUser(UserEntity(name = "Phase4 Student", email = studentEmail, role = "Student", supabaseUserId = studentId))

            database.courseDao().insertCourse(
                CourseEntity(
                    id = "p4-course-1",
                    title = "Phase 4 Architecture",
                    instructor = "Phase4 Faculty",
                    description = "Admin & Faculty workflows",
                    duration = "6 Weeks",
                    category = "Engineering"
                )
            )

            database.phase4CacheDao().replaceFacultyAssignments(
                listOf(
                    FacultyCourseAssignmentCacheEntity(
                        id = "p4-assign-1",
                        facultyUserId = facultyId,
                        facultyName = "Phase4 Faculty",
                        facultyRole = "Faculty",
                        courseId = "p4-course-1",
                        courseTitle = "Phase 4 Architecture",
                        courseCategory = "Engineering",
                        assignmentRole = "PRIMARY",
                        isActive = true,
                        assignedAt = "2026-12-10T00:00:00Z"
                    )
                )
            )

            database.phase4CacheDao().replaceBatches(
                listOf(
                    BatchCacheEntity(
                        id = "p4-batch-1",
                        name = "Fall Cohort",
                        code = "P4-FALL",
                        courseId = "p4-course-1",
                        courseTitle = "Phase 4 Architecture",
                        academicTerm = "2026-2027",
                        status = "ACTIVE",
                        maxCapacity = 50,
                        studentCount = 10,
                        facultyCount = 1
                    )
                )
            )
        }
    }

    @Test
    fun admin_canOpenAdminConsoleAndSwitchModules() {
        composeRule.setContent {
            LearnHubTheme {
                LearnHubApp(
                    initialScreen = "dashboard",
                    initialUserEmail = adminEmail,
                    initialSupabaseUserId = adminId,
                    requestNotificationPermission = false,
                    databaseOverride = database,
                    syncCloudOnLaunch = false
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Admin Console").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("Admin Console")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Organization Overview").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("Admin Console").assertIsDisplayed()
        composeRule.onNodeWithText("Organization Overview").assertIsDisplayed()
        composeRule.onNodeWithText("7d").assertIsDisplayed()
        composeRule.onNodeWithText("30d").assertIsDisplayed()

        // Navigate to Users tab and verify self-protection message + filter chips
        composeRule.onNodeWithText("Users").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(adminEmail).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("All Status").assertIsDisplayed()
        composeRule.onNodeWithText("Your current Admin session — self-role change and self-suspension are blocked.")
            .assertIsDisplayed()

        // Navigate to Settings tab and verify Org Settings card
        composeRule.onNodeWithText("Settings").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Organization Settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Organization Settings").assertIsDisplayed()
    }

    @Test
    fun faculty_seesFacultyWorkspaceAndNotAdminConsole() {
        composeRule.setContent {
            LearnHubTheme {
                LearnHubApp(
                    initialScreen = "dashboard",
                    initialUserEmail = facultyEmail,
                    initialSupabaseUserId = facultyId,
                    requestNotificationPermission = false,
                    databaseOverride = database,
                    syncCloudOnLaunch = false
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Faculty Workspace").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("Admin Console").assertDoesNotExist()
        composeRule.onNodeWithText("Faculty Workspace")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("My Teaching Summary").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("My Teaching Summary").assertIsDisplayed()
        composeRule.onNodeWithText("Audit Logs").assertDoesNotExist()
        composeRule.onNodeWithText("Settings").assertDoesNotExist()

        composeRule.onNodeWithText("My Courses").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Phase 4 Architecture").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Phase 4 Architecture").assertIsDisplayed()
    }

    @Test
    fun instructor_canOpenFacultyWorkspaceRoute_andCannotOpenAdminWorkspace() {
        composeRule.setContent {
            LearnHubTheme {
                LearnHubApp(
                    initialScreen = "adminWorkspace",
                    initialUserEmail = instructorEmail,
                    initialSupabaseUserId = instructorId,
                    requestNotificationPermission = false,
                    databaseOverride = database,
                    syncCloudOnLaunch = false
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("My Dashboard").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Admin Console").assertDoesNotExist()
        composeRule.onNodeWithText("Faculty Workspace").assertIsDisplayed()
    }

    @Test
    fun student_failsClosedOnBothAdminAndFacultyRoutes() {
        composeRule.setContent {
            LearnHubTheme {
                LearnHubApp(
                    initialScreen = "facultyWorkspace",
                    initialUserEmail = studentEmail,
                    initialSupabaseUserId = studentId,
                    requestNotificationPermission = false,
                    databaseOverride = database,
                    syncCloudOnLaunch = false
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("My Dashboard").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Faculty Workspace").assertDoesNotExist()
        composeRule.onNodeWithText("Admin Console").assertDoesNotExist()
    }

    @Test
    fun missingProfile_failsClosedOnAdminWorkspaceRoute() {
        composeRule.setContent {
            LearnHubTheme {
                LearnHubApp(
                    initialScreen = "adminWorkspace",
                    initialUserEmail = "unknown@learnhub.com",
                    initialSupabaseUserId = "missing-phase4-uuid",
                    requestNotificationPermission = false,
                    databaseOverride = database,
                    syncCloudOnLaunch = false
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("My Dashboard").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Admin Console").assertDoesNotExist()
    }

    @Test
    fun bottomNavigationRibbon_remainsVisibleAcrossAllFourSections() {
        composeRule.setContent {
            LearnHubTheme {
                LearnHubApp(
                    initialScreen = "dashboard",
                    initialUserEmail = studentEmail,
                    initialSupabaseUserId = studentId,
                    requestNotificationPermission = false,
                    databaseOverride = database,
                    syncCloudOnLaunch = false
                )
            }
        }

        fun assertBottomRibbonVisible() {
            composeRule.onNodeWithText("Home").assertIsDisplayed()
            composeRule.onNodeWithText("Courses").assertIsDisplayed()
            composeRule.onNodeWithText("Learning").assertIsDisplayed()
            composeRule.onNodeWithText("Profile").assertIsDisplayed()
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("My Dashboard").fetchSemanticsNodes().isNotEmpty()
        }
        assertBottomRibbonVisible()
        composeRule.onNodeWithText("RECOMMENDED FOR YOU").assertDoesNotExist()
        composeRule.onNodeWithText("BROWSE COURSES").assertDoesNotExist()
        composeRule.onNodeWithText("My Profile").assertDoesNotExist()
        composeRule.onNodeWithText("Logout").assertDoesNotExist()

        // Switch to Courses tab
        composeRule.onNodeWithText("Courses").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Choose your subjects").fetchSemanticsNodes().isNotEmpty()
        }
        assertBottomRibbonVisible()

        // Switch to Learning tab
        composeRule.onNodeWithText("Learning").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("My Learning").fetchSemanticsNodes().isNotEmpty()
        }
        assertBottomRibbonVisible()

        // Switch to Profile tab and verify Logout lives here
        composeRule.onNodeWithText("Profile").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Manage your personal information").fetchSemanticsNodes().isNotEmpty()
        }
        assertBottomRibbonVisible()
        composeRule.onNodeWithText("Logout").performScrollTo().assertIsDisplayed()

        // Switch back to Home tab
        composeRule.onNodeWithText("Home").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("My Dashboard").fetchSemanticsNodes().isNotEmpty()
        }
        assertBottomRibbonVisible()
    }
}
