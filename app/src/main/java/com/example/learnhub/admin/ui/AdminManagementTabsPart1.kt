package com.example.learnhub.admin.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.learnhub.LearnHubSearchBar
import com.example.learnhub.RolePillBadge
import com.example.learnhub.admin.data.ManagedUserDto
import com.example.learnhub.auth.AuthRoles
import com.example.learnhub.learnHubTextFieldColors
import com.example.learnhub.phase3contract.CourseSummaryContract
import com.example.learnhub.ui.theme.DangerRed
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
fun AdminUsersTab(
    uiState: AdminWorkspaceUiState,
    onUpdateFilters: (query: String?, role: String?, status: String?) -> Unit,
    onPageChange: (Int) -> Unit,
    onOpenDetails: (String) -> Unit,
    onDismissDetails: () -> Unit,
    onUpdateRole: (ManagedUserDto, String) -> Unit,
    onUpdateProfile: (userId: String, fullName: String, phone: String, bio: String) -> Unit,
    onSetAccountStatus: (userId: String, status: String, reason: String) -> Unit
) {
    var editingUser by remember { mutableStateOf<ManagedUserDto?>(null) }
    var editName by remember { mutableStateOf("") }
    var editPhone by remember { mutableStateOf("") }
    var editBio by remember { mutableStateOf("") }

    var statusTargetUser by remember { mutableStateOf<ManagedUserDto?>(null) }
    var targetNewStatus by remember { mutableStateOf("SUSPENDED") }
    var statusReason by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LearnHubSearchBar(
            value = uiState.userQuery,
            onValueChange = { onUpdateFilters(it, null, null) },
            placeholder = "Search users by name, email, or role..."
        )

        FilterChipRow(
            options = listOf(
                "All" to "All Roles",
                AuthRoles.STUDENT to "Student",
                AuthRoles.INSTRUCTOR to "Instructor",
                AuthRoles.FACULTY to "Faculty",
                AuthRoles.ADMIN to "Admin"
            ),
            selectedKey = uiState.userRoleFilter,
            onSelect = { onUpdateFilters(null, it, null) }
        )

        FilterChipRow(
            options = listOf(
                "ALL" to "All Status",
                "ACTIVE" to "Active",
                "SUSPENDED" to "Suspended"
            ),
            selectedKey = uiState.userStatusFilter,
            onSelect = { onUpdateFilters(null, null, it) }
        )

        if (uiState.users.items.isEmpty() && !uiState.isLoading) {
            EmptyStateCard(
                title = "No matching users",
                message = "Try adjusting your search query, role filter, or account status filter."
            )
        } else {
            uiState.users.items.forEach { user ->
                val isSelf = uiState.actorUserId.isNotBlank() &&
                    uiState.actorUserId.equals(user.id, ignoreCase = true)
                var roleMenuExpanded by remember(user.id) { mutableStateOf(false) }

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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = user.fullName.ifBlank { user.email.substringBefore("@") },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyAbyss
                                )
                                Text(
                                    text = user.email,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                RolePillBadge(role = user.role)
                                StatusBadge(status = user.accountStatus)
                            }
                        }

                        Text(
                            text = "Enrollments: ${user.enrollmentCount}" +
                                if (!user.statusReason.isNullOrBlank()) " • Reason: ${user.statusReason}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )

                        if (isSelf) {
                            Text(
                                text = "Your current Admin session — self-role change and self-suspension are blocked.",
                                style = MaterialTheme.typography.labelSmall,
                                color = RoyalNavy
                            )
                        }

                        HorizontalDivider(color = OutlineBorder)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { if (user.id.isNotBlank()) onOpenDetails(user.id) },
                                enabled = user.id.isNotBlank(),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Details", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    editingUser = user
                                    editName = user.fullName
                                    editPhone = user.phone
                                    editBio = user.bio
                                },
                                enabled = user.id.isNotBlank(),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Edit", maxLines = 1)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                OutlinedButton(
                                    onClick = { roleMenuExpanded = true },
                                    enabled = !isSelf && !uiState.isSubmitting && user.id.isNotBlank(),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Role: ${user.role}", maxLines = 1)
                                }
                                DropdownMenu(
                                    expanded = roleMenuExpanded,
                                    onDismissRequest = { roleMenuExpanded = false }
                                ) {
                                    AuthRoles.ASSIGNABLE_ROLES.forEach { roleOption ->
                                        DropdownMenuItem(
                                            text = { Text(roleOption) },
                                            onClick = {
                                                roleMenuExpanded = false
                                                onUpdateRole(user, roleOption)
                                            }
                                        )
                                    }
                                }
                            }

                            val isSuspended = user.accountStatus.equals("SUSPENDED", ignoreCase = true)
                            Button(
                                onClick = {
                                    statusTargetUser = user
                                    targetNewStatus = if (isSuspended) "ACTIVE" else "SUSPENDED"
                                    statusReason = if (isSuspended) "Reactivated by Administrator" else ""
                                },
                                enabled = !isSelf && !uiState.isSubmitting && user.id.isNotBlank(),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isSuspended) SuccessGreen else DangerRed,
                                    contentColor = PureWhite
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (isSuspended) "Reactivate" else "Suspend", maxLines = 1)
                            }
                        }
                    }
                }
            }

            PaginationBar(
                page = uiState.users.page,
                totalCount = uiState.users.totalCount,
                pageSize = uiState.users.pageSize,
                hasMore = uiState.users.hasMore,
                onPrev = { onPageChange((uiState.users.page - 1).coerceAtLeast(0)) },
                onNext = { onPageChange(uiState.users.page + 1) }
            )
        }
    }

    // User Details Dialog
    uiState.selectedUserDetails?.let { details ->
        AlertDialog(
            onDismissRequest = onDismissDetails,
            containerColor = PureWhite,
            title = {
                Text(
                    text = details.user.fullName.ifBlank { details.user.email },
                    color = NavyAbyss,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Email: ${details.user.email}", style = MaterialTheme.typography.bodySmall)
                    Text("Role: ${details.user.role} • Status: ${details.user.accountStatus}", style = MaterialTheme.typography.bodySmall)
                    if (details.user.phone.isNotBlank()) {
                        Text("Phone: ${details.user.phone}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (details.user.bio.isNotBlank()) {
                        Text("Bio: ${details.user.bio}", style = MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider(color = OutlineBorder)
                    Text(
                        "Progress Summary",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = RoyalNavy
                    )
                    Text(
                        "Enrolled courses: ${details.metrics.enrolledCoursesCount} • Completed lessons: ${details.metrics.completedLessonsCount}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "Quiz attempts: ${details.metrics.quizAttemptsCount}" +
                            (details.metrics.averageQuizPercentage?.let {
                                String.format(Locale.US, " • Avg score: %.1f%%", it)
                            } ?: ""),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (details.enrollments.isNotEmpty()) {
                        HorizontalDivider(color = OutlineBorder)
                        Text(
                            "Course Enrollments",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = RoyalNavy
                        )
                        details.enrollments.forEach { enr ->
                            Text(
                                "• ${enr.courseTitle.ifBlank { enr.courseId }} (${String.format(Locale.US, "%.0f%%", enr.progress * 100.0)})",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissDetails) {
                    Text("Close", color = RoyalNavy, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // Edit Profile Dialog
    editingUser?.let { target ->
        AlertDialog(
            onDismissRequest = { editingUser = null },
            containerColor = PureWhite,
            title = { Text("Edit User Profile", fontWeight = FontWeight.Bold, color = NavyAbyss) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editName,
                        onValueChange = { editName = it },
                        label = { Text("Full Name") },
                        singleLine = true,
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editPhone,
                        onValueChange = { editPhone = it },
                        label = { Text("Phone") },
                        singleLine = true,
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editBio,
                        onValueChange = { editBio = it },
                        label = { Text("Bio") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateProfile(target.id, editName, editPhone, editBio)
                        editingUser = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingUser = null }) { Text("Cancel") }
            }
        )
    }

    // Suspend / Reactivate Dialog
    statusTargetUser?.let { target ->
        AlertDialog(
            onDismissRequest = { statusTargetUser = null },
            containerColor = PureWhite,
            title = {
                Text(
                    text = if (targetNewStatus == "SUSPENDED") "Suspend Account" else "Reactivate Account",
                    fontWeight = FontWeight.Bold,
                    color = NavyAbyss
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Target: ${target.email}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = statusReason,
                        onValueChange = { statusReason = it },
                        label = { Text("Reason (required for suspension)") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSetAccountStatus(target.id, targetNewStatus, statusReason)
                        statusTargetUser = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (targetNewStatus == "SUSPENDED") DangerRed else SuccessGreen,
                        contentColor = PureWhite
                    )
                ) {
                    Text(if (targetNewStatus == "SUSPENDED") "Confirm Suspend" else "Reactivate")
                }
            },
            dismissButton = {
                TextButton(onClick = { statusTargetUser = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun AdminFacultyTab(
    uiState: AdminWorkspaceUiState,
    onQueryChange: (String) -> Unit,
    onAssignCourse: (facultyUserId: String, courseId: String, assignmentRole: String) -> Unit,
    onUnassignCourse: (facultyUserId: String, courseId: String) -> Unit
) {
    var showAssignDialog by remember { mutableStateOf(false) }
    var selectedFacultyId by remember { mutableStateOf("") }
    var selectedCourseId by remember { mutableStateOf("") }
    var selectedAssignmentRole by remember { mutableStateOf("PRIMARY") }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LearnHubSearchBar(
            value = uiState.facultyQuery,
            onValueChange = onQueryChange,
            placeholder = "Search faculty or instructors..."
        )

        Button(
            onClick = {
                selectedFacultyId = uiState.facultyList.firstOrNull()?.id.orEmpty()
                selectedCourseId = uiState.courses.firstOrNull()?.id.orEmpty()
                selectedAssignmentRole = "PRIMARY"
                showAssignDialog = true
            },
            enabled = uiState.facultyList.isNotEmpty() && uiState.courses.isNotEmpty(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("+ Assign Faculty to Course", fontWeight = FontWeight.Bold)
        }

        if (uiState.facultyList.isEmpty() && !uiState.isLoading) {
            EmptyStateCard(
                title = "No faculty or instructors found",
                message = "Promote a user to Faculty or Instructor in User Management, then assign courses here."
            )
        } else {
            uiState.facultyList.forEach { faculty ->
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
                                    text = faculty.fullName.ifBlank { "Faculty Member" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyAbyss
                                )
                                Text(
                                    text = "Workload: ${faculty.assignedCoursesCount} courses • ${faculty.totalStudentsCount} students",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                RolePillBadge(role = faculty.role)
                                StatusBadge(status = faculty.accountStatus)
                            }
                        }

                        if (faculty.assignedCourses.isEmpty()) {
                            Text(
                                text = "No active course assignments yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        } else {
                            HorizontalDivider(color = OutlineBorder)
                            faculty.assignedCourses.forEach { assignment ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = assignment.courseTitle.ifBlank { assignment.courseId },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = NavyAbyss
                                        )
                                        Text(
                                            text = "${assignment.category} • ${assignment.assignmentRole}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SteelBlue
                                        )
                                    }
                                    TextButton(
                                        onClick = { onUnassignCourse(faculty.id, assignment.courseId) },
                                        enabled = !uiState.isSubmitting
                                    ) {
                                        Text("Remove", color = DangerRed, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAssignDialog) {
        var facultyMenu by remember { mutableStateOf(false) }
        var courseMenu by remember { mutableStateOf(false) }
        val selectedFacultyName = uiState.facultyList.firstOrNull { it.id == selectedFacultyId }?.fullName ?: "Select Faculty"
        val selectedCourseTitle = uiState.courses.firstOrNull { it.id == selectedCourseId }?.title ?: "Select Course"

        AlertDialog(
            onDismissRequest = { showAssignDialog = false },
            containerColor = PureWhite,
            title = { Text("Assign Faculty to Course", fontWeight = FontWeight.Bold, color = NavyAbyss) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box {
                        OutlinedButton(onClick = { facultyMenu = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Faculty: $selectedFacultyName")
                        }
                        DropdownMenu(expanded = facultyMenu, onDismissRequest = { facultyMenu = false }) {
                            uiState.facultyList.forEach { f ->
                                DropdownMenuItem(
                                    text = { Text("${f.fullName} (${f.role})") },
                                    onClick = {
                                        selectedFacultyId = f.id
                                        facultyMenu = false
                                    }
                                )
                            }
                        }
                    }
                    Box {
                        OutlinedButton(onClick = { courseMenu = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Course: $selectedCourseTitle")
                        }
                        DropdownMenu(expanded = courseMenu, onDismissRequest = { courseMenu = false }) {
                            uiState.courses.forEach { c ->
                                DropdownMenuItem(
                                    text = { Text(c.title) },
                                    onClick = {
                                        selectedCourseId = c.id
                                        courseMenu = false
                                    }
                                )
                            }
                        }
                    }
                    FilterChipRow(
                        options = listOf(
                            "PRIMARY" to "Primary",
                            "CO_INSTRUCTOR" to "Co-Instructor",
                            "REVIEWER" to "Reviewer"
                        ),
                        selectedKey = selectedAssignmentRole,
                        onSelect = { selectedAssignmentRole = it }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAssignCourse(selectedFacultyId, selectedCourseId, selectedAssignmentRole)
                        showAssignDialog = false
                    },
                    enabled = selectedFacultyId.isNotBlank() && selectedCourseId.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite)
                ) {
                    Text("Assign")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAssignDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun AdminStudentsTab(
    uiState: AdminWorkspaceUiState,
    onUpdateFilters: (query: String?, courseId: String?, batchId: String?, clearCourse: Boolean, clearBatch: Boolean) -> Unit,
    onPageChange: (Int) -> Unit,
    onOpenStudentDetails: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LearnHubSearchBar(
            value = uiState.studentQuery,
            onValueChange = { onUpdateFilters(it, null, null, false, false) },
            placeholder = "Search students by name..."
        )

        if (uiState.courses.isNotEmpty()) {
            FilterChipRow(
                options = listOf("ALL" to "All Courses") + uiState.courses.map { it.id to it.title },
                selectedKey = uiState.studentCourseFilter ?: "ALL",
                onSelect = { key ->
                    if (key == "ALL") onUpdateFilters(null, null, null, true, false)
                    else onUpdateFilters(null, key, null, false, false)
                }
            )
        }

        if (uiState.batches.isNotEmpty()) {
            FilterChipRow(
                options = listOf("ALL" to "All Batches") + uiState.batches.map { it.id to it.code },
                selectedKey = uiState.studentBatchFilter ?: "ALL",
                onSelect = { key ->
                    if (key == "ALL") onUpdateFilters(null, null, null, false, true)
                    else onUpdateFilters(null, null, key, false, false)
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
                title = "No student oversight records",
                message = "No enrolled students match the current course, batch, or search filters."
            )
        } else {
            uiState.students.items.forEach { student ->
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
                            Text(
                                text = student.fullName.ifBlank { "Student" },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = NavyAbyss,
                                modifier = Modifier.weight(1f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (student.isInactive) StatusBadge(status = "INACTIVE")
                                StatusBadge(status = student.accountStatus)
                            }
                        }

                        Text(
                            text = "Enrolled: ${student.enrolledCoursesCount} • Avg Progress: ${
                                String.format(Locale.US, "%.1f%%", student.averageProgressPercent)
                            } • Completed Lessons: ${student.completedLessonsCount}",
                            style = MaterialTheme.typography.bodySmall,
                            color = NavyAbyss
                        )
                        Text(
                            text = "Quizzes: ${student.quizAttemptsCount} attempts" +
                                (student.averageQuizPercent?.let {
                                    String.format(Locale.US, " (avg %.1f%%)", it)
                                } ?: " (no attempts)"),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                        OutlinedButton(
                            onClick = { onOpenStudentDetails(student.userId) },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("View Student Details")
                        }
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
}

@Composable
fun AdminCoursesTab(
    uiState: AdminWorkspaceUiState,
    onCreateCourse: (title: String, instructor: String, description: String, duration: String, category: String) -> Unit,
    onUpdateCourse: (courseId: String, title: String, instructor: String, description: String, duration: String, category: String) -> Unit,
    onSetOversightStatus: (courseId: String, status: String, ownerFacultyId: String?, notes: String?) -> Unit
) {
    var editingCourse by remember { mutableStateOf<CourseSummaryContract?>(null) }
    var showCourseDialog by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var instructor by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var duration by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }

    var oversightCourse by remember { mutableStateOf<CourseSummaryContract?>(null) }
    var oversightStatus by remember { mutableStateOf("PUBLISHED") }
    var oversightNotes by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(
            onClick = {
                editingCourse = null
                title = ""
                instructor = ""
                description = ""
                duration = ""
                category = uiState.categories.firstOrNull()?.name ?: "Programming"
                showCourseDialog = true
            },
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("+ Create Course (Phase 1/3 Contract)", fontWeight = FontWeight.Bold)
        }

        if (uiState.courses.isEmpty()) {
            EmptyStateCard(
                title = "No courses in catalog",
                message = "Create a course to manage publication status, faculty ownership, and batches."
            )
        } else {
            uiState.courses.forEach { course ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = if (course.isArchived) SurfaceTint else PureWhite,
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
                            Text(
                                text = course.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = NavyAbyss,
                                modifier = Modifier.weight(1f)
                            )
                            StatusBadge(status = if (course.isArchived) "ARCHIVED" else "PUBLISHED")
                        }
                        Text(
                            text = "Instructor: ${course.instructor} • Category: ${course.category} • ${course.duration}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    editingCourse = course
                                    title = course.title
                                    instructor = course.instructor
                                    description = course.description
                                    duration = course.duration
                                    category = course.category
                                    showCourseDialog = true
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Edit")
                            }
                            Button(
                                onClick = {
                                    oversightCourse = course
                                    oversightStatus = if (course.isArchived) "PUBLISHED" else "ARCHIVED"
                                    oversightNotes = ""
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = IceSky,
                                    contentColor = NavyAbyss
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Oversight")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCourseDialog) {
        AlertDialog(
            onDismissRequest = { showCourseDialog = false },
            containerColor = PureWhite,
            title = {
                Text(
                    text = if (editingCourse == null) "Create Course" else "Edit Course",
                    fontWeight = FontWeight.Bold,
                    color = NavyAbyss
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
                        label = { Text("Course Title") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = instructor,
                        onValueChange = { instructor = it },
                        label = { Text("Lead Instructor") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("Category") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = duration,
                        onValueChange = { duration = it },
                        label = { Text("Duration") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Description") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val existing = editingCourse
                        if (existing == null) {
                            onCreateCourse(title, instructor, description, duration, category)
                        } else {
                            onUpdateCourse(existing.id, title, instructor, description, duration, category)
                        }
                        showCourseDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCourseDialog = false }) { Text("Cancel") }
            }
        )
    }

    oversightCourse?.let { target ->
        AlertDialog(
            onDismissRequest = { oversightCourse = null },
            containerColor = PureWhite,
            title = { Text("Course Oversight: ${target.title}", fontWeight = FontWeight.Bold, color = NavyAbyss) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChipRow(
                        options = listOf(
                            "PUBLISHED" to "Published",
                            "DRAFT" to "Draft",
                            "ARCHIVED" to "Archived"
                        ),
                        selectedKey = oversightStatus,
                        onSelect = { oversightStatus = it }
                    )
                    OutlinedTextField(
                        value = oversightNotes,
                        onValueChange = { oversightNotes = it },
                        label = { Text("Oversight Notes") },
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSetOversightStatus(target.id, oversightStatus, null, oversightNotes.ifBlank { null })
                        oversightCourse = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalNavy, contentColor = PureWhite)
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { oversightCourse = null }) { Text("Cancel") }
            }
        )
    }
}
