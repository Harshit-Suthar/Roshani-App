package com.example.learnhub

import com.example.learnhub.admin.data.AdminManagementRepository
import com.example.learnhub.admin.data.ManagedUserDto
import com.example.learnhub.admin.data.ManagementOperationResult
import com.example.learnhub.auth.AuthRoles
import com.example.learnhub.auth.UnauthorizedRoleChangeException
import com.example.learnhub.data.UserEntity
import com.example.learnhub.phase3contract.DeferredPhase3AssignmentOversightAdapter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Phase4RbacAndSecurityTest {

    private fun createRepo(
        token: String? = "valid-access-token",
        gateway: FakePhase4AdminGateway = FakePhase4AdminGateway(),
        userDao: FakePhase4UserDao = FakePhase4UserDao(),
        courseDao: FakePhase4CourseDao = FakePhase4CourseDao(),
        cacheDao: FakePhase4CacheDao = FakePhase4CacheDao(),
        announcementDao: FakePhase4AnnouncementDao = FakePhase4AnnouncementDao(),
        actorId: String = "admin-uuid"
    ): AdminManagementRepository {
        return AdminManagementRepository(
            gateway = gateway,
            cacheDao = cacheDao,
            userDao = userDao,
            courseDao = courseDao,
            announcementDao = announcementDao,
            courseOversight = FakeCourseOversightDataSource(courseDao),
            assignmentOversight = DeferredPhase3AssignmentOversightAdapter(),
            authRepository = buildPhase4TestAuthRepository(userDao = userDao, actorId = actorId),
            accessTokenProvider = { token }
        )
    }

    @Test
    fun authRoles_permissionMatrix_enforcesStrictSeparation() {
        assertTrue(AuthRoles.canAccessAdminConsole("Admin"))
        assertFalse(AuthRoles.canAccessAdminConsole("Faculty"))
        assertFalse(AuthRoles.canAccessAdminConsole("Instructor"))
        assertFalse(AuthRoles.canAccessAdminConsole("Student"))
        assertFalse(AuthRoles.canAccessAdminConsole(null))

        assertTrue(AuthRoles.canAccessFacultyWorkspace("Faculty"))
        assertTrue(AuthRoles.canAccessFacultyWorkspace("Instructor"))
        assertFalse(AuthRoles.canAccessFacultyWorkspace("Student"))
        assertFalse(AuthRoles.canAccessFacultyWorkspace("SuperAdmin"))

        assertTrue(AuthRoles.canManageAnnouncements("Admin", isGlobal = true))
        assertFalse(AuthRoles.canManageAnnouncements("Faculty", isGlobal = true))
        assertFalse(AuthRoles.canManageAnnouncements("Instructor", isGlobal = true))
        assertTrue(AuthRoles.canManageAnnouncements("Faculty", isGlobal = false))
        assertFalse(AuthRoles.canManageAnnouncements("Student", isGlobal = false))

        assertTrue(AuthRoles.canViewAuditLogs("Admin"))
        assertFalse(AuthRoles.canViewAuditLogs("Faculty"))
        assertTrue(AuthRoles.canManageSettings("Admin"))
        assertFalse(AuthRoles.canManageSettings("Faculty"))
        assertTrue(AuthRoles.canManageBatches("Admin"))
        assertFalse(AuthRoles.canManageBatches("Faculty"))
        assertTrue(AuthRoles.canViewBatches("Faculty"))
        assertFalse(AuthRoles.canViewBatches("Student"))
    }

    @Test
    fun selfRoleChange_isBlockedInAuthRolesAndRepository() = runBlocking {
        try {
            AuthRoles.requireRoleChangeAuthorized(
                actorRole = "Admin",
                newRole = "Student",
                actorUserId = "ADMIN-UUID",
                targetUserId = " admin-uuid "
            )
            fail("Expected UnauthorizedRoleChangeException for self role change")
        } catch (expected: UnauthorizedRoleChangeException) {
            assertTrue(expected.message!!.contains("cannot change their own role"))
        }

        val gateway = FakePhase4AdminGateway()
        val repo = createRepo(gateway = gateway, actorId = "admin-uuid")
        val selfDto = ManagedUserDto(
            id = "admin-uuid",
            fullName = "Admin User",
            email = "admin@roshani.edu",
            role = "Admin"
        )
        val res = repo.updateUserRole(
            actorRole = "Admin",
            actorUserId = "admin-uuid",
            targetUser = selfDto,
            newRole = "Student"
        )
        assertTrue(res is ManagementOperationResult.Failure)
        assertTrue((res as ManagementOperationResult.Failure).isPermissionDenied)
    }

    @Test
    fun selfSuspension_isBlockedAndReasonRequiredForOtherUsers() = runBlocking {
        val gateway = FakePhase4AdminGateway()
        val repo = createRepo(gateway = gateway)

        val selfSuspend = repo.setUserAccountStatus(
            actorRole = "Admin",
            actorUserId = "admin-uuid",
            targetUserId = "admin-uuid",
            accountStatus = "SUSPENDED",
            reason = "Self test"
        )
        assertTrue(selfSuspend is ManagementOperationResult.Failure)
        assertTrue((selfSuspend as ManagementOperationResult.Failure).isPermissionDenied)
        assertTrue(gateway.calledActions.isEmpty())

        val missingReason = repo.setUserAccountStatus(
            actorRole = "Admin",
            actorUserId = "admin-uuid",
            targetUserId = "student-1-uuid",
            accountStatus = "SUSPENDED",
            reason = "no"
        )
        assertTrue(missingReason is ManagementOperationResult.Failure)
        assertFalse((missingReason as ManagementOperationResult.Failure).isPermissionDenied)
        assertTrue(gateway.calledActions.isEmpty())
    }

    @Test
    fun facultyAndStudents_cannotInvokeAdminOnlyOperations() = runBlocking {
        val gateway = FakePhase4AdminGateway()
        val repo = createRepo(gateway = gateway)

        for (nonAdmin in listOf("Faculty", "Instructor", "Student", "Unknown", null)) {
            assertTrue((repo.loadUsers(nonAdmin) as ManagementOperationResult.Failure).isPermissionDenied)
            assertTrue((repo.updateUserProfile(nonAdmin, "student-1-uuid", "Name", "", "") as ManagementOperationResult.Failure).isPermissionDenied)
            assertTrue((repo.setUserAccountStatus(nonAdmin, "actor", "student-1-uuid", "SUSPENDED", "reason") as ManagementOperationResult.Failure).isPermissionDenied)
            assertTrue((repo.assignFacultyToCourse(nonAdmin, "faculty-1-uuid", "course-1", "PRIMARY") as ManagementOperationResult.Failure).isPermissionDenied)
            assertTrue((repo.saveBatch(nonAdmin, null, "Batch", "B1", "course-1", "2026", "ACTIVE", 50) as ManagementOperationResult.Failure).isPermissionDenied)
            assertTrue((repo.saveAnnouncement(nonAdmin, null, "Global", "Msg", null, null, "GLOBAL", null, true) as ManagementOperationResult.Failure).isPermissionDenied)
            assertTrue((repo.loadAuditLogs(nonAdmin) as ManagementOperationResult.Failure).isPermissionDenied)
            assertTrue((repo.createAlert(nonAdmin, "Alert", "Body", "SYSTEM", "WARN", "Student", null, null) as ManagementOperationResult.Failure).isPermissionDenied)
            assertTrue((repo.loadSettings(nonAdmin) as ManagementOperationResult.Failure).isPermissionDenied)
            assertTrue((repo.saveSettings(nonAdmin, "Org", "2026-2027", "OPEN", true, false, 40, false) as ManagementOperationResult.Failure).isPermissionDenied)
            assertTrue((repo.saveCategory(nonAdmin, "AI", "Desc", true, 1) as ManagementOperationResult.Failure).isPermissionDenied)
        }

        // Student also cannot access Faculty-scoped reads
        assertTrue((repo.loadFaculty("Student", "student-1-uuid") as ManagementOperationResult.Failure).isPermissionDenied)
        assertTrue((repo.loadStudentsOversight("Student") as ManagementOperationResult.Failure).isPermissionDenied)
        assertTrue((repo.loadBatches("Student", "student-1-uuid") as ManagementOperationResult.Failure).isPermissionDenied)
        assertTrue((repo.loadReports("Student") as ManagementOperationResult.Failure).isPermissionDenied)

        assertTrue(gateway.calledActions.isEmpty())
    }

    @Test
    fun offlineMutationsFailClosed_whileReadEndpointsServeLocalCache() = runBlocking {
        val userDao = FakePhase4UserDao()
        userDao.insertUserInternal(
            UserEntity(
                name = "Cached Student",
                email = "cached@roshani.edu",
                role = "Student",
                supabaseUserId = "cached-student-uuid",
                accountStatus = "ACTIVE"
            )
        )
        val gateway = FakePhase4AdminGateway().apply { offlineMode = true }
        val repo = createRepo(token = "token", gateway = gateway, userDao = userDao)

        // Read falls back cleanly to local cache
        val usersRes = repo.loadUsers("Admin")
        assertTrue(usersRes is ManagementOperationResult.Success)
        val paged = (usersRes as ManagementOperationResult.Success).data
        assertTrue(paged.isFromCache)
        assertEquals(1, paged.items.size)

        // Privileged mutations fail closed offline and do NOT mutate Room user state
        val suspendRes = repo.setUserAccountStatus("Admin", "admin-uuid", "cached-student-uuid", "SUSPENDED", "Valid reason")
        assertTrue(suspendRes is ManagementOperationResult.Failure)
        assertEquals("ACTIVE", userDao.getUserBySupabaseIdOnce("cached-student-uuid")?.accountStatus)

        val saveBatchRes = repo.saveBatch("Admin", null, "B", "B1", "c1", "2026", "ACTIVE", 30)
        assertTrue(saveBatchRes is ManagementOperationResult.Failure)

        val saveSettingsRes = repo.saveSettings("Admin", "Roshani", "2026-2027", "OPEN", true, true, 50, false)
        assertTrue(saveSettingsRes is ManagementOperationResult.Failure)
    }
}
