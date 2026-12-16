package com.example.learnhub.ui.lms

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.learnhub.LearnHubTopBar
import com.example.learnhub.auth.AuthRoles
import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.lms.AnnouncementAudience
import com.example.learnhub.lms.AnnouncementRepository
import com.example.learnhub.lms.AnnouncementStatus
import com.example.learnhub.lms.LmsAuthorization
import com.example.learnhub.lms.LmsResult
import com.example.learnhub.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LmsAnnouncementsScreen(
    courses: List<CourseEntity>,
    enrolledCourseIds: Set<String>,
    announcementRepository: AnnouncementRepository,
    actorRole: String?,
    actorUserId: String?,
    actorEmail: String?,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val allAnnouncements by announcementRepository.observeAll()
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)
    val managedCourseIds = remember(courses, actorRole, actorUserId, actorEmail) {
        courses.filter { LmsAuthorization.canManageCourse(actorRole, actorUserId, actorEmail, it) }.map { it.id }.toSet()
    }
    val canCreate = AuthRoles.isAdmin(actorRole) || (AuthRoles.isFacultyOrInstructor(actorRole) && managedCourseIds.isNotEmpty())

    var searchQuery by remember { mutableStateOf("") }
    var audienceFilter by remember { mutableStateOf<String?>(null) }
    var detailTarget by remember { mutableStateOf<AnnouncementEntity?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingTarget by remember { mutableStateOf<AnnouncementEntity?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    val fmt = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()) }

    val visible = remember(
        allAnnouncements,
        searchQuery,
        audienceFilter,
        enrolledCourseIds,
        managedCourseIds,
        actorRole,
        actorUserId
    ) {
        if (actorUserId.isNullOrBlank()) {
            emptyList()
        } else {
            allAnnouncements.filter { a ->
                LmsAuthorization.canViewAnnouncement(actorRole, actorUserId, enrolledCourseIds, managedCourseIds, a) &&
                    (audienceFilter == null || a.targetAudience.equals(audienceFilter, ignoreCase = true)) &&
                    (searchQuery.isBlank() ||
                        a.title.contains(searchQuery, ignoreCase = true) ||
                        a.message.contains(searchQuery, ignoreCase = true) ||
                        a.courseTitle.contains(searchQuery, ignoreCase = true))
            }
        }
    }

    Scaffold(
        containerColor = AppBackground,
        floatingActionButton = {
            if (canCreate) {
                ExtendedFloatingActionButton(
                    onClick = { editingTarget = null; showCreateDialog = true },
                    containerColor = RoyalNavy,
                    contentColor = PureWhite
                ) { Text("+ Announce") }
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
                title = "Announcements",
                subtitle = "${visible.size} visible notices",
                onBack = onBack
            )
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Search announcements") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = audienceFilter == null, onClick = { audienceFilter = null }, label = { Text("All") })
                AnnouncementAudience.VALUES.forEach { aud ->
                    FilterChip(
                        selected = audienceFilter == aud,
                        onClick = { audienceFilter = aud },
                        label = { Text(aud.replaceFirstChar { it.uppercase() }) }
                    )
                }
            }
            feedback?.let { Text(it, color = if (isError) DangerRed else SuccessGreen, style = MaterialTheme.typography.bodySmall) }

            if (visible.isEmpty()) {
                Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = SurfaceTint, border = BorderStroke(1.dp, OutlineBorder)) {
                    Text("No announcements match your filters.", modifier = Modifier.padding(20.dp))
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 96.dp)) {
                    items(visible, key = { it.id }) { a ->
                        val course = a.courseId?.let { id -> courses.firstOrNull { it.id == id } }
                        val canEdit = LmsAuthorization.canManageAnnouncement(actorRole, actorUserId, actorEmail, a, course)
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable {
                                detailTarget = a
                                scope.launch { announcementRepository.markAsRead(a.id) }
                            },
                            shape = RoundedCornerShape(16.dp),
                            color = if (a.isRead) PureWhite else SurfaceTint,
                            border = BorderStroke(1.dp, OutlineBorder)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(a.title, fontWeight = FontWeight.Bold, color = NavyAbyss, modifier = Modifier.weight(1f))
                                    Text(
                                        "${a.targetAudience.uppercase()} • ${a.status.uppercase()}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SteelBlue,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(a.message, maxLines = 2, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                                Text(
                                    "${a.courseTitle.ifBlank { "Global" }} • ${fmt.format(Date(a.publishedAt ?: a.date))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                                if (canEdit) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = { editingTarget = a; showCreateDialog = true }) { Text("Edit") }
                                        TextButton(
                                            colors = ButtonDefaults.textButtonColors(contentColor = DangerRed),
                                            onClick = {
                                                scope.launch {
                                                    when (val r = announcementRepository.deleteAnnouncement(actorRole, actorUserId, actorEmail, a.id)) {
                                                        is LmsResult.Success -> { isError = false; feedback = "Announcement deleted." }
                                                        is LmsResult.Failure -> { isError = true; feedback = r.message }
                                                    }
                                                }
                                            }
                                        ) { Text("Delete") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    detailTarget?.let { a ->
        AlertDialog(
            onDismissRequest = { detailTarget = null },
            title = { Text(a.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(a.message)
                    Text("Audience: ${a.targetAudience} • Scope: ${a.courseTitle.ifBlank { "Global" }}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Text(fmt.format(Date(a.publishedAt ?: a.date)), style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            },
            confirmButton = { TextButton(onClick = { detailTarget = null }) { Text("Close") } }
        )
    }

    if (showCreateDialog) {
        val isAdmin = AuthRoles.isAdmin(actorRole)
        val allowedAudiences = if (isAdmin) AnnouncementAudience.VALUES else listOf(AnnouncementAudience.COURSE)
        var title by remember(editingTarget) { mutableStateOf(editingTarget?.title.orEmpty()) }
        var message by remember(editingTarget) { mutableStateOf(editingTarget?.message.orEmpty()) }
        var audience by remember(editingTarget) { mutableStateOf(editingTarget?.targetAudience ?: allowedAudiences.first()) }
        var selectedCourseId by remember(editingTarget) {
            mutableStateOf(editingTarget?.courseId ?: courses.firstOrNull { it.id in managedCourseIds }?.id)
        }
        var status by remember(editingTarget) { mutableStateOf(editingTarget?.status ?: AnnouncementStatus.PUBLISHED) }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text(if (editingTarget == null) "New Announcement" else "Edit Announcement") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(value = message, onValueChange = { message = it }, label = { Text("Message") }, minLines = 3)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        allowedAudiences.forEach { aud ->
                            FilterChip(selected = audience == aud, onClick = { audience = aud }, label = { Text(aud.uppercase()) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AnnouncementStatus.ALL.forEach { st ->
                            FilterChip(selected = status == st, onClick = { status = st }, label = { Text(st.uppercase()) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        val courseIdArg = if (audience == AnnouncementAudience.COURSE) selectedCourseId else null
                        val res = if (editingTarget == null) {
                            announcementRepository.createAnnouncement(actorRole, actorUserId, actorEmail, title, message, audience, courseIdArg, status)
                        } else {
                            announcementRepository.updateAnnouncement(actorRole, actorUserId, actorEmail, editingTarget!!.id, title, message, audience, courseIdArg, status)
                        }
                        when (res) {
                            is LmsResult.Success -> { isError = false; feedback = "Announcement saved."; showCreateDialog = false }
                            is LmsResult.Failure -> { isError = true; feedback = res.message }
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") } }
        )
    }
}
