package com.example.learnhub.ui.lms

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.learnhub.LearnHubTopBar
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.phase3.LessonEntity
import com.example.learnhub.lms.CurriculumRepository
import com.example.learnhub.lms.HttpsUrlValidator
import com.example.learnhub.lms.LessonType
import com.example.learnhub.lms.LmsResult
import com.example.learnhub.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun EnhancedLessonViewerScreen(
    course: CourseEntity,
    orderedLessons: List<LessonEntity>,
    initialLesson: LessonEntity,
    curriculumRepository: CurriculumRepository,
    userEmail: String,
    userId: String?,
    canMarkComplete: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeLesson by remember(initialLesson.id) { mutableStateOf(initialLesson) }
    val currentIndex = orderedLessons.indexOfFirst { it.id == activeLesson.id }.coerceAtLeast(0)

    val completedUuids by curriculumRepository.observeCompletedLessonUuids(userEmail, course.id)
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)
    val resources by curriculumRepository.observeResourcesForLesson(activeLesson.id)
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)

    val isCompleted = activeLesson.id in completedUuids
    var linkError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(activeLesson.id) {
        if (canMarkComplete && userEmail.isNotBlank()) {
            curriculumRepository.recordLessonAccess(userEmail, userId, course.id, activeLesson)
        }
    }

    val safeMediaUrl = remember(activeLesson.mediaUrl) {
        val validated = HttpsUrlValidator.validateOptional(activeLesson.mediaUrl)
        if (validated is LmsResult.Success) validated.data else null
    }

    Scaffold(containerColor = AppBackground) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AppBackground)
                .statusBarsPadding()
                .padding(padding)
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            LearnHubTopBar(
                title = activeLesson.title,
                subtitle = "${course.title} • ${activeLesson.lessonType.uppercase()} ${if (activeLesson.duration.isNotBlank()) "• ${activeLesson.duration}" else ""}",
                onBack = onBack
            )

            // Video Player for video lessons with valid HTTPS media URL
            if (activeLesson.lessonType.equals(LessonType.VIDEO, ignoreCase = true) && safeMediaUrl != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth().height(210.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = NavyAbyss
                ) {
                    val exoPlayer = remember(safeMediaUrl) {
                        ExoPlayer.Builder(context).build().apply {
                            setMediaItem(MediaItem.fromUri(safeMediaUrl))
                            prepare()
                            playWhenReady = false
                        }
                    }
                    DisposableEffect(exoPlayer) {
                        onDispose { exoPlayer.release() }
                    }
                    AndroidView(
                        factory = { ctx -> PlayerView(ctx).apply { player = exoPlayer } },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Document card
            if (activeLesson.lessonType.equals(LessonType.DOCUMENT, ignoreCase = true) && safeMediaUrl != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = SurfaceTint,
                    border = BorderStroke(1.dp, SteelBlue)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Document / Study Guide", fontWeight = FontWeight.Bold, color = NavyAbyss)
                            Text(safeMediaUrl, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1)
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeMediaUrl)))
                            }.onFailure { linkError = "Unable to open external link." }
                        }) { Text("Open") }
                    }
                }
            }

            // Description & body content
            if (activeLesson.description.isNotBlank() || activeLesson.content.isNotBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = PureWhite,
                    border = BorderStroke(1.dp, OutlineBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (activeLesson.description.isNotBlank()) {
                            Text(
                                text = activeLesson.description,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = RoyalNavy
                            )
                        }
                        if (activeLesson.content.isNotBlank()) {
                            Text(
                                text = activeLesson.content,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }

            // Attached learning resources
            if (resources.isNotEmpty()) {
                Text("Learning Resources", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = NavyAbyss)
                resources.forEach { res ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = PureWhite,
                        border = BorderStroke(1.dp, OutlineBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(res.title, fontWeight = FontWeight.SemiBold, color = NavyAbyss)
                                Text(res.resourceType.uppercase(), style = MaterialTheme.typography.labelSmall, color = SteelBlue)
                            }
                            OutlinedButton(onClick = {
                                when (val v = HttpsUrlValidator.validateRequired(res.url)) {
                                    is LmsResult.Success -> runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(v.data)))
                                    }.onFailure { linkError = "No app available to open this URL." }
                                    is LmsResult.Failure -> linkError = v.message
                                }
                            }) { Text("Open") }
                        }
                    }
                }
            }

            linkError?.let {
                Text(it, color = DangerRed, style = MaterialTheme.typography.bodySmall)
            }

            if (canMarkComplete) {
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isCompleted) SuccessGreen else RoyalNavy
                    ),
                    onClick = {
                        scope.launch {
                            curriculumRepository.setLessonCompletion(
                                userEmail = userEmail,
                                userId = userId,
                                courseId = course.id,
                                lesson = activeLesson,
                                completed = !isCompleted
                            )
                        }
                    }
                ) {
                    Text(
                        if (isCompleted) "Completed ✓ (Tap to undo)" else "Mark Lesson Complete",
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Previous / Next Lesson navigation
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    enabled = currentIndex > 0,
                    onClick = { activeLesson = orderedLessons[currentIndex - 1] }
                ) { Text("← Previous") }
                Button(
                    modifier = Modifier.weight(1f),
                    enabled = currentIndex < orderedLessons.lastIndex,
                    onClick = { activeLesson = orderedLessons[currentIndex + 1] }
                ) { Text("Next →") }
            }
        }
    }
}
