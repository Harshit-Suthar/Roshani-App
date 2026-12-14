package com.example.learnhub

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.lms.CourseStatus
import com.example.learnhub.lms.EnrollmentType
import com.example.learnhub.ui.theme.*

@Composable
fun CourseManagementScreen(
    courses: List<CourseEntity>,
    onAddCourse: (
        String, String, String, String, String
    ) -> Unit,
    onUpdateCourse: (
        String, String, String, String, String, String
    ) -> Unit,
    onArchiveCourse: (CourseEntity) -> Unit,
    onRestoreCourse: (CourseEntity) -> Unit,
    onBack: () -> Unit,
    onUpdateCourseMetadata: ((String, String, String, String, String, String, String, String?, String) -> Unit)? = null,
    onOpenCurriculum: ((CourseEntity) -> Unit)? = null,
    onOpenQuizzes: ((CourseEntity) -> Unit)? = null,
    onOpenAssignments: ((CourseEntity) -> Unit)? = null,
    onOpenEnrollments: ((CourseEntity) -> Unit)? = null
) {

    var showDialog by remember { mutableStateOf(false) }
    var courseToArchive by remember {
        mutableStateOf<CourseEntity?>(null)
    }
    var editingCourse by remember {
        mutableStateOf<CourseEntity?>(null)
    }

    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("all") }

    var title by remember { mutableStateOf("") }
    var instructor by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var duration by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var status by remember { mutableStateOf(CourseStatus.PUBLISHED) }
    var thumbnailUrl by remember { mutableStateOf("") }
    var enrollmentType by remember { mutableStateOf(EnrollmentType.OPEN) }

    val filteredCourses = remember(courses, searchQuery, statusFilter) {
        courses.filter { c ->
            val matchesStatus = when (statusFilter) {
                "all" -> true
                "archived" -> c.isArchived
                else -> !c.isArchived && c.status.equals(statusFilter, ignoreCase = true)
            }
            val matchesQuery = searchQuery.isBlank() ||
                c.title.contains(searchQuery, ignoreCase = true) ||
                c.instructor.contains(searchQuery, ignoreCase = true) ||
                c.category.contains(searchQuery, ignoreCase = true)
            matchesStatus && matchesQuery
        }
    }

    Scaffold(
        containerColor = AppBackground,
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingCourse = null
                    title = ""
                    instructor = ""
                    description = ""
                    duration = ""
                    category = ""
                    showDialog = true
                },
                containerColor = RoyalNavy,
                contentColor = PureWhite,
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(
                    text = "+",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    ) { paddingValues ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AppBackground)
                .statusBarsPadding()
                .padding(paddingValues)
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            LearnHubTopBar(
                title = "Course Management",
                subtitle = "${filteredCourses.size} of ${courses.size} courses",
                onBack = onBack
            )

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Search courses") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = learnHubTextFieldColors(),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 12.dp)
            ) {
                listOf("all", CourseStatus.PUBLISHED, CourseStatus.DRAFT, "archived").forEach { st ->
                    FilterChip(
                        selected = statusFilter == st,
                        onClick = { statusFilter = st },
                        label = { Text(st.replaceFirstChar { it.uppercase() }) }
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 80.dp)
            ) {
                if (filteredCourses.isEmpty()) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = SurfaceTint,
                            border = BorderStroke(1.dp, OutlineBorder)
                        ) {
                            Text(
                                text = "No courses available.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = NavyAbyss,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                    }
                }

                items(
                    items = filteredCourses,
                    key = { it.id },
                    contentType = { "managed_course" }
                ) { course ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = if (course.isArchived) SurfaceTint else PureWhite,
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
                                    text = course.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyAbyss,
                                    modifier = Modifier.weight(1f)
                                )

                                Spacer(modifier = Modifier.width(8.dp))

                                if (course.isArchived) {
                                    Surface(
                                        color = DangerRed.copy(alpha = 0.12f),
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text(
                                            text = "Archived",
                                            color = DangerRed,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(6.dp))
                                }

                                Surface(
                                    color = IceSky.copy(alpha = 0.7f),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text(
                                        text = course.duration,
                                        color = RoyalNavy,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Text(
                                text = "Instructor: ${course.instructor}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = "Category: ${course.category}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SteelBlue,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Duration: ${course.duration}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )

                            HorizontalDivider(color = OutlineBorder)

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        editingCourse = course
                                        title = course.title
                                        instructor = course.instructor
                                        description = course.description
                                        duration = course.duration
                                        category = course.category
                                        status = course.status
                                        thumbnailUrl = course.thumbnailUrl.orEmpty()
                                        enrollmentType = course.enrollmentType
                                        showDialog = true
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, SteelBlue),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = SurfaceTint,
                                        contentColor = RoyalNavy
                                    )
                                ) {
                                    Text("Edit", fontWeight = FontWeight.SemiBold)
                                }

                                if (course.isArchived) {
                                    OutlinedButton(
                                        onClick = { onRestoreCourse(course) },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, RoyalNavy),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = IceSky.copy(alpha = 0.4f),
                                            contentColor = RoyalNavy
                                        )
                                    ) {
                                        Text("Restore", fontWeight = FontWeight.SemiBold)
                                    }
                                } else {
                                    TextButton(
                                        onClick = {
                                            courseToArchive = course
                                        },
                                        colors = ButtonDefaults.textButtonColors(
                                            contentColor = DangerRed
                                        )
                                    ) {
                                        Text("Archive", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }

                            if (onOpenCurriculum != null || onOpenQuizzes != null || onOpenAssignments != null || onOpenEnrollments != null) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    onOpenCurriculum?.let { cb ->
                                        TextButton(onClick = { cb(course) }) { Text("Curriculum") }
                                    }
                                    onOpenQuizzes?.let { cb ->
                                        TextButton(onClick = { cb(course) }) { Text("Quizzes") }
                                    }
                                    onOpenAssignments?.let { cb ->
                                        TextButton(onClick = { cb(course) }) { Text("Tasks") }
                                    }
                                    onOpenEnrollments?.let { cb ->
                                        TextButton(onClick = { cb(course) }) { Text("Learners") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = {
                showDialog = false
            },
            containerColor = PureWhite,
            titleContentColor = NavyAbyss,
            title = {
                Text(
                    text = if (editingCourse == null) {
                        "Add Course"
                    } else {
                        "Edit Course"
                    },
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Course Title") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = instructor,
                        onValueChange = { instructor = it },
                        label = { Text("Instructor") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Description") },
                        minLines = 2,
                        shape = RoundedCornerShape(12.dp),
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = duration,
                        onValueChange = { duration = it },
                        label = { Text("Duration") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("Category") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = learnHubTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (editingCourse != null && onUpdateCourseMetadata != null) {
                        OutlinedTextField(
                            value = thumbnailUrl,
                            onValueChange = { thumbnailUrl = it },
                            label = { Text("Thumbnail HTTPS URL (optional)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = learnHubTextFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CourseStatus.ALL.forEach { st ->
                                FilterChip(
                                    selected = status == st,
                                    onClick = { status = st },
                                    label = { Text(st.replaceFirstChar { it.uppercase() }) }
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            EnrollmentType.ALL.forEach { et ->
                                FilterChip(
                                    selected = enrollmentType == et,
                                    onClick = { enrollmentType = et },
                                    label = { Text(et.replace("_", " ").replaceFirstChar { it.uppercase() }) }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (
                            title.isNotBlank() &&
                            instructor.isNotBlank() &&
                            description.isNotBlank() &&
                            duration.isNotBlank() &&
                            category.isNotBlank()
                        ) {
                            val existingCourse = editingCourse

                            if (existingCourse == null) {
                                onAddCourse(
                                    title,
                                    instructor,
                                    description,
                                    duration,
                                    category
                                )
                            } else if (onUpdateCourseMetadata != null) {
                                onUpdateCourseMetadata(
                                    existingCourse.id,
                                    title,
                                    instructor,
                                    description,
                                    duration,
                                    category,
                                    status,
                                    thumbnailUrl.ifBlank { null },
                                    enrollmentType
                                )
                            } else {
                                onUpdateCourse(
                                    existingCourse.id,
                                    title,
                                    instructor,
                                    description,
                                    duration,
                                    category
                                )
                            }

                            showDialog = false
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RoyalNavy,
                        contentColor = PureWhite
                    )
                ) {
                    Text("Save", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = TextSecondary
                    )
                ) {
                    Text("Cancel", fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    courseToArchive?.let { course ->
        AlertDialog(
            onDismissRequest = {
                courseToArchive = null
            },
            containerColor = PureWhite,
            titleContentColor = NavyAbyss,
            title = {
                Text(
                    text = "Archive Course?",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Are you sure you want to archive \"${course.title}\"? Historical enrollments and quiz results will be preserved.",
                    color = TextPrimary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onArchiveCourse(course)
                        courseToArchive = null
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DangerRed,
                        contentColor = PureWhite
                    )
                ) {
                    Text("Archive", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        courseToArchive = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = TextSecondary
                    )
                ) {
                    Text("Cancel", fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }
}
