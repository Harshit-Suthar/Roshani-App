package com.example.learnhub

import org.junit.Assert.assertEquals
import org.junit.Test

class RoleAndAuthMappingTest {

    @Test
    fun normalizeEmail_trimsAndLowercases() {
        assertEquals("student@roshani.edu", normalizeEmail("  Student@Roshani.EDU \n"))
        assertEquals("", normalizeEmail("   "))
    }

    @Test
    fun normalizeUserRole_mapsKnownRolesAndFailsClosedOnInvalidInput() {
        assertEquals("Student", normalizeUserRole("Student"))
        assertEquals("Student", normalizeUserRole("  student "))
        assertEquals("Instructor", normalizeUserRole("Instructor"))
        assertEquals("Instructor", normalizeUserRole(" INSTRUCTOR "))
        assertEquals("Faculty", normalizeUserRole("Faculty"))
        assertEquals("Faculty", normalizeUserRole("  fAcUlTy "))
        assertEquals("Admin", normalizeUserRole("Admin"))
        assertEquals("Admin", normalizeUserRole("admin"))

        // Blank or unrecognized roles must fail closed to Student
        assertEquals("Student", normalizeUserRole(null))
        assertEquals("Student", normalizeUserRole(""))
        assertEquals("Student", normalizeUserRole("   "))
        assertEquals("Student", normalizeUserRole("SuperAdmin"))
        assertEquals("Student", normalizeUserRole("service_role"))
    }

    @Test
    fun formatAuthErrorMessage_mapsCommonSupabaseErrorsSafely() {
        assertEquals(
            "Login failed: Invalid email or password.",
            formatAuthErrorMessage(
                prefix = "Login failed",
                error = IllegalStateException("invalid_credentials"),
                fallback = "Fallback"
            )
        )
        assertEquals(
            "Login failed: Please verify your email address before logging in.",
            formatAuthErrorMessage(
                prefix = "Login failed",
                error = IllegalStateException("email_not_confirmed"),
                fallback = "Fallback"
            )
        )
        assertEquals(
            "Registration failed: An account with this email already exists.",
            formatAuthErrorMessage(
                prefix = "Registration failed",
                error = IllegalStateException("user_already_exists"),
                fallback = "Fallback"
            )
        )
        assertEquals(
            "Login failed: Please check your credentials.",
            formatAuthErrorMessage(
                prefix = "Login failed",
                error = RuntimeException(""),
                fallback = "Please check your credentials."
            )
        )
    }

    @Test
    fun calculateQuizResult_handlesMixedAndEmptyAnswers() {
        val questions = listOf(
            QuizQuestion(1, "Q1", listOf("A", "B"), 0, "Exp 1"),
            QuizQuestion(2, "Q2", listOf("A", "B"), 1, "Exp 2"),
            QuizQuestion(3, "Q3", listOf("A", "B"), 0, "Exp 3")
        )
        val result = calculateQuizResult(questions, mapOf(1 to 0, 2 to 0))
        assertEquals(3, result.totalQuestions)
        assertEquals(1, result.correctAnswers)
        assertEquals(1, result.incorrectAnswers)
        assertEquals(1, result.unanswered)
        assertEquals(33.333f, result.percentage, 0.01f)

        val emptyResult = calculateQuizResult(emptyList(), emptyMap())
        assertEquals(0, emptyResult.totalQuestions)
        assertEquals(0f, emptyResult.percentage, 0.0001f)
    }
}
