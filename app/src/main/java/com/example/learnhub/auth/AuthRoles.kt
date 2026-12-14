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
        return role?.trim()?.lowercase() in setOf("student", "instructor", "faculty", "admin")
    }

    fun isAdmin(role: String?): Boolean {
        return role?.trim()?.equals(ADMIN, ignoreCase = true) == true
    }

    fun isFacultyOrInstructor(role: String?): Boolean {
        return role?.trim()?.lowercase() in setOf("instructor", "faculty")
    }

    fun isStudent(role: String?): Boolean {
        return role?.trim()?.equals(STUDENT, ignoreCase = true) == true
    }

    fun normalizeRole(role: String?): String {
        return when (role?.trim()?.lowercase()) {
            "admin" -> ADMIN
            "faculty" -> FACULTY
            "instructor" -> INSTRUCTOR
            "student" -> STUDENT
            else -> STUDENT
        }
    }

    fun canManageUsers(actorRole: String?): Boolean = isAdmin(actorRole)

    fun canManageCourses(actorRole: String?): Boolean = isAdmin(actorRole)

    fun isStaff(actorRole: String?): Boolean = isAdmin(actorRole) || isFacultyOrInstructor(actorRole)

    fun canCreateCourses(actorRole: String?): Boolean = isStaff(actorRole)

    fun canCreateGlobalAnnouncements(actorRole: String?): Boolean = isAdmin(actorRole)

    fun canReconcileLegacy(actorRole: String?): Boolean = isAdmin(actorRole)

    fun canAccessAdminConsole(actorRole: String?): Boolean = isAdmin(actorRole)

    fun canAccessFacultyWorkspace(actorRole: String?): Boolean = isFacultyOrInstructor(actorRole)

    fun canManageFacultyAssignments(actorRole: String?): Boolean = isAdmin(actorRole)

    fun canManageBatches(actorRole: String?): Boolean = isAdmin(actorRole)

    fun canViewBatches(actorRole: String?): Boolean = isAdmin(actorRole) || isFacultyOrInstructor(actorRole)

    fun canViewStudentsOversight(actorRole: String?): Boolean = isAdmin(actorRole) || isFacultyOrInstructor(actorRole)

    fun canManageAnnouncements(actorRole: String?, isGlobal: Boolean): Boolean {
        return if (isGlobal) {
            isAdmin(actorRole)
        } else {
            isAdmin(actorRole) || isFacultyOrInstructor(actorRole)
        }
    }

    fun canViewReports(actorRole: String?): Boolean = isAdmin(actorRole) || isFacultyOrInstructor(actorRole)

    fun canViewAuditLogs(actorRole: String?): Boolean = isAdmin(actorRole)

    fun canManageSettings(actorRole: String?): Boolean = isAdmin(actorRole)

    fun canCreateTargetedAlert(actorRole: String?): Boolean = isAdmin(actorRole)

    fun canSuspendUsers(actorRole: String?): Boolean = isAdmin(actorRole)

    fun requireRoleChangeAuthorized(
        actorRole: String?,
        newRole: String,
        actorUserId: String? = null,
        targetUserId: String? = null
    ) {
        if (!isAdmin(actorRole)) {
            throw UnauthorizedRoleChangeException(
                "Unauthorized role modification: '${actorRole ?: "Unknown"}' cannot change user roles."
            )
        }
        val normalizedActorId = actorUserId?.trim().orEmpty()
        val normalizedTargetId = targetUserId?.trim().orEmpty()
        if (normalizedActorId.isNotEmpty() &&
            normalizedTargetId.isNotEmpty() &&
            normalizedActorId.equals(normalizedTargetId, ignoreCase = true)
        ) {
            throw UnauthorizedRoleChangeException(
                "Self role modification is forbidden: administrators cannot change their own role."
            )
        }
        if (!isValidRole(newRole)) {
            throw IllegalArgumentException(
                "Invalid role '$newRole'. Supported roles: ${VALID_ROLES.joinToString(", ")}"
            )
        }
    }
}
