package com.example.learnhub.admin.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.learnhub.LearnHubSearchBar
import com.example.learnhub.admin.data.AnnouncementDto
import com.example.learnhub.admin.data.BatchDto
import com.example.learnhub.auth.AuthRoles
import com.example.learnhub.learnHubTextFieldColors
import com.example.learnhub.ui.theme.DangerRed
import com.example.learnhub.ui.theme.NavyAbyss
import com.example.learnhub.ui.theme.OutlineBorder
import com.example.learnhub.ui.theme.PureWhite
import com.example.learnhub.ui.theme.RoyalNavy
import com.example.learnhub.ui.theme.SteelBlue
import com.example.learnhub.ui.theme.SurfaceTint
import com.example.learnhub.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun AdminBatchesTab(
    uiState: AdminWorkspaceUiState,
    onSaveBatch: (batchId: String?, name: String, code: String, courseId: String, academicTerm: String, status: String, maxCapacity: Int?) -> Unit,
    onAssignMember: (batchId: String, userId: String, memberRole: String) -> Unit,
    onRemoveMember: (batchId: String, userId: String) -> Unit
) {
    var showBatchDialog by remember { mutableStateOf(false) }
    var editingBatch by remember { mutableStateOf<BatchDto?>(null) }
    var batchName by remember { mutableStateOf("") }
    var batchCode by remember { mutableStateOf("") }
    var batchCourseId by remember { mutableStateOf("") }
    var batchTerm by remember { mutableStateOf("2026-2027") }
    var batchStatus by remember { mutableStateOf("ACTIVE") }
    var batchMaxCap by remember { mutableStateOf("60") }

    var memberBatch by remember { mutableStateOf<BatchDto?>(null) }
    var memberUserId by remember { mutableStateOf("") }
    var memberRole by remember { mutableStateOf("STUDENT") }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(
            onClick = {
                editingBatch = null
                batchName = ""
                batchCode = ""
                batchCourseId = uiState.courses.firstOrNull()?.id.orEmpty()
                batchTerm = uiState.settings.academicYear
                batchStatus = "ACTIVE"
                batchMaxCap = uiState.settings.defaultMaxBatchSize.toString()
                showBatchDialog = true
            },
            enabled = uiState.courses.isNotEmpty(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("+ Create Batch / Cohort", fontWeight = FontWeight.Bold)
        }

        if (uiState.batches.isEmpty() && !uiState.isLoading) {
            EmptyStateCard(
                title = "No batches created",
                message = "Create a batch or class cohort linked to a course to organize students and faculty."
            )
        } else {
            uiState.batches.forEach { batch ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = PureWhite,
                    border = BorderStroke(1.dp, OutlineBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${batch.name} (${batch.code})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyAbyss
                                )
                                Text(
                                    text = "${batch.courseTitle.ifBlank { batch.courseId }} • ${batch.academicTerm}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            StatusBadge(status = batch.status)
                        }

                        val capText = batch.maxCapacity?.let { "/$it max" } ?: ""
                        Text(
                            text = "Students: ${batch.studentCount}$capText • Faculty: ${batch.facultyCount}",
                            style = MaterialTheme.typography.labelMedium,
                            color = RoyalNavy
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    editingBatch = batch
                                    batchName = batch.name
                                    batchCode = batch.code
                                    batchCourseId = batch.courseId
                                    batchTerm = batch.academicTerm
                                    batchStatus = batch.status
                                    batchMaxCap = batch.maxCapacity?.toString() ?: ""
                                    showBatchDialog = true
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Edit")
                            }
                            OutlinedButton(
                                onClick = {
                                    memberBatch = batch
                                    memberUserId = ""
                                    memberRole = "STUDENT"
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Members")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showBatchDialog) {
        var courseMenu by remember { mutableStateOf(false) }
        val courseLabel = uiState.courses.firstOrNull { it.id == batchCourseId }?.title ?: "Select Course"

        AlertDialog(
            onDismissRequest = { showBatchDialog = false },
            containerColor = PureWhite,
            title = { Text(if (editingBatch == null) "Create Batch" else "Edit Batch", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = batchName,
                        onValueChange = { batchName = it },
                        label = { Text("Batch Name") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = batchCode,
                        onValueChange = { batchCode = it },
                        label = { Text("Batch Code (e.g. CS101-A)") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Box {
                        OutlinedButton(onClick = { courseMenu = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Course: $courseLabel")
                        }
                        DropdownMenu(expanded = courseMenu, onDismissRequest = { courseMenu = false }) {
                            uiState.courses.forEach { c ->
                                DropdownMenuItem(
                                    text = { Text(c.title) },
                                    onClick = {
                                        batchCourseId = c.id
                                        courseMenu = false
                                    }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = batchTerm,
                        onValueChange = { batchTerm = it },
                        label = { Text("Academic Term") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = batchMaxCap,
                        onValueChange = { batchMaxCap = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Max Capacity") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilterChipRow(
                        options = listOf("ACTIVE" to "Active", "ARCHIVED" to "Archived"),
                        selectedKey = batchStatus,
                        onSelect = { batchStatus = it }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveBatch(
                            editingBatch?.id,
                            batchName,
                            batchCode,
                            batchCourseId,
                            batchTerm,
                            batchStatus,
                            batchMaxCap.toIntOrNull()
                        )
                        showBatchDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite)
                ) {
                    Text("Save")
                }
            },
            dismissButton = { TextButton(onClick = { showBatchDialog = false }) { Text("Cancel") } }
        )
    }

    memberBatch?.let { targetBatch ->
        AlertDialog(
            onDismissRequest = { memberBatch = null },
            containerColor = PureWhite,
            title = { Text("Manage Members: ${targetBatch.code}", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = memberUserId,
                        onValueChange = { memberUserId = it },
                        label = { Text("User UUID") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilterChipRow(
                        options = listOf("STUDENT" to "Student", "FACULTY" to "Faculty"),
                        selectedKey = memberRole,
                        onSelect = { memberRole = it }
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (memberUserId.isNotBlank()) {
                                onRemoveMember(targetBatch.id, memberUserId.trim())
                                memberBatch = null
                            }
                        }
                    ) {
                        Text("Remove", color = DangerRed)
                    }
                    Button(
                        onClick = {
                            if (memberUserId.isNotBlank()) {
                                onAssignMember(targetBatch.id, memberUserId.trim(), memberRole)
                                memberBatch = null
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite)
                    ) {
                        Text("Add")
                    }
                }
            },
            dismissButton = { TextButton(onClick = { memberBatch = null }) { Text("Close") } }
        )
    }
}

@Composable
fun AdminAnnouncementsTab(
    uiState: AdminWorkspaceUiState,
    onSaveAnnouncement: (
        id: String?,
        title: String,
        message: String,
        courseId: String?,
        batchId: String?,
        scope: String,
        targetRole: String?,
        isPublished: Boolean
    ) -> Unit,
    onDeleteAnnouncement: (String) -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<AnnouncementDto?>(null) }
    var title by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf("GLOBAL") }
    var courseId by remember { mutableStateOf<String?>(null) }
    var batchId by remember { mutableStateOf<String?>(null) }
    var targetRole by remember { mutableStateOf<String?>(null) }
    var isPublished by remember { mutableStateOf(true) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(
            onClick = {
                editing = null
                title = ""
                message = ""
                scope = "GLOBAL"
                courseId = null
                batchId = null
                targetRole = null
                isPublished = true
                showDialog = true
            },
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("+ Create Targeted Announcement", fontWeight = FontWeight.Bold)
        }

        if (uiState.announcements.isEmpty() && !uiState.isLoading) {
            EmptyStateCard(
                title = "No announcements yet",
                message = "Publish organization-wide, role-targeted, course-scoped, or batch-scoped announcements."
            )
        } else {
            uiState.announcements.forEach { item ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = PureWhite,
                    border = BorderStroke(1.dp, OutlineBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = NavyAbyss,
                                modifier = Modifier.weight(1f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusBadge(status = item.audienceScope)
                                StatusBadge(status = if (item.isPublished) "PUBLISHED" else "DRAFT")
                            }
                        }
                        Text(
                            text = item.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = NavyAbyss
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    editing = item
                                    title = item.title
                                    message = item.message
                                    scope = item.audienceScope
                                    courseId = item.courseId
                                    batchId = item.batchId
                                    targetRole = item.targetRole
                                    isPublished = item.isPublished
                                    showDialog = true
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Edit")
                            }
                            OutlinedButton(
                                onClick = { onDeleteAnnouncement(item.id) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Delete", color = DangerRed)
                            }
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
            title = {
                Text(
                    if (editing == null) "New Announcement" else "Edit Announcement",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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
                        options = listOf(
                            "GLOBAL" to "Global",
                            "ROLE" to "Role",
                            "COURSE" to "Course",
                            "BATCH" to "Batch"
                        ),
                        selectedKey = scope,
                        onSelect = { scope = it }
                    )
                    if (scope == "ROLE") {
                        FilterChipRow(
                            options = AuthRoles.ASSIGNABLE_ROLES.map { it to it },
                            selectedKey = targetRole ?: AuthRoles.STUDENT,
                            onSelect = { targetRole = it }
                        )
                    }
                    if (scope == "COURSE" && uiState.courses.isNotEmpty()) {
                        FilterChipRow(
                            options = uiState.courses.map { it.id to it.title },
                            selectedKey = courseId ?: uiState.courses.first().id,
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
                        Text("Published", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = isPublished, onCheckedChange = { isPublished = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveAnnouncement(
                            editing?.id,
                            title,
                            message,
                            if (scope == "COURSE") (courseId ?: uiState.courses.firstOrNull()?.id) else null,
                            if (scope == "BATCH") (batchId ?: uiState.batches.firstOrNull()?.id) else null,
                            scope,
                            if (scope == "ROLE") (targetRole ?: AuthRoles.STUDENT) else null,
                            isPublished
                        )
                        showDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite)
                ) {
                    Text("Save")
                }
            },
            dismissButton = { TextButton(onClick = { showDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun AdminReportsTab(
    uiState: AdminWorkspaceUiState,
    onSelectDateRange: (Int) -> Unit,
    onUpdateFilters: (courseId: String?, batchId: String?, clearCourse: Boolean, clearBatch: Boolean) -> Unit,
    onPageChange: (Int) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        DateRangeFilterRow(selectedDays = uiState.dateRangeDays, onSelectDays = onSelectDateRange)

        if (uiState.courses.isNotEmpty()) {
            FilterChipRow(
                options = listOf("ALL" to "All Courses") + uiState.courses.map { it.id to it.title },
                selectedKey = uiState.reportCourseFilter ?: "ALL",
                onSelect = { key ->
                    if (key == "ALL") onUpdateFilters(null, null, true, false)
                    else onUpdateFilters(key, null, false, false)
                }
            )
        }

        if (uiState.batches.isNotEmpty()) {
            FilterChipRow(
                options = listOf("ALL" to "All Batches") + uiState.batches.map { it.id to it.code },
                selectedKey = uiState.reportBatchFilter ?: "ALL",
                onSelect = { key ->
                    if (key == "ALL") onUpdateFilters(null, null, false, true)
                    else onUpdateFilters(null, key, false, false)
                }
            )
        }

        val reports = uiState.reports
        if (reports != null && reports.definitions.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = SurfaceTint,
                border = BorderStroke(1.dp, OutlineBorder)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Metric Definitions", fontWeight = FontWeight.Bold, color = RoyalNavy, style = MaterialTheme.typography.labelLarge)
                    reports.definitions.forEach { (k, v) ->
                        Text("• $k: $v", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                }
            }
        }

        if (reports == null || reports.courseReports.isEmpty()) {
            EmptyStateCard(
                title = "No analytics records available",
                message = "No enrollments or course analytics matched the selected timeframe and filters."
            )
        } else {
            reports.courseReports.forEach { row ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = PureWhite,
                    border = BorderStroke(1.dp, OutlineBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(row.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NavyAbyss)
                        Text("${row.category} • ${row.instructor}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Text(
                            text = "Enrollments: ${row.enrollmentsCount} • Avg Progress: ${
                                String.format(Locale.US, "%.1f%%", row.averageProgressPercent)
                            } • Completion Rate: ${
                                String.format(Locale.US, "%.1f%%", row.completionRatePercent)
                            }",
                            style = MaterialTheme.typography.bodySmall,
                            color = NavyAbyss
                        )
                        Text(
                            text = "Completed Lessons: ${row.completedLessonsCount} • Quiz Attempts: ${row.quizAttemptsCount}" +
                                (row.averageQuizScorePercent?.let {
                                    String.format(Locale.US, " • Avg Score: %.1f%%", it)
                                } ?: " • No quiz attempts"),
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
}

@Composable
fun AdminAuditLogsTab(
    uiState: AdminWorkspaceUiState,
    onSelectDateRange: (Int) -> Unit,
    onUpdateFilters: (query: String?, eventType: String?, statusFilter: String?, clearEvent: Boolean, clearStatus: Boolean) -> Unit,
    onPageChange: (Int) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LearnHubSearchBar(
            value = uiState.auditQuery,
            onValueChange = { onUpdateFilters(it, null, null, false, false) },
            placeholder = "Search event type or actor/target UUID..."
        )

        DateRangeFilterRow(selectedDays = uiState.dateRangeDays, onSelectDays = onSelectDateRange)

        FilterChipRow(
            options = listOf(
                "ALL" to "All Status",
                "SUCCESS" to "Success",
                "FAILURE" to "Failure",
                "BLOCKED" to "Blocked"
            ),
            selectedKey = uiState.auditStatusFilter ?: "ALL",
            onSelect = { key ->
                if (key == "ALL") onUpdateFilters(null, null, null, false, true)
                else onUpdateFilters(null, null, key, false, false)
            }
        )

        if (uiState.auditLogs.items.isEmpty() && !uiState.isLoading) {
            EmptyStateCard(
                title = "No audit log entries",
                message = "No matching security or management events found in the selected window."
            )
        } else {
            uiState.auditLogs.items.forEach { log ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = PureWhite,
                    border = BorderStroke(1.dp, OutlineBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = log.eventType,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = NavyAbyss,
                                modifier = Modifier.weight(1f)
                            )
                            StatusBadge(status = log.status)
                        }
                        Text(
                            text = "Actor: ${log.actorUserId?.take(8) ?: "system"} • Target: ${log.targetUserId?.take(8) ?: "n/a"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                        if (log.metadata != null && log.metadata.isNotEmpty()) {
                            Text(
                                text = log.metadata.entries.joinToString(" • ") { "${it.key}=${it.value}" },
                                style = MaterialTheme.typography.labelSmall,
                                color = RoyalNavy
                            )
                        }
                        if (log.createdAt.isNotBlank()) {
                            Text(
                                text = log.createdAt,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            PaginationBar(
                page = uiState.auditLogs.page,
                totalCount = uiState.auditLogs.totalCount,
                pageSize = uiState.auditLogs.pageSize,
                hasMore = uiState.auditLogs.hasMore,
                onPrev = { onPageChange((uiState.auditLogs.page - 1).coerceAtLeast(0)) },
                onNext = { onPageChange(uiState.auditLogs.page + 1) }
            )
        }
    }
}

@Composable
fun AdminAlertsTab(
    uiState: AdminWorkspaceUiState,
    onToggleUnreadOnly: (Boolean) -> Unit,
    onMarkRead: (String) -> Unit,
    onCreateAlert: (title: String, message: String, alertType: String, severity: String, targetRole: String?, courseId: String?, batchId: String?) -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var severity by remember { mutableStateOf("INFO") }
    var targetRole by remember { mutableStateOf<String?>(AuthRoles.FACULTY) }

    val displayed = remember(uiState.alerts, uiState.alertsUnreadOnly) {
        if (uiState.alertsUnreadOnly) uiState.alerts.filter { !it.isRead } else uiState.alerts
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = SurfaceTint,
            border = BorderStroke(1.dp, OutlineBorder)
        ) {
            Text(
                text = "In-app management alerts are stored in Supabase & cached in Room. Remote push delivery (FCM) is not configured in this build.",
                style = MaterialTheme.typography.bodySmall,
                color = RoyalNavy,
                modifier = Modifier.padding(12.dp)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Unread only", style = MaterialTheme.typography.bodyMedium, color = NavyAbyss)
                Spacer(modifier = Modifier.width(8.dp))
                Switch(checked = uiState.alertsUnreadOnly, onCheckedChange = onToggleUnreadOnly)
            }
            Button(
                onClick = { showCreateDialog = true },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite)
            ) {
                Text("+ Create Alert")
            }
        }

        if (displayed.isEmpty() && !uiState.isLoading) {
            EmptyStateCard(
                title = "No management alerts",
                message = "Operational alerts for role changes, suspensions, and batch notices appear here."
            )
        } else {
            displayed.forEach { alert ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = if (alert.isRead) PureWhite else SurfaceTint,
                    border = BorderStroke(1.dp, OutlineBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = alert.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = NavyAbyss,
                                modifier = Modifier.weight(1f)
                            )
                            StatusBadge(status = alert.severity)
                        }
                        Text(alert.message, style = MaterialTheme.typography.bodySmall, color = NavyAbyss)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Type: ${alert.alertType}" +
                                    (alert.targetRole?.let { " • Target: $it" } ?: ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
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
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = PureWhite,
            title = { Text("Send In-App Alert", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Alert Title") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = message,
                        onValueChange = { message = it },
                        label = { Text("Alert Message") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilterChipRow(
                        options = listOf("INFO" to "Info", "WARN" to "Warn", "CRITICAL" to "Critical"),
                        selectedKey = severity,
                        onSelect = { severity = it }
                    )
                    FilterChipRow(
                        options = listOf(
                            AuthRoles.FACULTY to "Faculty",
                            AuthRoles.INSTRUCTOR to "Instructor",
                            AuthRoles.ADMIN to "Admin",
                            AuthRoles.STUDENT to "Student"
                        ),
                        selectedKey = targetRole ?: AuthRoles.FACULTY,
                        onSelect = { targetRole = it }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateAlert(title, message, "ADMIN_NOTICE", severity, targetRole, null, null)
                        showCreateDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite)
                ) {
                    Text("Send")
                }
            },
            dismissButton = { TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun AdminSettingsTab(
    uiState: AdminWorkspaceUiState,
    onSaveSettings: (
        orgName: String,
        academicYear: String,
        enrollmentPolicy: String,
        inAppAlerts: Boolean,
        emailAlerts: Boolean,
        maxBatchSize: Int,
        maintenanceMode: Boolean
    ) -> Unit,
    onSaveCategory: (name: String, description: String, isActive: Boolean, sortOrder: Int) -> Unit
) {
    var orgName by remember { mutableStateOf(uiState.settings.organizationName) }
    var academicYear by remember { mutableStateOf(uiState.settings.academicYear) }
    var policy by remember { mutableStateOf(uiState.settings.defaultEnrollmentPolicy) }
    var inAppAlerts by remember { mutableStateOf(uiState.settings.inAppAlertsEnabled) }
    var emailAlerts by remember { mutableStateOf(uiState.settings.emailNotificationsEnabled) }
    var maxBatchSize by remember { mutableStateOf(uiState.settings.defaultMaxBatchSize.toString()) }
    var maintenanceMode by remember { mutableStateOf(uiState.settings.maintenanceMode) }

    LaunchedEffect(uiState.settings) {
        orgName = uiState.settings.organizationName
        academicYear = uiState.settings.academicYear
        policy = uiState.settings.defaultEnrollmentPolicy
        inAppAlerts = uiState.settings.inAppAlertsEnabled
        emailAlerts = uiState.settings.emailNotificationsEnabled
        maxBatchSize = uiState.settings.defaultMaxBatchSize.toString()
        maintenanceMode = uiState.settings.maintenanceMode
    }

    var showCategoryDialog by remember { mutableStateOf(false) }
    var catName by remember { mutableStateOf("") }
    var catDesc by remember { mutableStateOf("") }
    var catActive by remember { mutableStateOf(true) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = PureWhite,
            border = BorderStroke(1.dp, OutlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Organization Settings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NavyAbyss)
                OutlinedTextField(
                    value = orgName,
                    onValueChange = { orgName = it },
                    label = { Text("Organization Name") },
                    colors = learnHubTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = academicYear,
                    onValueChange = { academicYear = it },
                    label = { Text("Academic Year") },
                    colors = learnHubTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = maxBatchSize,
                    onValueChange = { maxBatchSize = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Default Max Batch Size") },
                    colors = learnHubTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Default Enrollment Policy", style = MaterialTheme.typography.labelLarge, color = RoyalNavy)
                FilterChipRow(
                    options = listOf(
                        "OPEN" to "Open",
                        "APPROVAL_REQUIRED" to "Approval Required",
                        "CLOSED" to "Closed"
                    ),
                    selectedKey = policy,
                    onSelect = { policy = it }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("In-App Alerts Enabled", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = inAppAlerts, onCheckedChange = { inAppAlerts = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Email Notifications Enabled", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = emailAlerts, onCheckedChange = { emailAlerts = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Maintenance Mode", style = MaterialTheme.typography.bodyMedium, color = DangerRed)
                    Switch(checked = maintenanceMode, onCheckedChange = { maintenanceMode = it })
                }
                Button(
                    onClick = {
                        onSaveSettings(
                            orgName,
                            academicYear,
                            policy,
                            inAppAlerts,
                            emailAlerts,
                            maxBatchSize.toIntOrNull() ?: 0,
                            maintenanceMode
                        )
                    },
                    enabled = !uiState.isSubmitting,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save Settings", fontWeight = FontWeight.Bold)
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = PureWhite,
            border = BorderStroke(1.dp, OutlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Course Categories", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NavyAbyss)
                    OutlinedButton(onClick = {
                        catName = ""
                        catDesc = ""
                        catActive = true
                        showCategoryDialog = true
                    }) {
                        Text("+ Category")
                    }
                }
                if (uiState.categories.isEmpty()) {
                    Text("No categories configured.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                } else {
                    uiState.categories.forEach { cat ->
                        HorizontalDivider(color = OutlineBorder)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(cat.name, fontWeight = FontWeight.SemiBold, color = NavyAbyss)
                                if (cat.description.isNotBlank()) {
                                    Text(cat.description, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                }
                            }
                            StatusBadge(status = if (cat.isActive) "ACTIVE" else "INACTIVE")
                        }
                    }
                }
            }
        }
    }

    if (showCategoryDialog) {
        AlertDialog(
            onDismissRequest = { showCategoryDialog = false },
            containerColor = PureWhite,
            title = { Text("Add / Update Category", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = catName,
                        onValueChange = { catName = it },
                        label = { Text("Category Name") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = catDesc,
                        onValueChange = { catDesc = it },
                        label = { Text("Description") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Active", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = catActive, onCheckedChange = { catActive = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveCategory(catName, catDesc, catActive, uiState.categories.size)
                        showCategoryDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite)
                ) {
                    Text("Save")
                }
            },
            dismissButton = { TextButton(onClick = { showCategoryDialog = false }) { Text("Cancel") } }
        )
    }
}
