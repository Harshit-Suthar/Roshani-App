package com.example.learnhub

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.UserEntity
import com.example.learnhub.ui.theme.LearnHubTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoleAccessControlTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val studentEmail = "role_test_student@learnhub.com"
    private val instructorEmail = "role_test_instructor@learnhub.com"
    private val adminEmail = "role_test_admin@learnhub.com"

    private val studentSupabaseId = "role-test-student-uuid"
    private val instructorSupabaseId = "role-test-instructor-uuid"
    private val adminSupabaseId = "role-test-admin-uuid"

    private lateinit var database: LearnHubDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = Room.inMemoryDatabaseBuilder(
            context,
            LearnHubDatabase::class.java
        ).build()

        runBlocking {
            val userDao = database.userDao()
            userDao.insertUser(
                UserEntity(
                    name = "Test Student",
                    email = studentEmail,
                    role = "Student",
                    supabaseUserId = studentSupabaseId
                )
            )
            userDao.insertUser(
                UserEntity(
                    name = "Test Instructor",
                    email = instructorEmail,
                    role = "Instructor",
                    supabaseUserId = instructorSupabaseId
                )
            )
            userDao.insertUser(
                UserEntity(
                    name = "Test Admin",
                    email = adminEmail,
                    role = "Admin",
                    supabaseUserId = adminSupabaseId
                )
            )
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun student_doesNotSeeManageUsers() {
        composeRule.setContent {
            LearnHubTheme {
                DashboardScreen(userRole = "Student")
            }
        }

        composeRule.onNodeWithText("My Dashboard").assertIsDisplayed()
        composeRule.onNodeWithText("Create Announcement").assertIsDisplayed()
        composeRule.onNodeWithText("Manage Users").assertDoesNotExist()
        composeRule.onNodeWithText("Manage Courses").assertDoesNotExist()
    }

    @Test
    fun instructor_doesNotSeeManageUsers() {
        composeRule.setContent {
            LearnHubTheme {
                DashboardScreen(userRole = "Instructor")
            }
        }

        composeRule.onNodeWithText("My Dashboard").assertIsDisplayed()
        composeRule.onNodeWithText("Create Announcement").assertIsDisplayed()
        composeRule.onNodeWithText("Manage Users").assertDoesNotExist()
        composeRule.onNodeWithText("Manage Courses").assertDoesNotExist()
    }

    @Test
    fun admin_canAccessUserManagementScreen() {
        composeRule.setContent {
            LearnHubTheme {
                LearnHubApp(
                    initialScreen = "dashboard",
                    initialUserEmail = adminEmail,
                    initialSupabaseUserId = adminSupabaseId,
                    requestNotificationPermission = false,
                    databaseOverride = database,
                    syncCloudOnLaunch = false
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Manage Users")
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("Manage Users")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("User Management")
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("User Management").assertIsDisplayed()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(adminEmail))
        composeRule.onNodeWithText(adminEmail).assertIsDisplayed()
    }

    @Test
    fun admin_canAccessCourseManagementScreen() {
        composeRule.setContent {
            LearnHubTheme {
                LearnHubApp(
                    initialScreen = "dashboard",
                    initialUserEmail = adminEmail,
                    initialSupabaseUserId = adminSupabaseId,
                    requestNotificationPermission = false,
                    databaseOverride = database,
                    syncCloudOnLaunch = false
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Manage Courses")
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("Manage Courses")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Course Management")
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("Course Management").assertIsDisplayed()
    }

    @Test
    fun student_cannotAccessUserManagement_viaNavigationRoute() {
        composeRule.setContent {
            LearnHubTheme {
                LearnHubApp(
                    initialScreen = "userManagement",
                    initialUserEmail = studentEmail,
                    initialSupabaseUserId = studentSupabaseId,
                    requestNotificationPermission = false,
                    databaseOverride = database,
                    syncCloudOnLaunch = false
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("My Dashboard")
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("My Dashboard").assertIsDisplayed()
        composeRule.onNodeWithText("User Management").assertDoesNotExist()
        composeRule.onNodeWithText("Manage Users").assertDoesNotExist()
    }

    @Test
    fun instructor_cannotAccessUserManagement_viaNavigationRoute() {
        composeRule.setContent {
            LearnHubTheme {
                LearnHubApp(
                    initialScreen = "userManagement",
                    initialUserEmail = instructorEmail,
                    initialSupabaseUserId = instructorSupabaseId,
                    requestNotificationPermission = false,
                    databaseOverride = database,
                    syncCloudOnLaunch = false
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("My Dashboard")
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("My Dashboard").assertIsDisplayed()
        composeRule.onNodeWithText("User Management").assertDoesNotExist()
        composeRule.onNodeWithText("Manage Users").assertDoesNotExist()
    }

    @Test
    fun student_cannotAccessCourseManagement_viaNavigationRoute() {
        composeRule.setContent {
            LearnHubTheme {
                LearnHubApp(
                    initialScreen = "courseManagement",
                    initialUserEmail = studentEmail,
                    initialSupabaseUserId = studentSupabaseId,
                    requestNotificationPermission = false,
                    databaseOverride = database,
                    syncCloudOnLaunch = false
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("My Dashboard")
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("My Dashboard").assertIsDisplayed()
        composeRule.onNodeWithText("Course Management").assertDoesNotExist()
        composeRule.onNodeWithText("Manage Courses").assertDoesNotExist()
    }

    @Test
    fun instructor_cannotAccessCourseManagement_viaNavigationRoute() {
        composeRule.setContent {
            LearnHubTheme {
                LearnHubApp(
                    initialScreen = "courseManagement",
                    initialUserEmail = instructorEmail,
                    initialSupabaseUserId = instructorSupabaseId,
                    requestNotificationPermission = false,
                    databaseOverride = database,
                    syncCloudOnLaunch = false
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("My Dashboard")
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("My Dashboard").assertIsDisplayed()
        composeRule.onNodeWithText("Course Management").assertDoesNotExist()
        composeRule.onNodeWithText("Manage Courses").assertDoesNotExist()
    }
}
