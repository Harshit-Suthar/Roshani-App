package com.example.learnhub.ui.lms

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.learnhub.LearnHubTopBar
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.lms.EnrollmentRepository
import com.example.learnhub.lms.EnrollmentStatus
import com.example.learnhub.lms.LmsResult
import com.example.learnhub.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun EnrollmentManagementScreen(
    course: CourseEntity,
    enrollmentRepository: EnrollmentRepository,
    actorRole: String?,
    actorUserId: String?,
    actorEmail: String?,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var statusFilter by remember { mutableStateOf<String?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    val enrollments by enrollmentRepository.observeEnrollmentsForCourse(course.id, statusFilter)
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)

    Scaffold(containerColor = AppBackground) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AppBackground)
                .statusBarsPadding()
                .padding(padding)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            LearnHubTopBar(
                title = "Enrollments",
                subtitle = "${course.title} • ${enrollments.size} learners",
                onBack = onBack
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = statusFilter == null, onClick = { statusFilter = null }, label = { Text("All") })
                FilterChip(selected = statusFilter == EnrollmentStatus.PENDING, onClick = { statusFilter = EnrollmentStatus.PENDING }, label = { Text("Pending") })
                FilterChip(selected = statusFilter == EnrollmentStatus.ACTIVE, onClick = { statusFilter = EnrollmentStatus.ACTIVE }, label = { Text("Active") })
                FilterChip(selected = statusFilter == EnrollmentStatus.COMPLETED, onClick = { statusFilter = EnrollmentStatus.COMPLETED }, label = { Text("Done") })
            }

            feedback?.let {
                Text(it, color = if (isError) DangerRed else SuccessGreen, style = MaterialTheme.typography.bodySmall)
            }

            if (enrollments.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = SurfaceTint,
                    border = BorderStroke(1.dp, OutlineBorder)
                ) {
                    Text("No enrollments matching this filter.", modifier = Modifier.padding(20.dp))
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(enrollments, key = { "${it.userEmail}_${it.courseId}" }) { enr ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = PureWhite,
                            border = BorderStroke(1.dp, OutlineBorder)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(enr.userEmail, fontWeight = FontWeight.Bold, color = NavyAbyss)
                                    Text(
                                        enr.status.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = when (enr.status) {
                                            EnrollmentStatus.ACTIVE, EnrollmentStatus.COMPLETED -> SuccessGreen
                                            EnrollmentStatus.PENDING -> SteelBlue
                                            else -> DangerRed
                                        }
                                    )
                                }
                                Text("Progress: ${(enr.progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (enr.status == EnrollmentStatus.PENDING) {
                                        Button(onClick = {
                                            scope.launch {
                                                when (val r = enrollmentRepository.updateEnrollmentStatusAsStaff(actorRole, actorUserId, actorEmail, enr.userEmail, course.id, EnrollmentStatus.ACTIVE)) {
                                                    is LmsResult.Success -> { isError = false; feedback = "Approved ${enr.userEmail}." }
                                                    is LmsResult.Failure -> { isError = true; feedback = r.message }
                                                }
                                            }
                                        }) { Text("Approve") }
                                        TextButton(
                                            colors = ButtonDefaults.textButtonColors(contentColor = DangerRed),
                                            onClick = {
                                                scope.launch {
                                                    when (val r = enrollmentRepository.updateEnrollmentStatusAsStaff(actorRole, actorUserId, actorEmail, enr.userEmail, course.id, EnrollmentStatus.REJECTED)) {
                                                        is LmsResult.Success -> { isError = false; feedback = "Rejected ${enr.userEmail}." }
                                                        is LmsResult.Failure -> { isError = true; feedback = r.message }
                                                    }
                                                }
                                            }
                                        ) { Text("Reject") }
                                    } else if (enr.status == EnrollmentStatus.ACTIVE) {
                                        TextButton(
                                            colors = ButtonDefaults.textButtonColors(contentColor = DangerRed),
                                            onClick = {
                                                scope.launch {
                                                    enrollmentRepository.updateEnrollmentStatusAsStaff(actorRole, actorUserId, actorEmail, enr.userEmail, course.id, EnrollmentStatus.CANCELLED)
                                                }
                                            }
                                        ) { Text("Cancel") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
