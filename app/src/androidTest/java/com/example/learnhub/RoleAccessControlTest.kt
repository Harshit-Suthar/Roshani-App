package com.example.learnhub

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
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

    private lateinit var database: LearnHubDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = LearnHubDatabase.getDatabase(context)
        cleanupTestUsers()

        runBlocking {
            val userDao = database.userDao()
            userDao.insertUser(
                UserEntity(
                    name = "Test Student",
                    email = studentEmail,
                    role = "Student"
                )
            )
            userDao.insertUser(
                UserEntity(
                    name = "Test Instructor",
                    email = instructorEmail,
                    role = "Instructor"
                )
            )
            userDao.insertUser(
                UserEntity(
                    name = "Test Admin",
                    email = adminEmail,
                    role = "Admin"
                )
            )
        }
    }

    @After
    fun tearDown() {
        cleanupTestUsers()
    }

    private fun cleanupTestUsers() {
        database.openHelper.writableDatabase.execSQL(
            "DELETE FROM users WHERE email IN (?, ?, ?)",
            arrayOf(studentEmail, instructorEmail, adminEmail)
        )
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
                LearnHubApp(requestNotificationPermission = false)
            }
        }

        composeRule.onNodeWithText("Email ID").performTextInput(adminEmail)
        composeRule.onNodeWithText("Password").performTextInput("pass123")
        composeRule.onNode(hasText("LOGIN") and hasClickAction()).performClick()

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
                LearnHubApp(requestNotificationPermission = false)
            }
        }

        composeRule.onNodeWithText("Email ID").performTextInput(adminEmail)
        composeRule.onNodeWithText("Password").performTextInput("pass123")
        composeRule.onNode(hasText("LOGIN") and hasClickAction()).performClick()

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
                    requestNotificationPermission = false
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
                    requestNotificationPermission = false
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
                    requestNotificationPermission = false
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
                    requestNotificationPermission = false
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
