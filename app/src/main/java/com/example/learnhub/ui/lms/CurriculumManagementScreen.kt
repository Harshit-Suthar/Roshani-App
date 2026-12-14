package com.example.learnhub.ui.lms

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.learnhub.LearnHubTopBar
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.phase3.CourseSectionEntity
import com.example.learnhub.data.phase3.LessonEntity
import com.example.learnhub.lms.CurriculumRepository
import com.example.learnhub.lms.LessonType
import com.example.learnhub.lms.LmsResult
import com.example.learnhub.lms.ResourceType
import com.example.learnhub.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun CurriculumManagementScreen(
    course: CourseEntity,
    curriculumRepository: CurriculumRepository,
    actorRole: String?,
    actorUserId: String?,
    actorEmail: String?,
    onPreviewLesson: (LessonEntity) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val sections by curriculumRepository.observeSections(course.id, includeUnpublished = true)
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)
    val lessons by curriculumRepository.observeLessons(course.id, includeUnpublished = true)
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)

    var feedback by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    var showSectionDialog by remember { mutableStateOf(false) }
    var editingSection by remember { mutableStateOf<CourseSectionEntity?>(null) }

    var showLessonDialogForSection by remember { mutableStateOf<CourseSectionEntity?>(null) }
    var editingLesson by remember { mutableStateOf<LessonEntity?>(null) }

    var showResourceDialogForLesson by remember { mutableStateOf<LessonEntity?>(null) }
    var sectionToDelete by remember { mutableStateOf<CourseSectionEntity?>(null) }
    var lessonToDelete by remember { mutableStateOf<LessonEntity?>(null) }

    Scaffold(
        containerColor = AppBackground,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    editingSection = null
                    showSectionDialog = true
                },
                containerColor = RoyalNavy,
                contentColor = PureWhite
            ) {
                Text("+ Add Section", fontWeight = FontWeight.SemiBold)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AppBackground)
                .statusBarsPadding()
                .padding(padding)
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            LearnHubTopBar(
                title = "Curriculum",
                subtitle = "${course.title} • ${sections.size} sections, ${lessons.size} lessons",
                onBack = onBack
            )

            feedback?.let { msg ->
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    color = if (isError) DangerRed.copy(alpha = 0.12f) else SuccessGreen.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = msg,
                        color = if (isError) DangerRed else SuccessGreen,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (sections.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = SurfaceTint,
                    border = BorderStroke(1.dp, OutlineBorder)
                ) {
                    Text(
                        text = "No sections yet. Tap '+ Add Section' to organize lessons and resources.",
                        color = TextPrimary,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 96.dp)
                ) {
                    itemsIndexed(sections, key = { _, s -> s.id }) { sIndex, section ->
                        val sectionLessons = lessons.filter { it.sectionId == section.id }
                            .sortedBy { it.sortOrder }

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
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${sIndex + 1}. ${section.title}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = NavyAbyss
                                        )
                                        if (section.description.isNotBlank()) {
                                            Text(
                                                text = section.description,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TextSecondary
                                            )
                                        }
                                    }
                                    Surface(
                                        color = if (section.isPublished) SuccessGreen.copy(alpha = 0.14f) else DangerRed.copy(alpha = 0.12f),
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text(
                                            text = if (section.isPublished) "Published" else "Draft",
                                            color = if (section.isPublished) SuccessGreen else DangerRed,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(
                                        enabled = sIndex > 0,
                                        onClick = {
                                            val ids = sections.map { it.id }.toMutableList()
                                            val item = ids.removeAt(sIndex)
                                            ids.add(sIndex - 1, item)
                                            scope.launch {
                                                curriculumRepository.reorderSections(actorRole, actorUserId, actorEmail, course.id, ids)
                                            }
                                        }
                                    ) { Text("↑ Up") }
                                    TextButton(
                                        enabled = sIndex < sections.lastIndex,
                                        onClick = {
                                            val ids = sections.map { it.id }.toMutableList()
                                            val item = ids.removeAt(sIndex)
                                            ids.add(sIndex + 1, item)
                                            scope.launch {
                                                curriculumRepository.reorderSections(actorRole, actorUserId, actorEmail, course.id, ids)
                                            }
                                        }
                                    ) { Text("↓ Down") }
                                    TextButton(onClick = {
                                        editingSection = section
                                        showSectionDialog = true
                                    }) { Text("Edit") }
                                    TextButton(onClick = {
                                        editingLesson = null
                                        showLessonDialogForSection = section
                                    }) { Text("+ Lesson") }
                                    TextButton(
                                        onClick = { sectionToDelete = section },
                                        colors = ButtonDefaults.textButtonColors(contentColor = DangerRed)
                                    ) { Text("Delete") }
                                }

                                HorizontalDivider(color = OutlineBorder)

                                if (sectionLessons.isEmpty()) {
                                    Text(
                                        text = "No lessons in this section yet.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                } else {
                                    sectionLessons.forEachIndexed { lIndex, lesson ->
                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(12.dp),
                                            color = SurfaceTint,
                                            border = BorderStroke(1.dp, OutlineBorder)
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = "${lIndex + 1}. ${lesson.title}",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = NavyAbyss,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    Text(
                                                        text = "${lesson.lessonType.uppercase()}${if (lesson.isPreview) " • PREVIEW" else ""}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = SteelBlue,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    TextButton(
                                                        enabled = lIndex > 0,
                                                        onClick = {
                                                            val ids = sectionLessons.map { it.id }.toMutableList()
                                                            val item = ids.removeAt(lIndex)
                                                            ids.add(lIndex - 1, item)
                                                            scope.launch {
                                                                curriculumRepository.reorderLessons(actorRole, actorUserId, actorEmail, course.id, ids)
                                                            }
                                                        }
                                                    ) { Text("↑") }
                                                    TextButton(
                                                        enabled = lIndex < sectionLessons.lastIndex,
                                                        onClick = {
                                                            val ids = sectionLessons.map { it.id }.toMutableList()
                                                            val item = ids.removeAt(lIndex)
                                                            ids.add(lIndex + 1, item)
                                                            scope.launch {
                                                                curriculumRepository.reorderLessons(actorRole, actorUserId, actorEmail, course.id, ids)
                                                            }
                                                        }
                                                    ) { Text("↓") }
                                                    TextButton(onClick = { onPreviewLesson(lesson) }) { Text("View") }
                                                    TextButton(onClick = {
                                                        editingLesson = lesson
                                                        showLessonDialogForSection = section
                                                    }) { Text("Edit") }
                                                    TextButton(onClick = { showResourceDialogForLesson = lesson }) { Text("+ Resource") }
                                                    TextButton(
                                                        onClick = { lessonToDelete = lesson },
                                                        colors = ButtonDefaults.textButtonColors(contentColor = DangerRed)
                                                    ) { Text("Del") }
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
        }
    }

    if (showSectionDialog) {
        var title by remember(editingSection) { mutableStateOf(editingSection?.title.orEmpty()) }
        var desc by remember(editingSection) { mutableStateOf(editingSection?.description.orEmpty()) }
        var published by remember(editingSection) { mutableStateOf(editingSection?.isPublished ?: true) }
        AlertDialog(
            onDismissRequest = { showSectionDialog = false },
            title = { Text(if (editingSection == null) "Add Section" else "Edit Section") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = published, onCheckedChange = { published = it })
                        Text("Published")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        val res = curriculumRepository.saveSection(
                            actorRole, actorUserId, actorEmail, course.id,
                            editingSection?.id, title, desc, published
                        )
                        when (res) {
                            is LmsResult.Success -> {
                                isError = false; feedback = "Section saved."
                                showSectionDialog = false
                            }
                            is LmsResult.Failure -> {
                                isError = true; feedback = res.message
                            }
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showSectionDialog = false }) { Text("Cancel") } }
        )
    }

    showLessonDialogForSection?.let { section ->
        var title by remember(editingLesson) { mutableStateOf(editingLesson?.title.orEmpty()) }
        var desc by remember(editingLesson) { mutableStateOf(editingLesson?.description.orEmpty()) }
        var lessonType by remember(editingLesson) { mutableStateOf(editingLesson?.lessonType ?: LessonType.VIDEO) }
        var content by remember(editingLesson) { mutableStateOf(editingLesson?.content.orEmpty()) }
        var mediaUrl by remember(editingLesson) { mutableStateOf(editingLesson?.mediaUrl.orEmpty()) }
        var duration by remember(editingLesson) { mutableStateOf(editingLesson?.duration.orEmpty()) }
        var isPublished by remember(editingLesson) { mutableStateOf(editingLesson?.isPublished ?: true) }
        var isPreview by remember(editingLesson) { mutableStateOf(editingLesson?.isPreview ?: false) }

        AlertDialog(
            onDismissRequest = { showLessonDialogForSection = null },
            title = { Text(if (editingLesson == null) "Add Lesson to ${section.title}" else "Edit Lesson") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Lesson title") }, singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Summary") })
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LessonType.ALL.forEach { t ->
                            FilterChip(
                                selected = lessonType == t,
                                onClick = { lessonType = t },
                                label = { Text(t.replaceFirstChar { it.uppercase() }) }
                            )
                        }
                    }
                    OutlinedTextField(value = duration, onValueChange = { duration = it }, label = { Text("Duration (e.g. 12 min)") }, singleLine = true)
                    OutlinedTextField(value = mediaUrl, onValueChange = { mediaUrl = it }, label = { Text("HTTPS Media / Document URL (optional)") }, singleLine = true)
                    OutlinedTextField(value = content, onValueChange = { content = it }, label = { Text("Lesson text / notes") }, minLines = 3)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = isPublished, onCheckedChange = { isPublished = it })
                        Text("Published")
                        Spacer(Modifier.width(12.dp))
                        Checkbox(checked = isPreview, onCheckedChange = { isPreview = it })
                        Text("Preview")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        val res = curriculumRepository.saveLesson(
                            actorRole, actorUserId, actorEmail, course.id, section.id,
                            editingLesson?.id, title, desc, lessonType, content,
                            mediaUrl.ifBlank { null }, duration, isPublished, isPreview
                        )
                        when (res) {
                            is LmsResult.Success -> {
                                isError = false; feedback = "Lesson saved."
                                showLessonDialogForSection = null
                            }
                            is LmsResult.Failure -> {
                                isError = true; feedback = res.message
                            }
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showLessonDialogForSection = null }) { Text("Cancel") } }
        )
    }

    showResourceDialogForLesson?.let { lesson ->
        var rTitle by remember { mutableStateOf("") }
        var rUrl by remember { mutableStateOf("") }
        var rType by remember { mutableStateOf(ResourceType.LINK) }
        AlertDialog(
            onDismissRequest = { showResourceDialogForLesson = null },
            title = { Text("Add Resource: ${lesson.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = rTitle, onValueChange = { rTitle = it }, label = { Text("Resource title") }, singleLine = true)
                    OutlinedTextField(value = rUrl, onValueChange = { rUrl = it }, label = { Text("HTTPS URL") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ResourceType.ALL.forEach { t ->
                            FilterChip(selected = rType == t, onClick = { rType = t }, label = { Text(t.uppercase()) })
                        }
                    }
                    Text(
                        text = "Direct binary file upload is unavailable (Supabase Storage is not configured). Attach a validated HTTPS link instead.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        val res = curriculumRepository.addResource(
                            actorRole, actorUserId, actorEmail, course.id, lesson.id,
                            rTitle, rType, rUrl
                        )
                        when (res) {
                            is LmsResult.Success -> {
                                isError = false; feedback = "Resource attached."
                                showResourceDialogForLesson = null
                            }
                            is LmsResult.Failure -> {
                                isError = true; feedback = res.message
                            }
                        }
                    }
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showResourceDialogForLesson = null }) { Text("Cancel") } }
        )
    }

    sectionToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { sectionToDelete = null },
            title = { Text("Delete section?") },
            text = { Text("Deleting '${target.title}' removes its lessons and resources.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                    onClick = {
                        scope.launch {
                            curriculumRepository.deleteSection(actorRole, actorUserId, actorEmail, course.id, target.id)
                            sectionToDelete = null
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { sectionToDelete = null }) { Text("Cancel") } }
        )
    }

    lessonToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { lessonToDelete = null },
            title = { Text("Delete lesson?") },
            text = { Text("Delete '${target.title}' and its attached resources?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                    onClick = {
                        scope.launch {
                            curriculumRepository.deleteLesson(actorRole, actorUserId, actorEmail, course.id, target.id)
                            lessonToDelete = null
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { lessonToDelete = null }) { Text("Cancel") } }
        )
    }
}
