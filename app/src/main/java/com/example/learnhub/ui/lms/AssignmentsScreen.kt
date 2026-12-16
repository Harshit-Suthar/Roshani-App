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
import com.example.learnhub.data.phase3.AssignmentEntity
import com.example.learnhub.data.phase3.AssignmentSubmissionEntity
import com.example.learnhub.lms.AssignmentRepository
import com.example.learnhub.lms.LmsResult
import com.example.learnhub.lms.SubmissionStatus
import com.example.learnhub.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AssignmentsScreen(
    course: CourseEntity,
    assignmentRepository: AssignmentRepository,
    userEmail: String,
    userId: String?,
    userRole: String?,
    canManage: Boolean,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val assignments by assignmentRepository.observeAssignmentsForCourse(course.id, includeUnpublished = canManage)
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)
    var searchQuery by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    var showCreateDialog by remember { mutableStateOf(false) }
    var editingAssignment by remember { mutableStateOf<AssignmentEntity?>(null) }
    var submitTarget by remember { mutableStateOf<Pair<AssignmentEntity, AssignmentSubmissionEntity?>?>(null) }
    var reviewTarget by remember { mutableStateOf<AssignmentEntity?>(null) }

    val fmt = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()) }
    val filtered = remember(assignments, searchQuery) {
        if (searchQuery.isBlank()) assignments
        else assignments.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.description.contains(searchQuery, ignoreCase = true)
        }
    }

    Scaffold(
        containerColor = AppBackground,
        floatingActionButton = {
            if (canManage) {
                ExtendedFloatingActionButton(
                    onClick = { editingAssignment = null; showCreateDialog = true },
                    containerColor = RoyalNavy,
                    contentColor = PureWhite
                ) { Text("+ Assignment") }
            }
        }
    ) { padding ->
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
                title = "Assignments",
                subtitle = "${course.title} • ${filtered.size} items",
                onBack = onBack
            )

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Search assignments") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            feedback?.let {
                Text(it, color = if (isError) DangerRed else SuccessGreen, style = MaterialTheme.typography.bodySmall)
            }

            if (filtered.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = SurfaceTint,
                    border = BorderStroke(1.dp, OutlineBorder)
                ) {
                    Text("No assignments found for this course.", modifier = Modifier.padding(20.dp))
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 96.dp)) {
                    items(filtered, key = { it.id }) { item ->
                        AssignmentCard(
                            assignment = item,
                            assignmentRepository = assignmentRepository,
                            userEmail = userEmail,
                            canManage = canManage,
                            dateFormat = fmt,
                            onEdit = { editingAssignment = item; showCreateDialog = true },
                            onSubmit = { existing -> submitTarget = item to existing },
                            onReview = { reviewTarget = if (reviewTarget?.id == item.id) null else item },
                            isReviewExpanded = reviewTarget?.id == item.id,
                            actorRole = userRole,
                            actorUserId = userId,
                            onFeedback = { msg, err -> feedback = msg; isError = err }
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var title by remember(editingAssignment) { mutableStateOf(editingAssignment?.title.orEmpty()) }
        var desc by remember(editingAssignment) { mutableStateOf(editingAssignment?.description.orEmpty()) }
        var maxScore by remember(editingAssignment) { mutableStateOf((editingAssignment?.maxScore ?: 100).toString()) }
        var daysUntilDue by remember { mutableStateOf("7") }
        var published by remember(editingAssignment) { mutableStateOf(editingAssignment?.isPublished ?: true) }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text(if (editingAssignment == null) "Create Assignment" else "Edit Assignment") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Instructions") }, minLines = 2)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = maxScore, onValueChange = { maxScore = it }, label = { Text("Max Score") }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(value = daysUntilDue, onValueChange = { daysUntilDue = it }, label = { Text("Due in days") }, modifier = Modifier.weight(1f), singleLine = true)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = published, onCheckedChange = { published = it })
                        Text("Published")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val days = daysUntilDue.toLongOrNull()
                    val dueAt = if (days != null && days > 0) System.currentTimeMillis() + days * 86_400_000L else editingAssignment?.dueAt
                    scope.launch {
                        val res = assignmentRepository.saveAssignment(
                            userRole, userId, userEmail, course.id, editingAssignment?.id,
                            null, title, desc, dueAt, maxScore.toIntOrNull() ?: 100, published
                        )
                        when (res) {
                            is LmsResult.Success -> { isError = false; feedback = "Assignment saved."; showCreateDialog = false }
                            is LmsResult.Failure -> { isError = true; feedback = res.message }
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") } }
        )
    }

    submitTarget?.let { (target, existingSubmission) ->
        val isResubmit = existingSubmission != null
        var text by remember(target.id, existingSubmission?.id, existingSubmission?.updatedAt) {
            mutableStateOf(existingSubmission?.submissionText.orEmpty())
        }
        var attachmentUrl by remember(target.id, existingSubmission?.id, existingSubmission?.updatedAt) {
            mutableStateOf(existingSubmission?.attachmentUrl.orEmpty())
        }
        var attachmentName by remember(target.id, existingSubmission?.id, existingSubmission?.updatedAt) {
            mutableStateOf(existingSubmission?.attachmentName.orEmpty())
        }
        var isSubmitting by remember(target.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!isSubmitting) submitTarget = null },
            title = { Text(if (isResubmit) "Resubmit: ${target.title}" else "Submit: ${target.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isResubmit) {
                        Text(
                            text = "Updating your existing ${existingSubmission.status} submission.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SteelBlue
                        )
                    }
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text("Submission text") },
                        minLines = 3,
                        enabled = !isSubmitting
                    )
                    OutlinedTextField(
                        value = attachmentUrl,
                        onValueChange = { attachmentUrl = it },
                        label = { Text("HTTPS Attachment URL (optional)") },
                        singleLine = true,
                        enabled = !isSubmitting
                    )
                    OutlinedTextField(
                        value = attachmentName,
                        onValueChange = { attachmentName = it },
                        label = { Text("Attachment label (optional)") },
                        singleLine = true,
                        enabled = !isSubmitting
                    )
                    Text(
                        text = "Direct binary file upload is unavailable (Supabase Storage is not configured). Share a validated HTTPS link instead.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !isSubmitting,
                    onClick = {
                        if (isSubmitting) return@Button
                        isSubmitting = true
                        scope.launch {
                            try {
                                val res = assignmentRepository.submitAssignment(
                                    userEmail, userId, target.id, text,
                                    attachmentUrl.ifBlank { null }, attachmentName.ifBlank { null }
                                )
                                when (res) {
                                    is LmsResult.Success -> {
                                        isError = false
                                        feedback = if (isResubmit) "Assignment resubmitted." else "Assignment submitted."
                                        submitTarget = null
                                    }
                                    is LmsResult.Failure -> {
                                        isError = true
                                        feedback = res.message
                                    }
                                }
                            } finally {
                                isSubmitting = false
                            }
                        }
                    }
                ) {
                    Text(
                        when {
                            isSubmitting -> "Saving..."
                            isResubmit -> "Resubmit"
                            else -> "Submit"
                        }
                    )
                }
            },
            dismissButton = {
                TextButton(enabled = !isSubmitting, onClick = { submitTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun AssignmentCard(
    assignment: AssignmentEntity,
    assignmentRepository: AssignmentRepository,
    userEmail: String,
    canManage: Boolean,
    dateFormat: SimpleDateFormat,
    onEdit: () -> Unit,
    onSubmit: (AssignmentSubmissionEntity?) -> Unit,
    onReview: () -> Unit,
    isReviewExpanded: Boolean,
    actorRole: String?,
    actorUserId: String?,
    onFeedback: (String, Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val mySubs by assignmentRepository.observeStudentSubmissions(assignment.id, userEmail)
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)
    var gradingTarget by remember { mutableStateOf<AssignmentSubmissionEntity?>(null) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = PureWhite,
        border = BorderStroke(1.dp, OutlineBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(assignment.title, fontWeight = FontWeight.Bold, color = NavyAbyss, modifier = Modifier.weight(1f))
                Text(
                    if (assignment.isPublished) "Max ${assignment.maxScore}" else "Draft",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (assignment.isPublished) SteelBlue else DangerRed,
                    fontWeight = FontWeight.Bold
                )
            }
            if (assignment.description.isNotBlank()) {
                Text(assignment.description, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
            }
            assignment.dueAt?.let {
                Text("Due: ${dateFormat.format(Date(it))}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
            mySubs.firstOrNull()?.let { latest ->
                Surface(color = SurfaceTint, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            "Your status: ${latest.status.uppercase()}${latest.score?.let { " • Score: $it/${assignment.maxScore}" } ?: ""}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (latest.status == SubmissionStatus.GRADED) SuccessGreen else RoyalNavy,
                            fontWeight = FontWeight.Bold
                        )
                        latest.feedback?.takeIf { it.isNotBlank() }?.let {
                            Text("Feedback: $it", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!canManage) {
                    val latest = mySubs.firstOrNull()
                    val isGraded = latest?.status == SubmissionStatus.GRADED
                    Button(
                        onClick = { onSubmit(latest) },
                        enabled = !isGraded
                    ) {
                        Text(
                            when {
                                isGraded -> "Graded"
                                latest != null -> "Resubmit"
                                else -> "Submit"
                            }
                        )
                    }
                } else {
                    TextButton(onClick = onEdit) { Text("Edit") }
                    TextButton(onClick = onReview) { Text(if (isReviewExpanded) "Hide Submissions" else "Review Submissions") }
                }
            }

            if (canManage && isReviewExpanded) {
                val allSubs by assignmentRepository.observeAllSubmissionsForAssignment(assignment.id)
                    .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)
                HorizontalDivider(color = OutlineBorder)
                if (allSubs.isEmpty()) {
                    Text("No submissions received yet.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                } else {
                    allSubs.forEach { sub ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(sub.userEmail, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                                Text(sub.submissionText.ifBlank { sub.attachmentUrl.orEmpty() }, maxLines = 2, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                Text("${sub.status.uppercase()}${sub.score?.let { " • $it/${assignment.maxScore}" } ?: ""}", style = MaterialTheme.typography.labelSmall, color = SteelBlue)
                            }
                            TextButton(onClick = { gradingTarget = sub }) { Text("Grade") }
                        }
                    }
                }
            }
        }
    }

    gradingTarget?.let { sub ->
        var scoreStr by remember(sub) { mutableStateOf(sub.score?.toString().orEmpty()) }
        var feedbackText by remember(sub) { mutableStateOf(sub.feedback.orEmpty()) }
        AlertDialog(
            onDismissRequest = { gradingTarget = null },
            title = { Text("Grade ${sub.userEmail}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(sub.submissionText, style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = scoreStr, onValueChange = { scoreStr = it }, label = { Text("Score (0–${assignment.maxScore})") }, singleLine = true)
                    OutlinedTextField(value = feedbackText, onValueChange = { feedbackText = it }, label = { Text("Feedback") }, minLines = 2)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val s = scoreStr.toIntOrNull()
                    if (s == null) {
                        onFeedback("Enter a valid numeric score.", true)
                    } else {
                        scope.launch {
                            when (val res = assignmentRepository.gradeSubmission(actorRole, actorUserId, userEmail, sub.id, s, feedbackText, SubmissionStatus.GRADED)) {
                                is LmsResult.Success -> { onFeedback("Submission graded.", false); gradingTarget = null }
                                is LmsResult.Failure -> onFeedback(res.message, true)
                            }
                        }
                    }
                }) { Text("Save Grade") }
            },
            dismissButton = { TextButton(onClick = { gradingTarget = null }) { Text("Cancel") } }
        )
    }
}
