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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.learnhub.LearnHubTopBar
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.phase3.QuizEntity
import com.example.learnhub.lms.QuizAttemptSummary
import com.example.learnhub.lms.QuizRepository
import com.example.learnhub.lms.QuizRunnerViewModel
import com.example.learnhub.ui.theme.*
import kotlinx.coroutines.Dispatchers
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DynamicQuizScreen(
    course: CourseEntity,
    quizRepository: QuizRepository,
    userEmail: String,
    userId: String?,
    userRole: String?,
    onBack: () -> Unit
) {
    val runner = remember(quizRepository) { QuizRunnerViewModel(quizRepository) }
    val uiState by runner.uiState.collectAsStateWithLifecycle(context = Dispatchers.Main)
    val quizzes by quizRepository.observeQuizzesForCourse(course.id, includeUnpublished = false)
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)
    var searchQuery by remember { mutableStateOf("") }

    val filteredQuizzes = remember(quizzes, searchQuery) {
        if (searchQuery.isBlank()) quizzes
        else quizzes.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.instructions.contains(searchQuery, ignoreCase = true)
        }
    }

    val activeQuiz = uiState.activeQuiz
    if (activeQuiz == null) {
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
                    title = "Course Quizzes",
                    subtitle = "${course.title} • ${filteredQuizzes.size} available",
                    onBack = onBack
                )
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Search quizzes") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (filteredQuizzes.isEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = SurfaceTint,
                        border = BorderStroke(1.dp, OutlineBorder)
                    ) {
                        Text("No published quizzes available for this course yet.", modifier = Modifier.padding(20.dp))
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(filteredQuizzes, key = { it.id }) { quiz ->
                            QuizCardItem(quiz, quizRepository, userEmail) { runner.startQuiz(quiz) }
                        }
                    }
                }
            }
        }
    } else {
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
                    title = activeQuiz.title,
                    subtitle = "Pass ${activeQuiz.passingPercentage.toInt()}% • Max ${activeQuiz.maxAttempts} attempts",
                    onBack = { runner.clearActiveQuiz() }
                )

                uiState.errorMessage?.let {
                    Surface(color = DangerRed.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(it, color = DangerRed, modifier = Modifier.padding(12.dp))
                    }
                }

                val result = uiState.lastResult
                if (result != null) {
                    QuizAttemptResultCard(result) { runner.clearActiveQuiz() }
                } else {
                    if (activeQuiz.instructions.isNotBlank()) {
                        Text(activeQuiz.instructions, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(uiState.questions, key = { it.id }) { q ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = PureWhite,
                                border = BorderStroke(1.dp, OutlineBorder)
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("${q.questionText} (${q.points} pt)", fontWeight = FontWeight.Bold, color = NavyAbyss)
                                    val selected = uiState.selectedOptionByQuestionId[q.id]
                                    q.options.forEach { opt ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { runner.selectOption(q.id, opt.id) }
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            RadioButton(
                                                selected = selected == opt.id,
                                                onClick = { runner.selectOption(q.id, opt.id) }
                                            )
                                            Text(opt.optionText, color = TextPrimary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !uiState.isSubmitting && uiState.questions.isNotEmpty(),
                        onClick = { runner.submitActiveQuiz(userEmail, userId, userRole) }
                    ) {
                        Text(if (uiState.isSubmitting) "Submitting..." else "Submit Quiz", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuizCardItem(
    quiz: QuizEntity,
    quizRepository: QuizRepository,
    userEmail: String,
    onStart: () -> Unit
) {
    val attempts by quizRepository.observeAttemptsForQuizAndUser(quiz.id, userEmail)
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)
    val used = attempts.count { it.status == "submitted" }
    val remaining = (quiz.maxAttempts - used).coerceAtLeast(0)
    val fmt = remember { SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = PureWhite,
        border = BorderStroke(1.dp, OutlineBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(quiz.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NavyAbyss)
            if (quiz.instructions.isNotBlank()) {
                Text(quiz.instructions, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Text(
                "Pass: ${quiz.passingPercentage.toInt()}% • Attempts left: $remaining/${quiz.maxAttempts}",
                style = MaterialTheme.typography.labelMedium,
                color = SteelBlue
            )
            attempts.firstOrNull()?.let { latest ->
                Text(
                    "Latest score: ${latest.percentage.toInt()}% (${if (latest.passed) "Passed" else "Try again"}) • ${fmt.format(Date(latest.startedAt))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (latest.passed) SuccessGreen else TextSecondary
                )
            }
            Button(enabled = remaining > 0, onClick = onStart) {
                Text(if (remaining > 0) "Start Quiz" else "No Attempts Left")
            }
        }
    }
}

@Composable
private fun QuizAttemptResultCard(result: QuizAttemptSummary, onDone: () -> Unit) {
    val a = result.attempt
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = PureWhite,
        border = BorderStroke(1.dp, if (a.passed) SuccessGreen else DangerRed)
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (a.passed) "Quiz Passed! 🎉" else "Attempt Submitted",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = if (a.passed) SuccessGreen else DangerRed
            )
            Text("Score: ${a.scorePoints}/${a.maxPoints} pts (${a.percentage.toInt()}%)", fontWeight = FontWeight.SemiBold)
            Text("Correct: ${a.correctAnswers} • Incorrect: ${a.incorrectAnswers} • Unanswered: ${a.unanswered}")
            Text("Remaining attempts: ${result.remainingAttempts}", color = TextSecondary)
            Spacer(Modifier.height(4.dp))
            Button(modifier = Modifier.fillMaxWidth(), onClick = onDone) { Text("Back to Quizzes") }
        }
    }
}
