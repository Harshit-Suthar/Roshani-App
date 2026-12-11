package com.example.learnhub.auth

class UnauthorizedRoleChangeException(message: String) : SecurityException(message)

object AuthRoles {
    const val STUDENT = "Student"
    const val INSTRUCTOR = "Instructor"
    const val FACULTY = "Faculty"
    const val ADMIN = "Admin"

    val VALID_ROLES: Set<String> = setOf(STUDENT, INSTRUCTOR, FACULTY, ADMIN)

    val ASSIGNABLE_ROLES: List<String> = listOf(STUDENT, INSTRUCTOR, FACULTY, ADMIN)

    fun isValidRole(role: String?): Boolean {
        return role?.trim() in VALID_ROLES
    }

    fun isAdmin(role: String?): Boolean {
        return role?.trim() == ADMIN
    }

    fun isFacultyOrInstructor(role: String?): Boolean {
        val trimmed = role?.trim()
        return trimmed == INSTRUCTOR || trimmed == FACULTY
    }

    fun isStudent(role: String?): Boolean {
        return role?.trim() == STUDENT
    }

    fun normalizeRole(role: String?): String {
        val trimmed = role?.trim().orEmpty()
        return if (trimmed in VALID_ROLES) trimmed else STUDENT
    }

    fun canManageUsers(actorRole: String?): Boolean = isAdmin(actorRole)

    fun canManageCourses(actorRole: String?): Boolean = isAdmin(actorRole)

    fun canReconcileLegacy(actorRole: String?): Boolean = isAdmin(actorRole)

    fun requireRoleChangeAuthorized(
        actorRole: String?,
        newRole: String
    ) {
        if (!isAdmin(actorRole)) {
            throw UnauthorizedRoleChangeException(
                "Unauthorized role modification: '${actorRole ?: "Unknown"}' cannot change user roles."
            )
        }
        if (!isValidRole(newRole)) {
            throw IllegalArgumentException(
                "Invalid role '$newRole'. Supported roles: ${VALID_ROLES.joinToString(", ")}"
            )
        }
    }
}
