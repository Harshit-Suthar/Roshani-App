package com.example.learnhub.ui.lms

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.learnhub.LearnHubTopBar
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.phase3.AssignmentEntity
import com.example.learnhub.data.phase3.AssignmentSubmissionEntity
import com.example.learnhub.files.FileTransferManager
import com.example.learnhub.files.FileTransferStatus
import com.example.learnhub.files.FileValidationPolicy
import com.example.learnhub.files.FileValidator
import com.example.learnhub.files.ValidatedFileDraft
import com.example.learnhub.lms.AssignmentRepository
import com.example.learnhub.lms.LmsResult
import com.example.learnhub.lms.SubmissionStatus
import com.example.learnhub.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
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
    fileTransferManager: FileTransferManager? = null,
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
                            fileTransferManager = fileTransferManager,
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
        val context = LocalContext.current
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
        var stagedDrafts by remember(target.id, existingSubmission?.id) {
            mutableStateOf<List<ValidatedFileDraft>>(emptyList())
        }
        var fileValidationError by remember(target.id) { mutableStateOf<String?>(null) }
        var isSubmitting by remember(target.id) { mutableStateOf(false) }

        val pickAttachmentLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                fileValidationError = null
                when (val validated = FileValidator.stageFromContentUri(
                    context = context,
                    uri = uri,
                    ownerUserId = userId.orEmpty(),
                    policy = FileValidationPolicy.ASSIGNMENT_ATTACHMENT
                )) {
                    is LmsResult.Success -> {
                        stagedDrafts = stagedDrafts + validated.data
                    }
                    is LmsResult.Failure -> {
                        fileValidationError = validated.message
                    }
                }
            }
        }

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
                    if (fileTransferManager != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                enabled = !isSubmitting,
                                onClick = {
                                    pickAttachmentLauncher.launch(
                                        FileValidationPolicy.ASSIGNMENT_PICKER_MIME_TYPES
                                    )
                                }
                            ) {
                                Text("Attach File")
                            }
                            if (stagedDrafts.isNotEmpty()) {
                                Text(
                                    "${stagedDrafts.size} file(s) staged",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RoyalNavy
                                )
                            }
                        }
                        fileValidationError?.let { err ->
                            Text(err, style = MaterialTheme.typography.bodySmall, color = DangerRed)
                        }
                        stagedDrafts.forEach { draft ->
                            Surface(
                                color = SurfaceTint,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${draft.originalFileName} (${(draft.fileSizeBytes / 1024).coerceAtLeast(1)} KB)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = NavyAbyss,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        enabled = !isSubmitting,
                                        onClick = {
                                            runCatching { draft.stagedFile.delete() }
                                            stagedDrafts = stagedDrafts.filterNot { it.fileUuid == draft.fileUuid }
                                        }
                                    ) {
                                        Text("Remove", color = DangerRed)
                                    }
                                }
                            }
                        }
                    }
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
                                if (stagedDrafts.isNotEmpty() && fileTransferManager != null) {
                                    var allSucceeded = true
                                    var failureMsg = ""
                                    for (draft in stagedDrafts) {
                                        when (
                                            val enqueued = fileTransferManager.enqueueAssignmentAttachmentUpload(
                                                userEmail = userEmail,
                                                userId = userId,
                                                assignmentId = target.id,
                                                submissionText = text,
                                                draft = draft
                                            )
                                        ) {
                                            is LmsResult.Success -> Unit
                                            is LmsResult.Failure -> {
                                                allSucceeded = false
                                                failureMsg = enqueued.message
                                                break
                                            }
                                        }
                                    }
                                    if (allSucceeded) {
                                        isError = false
                                        feedback = if (isResubmit) {
                                            "Assignment resubmitted with ${stagedDrafts.size} queued attachment(s)."
                                        } else {
                                            "Assignment submitted with ${stagedDrafts.size} queued attachment(s)."
                                        }
                                        submitTarget = null
                                    } else {
                                        isError = true
                                        feedback = failureMsg
                                    }
                                } else {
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
    fileTransferManager: FileTransferManager?,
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mySubs by assignmentRepository.observeStudentSubmissions(assignment.id, userEmail)
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)
    val myTransfers by remember(fileTransferManager, actorUserId, assignment.id) {
        fileTransferManager?.observeTransfersForAssignment(actorUserId, assignment.id)
            ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)
    var gradingTarget by remember { mutableStateOf<AssignmentSubmissionEntity?>(null) }
    var downloadingSubmissionId by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }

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
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Your status: ${latest.status.uppercase()}${latest.score?.let { " • Score: $it/${assignment.maxScore}" } ?: ""}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (latest.status == SubmissionStatus.GRADED) SuccessGreen else RoyalNavy,
                            fontWeight = FontWeight.Bold
                        )
                        latest.attachmentName?.takeIf { it.isNotBlank() }?.let { attName ->
                            Text("Attachment: $attName", style = MaterialTheme.typography.bodySmall, color = NavyAbyss)
                        }
                        latest.feedback?.takeIf { it.isNotBlank() }?.let {
                            Text("Feedback: $it", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                    }
                }
            }
            if (!canManage && myTransfers.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    myTransfers.forEach { transfer ->
                        Surface(
                            color = SurfaceTint,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            transfer.originalFileName,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = NavyAbyss
                                        )
                                        Text(
                                            "Upload: ${transfer.status}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = when (transfer.status) {
                                                FileTransferStatus.SYNCED,
                                                FileTransferStatus.UPLOADED -> SuccessGreen
                                                FileTransferStatus.FAILED -> DangerRed
                                                else -> SteelBlue
                                            }
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (transfer.status == FileTransferStatus.FAILED || transfer.status == FileTransferStatus.RETRY_SCHEDULED) {
                                            TextButton(onClick = {
                                                val uid = actorUserId ?: return@TextButton
                                                scope.launch {
                                                    when (val r = fileTransferManager?.retryTransfer(uid, transfer.id)) {
                                                        is LmsResult.Success -> onFeedback("Attachment retry queued.", false)
                                                        is LmsResult.Failure -> onFeedback(r.message, true)
                                                        null -> Unit
                                                    }
                                                }
                                            }) { Text("Retry") }
                                        }
                                        if (transfer.status != FileTransferStatus.UPLOADING) {
                                            TextButton(onClick = {
                                                val uid = actorUserId ?: return@TextButton
                                                scope.launch {
                                                    fileTransferManager?.cancelOrDeleteTransfer(uid, transfer.id, deleteRemote = false)
                                                    onFeedback("Removed queued attachment.", false)
                                                }
                                            }) { Text("Remove", color = DangerRed) }
                                        }
                                    }
                                }
                                if (transfer.status == FileTransferStatus.UPLOADING) {
                                    LinearProgressIndicator(
                                        progress = { transfer.progress.coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                transfer.lastErrorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                                    Text(err, style = MaterialTheme.typography.labelSmall, color = DangerRed)
                                }
                            }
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
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(sub.userEmail, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                                    Text(sub.submissionText.ifBlank { sub.attachmentUrl.orEmpty() }, maxLines = 2, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    sub.attachmentName?.takeIf { it.isNotBlank() }?.let { att ->
                                        Text("File: $att", style = MaterialTheme.typography.labelSmall, color = NavyAbyss)
                                    }
                                    Text("${sub.status.uppercase()}${sub.score?.let { " • $it/${assignment.maxScore}" } ?: ""}", style = MaterialTheme.typography.labelSmall, color = SteelBlue)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (fileTransferManager != null && !sub.attachmentUrl.isNullOrBlank()) {
                                        TextButton(
                                            enabled = downloadingSubmissionId != sub.id,
                                            onClick = {
                                                val uid = actorUserId.orEmpty()
                                                val parsed = parseStorageReference(sub.attachmentUrl)
                                                downloadingSubmissionId = sub.id
                                                downloadProgress = 0f
                                                scope.launch {
                                                    try {
                                                        val targetDir = File(context.cacheDir, "submission_downloads")
                                                        when (
                                                            val res = fileTransferManager.downloadFile(
                                                                ownerUserId = uid,
                                                                bucket = parsed?.first,
                                                                objectPath = parsed?.second,
                                                                fileName = sub.attachmentName ?: "submission_${sub.id}",
                                                                targetDir = targetDir,
                                                                onProgress = { p -> downloadProgress = p }
                                                            )
                                                        ) {
                                                            is LmsResult.Success -> onFeedback("Downloaded ${res.data.name}", false)
                                                            is LmsResult.Failure -> onFeedback(res.message, true)
                                                        }
                                                    } finally {
                                                        downloadingSubmissionId = null
                                                    }
                                                }
                                            }
                                        ) {
                                            Text(if (downloadingSubmissionId == sub.id) "Downloading..." else "Download")
                                        }
                                    }
                                    TextButton(onClick = { gradingTarget = sub }) { Text("Grade") }
                                }
                            }
                            if (downloadingSubmissionId == sub.id) {
                                LinearProgressIndicator(
                                    progress = { downloadProgress.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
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

private fun parseStorageReference(url: String?): Pair<String, String>? {
    if (url.isNullOrBlank()) return null
    val marker = "/storage/v1/object/"
    val idx = url.indexOf(marker)
    if (idx < 0) return null
    val rest = url.substring(idx + marker.length).trimStart('/')
    val parts = rest.split('/', limit = 3)
    return when {
        parts.size == 3 && (parts[0] == "authenticated" || parts[0] == "public" || parts[0] == "sign") ->
            parts[1] to parts[2]
        parts.size >= 2 ->
            parts[0] to rest.substringAfter('/')
        else -> null
    }
}

