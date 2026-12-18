package com.example.learnhub

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.learnhub.data.UserEntity
import com.example.learnhub.ui.system.ForceUpdateScreen
import com.example.learnhub.ui.system.MaintenanceModeScreen
import com.example.learnhub.ui.theme.LearnHubTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhaseE2SystemAndConsentUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun loginScreen_rendersWelcomeHeader() {
        composeRule.setContent {
            LearnHubTheme {
                LoginScreen(
                    onLogin = { _, _ -> },
                    onRegister = {},
                    isLoading = false,
                    statusMessage = null
                )
            }
        }

        composeRule.onNodeWithText("ROSHANI TECHNOLOGIES").assertIsDisplayed()
        composeRule.onNode(hasClickAction().and(hasText("LOGIN"))).assertIsDisplayed()
    }

    @Test
    fun loginScreen_successfulLoginTriggersCallback() {
        var submittedEmail = ""
        var submittedPass = ""

        composeRule.setContent {
            LearnHubTheme {
                LoginScreen(
                    onLogin = { email, pass ->
                        submittedEmail = email
                        submittedPass = pass
                    },
                    onRegister = {},
                    isLoading = false,
                    statusMessage = null
                )
            }
        }

        composeRule.onNodeWithText("Email ID").performTextInput("student@learnhub.test")
        composeRule.onNodeWithText("Password").performTextInput("password123")
        composeRule.onNode(hasClickAction().and(hasText("LOGIN"))).performClick()

        assertEquals("student@learnhub.test", submittedEmail)
        assertEquals("password123", submittedPass)
    }

    @Test
    fun loginScreen_rendersStatusMessageOnFailure() {
        composeRule.setContent {
            LearnHubTheme {
                LoginScreen(
                    onLogin = { _, _ -> },
                    onRegister = {},
                    isLoading = false,
                    statusMessage = "Invalid credentials. Please try again."
                )
            }
        }

        composeRule.onNodeWithText("Invalid credentials. Please try again.").assertIsDisplayed()
    }

    @Test
    fun courseCatalogueScreen_rendersCourseListAndCards() {
        val testCourse = Course(
            id = "course-101",
            title = "Android Architecture Verification",
            instructor = "John Smith",
            description = "Learn Jetpack Compose Architecture",
            duration = "8 Weeks",
            category = "PDM"
        )

        composeRule.setContent {
            LearnHubTheme {
                CourseCatalogueScreen(
                    courses = listOf(testCourse),
                    enrolledCourseIds = emptySet(),
                    onCourseSelected = {},
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithText("Android Architecture Verification").assertIsDisplayed()
    }

    @Test
    fun maintenanceModeScreen_rendersSystemMaintenanceTitleAndMessage() {
        composeRule.setContent {
            LearnHubTheme {
                MaintenanceModeScreen(message = "LearnHub is undergoing scheduled maintenance.")
            }
        }

        composeRule.onNodeWithText("System Maintenance").assertIsDisplayed()
        composeRule.onNodeWithText("LearnHub is undergoing scheduled maintenance.").assertIsDisplayed()
    }

    @Test
    fun forceUpdateScreen_rendersAppUpdateRequiredAndButton() {
        composeRule.setContent {
            LearnHubTheme {
                ForceUpdateScreen(
                    message = "A required app update is available.",
                    onUpdateClick = {}
                )
            }
        }

        composeRule.onNodeWithText("App Update Required").assertIsDisplayed()
        composeRule.onNodeWithText("A required app update is available.").assertIsDisplayed()
        composeRule.onNodeWithText("Update Now").assertIsDisplayed()
    }

    @Test
    fun profileScreen_rendersPrivacyAndAnalyticsConsentSwitch() {
        val testUser = UserEntity(
            id = 1,
            email = "student@learnhub.test",
            name = "Test Student",
            role = "Student",
            supabaseUserId = "test-stu-1"
        )

        composeRule.setContent {
            LearnHubTheme {
                ProfileScreen(
                    user = testUser,
                    onSave = { _, _, _ -> },
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithText("Privacy & Analytics Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Share Anonymous Usage Analytics").assertIsDisplayed()
    }
}
