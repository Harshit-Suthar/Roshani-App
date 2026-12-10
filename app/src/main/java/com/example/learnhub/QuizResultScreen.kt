package com.example.learnhub

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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

private val quizResultSegments = listOf("Summary", "Breakdown")

@Composable
fun QuizResultScreen(
    result: QuizResult,
    onRetry: () -> Unit,
    onHome: () -> Unit
) {
    var selectedSegment by remember { mutableIntStateOf(0) }

    val statusHeadline = remember(result.percentage) {
        when {
            result.percentage >= 80 -> "You are doing great!"
            result.percentage >= 50 -> "Good effort! Keep learning."
            else -> "Keep practising. You can improve!"
        }
    }

    val rows = remember(result, selectedSegment) {
        if (selectedSegment == 0) {
            listOf(
                Triple("1", "Total Questions", "${result.totalQuestions}"),
                Triple("2", "Correct Answers", "${result.correctAnswers}"),
                Triple("3", "Incorrect Answers", "${result.incorrectAnswers}"),
                Triple("4", "Unanswered", "${result.unanswered}")
            )
        } else {
            listOf(
                Triple("A", "Accuracy Rate", "${result.percentage.toInt()}%"),
                Triple("B", "Questions Attempted", "${result.totalQuestions - result.unanswered} / ${result.totalQuestions}"),
                Triple("C", "Performance Tier", when {
                    result.percentage >= 80 -> "Mastery"
                    result.percentage >= 50 -> "Proficient"
                    else -> "Needs Review"
                })
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(10.dp))

        ScoreRingBadge(
            percentage = result.percentage,
            pillText = "${result.correctAnswers}/${result.totalQuestions} Correct"
        )

        Spacer(modifier = Modifier.height(18.dp))

        Text(
            text = statusHeadline,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = NavyAbyss
        )

        Spacer(modifier = Modifier.height(20.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(50),
            color = CardSlateLight,
            border = BorderStroke(1.dp, OutlineBorder)
        ) {
            Row(
                modifier = Modifier.padding(4.dp)
            ) {
                quizResultSegments.forEachIndexed { index, label ->
                    val active = selectedSegment == index
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(50),
                        color = if (active) RoyalNavy else CardSlateLight,
                        onClick = { selectedSegment = index }
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) PureWhite else TextSecondary
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        rows.forEach { (badge, title, value) ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp),
                shape = RoundedCornerShape(16.dp),
                color = PureWhite,
                border = BorderStroke(1.dp, OutlineBorder)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(IceSky),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = badge,
                            color = RoyalNavy,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = NavyAbyss,
                        modifier = Modifier.weight(1f)
                    )

                    Text(
                        text = value,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = RoyalNavy
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(28.dp))

        Button(
            onClick = onRetry,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = RoyalNavy,
                contentColor = PureWhite
            )
        ) {
            Text("RETRY QUIZ", fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.height(10.dp))

        OutlinedButton(
            onClick = onHome,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, SteelBlue),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = PureWhite,
                contentColor = RoyalNavy
            )
        ) {
            Text("Back to Home", fontWeight = FontWeight.SemiBold)
        }
    }
}
