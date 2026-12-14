package com.example.learnhub.ui.lms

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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.learnhub.LearnHubTopBar
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.phase3.QuizEntity
import com.example.learnhub.lms.LmsResult
import com.example.learnhub.lms.QuestionType
import com.example.learnhub.lms.QuizRepository
import com.example.learnhub.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun QuizManagementScreen(
    course: CourseEntity,
    quizRepository: QuizRepository,
    actorRole: String?,
    actorUserId: String?,
    actorEmail: String?,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val quizzes by quizRepository.observeQuizzesForCourse(course.id, includeUnpublished = true)
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)

    var showQuizDialog by remember { mutableStateOf(false) }
    var editingQuiz by remember { mutableStateOf<QuizEntity?>(null) }
    var questionDialogQuiz by remember { mutableStateOf<QuizEntity?>(null) }
    var selectedQuizForPreview by remember { mutableStateOf<QuizEntity?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = AppBackground,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { editingQuiz = null; showQuizDialog = true },
                containerColor = RoyalNavy,
                contentColor = PureWhite
            ) { Text("+ New Quiz") }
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
                title = "Quiz Management",
                subtitle = "${course.title} • ${quizzes.size} quizzes",
                onBack = onBack
            )

            feedback?.let {
                Text(it, color = if (isError) DangerRed else SuccessGreen, modifier = Modifier.padding(bottom = 8.dp))
            }

            if (quizzes.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = SurfaceTint,
                    border = BorderStroke(1.dp, OutlineBorder)
                ) {
                    Text("No quizzes created yet. Tap '+ New Quiz' to create one.", modifier = Modifier.padding(20.dp))
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 96.dp)) {
                    items(quizzes, key = { it.id }) { quiz ->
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
                                    Text(quiz.title, fontWeight = FontWeight.Bold, color = NavyAbyss, modifier = Modifier.weight(1f))
                                    Text(
                                        if (quiz.isPublished) "Published" else "Draft",
                                        color = if (quiz.isPublished) SuccessGreen else DangerRed,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    "Pass: ${quiz.passingPercentage.toInt()}% • Max attempts: ${quiz.maxAttempts}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { editingQuiz = quiz; showQuizDialog = true }) { Text("Edit") }
                                    TextButton(onClick = { questionDialogQuiz = quiz }) { Text("+ Question") }
                                    TextButton(onClick = {
                                        selectedQuizForPreview = if (selectedQuizForPreview?.id == quiz.id) null else quiz
                                    }) { Text(if (selectedQuizForPreview?.id == quiz.id) "Hide Qs" else "Questions") }
                                }
                                if (selectedQuizForPreview?.id == quiz.id) {
                                    val qs by quizRepository.observeQuestionsForQuiz(quiz.id)
                                        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)
                                    HorizontalDivider(color = OutlineBorder)
                                    if (qs.isEmpty()) {
                                        Text("No questions added yet.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    } else {
                                        qs.forEachIndexed { idx, q ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    "${idx + 1}. ${q.questionText} (${q.points} pt)",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                TextButton(
                                                    onClick = {
                                                        scope.launch {
                                                            quizRepository.deleteQuestion(actorRole, actorUserId, actorEmail, quiz.id, q.id)
                                                        }
                                                    },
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

    if (showQuizDialog) {
        var title by remember(editingQuiz) { mutableStateOf(editingQuiz?.title.orEmpty()) }
        var instructions by remember(editingQuiz) { mutableStateOf(editingQuiz?.instructions.orEmpty()) }
        var passing by remember(editingQuiz) { mutableStateOf((editingQuiz?.passingPercentage ?: 60f).toInt().toString()) }
        var maxAttempts by remember(editingQuiz) { mutableStateOf((editingQuiz?.maxAttempts ?: 3).toString()) }
        var isPublished by remember(editingQuiz) { mutableStateOf(editingQuiz?.isPublished ?: false) }

        AlertDialog(
            onDismissRequest = { showQuizDialog = false },
            title = { Text(if (editingQuiz == null) "Create Quiz" else "Edit Quiz") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Quiz title") }, singleLine = true)
                    OutlinedTextField(value = instructions, onValueChange = { instructions = it }, label = { Text("Instructions") })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = passing, onValueChange = { passing = it },
                            label = { Text("Pass %") }, modifier = Modifier.weight(1f), singleLine = true
                        )
                        OutlinedTextField(
                            value = maxAttempts, onValueChange = { maxAttempts = it },
                            label = { Text("Attempts") }, modifier = Modifier.weight(1f), singleLine = true
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = isPublished, onCheckedChange = { isPublished = it })
                        Text("Published")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        val res = quizRepository.saveQuiz(
                            actorRole, actorUserId, actorEmail, course.id, editingQuiz?.id,
                            null, title, instructions,
                            passing.toFloatOrNull() ?: 60f,
                            maxAttempts.toIntOrNull() ?: 3,
                            isPublished
                        )
                        when (res) {
                            is LmsResult.Success -> { isError = false; feedback = "Quiz saved."; showQuizDialog = false }
                            is LmsResult.Failure -> { isError = true; feedback = res.message }
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showQuizDialog = false }) { Text("Cancel") } }
        )
    }

    questionDialogQuiz?.let { quiz ->
        var qText by remember { mutableStateOf("") }
        var qType by remember { mutableStateOf(QuestionType.MULTIPLE_CHOICE) }
        var points by remember { mutableStateOf("1") }
        var explanation by remember { mutableStateOf("") }
        var opt1 by remember { mutableStateOf("") }
        var opt2 by remember { mutableStateOf("") }
        var opt3 by remember { mutableStateOf("") }
        var opt4 by remember { mutableStateOf("") }
        var correctIdx by remember { mutableIntStateOf(0) }

        AlertDialog(
            onDismissRequest = { questionDialogQuiz = null },
            title = { Text("Add Question") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = qType == QuestionType.MULTIPLE_CHOICE, onClick = { qType = QuestionType.MULTIPLE_CHOICE }, label = { Text("MCQ") })
                        FilterChip(selected = qType == QuestionType.TRUE_FALSE, onClick = { qType = QuestionType.TRUE_FALSE; correctIdx = 0 }, label = { Text("True/False") })
                    }
                    OutlinedTextField(value = qText, onValueChange = { qText = it }, label = { Text("Question") })
                    OutlinedTextField(value = points, onValueChange = { points = it }, label = { Text("Points") }, singleLine = true)
                    if (qType == QuestionType.TRUE_FALSE) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = correctIdx == 0, onClick = { correctIdx = 0 }, label = { Text("Correct: True") })
                            FilterChip(selected = correctIdx == 1, onClick = { correctIdx = 1 }, label = { Text("Correct: False") })
                        }
                    } else {
                        listOf(
                            0 to Pair(opt1, { v: String -> opt1 = v }),
                            1 to Pair(opt2, { v: String -> opt2 = v }),
                            2 to Pair(opt3, { v: String -> opt3 = v }),
                            3 to Pair(opt4, { v: String -> opt4 = v })
                        ).forEach { (idx, pair) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = correctIdx == idx, onClick = { correctIdx = idx })
                                OutlinedTextField(
                                    value = pair.first,
                                    onValueChange = pair.second,
                                    label = { Text("Option ${idx + 1}") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    OutlinedTextField(value = explanation, onValueChange = { explanation = it }, label = { Text("Explanation (optional)") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    val options = if (qType == QuestionType.TRUE_FALSE) {
                        listOf("True" to (correctIdx == 0), "False" to (correctIdx == 1))
                    } else {
                        listOf(opt1, opt2, opt3, opt4).mapIndexed { idx, txt -> txt to (idx == correctIdx) }
                    }
                    scope.launch {
                        val res = quizRepository.saveQuestionWithOptions(
                            actorRole, actorUserId, actorEmail, quiz.id, null,
                            qText, qType, explanation, points.toIntOrNull() ?: 1, options
                        )
                        when (res) {
                            is LmsResult.Success -> { isError = false; feedback = "Question added."; questionDialogQuiz = null }
                            is LmsResult.Failure -> { isError = true; feedback = res.message }
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { questionDialogQuiz = null }) { Text("Cancel") } }
        )
    }
}
