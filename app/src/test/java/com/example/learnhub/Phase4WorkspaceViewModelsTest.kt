package com.example.learnhub

import com.example.learnhub.admin.data.AdminManagementRepository
import com.example.learnhub.admin.ui.AdminSection
import com.example.learnhub.admin.ui.AdminWorkspaceViewModel
import com.example.learnhub.auth.AuthRoles
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.UserEntity
import com.example.learnhub.faculty.ui.FacultySection
import com.example.learnhub.faculty.ui.FacultyWorkspaceViewModel
import com.example.learnhub.phase3contract.DeferredPhase3AssignmentOversightAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase4WorkspaceViewModelsTest {

    private fun setupEnvironment(): Triple<FakePhase4AdminGateway, AdminManagementRepository, FakePhase4UserDao> {
        val gateway = FakePhase4AdminGateway()
        val userDao = FakePhase4UserDao()
        val courseDao = FakePhase4CourseDao()
        val cacheDao = FakePhase4CacheDao()
        val announcementDao = FakePhase4AnnouncementDao()

        runBlocking {
            userDao.insertUserInternal(
                UserEntity(name = "Admin User", email = "admin@roshani.edu", role = AuthRoles.ADMIN, supabaseUserId = "admin-uuid")
            )
            userDao.insertUserInternal(
                UserEntity(name = "Prof. Meera", email = "meera@roshani.edu", role = AuthRoles.FACULTY, supabaseUserId = "faculty-1-uuid")
            )
            userDao.insertUserInternal(
                UserEntity(name = "Riya Sharma", email = "riya@roshani.edu", role = AuthRoles.STUDENT, supabaseUserId = "student-1-uuid")
            )
            courseDao.insertCourse(
                CourseEntity(
                    id = "course-1",
                    title = "Kotlin Fundamentals",
                    instructor = "Prof. Meera",
                    description = "Learn Kotlin",
                    duration = "6 Weeks",
                    category = "Programming"
                )
            )
        }

        val repo = AdminManagementRepository(
            gateway = gateway,
            cacheDao = cacheDao,
            userDao = userDao,
            courseDao = courseDao,
            announcementDao = announcementDao,
            courseOversight = FakeCourseOversightDataSource(courseDao),
            assignmentOversight = DeferredPhase3AssignmentOversightAdapter(),
            authRepository = buildPhase4TestAuthRepository(userDao = userDao, actorId = "admin-uuid"),
            accessTokenProvider = { "test-token" }
        )
        return Triple(gateway, repo, userDao)
    }

    @Test
    fun adminViewModel_loadsDashboardAndAllElevenModulesCleanly() = runBlocking {
        val (gateway, repo, userDao) = setupEnvironment()
        val vm = AdminWorkspaceViewModel(repo, Dispatchers.Unconfined)
        vm.configureActor(AuthRoles.ADMIN, "admin-uuid", "admin@roshani.edu")

        // Module A: Dashboard
        assertEquals(25, vm.uiState.value.dashboardMetrics.totalUsers)
        assertEquals(67.5, vm.uiState.value.dashboardMetrics.averageProgressPercent, 0.01)
        vm.setDateRangeDays(7)
        assertEquals(7, vm.uiState.value.dateRangeDays)

        // Module B: Users search, filter, details, profile edit, suspend, self-block
        vm.selectSection(AdminSection.USERS)
        assertEquals(4, vm.uiState.value.users.items.size)
        vm.updateUserFilters(roleFilter = AuthRoles.STUDENT, statusFilter = "SUSPENDED")
        assertEquals(1, vm.uiState.value.users.items.size)
        assertEquals("student-2-uuid", vm.uiState.value.users.items.first().id)

        vm.openUserDetails("student-1-uuid")
        assertEquals("Riya Sharma", vm.uiState.value.selectedUserDetails?.user?.fullName)
        vm.dismissUserDetails()
        assertNull(vm.uiState.value.selectedUserDetails)

        vm.updateUserProfile("student-1-uuid", "Riya S.", "+919999999999", "Updated Bio")
        assertEquals("Riya S.", userDao.getUserBySupabaseIdOnce("student-1-uuid")?.name)

        vm.setUserAccountStatus("student-1-uuid", "SUSPENDED", "Academic hold")
        assertEquals("SUSPENDED", userDao.getUserBySupabaseIdOnce("student-1-uuid")?.accountStatus)

        // Module C: Faculty course assignment (separate from role)
        vm.selectSection(AdminSection.FACULTY)
        assertEquals(1, vm.uiState.value.facultyList.size)
        vm.assignFacultyToCourse("faculty-1-uuid", "course-2", "CO_INSTRUCTOR")
        assertEquals(2, vm.uiState.value.facultyList.first().assignedCourses.size)
        vm.unassignFacultyFromCourse("faculty-1-uuid", "course-2")
        assertEquals(1, vm.uiState.value.facultyList.first().assignedCourses.size)

        // Module D: Student oversight + Phase 3 assignment deferred placeholder
        vm.selectSection(AdminSection.STUDENTS)
        assertEquals(2, vm.uiState.value.students.items.size)
        val snap = vm.uiState.value.assignmentSnapshot
        assertNotNull(snap)
        assertFalse(snap!!.isPhase3ModuleConnected)

        // Module E: Courses
        vm.selectSection(AdminSection.COURSES)
        vm.createCourse("Compose Mastery", "Prof. Meera", "UI toolkit", "4 Weeks", "Android")
        assertEquals(2, vm.uiState.value.courses.size)

        // Module F: Batches
        vm.selectSection(AdminSection.BATCHES)
        vm.saveBatch(null, "Android Spring", "AND-2026", "course-1", "2026-2027", "ACTIVE", 45)
        assertEquals(2, vm.uiState.value.batches.size)
        vm.assignBatchMember("batch-1", "student-1-uuid", "STUDENT")
        vm.removeBatchMember("batch-1", "student-1-uuid")

        // Module G: Announcements
        vm.selectSection(AdminSection.ANNOUNCEMENTS)
        vm.saveAnnouncement(null, "Exam Notice", "Midterms next week", null, null, "GLOBAL", null, true)
        assertEquals(3, vm.uiState.value.announcements.size)
        vm.deleteAnnouncement("ann-1")
        assertEquals(2, vm.uiState.value.announcements.size)

        // Module H: Reports
        vm.selectSection(AdminSection.REPORTS)
        assertEquals(1, vm.uiState.value.reports?.courseReports?.size)
        assertTrue(vm.uiState.value.reports?.definitions?.containsKey("completionRatePercent") == true)

        // Module I: Audit Logs
        vm.selectSection(AdminSection.AUDIT_LOGS)
        assertEquals(1, vm.uiState.value.auditLogs.items.size)

        // Module J: Alerts
        vm.selectSection(AdminSection.ALERTS)
        assertEquals(1, vm.uiState.value.alerts.size)
        vm.markAlertRead("alert-1")
        assertTrue(vm.uiState.value.alerts.first().isRead)
        vm.createAlert("Urgent", "Check batch capacity", "CAPACITY", "WARN", AuthRoles.FACULTY, "course-1", null)
        assertEquals(2, vm.uiState.value.alerts.size)

        // Module K: Settings & Categories
        vm.selectSection(AdminSection.SETTINGS)
        vm.saveSettings("Roshani Academy", "2026-2027", "APPROVAL_REQUIRED", true, false, 0, false)
        assertNotNull(vm.uiState.value.errorMessage) // invalid maxBatchSize = 0 rejected
        vm.saveSettings("Roshani Academy", "2026-2027", "APPROVAL_REQUIRED", true, false, 80, false)
        assertEquals(80, gateway.settings.defaultMaxBatchSize)
        vm.saveCategory("Cloud", "Backend systems", true, 2)
        assertEquals(2, vm.uiState.value.categories.size)
    }

    @Test
    fun facultyViewModel_isStrictlyScopedAndBlocksGlobalAnnouncements() = runBlocking {
        val (gateway, repo, _) = setupEnvironment()
        val vm = FacultyWorkspaceViewModel(repo, Dispatchers.Unconfined)
        vm.configureActor(AuthRoles.FACULTY, "faculty-1-uuid", "meera@roshani.edu")

        assertEquals(2, vm.uiState.value.dashboardMetrics.assignedCoursesCount)
        assertEquals(1, vm.uiState.value.assignedCourses.size)

        vm.selectSection(FacultySection.STUDENTS)
        assertFalse(vm.uiState.value.assignmentSnapshot?.isPhase3ModuleConnected ?: true)

        vm.selectSection(FacultySection.ANNOUNCEMENTS)
        val actionsBefore = gateway.calledActions.size
        vm.saveScopedAnnouncement(null, "Illegal Global", "Should fail", null, null, "GLOBAL", true)
        assertNotNull(vm.uiState.value.errorMessage)
        assertEquals(actionsBefore, gateway.calledActions.size)

        vm.saveScopedAnnouncement(null, "Lab Update", "Room 202", "course-1", null, "COURSE", true)
        assertEquals("Course announcement saved.", vm.uiState.value.statusBanner)
    }

    @Test
    fun adminViewModel_disposeCancelsScopeAndAvoidsDuplicateCollectors() = runBlocking {
        val (gateway, repo, _) = setupEnvironment()
        val vm = AdminWorkspaceViewModel(repo, Dispatchers.Unconfined)

        vm.configureActor(AuthRoles.ADMIN, "admin-uuid", "admin@roshani.edu")
        val initialCalls = gateway.calledActions.size
        assertEquals(1, vm.uiState.value.courses.size)

        // Repeated configureActor with identical actor must NOT re-trigger dashboard load or duplicate collectors
        vm.configureActor(AuthRoles.ADMIN, "admin-uuid", "admin@roshani.edu")
        assertEquals(initialCalls, gateway.calledActions.size)

        // Sign-out clears actor state and cancels local course collector safely
        vm.configureActor(AuthRoles.STUDENT, "", "")
        assertEquals("", vm.uiState.value.actorUserId)

        // Dispose cancels coroutine scope; subsequent calls become safe no-ops
        vm.dispose()
        val callsBeforeAfterDispose = gateway.calledActions.size
        vm.configureActor(AuthRoles.ADMIN, "admin-uuid", "admin@roshani.edu")
        assertEquals(callsBeforeAfterDispose, gateway.calledActions.size)
        assertEquals("", vm.uiState.value.actorUserId)
    }

    @Test
    fun facultyViewModel_disposeCancelsScopeSafely() = runBlocking {
        val (gateway, repo, _) = setupEnvironment()
        val vm = FacultyWorkspaceViewModel(repo, Dispatchers.Unconfined)

        vm.configureActor(AuthRoles.FACULTY, "faculty-1-uuid", "meera@roshani.edu")
        assertEquals("faculty-1-uuid", vm.uiState.value.actorUserId)

        vm.dispose()
        val callsBefore = gateway.calledActions.size
        vm.configureActor(AuthRoles.FACULTY, "faculty-2-uuid", "other@roshani.edu")
        assertEquals(callsBefore, gateway.calledActions.size)
        assertEquals("faculty-1-uuid", vm.uiState.value.actorUserId)
    }
}
