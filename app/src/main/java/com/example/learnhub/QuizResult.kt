package com.example.learnhub

data class QuizResult(
    val totalQuestions: Int,
    val correctAnswers: Int,
    val incorrectAnswers: Int,
    val unanswered: Int,
    val percentage: Float
)

fun calculateQuizResult(
    questions: List<QuizQuestion>,
    selectedAnswers: Map<Int, Int>
): QuizResult {

    var correct = 0
    var incorrect = 0
    var unanswered = 0

    questions.forEach { question ->

        val selectedAnswer = selectedAnswers[question.id]

        if (selectedAnswer == null) {

            unanswered++

        } else if (selectedAnswer == question.correctAnswerIndex) {

            correct++

        } else {

            incorrect++
        }
    }

    val total = questions.size

    val percentage = if (total > 0) {
        (correct.toFloat() / total) * 100
    } else {
        0f
    }

    return QuizResult(
        totalQuestions = total,
        correctAnswers = correct,
        incorrectAnswers = incorrect,
        unanswered = unanswered,
        percentage = percentage
    )
}
