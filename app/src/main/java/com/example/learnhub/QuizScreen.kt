package com.example.learnhub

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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.learnhub.ui.theme.*

@Composable
fun QuizScreen(
    questions: List<QuizQuestion>,
    onSubmit: (Map<Int, Int>) -> Unit,
    onBack: () -> Unit
) {
    var currentQuestionIndex by remember {
        mutableIntStateOf(0)
    }

    val selectedAnswers = remember {
        mutableStateMapOf<Int, Int>()
    }

    val currentQuestion = questions[currentQuestionIndex]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        LearnHubTopBar(
            title = "Android Quiz",
            subtitle = "Question ${currentQuestionIndex + 1} of ${questions.size}",
            onBack = onBack
        )

        Spacer(modifier = Modifier.height(6.dp))

        LinearProgressIndicator(
            progress = {
                (currentQuestionIndex + 1).toFloat() / questions.size
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(50)),
            color = RoyalNavy,
            trackColor = IceSky
        )

        Spacer(modifier = Modifier.height(22.dp))

        Surface(
            color = IceSky.copy(alpha = 0.65f),
            shape = RoundedCornerShape(50)
        ) {
            Text(
                text = "QUESTION ${currentQuestionIndex + 1}",
                color = RoyalNavy,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = currentQuestion.question,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = NavyAbyss
        )

        Spacer(modifier = Modifier.height(20.dp))

        currentQuestion.options.forEachIndexed { index, option ->
            val isSelected = selectedAnswers[currentQuestion.id] == index

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isSelected) SurfaceTint else PureWhite
                ),
                border = BorderStroke(
                    width = if (isSelected) 1.75.dp else 1.dp,
                    color = if (isSelected) RoyalNavy else OutlineBorder
                ),
                onClick = {
                    selectedAnswers[currentQuestion.id] = index
                }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = {
                            selectedAnswers[currentQuestion.id] = index
                        },
                        colors = RadioButtonDefaults.colors(
                            selectedColor = RoyalNavy,
                            unselectedColor = MistBlue
                        )
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    Text(
                        text = option,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = NavyAbyss,
                        modifier = Modifier.weight(1f)
                    )

                    if (isSelected) {
                        CheckBadge()
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(28.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = {
                    currentQuestionIndex--
                },
                enabled = currentQuestionIndex > 0,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, OutlineBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = PureWhite,
                    contentColor = RoyalNavy
                )
            ) {
                Text("Previous", fontWeight = FontWeight.SemiBold)
            }

            if (currentQuestionIndex < questions.lastIndex) {
                Button(
                    onClick = {
                        currentQuestionIndex++
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RoyalNavy,
                        contentColor = PureWhite
                    )
                ) {
                    Text("Next", fontWeight = FontWeight.SemiBold)
                }
            } else {
                Button(
                    onClick = {
                        onSubmit(selectedAnswers.toMap())
                    },
                    enabled = selectedAnswers.size == questions.size,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RoyalNavy,
                        contentColor = PureWhite
                    )
                ) {
                    Text("Submit Quiz", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
