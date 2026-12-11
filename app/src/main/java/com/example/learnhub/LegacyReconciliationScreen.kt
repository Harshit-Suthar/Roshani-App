package com.example.learnhub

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
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.LegacyReconciliationRepository
import com.example.learnhub.data.LegacyUnresolvedEnrollmentEntity
import com.example.learnhub.data.LegacyUnresolvedLessonProgressEntity
import com.example.learnhub.data.UserEntity
import com.example.learnhub.ui.theme.*
import kotlin.math.roundToInt

@Composable
fun LegacyReconciliationScreen(
    unresolvedEnrollments: List<LegacyUnresolvedEnrollmentEntity>,
    unresolvedLessonProgress: List<LegacyUnresolvedLessonProgressEntity>,
    authenticatedUsers: List<UserEntity>,
    courses: List<CourseEntity>,
    statusMessage: String? = null,
    onReconcileEnrollment: (legacyId: Long, userSupabaseId: String, courseId: String) -> Unit,
    onDiscardEnrollment: (legacyId: Long) -> Unit,
    onReconcileLessonProgress: (legacyId: Long, userSupabaseId: String, courseId: String) -> Unit,
    onDiscardLessonProgress: (legacyId: Long) -> Unit,
    onBack: () -> Unit
) {
    val validUsers = remember(authenticatedUsers) {
        authenticatedUsers.filter { !it.supabaseUserId.isNullOrBlank() }
    }
    val validCoursesById = remember(courses) {
        courses.associateBy { it.id }
    }

    val pendingEnrollmentsCount = unresolvedEnrollments.count { it.resolutionStatus == "PENDING" }
    val pendingLessonsCount = unresolvedLessonProgress.count { it.resolutionStatus == "PENDING" }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground)
            .statusBarsPadding()
            .padding(20.dp)
    ) {
        LearnHubTopBar(
            title = "Legacy Reconciliation",
            subtitle = "$pendingEnrollmentsCount enrollments • $pendingLessonsCount lessons pending",
            onBack = onBack
        )

        if (!statusMessage.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                shape = RoundedCornerShape(14.dp),
                color = SurfaceTint,
                border = BorderStroke(1.dp, SteelBlue.copy(alpha = 0.5f))
            ) {
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NavyAbyss,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (validUsers.isEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                shape = RoundedCornerShape(14.dp),
                color = SurfaceTint,
                border = BorderStroke(1.dp, OutlineBorder)
            ) {
                Text(
                    text = "No Supabase-authenticated user accounts available yet. Users must sign in to link their UUID before legacy records can be assigned.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = "UNRESOLVED ENROLLMENTS (${unresolvedEnrollments.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary
                )
            }

            if (unresolvedEnrollments.isEmpty()) {
                item {
                    EmptySectionCard("No unresolved legacy enrollments.")
                }
            } else {
                items(
                    items = unresolvedEnrollments,
                    key = { "enrollment_${it.id}" }
                ) { entry ->
                    val candidateIds = remember(entry.candidateCourseIds) {
                        LegacyReconciliationRepository.parseCandidateCourseIds(entry.candidateCourseIds)
                    }
                    val eligibleCourses = remember(courses, candidateIds, entry.resolutionReason) {
                        if (entry.resolutionReason == LegacyReconciliationRepository.REASON_AMBIGUOUS_TITLE && candidateIds.isNotEmpty()) {
                            courses.filter { it.id in candidateIds }
                        } else {
                            courses
                        }
                    }

                    ReconciliationRecordCard(
                        title = entry.sourceCourseTitle.ifBlank { "(Untitled Course)" },
                        subtitle = "Legacy email: ${entry.userEmail} • Progress: ${(entry.progress * 100).roundToInt()}%",
                        reason = entry.resolutionReason,
                        status = entry.resolutionStatus,
                        assignedSummary = if (entry.resolutionStatus == "RESOLVED") {
                            val courseTitle = validCoursesById[entry.resolvedCourseId]?.title ?: entry.resolvedCourseId
                            "Assigned to ${entry.claimedByUserEmail ?: entry.claimedBySupabaseUserId} → $courseTitle"
                        } else null,
                        validUsers = validUsers,
                        eligibleCourses = eligibleCourses,
                        candidateIds = candidateIds.toSet(),
                        onAssign = { userUuid, courseId ->
                            onReconcileEnrollment(entry.id, userUuid, courseId)
                        },
                        onDiscard = {
                            onDiscardEnrollment(entry.id)
                        }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "UNRESOLVED LESSON PROGRESS (${unresolvedLessonProgress.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary
                )
            }

            if (unresolvedLessonProgress.isEmpty()) {
                item {
                    EmptySectionCard("No unresolved legacy lesson progress.")
                }
            } else {
                items(
                    items = unresolvedLessonProgress,
                    key = { "lesson_${it.id}" }
                ) { entry ->
                    val candidateIds = remember(entry.candidateCourseIds) {
                        LegacyReconciliationRepository.parseCandidateCourseIds(entry.candidateCourseIds)
                    }
                    val eligibleCourses = remember(courses, candidateIds, entry.resolutionReason) {
                        if (entry.resolutionReason == LegacyReconciliationRepository.REASON_AMBIGUOUS_TITLE && candidateIds.isNotEmpty()) {
                            courses.filter { it.id in candidateIds }
                        } else {
                            courses
                        }
                    }

                    ReconciliationRecordCard(
                        title = "${entry.sourceCourseTitle} — Lesson ${entry.lessonId}: ${entry.lessonTitle}",
                        subtitle = "Completed: ${if (entry.completed) "Yes" else "No"}",
                        reason = entry.resolutionReason,
                        status = entry.resolutionStatus,
                        assignedSummary = if (entry.resolutionStatus == "RESOLVED") {
                            val courseTitle = validCoursesById[entry.resolvedCourseId]?.title ?: entry.resolvedCourseId
                            "Assigned to ${entry.claimedByUserEmail ?: entry.claimedBySupabaseUserId} → $courseTitle"
                        } else null,
                        validUsers = validUsers,
                        eligibleCourses = eligibleCourses,
                        candidateIds = candidateIds.toSet(),
                        onAssign = { userUuid, courseId ->
                            onReconcileLessonProgress(entry.id, userUuid, courseId)
                        },
                        onDiscard = {
                            onDiscardLessonProgress(entry.id)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptySectionCard(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SurfaceTint,
        border = BorderStroke(1.dp, OutlineBorder)
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Composable
private fun ReconciliationRecordCard(
    title: String,
    subtitle: String,
    reason: String,
    status: String,
    assignedSummary: String?,
    validUsers: List<UserEntity>,
    eligibleCourses: List<CourseEntity>,
    candidateIds: Set<String>,
    onAssign: (userSupabaseId: String, courseId: String) -> Unit,
    onDiscard: () -> Unit
) {
    // Explicit selection starts empty; never auto-selected from email, title, or first user.
    var selectedUserUuid by remember { mutableStateOf<String?>(null) }
    var selectedCourseId by remember { mutableStateOf<String?>(null) }
    var userMenuExpanded by remember { mutableStateOf(false) }
    var courseMenuExpanded by remember { mutableStateOf(false) }

    val selectedUser = validUsers.firstOrNull { it.supabaseUserId == selectedUserUuid }
    val selectedCourse = eligibleCourses.firstOrNull { it.id == selectedCourseId }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = PureWhite,
        border = BorderStroke(1.dp, OutlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = NavyAbyss,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = if (status == "PENDING") IceSky else SurfaceTint,
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (status == "PENDING") RoyalNavy else TextSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            Text(
                text = "Reason: $reason",
                style = MaterialTheme.typography.labelMedium,
                color = SteelBlue,
                fontWeight = FontWeight.SemiBold
            )

            if (!assignedSummary.isNullOrBlank()) {
                Text(
                    text = assignedSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = RoyalNavy,
                    fontWeight = FontWeight.Medium
                )
            }

            if (status == "PENDING") {
                HorizontalDivider(color = OutlineBorder)

                Box {
                    OutlinedButton(
                        onClick = { userMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = validUsers.isNotEmpty(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = selectedUser?.let { "${it.name} (${it.email})" }
                                ?: "Select Authenticated User"
                        )
                    }

                    DropdownMenu(
                        expanded = userMenuExpanded,
                        onDismissRequest = { userMenuExpanded = false }
                    ) {
                        validUsers.forEach { user ->
                            DropdownMenuItem(
                                text = {
                                    Text("${user.name} (${user.email})")
                                },
                                onClick = {
                                    selectedUserUuid = user.supabaseUserId
                                    userMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                Box {
                    OutlinedButton(
                        onClick = { courseMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = eligibleCourses.isNotEmpty(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = selectedCourse?.let { "${it.title} (${it.id.take(8)}…)" }
                                ?: "Select Target Course"
                        )
                    }

                    DropdownMenu(
                        expanded = courseMenuExpanded,
                        onDismissRequest = { courseMenuExpanded = false }
                    ) {
                        eligibleCourses.forEach { course ->
                            val candidateTag = if (course.id in candidateIds) " • Candidate" else ""
                            DropdownMenuItem(
                                text = {
                                    Text("${course.title} (${course.instructor})$candidateTag")
                                },
                                onClick = {
                                    selectedCourseId = course.id
                                    courseMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val uuid = selectedUserUuid ?: return@Button
                            val courseId = selectedCourseId ?: return@Button
                            onAssign(uuid, courseId)
                        },
                        enabled = selectedUser != null && selectedCourse != null,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RoyalNavy,
                            contentColor = PureWhite
                        )
                    ) {
                        Text("Assign", fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = onDiscard,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = DangerRed)
                    ) {
                        Text("Discard", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
