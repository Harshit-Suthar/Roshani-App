package com.example.learnhub.faculty.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.learnhub.LearnHubSearchBar
import com.example.learnhub.LearnHubTopBar
import com.example.learnhub.admin.data.AnnouncementDto
import com.example.learnhub.admin.ui.DateRangeFilterRow
import com.example.learnhub.admin.ui.EmptyStateCard
import com.example.learnhub.admin.ui.FilterChipRow
import com.example.learnhub.admin.ui.ManagementKpiCard
import com.example.learnhub.admin.ui.PaginationBar
import com.example.learnhub.admin.ui.StateNoticeBanner
import com.example.learnhub.admin.ui.StatusBadge
import com.example.learnhub.auth.AuthRoles
import com.example.learnhub.learnHubTextFieldColors
import com.example.learnhub.ui.theme.AppBackground
import com.example.learnhub.ui.theme.DangerRed
import com.example.learnhub.ui.theme.HeroNavyGradient
import com.example.learnhub.ui.theme.IceSky
import com.example.learnhub.ui.theme.NavyAbyss
import com.example.learnhub.ui.theme.OutlineBorder
import com.example.learnhub.ui.theme.PureWhite
import com.example.learnhub.ui.theme.RoyalNavy
import com.example.learnhub.ui.theme.SteelBlue
import com.example.learnhub.ui.theme.SuccessGreen
import com.example.learnhub.ui.theme.SurfaceTint
import com.example.learnhub.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun FacultyWorkspaceScreen(
    viewModel: FacultyWorkspaceViewModel,
    onBack: () -> Unit,
    onUnauthorized: () -> Unit = onBack,
    onOpenCourseCurriculum: (String) -> Unit = {},
    onOpenCourseAssignments: (String) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle(context = Dispatchers.Main)
    val authorized = AuthRoles.canAccessFacultyWorkspace(uiState.actorRole) || AuthRoles.isAdmin(uiState.actorRole)

    if (!authorized) {
        LaunchedEffect(uiState.actorRole) {
            onUnauthorized()
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AppBackground)
                .statusBarsPadding()
                .padding(20.dp)
        ) {
            LearnHubTopBar(title = "Access Denied", onBack = onBack)
            EmptyStateCard(
                title = "Faculty or Instructor access required",
                message = "Students cannot open the Faculty Workspace.",
                actionLabel = "Return to Dashboard",
                onAction = onBack
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground)
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        LearnHubTopBar(
            title = "Faculty Workspace",
            subtitle = "${uiState.actorRole} • ${uiState.actorEmail}",
            onBack = onBack,
            trailingContent = {
                OutlinedButton(
                    onClick = { viewModel.refreshActiveSection() },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Refresh")
                }
            }
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FacultySection.entries.forEach { section ->
                val selected = uiState.activeSection == section
                FilterChip(
                    selected = selected,
                    onClick = { viewModel.selectSection(section) },
                    label = {
                        Text(
                            text = section.label,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = RoyalNavy,
                        selectedLabelColor = PureWhite,
                        containerColor = PureWhite,
                        labelColor = NavyAbyss
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        StateNoticeBanner(
            isLoading = uiState.isLoading || uiState.isSubmitting,
            isFromCache = uiState.isFromCache,
            cacheNotice = uiState.cacheNotice,
            errorMessage = uiState.errorMessage,
            statusBanner = uiState.statusBanner,
            onDismissMessages = { viewModel.clearMessages() },
            onRetry = { viewModel.refreshActiveSection() }
        )

        Spacer(modifier = Modifier.height(10.dp))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (uiState.activeSection) {
                FacultySection.DASHBOARD -> FacultyDashboardContent(
                    uiState = uiState,
                    onSelectDateRange = { viewModel.setDateRangeDays(it) }
                )

                FacultySection.MY_COURSES -> FacultyMyCoursesContent(
                    uiState = uiState,
                    onOpenCourseCurriculum = onOpenCourseCurriculum,
                    onOpenCourseAssignments = onOpenCourseAssignments
                )

                FacultySection.STUDENTS -> FacultyStudentsContent(
                    uiState = uiState,
                    onUpdateFilters = { q, c, b, cc, cb -> viewModel.updateStudentFilters(q, c, b, cc, cb) },
                    onPageChange = { viewModel.loadStudents(it) }
                )

                FacultySection.BATCHES -> FacultyBatchesContent(uiState = uiState)

                FacultySection.ANNOUNCEMENTS -> FacultyAnnouncementsContent(
                    uiState = uiState,
                    onSaveScopedAnnouncement = { id, t, m, cid, bid, sc, pub ->
                        viewModel.saveScopedAnnouncement(id, t, m, cid, bid, sc, pub)
                    },
                    onDeleteAnnouncement = { viewModel.deleteAnnouncement(it) }
                )

                FacultySection.REPORTS -> FacultyReportsContent(
                    uiState = uiState,
                    onSelectDateRange = { viewModel.setDateRangeDays(it) },
                    onPageChange = { viewModel.loadReports(it) }
                )

                FacultySection.ALERTS -> FacultyAlertsContent(
                    uiState = uiState,
                    onToggleUnreadOnly = { viewModel.toggleUnreadAlertsOnly(it) },
                    onMarkRead = { viewModel.markAlertRead(it) }
                )
            }
        }
    }
}

@Composable
private fun FacultyDashboardContent(
    uiState: FacultyWorkspaceUiState,
    onSelectDateRange: (Int) -> Unit
) {
    val m = uiState.dashboardMetrics
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = RoyalNavy
    ) {
        Column(
            modifier = Modifier
                .background(HeroNavyGradient)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("Scoped Teaching Overview", style = MaterialTheme.typography.labelMedium, color = IceSky)
            Text("My Teaching Summary", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = PureWhite)
            Text(
                text = "Strictly scoped to courses and batches assigned to you.",
                style = MaterialTheme.typography.bodySmall,
                color = IceSky
            )
        }
    }

    DateRangeFilterRow(selectedDays = uiState.dateRangeDays, onSelectDays = onSelectDateRange)

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ManagementKpiCard(
            label = "Assigned Courses",
            value = m.assignedCoursesCount.toString(),
            sublabel = "${m.assignedBatchesCount} batches",
            accentColor = RoyalNavy,
            modifier = Modifier.weight(1f)
        )
        ManagementKpiCard(
            label = "Enrolled Students",
            value = m.enrolledStudentsCount.toString(),
            sublabel = "${m.totalEnrollmentsCount} enrollments",
            accentColor = SuccessGreen,
            modifier = Modifier.weight(1f)
        )
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ManagementKpiCard(
            label = "Avg Course Progress",
            value = String.format(Locale.US, "%.1f%%", m.averageCourseProgressPercent),
            sublabel = "${m.courseAnnouncementsCount} announcements",
            accentColor = SteelBlue,
            modifier = Modifier.weight(1f)
        )
        ManagementKpiCard(
            label = "Unread Alerts",
            value = m.unreadAlertsCount.toString(),
            sublabel = "Teaching notices",
            accentColor = if (m.unreadAlertsCount > 0) DangerRed else SuccessGreen,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun FacultyMyCoursesContent(
    uiState: FacultyWorkspaceUiState,
    onOpenCourseCurriculum: (String) -> Unit,
    onOpenCourseAssignments: (String) -> Unit
) {
    if (uiState.assignedCourses.isEmpty() && !uiState.isLoading) {
        EmptyStateCard(
            title = "No courses assigned yet",
            message = "Ask an Administrator to assign you to courses in Faculty Management."
        )
    } else {
        uiState.assignedCourses.forEach { c ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = PureWhite,
                border = BorderStroke(1.dp, OutlineBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = c.courseTitle.ifBlank { c.courseId },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = NavyAbyss,
                            modifier = Modifier.weight(1f)
                        )
                        StatusBadge(status = c.assignmentRole)
                    }
                    Text("Category: ${c.category.ifBlank { "General" }}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { onOpenCourseCurriculum(c.courseId) }) {
                            Text("Curriculum")
                        }
                        TextButton(onClick = { onOpenCourseAssignments(c.courseId) }) {
                            Text("Assignments")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FacultyStudentsContent(
    uiState: FacultyWorkspaceUiState,
    onUpdateFilters: (query: String?, courseId: String?, batchId: String?, clearCourse: Boolean, clearBatch: Boolean) -> Unit,
    onPageChange: (Int) -> Unit
) {
    LearnHubSearchBar(
        value = uiState.studentQuery,
        onValueChange = { onUpdateFilters(it, null, null, false, false) },
        placeholder = "Search students in your courses..."
    )

    if (uiState.assignedCourses.isNotEmpty()) {
        FilterChipRow(
            options = listOf("ALL" to "All My Courses") + uiState.assignedCourses.map { it.courseId to it.courseTitle },
            selectedKey = uiState.selectedCourseFilter ?: "ALL",
            onSelect = { key ->
                if (key == "ALL") onUpdateFilters(null, null, null, true, false)
                else onUpdateFilters(null, key, null, false, false)
            }
        )
    }

    uiState.assignmentSnapshot?.let { snap ->
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = SurfaceTint,
            border = BorderStroke(1.dp, OutlineBorder)
        ) {
            Text(
                text = "Assignments Integration: ${snap.statusNote}",
                style = MaterialTheme.typography.bodySmall,
                color = RoyalNavy,
                modifier = Modifier.padding(12.dp)
            )
        }
    }

    if (uiState.students.items.isEmpty() && !uiState.isLoading) {
        EmptyStateCard(
            title = "No students in assigned courses",
            message = "Only students enrolled in your assigned courses and batches appear here."
        )
    } else {
        uiState.students.items.forEach { s ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = PureWhite,
                border = BorderStroke(1.dp, OutlineBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(s.fullName.ifBlank { "Student" }, fontWeight = FontWeight.Bold, color = NavyAbyss)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (s.isInactive) StatusBadge(status = "INACTIVE")
                            StatusBadge(status = s.accountStatus)
                        }
                    }
                    Text(
                        text = "Avg Progress: ${String.format(Locale.US, "%.1f%%", s.averageProgressPercent)} • Lessons: ${s.completedLessonsCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = NavyAbyss
                    )
                    Text(
                        text = "Quizzes: ${s.quizAttemptsCount} attempts" +
                            (s.averageQuizPercent?.let { String.format(Locale.US, " (avg %.1f%%)", it) } ?: " (no attempts)"),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }
        }
        PaginationBar(
            page = uiState.students.page,
            totalCount = uiState.students.totalCount,
            pageSize = uiState.students.pageSize,
            hasMore = uiState.students.hasMore,
            onPrev = { onPageChange((uiState.students.page - 1).coerceAtLeast(0)) },
            onNext = { onPageChange(uiState.students.page + 1) }
        )
    }
}

@Composable
private fun FacultyBatchesContent(uiState: FacultyWorkspaceUiState) {
    if (uiState.batches.isEmpty() && !uiState.isLoading) {
        EmptyStateCard(
            title = "No assigned batches",
            message = "Batches for your assigned courses will appear here (read-only view)."
        )
    } else {
        uiState.batches.forEach { batch ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = PureWhite,
                border = BorderStroke(1.dp, OutlineBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${batch.name} (${batch.code})", fontWeight = FontWeight.Bold, color = NavyAbyss)
                        StatusBadge(status = batch.status)
                    }
                    Text("${batch.courseTitle} • ${batch.academicTerm}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Text("Students: ${batch.studentCount} • Faculty: ${batch.facultyCount}", style = MaterialTheme.typography.labelSmall, color = RoyalNavy)
                }
            }
        }
    }
}

@Composable
private fun FacultyAnnouncementsContent(
    uiState: FacultyWorkspaceUiState,
    onSaveScopedAnnouncement: (
        id: String?,
        title: String,
        message: String,
        courseId: String?,
        batchId: String?,
        scope: String,
        isPublished: Boolean
    ) -> Unit,
    onDeleteAnnouncement: (String) -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<AnnouncementDto?>(null) }
    var title by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf("COURSE") }
    var courseId by remember { mutableStateOf<String?>(null) }
    var batchId by remember { mutableStateOf<String?>(null) }
    var isPublished by remember { mutableStateOf(true) }

    Button(
        onClick = {
            editing = null
            title = ""
            message = ""
            scope = "COURSE"
            courseId = uiState.assignedCourses.firstOrNull()?.courseId
            batchId = uiState.batches.firstOrNull()?.id
            isPublished = true
            showDialog = true
        },
        enabled = uiState.assignedCourses.isNotEmpty() || uiState.batches.isNotEmpty(),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("+ Post Course / Batch Announcement", fontWeight = FontWeight.Bold)
    }

    if (uiState.announcements.isEmpty() && !uiState.isLoading) {
        EmptyStateCard(
            title = "No course announcements",
            message = "Post announcements scoped to your assigned courses or batches."
        )
    } else {
        uiState.announcements.forEach { item ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = PureWhite,
                border = BorderStroke(1.dp, OutlineBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(item.title, fontWeight = FontWeight.Bold, color = NavyAbyss, modifier = Modifier.weight(1f))
                        StatusBadge(status = item.audienceScope)
                    }
                    Text(item.message, style = MaterialTheme.typography.bodySmall, color = NavyAbyss)
                    if (item.audienceScope in setOf("COURSE", "BATCH")) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    editing = item
                                    title = item.title
                                    message = item.message
                                    scope = item.audienceScope
                                    courseId = item.courseId
                                    batchId = item.batchId
                                    isPublished = item.isPublished
                                    showDialog = true
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Edit") }
                            OutlinedButton(
                                onClick = { onDeleteAnnouncement(item.id) },
                                modifier = Modifier.weight(1f)
                            ) { Text("Delete", color = DangerRed) }
                        }
                    }
                }
            }
        }
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            containerColor = PureWhite,
            title = { Text(if (editing == null) "New Course Announcement" else "Edit Announcement", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Title") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = message,
                        onValueChange = { message = it },
                        label = { Text("Message") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilterChipRow(
                        options = listOf("COURSE" to "Course", "BATCH" to "Batch"),
                        selectedKey = scope,
                        onSelect = { scope = it }
                    )
                    if (scope == "COURSE" && uiState.assignedCourses.isNotEmpty()) {
                        FilterChipRow(
                            options = uiState.assignedCourses.map { it.courseId to it.courseTitle },
                            selectedKey = courseId ?: uiState.assignedCourses.first().courseId,
                            onSelect = { courseId = it }
                        )
                    }
                    if (scope == "BATCH" && uiState.batches.isNotEmpty()) {
                        FilterChipRow(
                            options = uiState.batches.map { it.id to it.code },
                            selectedKey = batchId ?: uiState.batches.first().id,
                            onSelect = { batchId = it }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Published")
                        Switch(checked = isPublished, onCheckedChange = { isPublished = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveScopedAnnouncement(
                            editing?.id,
                            title,
                            message,
                            if (scope == "COURSE") (courseId ?: uiState.assignedCourses.firstOrNull()?.courseId) else null,
                            if (scope == "BATCH") (batchId ?: uiState.batches.firstOrNull()?.id) else null,
                            scope,
                            isPublished
                        )
                        showDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite)
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun FacultyReportsContent(
    uiState: FacultyWorkspaceUiState,
    onSelectDateRange: (Int) -> Unit,
    onPageChange: (Int) -> Unit
) {
    DateRangeFilterRow(selectedDays = uiState.dateRangeDays, onSelectDays = onSelectDateRange)
    val reports = uiState.reports
    if (reports == null || reports.courseReports.isEmpty()) {
        EmptyStateCard(
            title = "No scoped report rows",
            message = "Reports show analytics only for courses assigned to you."
        )
    } else {
        reports.courseReports.forEach { row ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = PureWhite,
                border = BorderStroke(1.dp, OutlineBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(row.title, fontWeight = FontWeight.Bold, color = NavyAbyss)
                    Text(
                        text = "Enrollments: ${row.enrollmentsCount} • Avg Progress: ${
                            String.format(Locale.US, "%.1f%%", row.averageProgressPercent)
                        } • Completion: ${String.format(Locale.US, "%.1f%%", row.completionRatePercent)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = NavyAbyss
                    )
                    Text(
                        text = "Quiz Attempts: ${row.quizAttemptsCount}" +
                            (row.averageQuizScorePercent?.let { String.format(Locale.US, " • Avg: %.1f%%", it) } ?: " • No attempts"),
                        style = MaterialTheme.typography.labelSmall,
                        color = RoyalNavy
                    )
                }
            }
        }
        PaginationBar(
            page = reports.page,
            totalCount = reports.totalCount,
            pageSize = reports.pageSize,
            hasMore = reports.hasMore,
            onPrev = { onPageChange((reports.page - 1).coerceAtLeast(0)) },
            onNext = { onPageChange(reports.page + 1) }
        )
    }
}

@Composable
private fun FacultyAlertsContent(
    uiState: FacultyWorkspaceUiState,
    onToggleUnreadOnly: (Boolean) -> Unit,
    onMarkRead: (String) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = SurfaceTint,
        border = BorderStroke(1.dp, OutlineBorder)
    ) {
        Text(
            text = "In-app faculty alerts from Supabase/Room. Push notifications (FCM) are not configured.",
            style = MaterialTheme.typography.bodySmall,
            color = RoyalNavy,
            modifier = Modifier.padding(12.dp)
        )
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Unread only", style = MaterialTheme.typography.bodyMedium, color = NavyAbyss)
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = uiState.alertsUnreadOnly, onCheckedChange = onToggleUnreadOnly)
    }

    val shown = if (uiState.alertsUnreadOnly) uiState.alerts.filter { !it.isRead } else uiState.alerts
    if (shown.isEmpty() && !uiState.isLoading) {
        EmptyStateCard(
            title = "No alerts",
            message = "Alerts targeting your role or assigned courses appear here."
        )
    } else {
        shown.forEach { alert ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = if (alert.isRead) PureWhite else SurfaceTint,
                border = BorderStroke(1.dp, OutlineBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(alert.title, fontWeight = FontWeight.Bold, color = NavyAbyss, modifier = Modifier.weight(1f))
                        StatusBadge(status = alert.severity)
                    }
                    Text(alert.message, style = MaterialTheme.typography.bodySmall, color = NavyAbyss)
                    if (!alert.isRead) {
                        TextButton(onClick = { onMarkRead(alert.id) }) {
                            Text("Mark Read", color = RoyalNavy, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
