package com.example.learnhub

val androidQuizQuestions = listOf(

    QuizQuestion(
        id = 1,
        question = "Which programming language is officially supported for Android development?",
        options = listOf(
            "Python",
            "Kotlin",
            "PHP",
            "Ruby"
        ),
        correctAnswerIndex = 1,
        explanation = "Kotlin is officially supported by Google for Android development."
    ),

    QuizQuestion(
        id = 2,
        question = "Which software is commonly used to develop Android applications?",
        options = listOf(
            "Visual Studio",
            "Android Studio",
            "Photoshop",
            "MySQL"
        ),
        correctAnswerIndex = 1,
        explanation = "Android Studio is the official IDE for Android application development."
    ),

    QuizQuestion(
        id = 3,
        question = "What does APK stand for?",
        options = listOf(
            "Android Package Kit",
            "Application Programming Kotlin",
            "Android Program Key",
            "Application Package Kernel"
        ),
        correctAnswerIndex = 0,
        explanation = "APK stands for Android Package Kit. It is a file format used to distribute Android apps."
    ),

    QuizQuestion(
        id = 4,
        question = "Which file is commonly used to declare Android app permissions?",
        options = listOf(
            "MainActivity.kt",
            "build.gradle.kts",
            "AndroidManifest.xml",
            "settings.gradle.kts"
        ),
        correctAnswerIndex = 2,
        explanation = "AndroidManifest.xml declares important app information, including permissions."
    ),

    QuizQuestion(
        id = 5,
        question = "Which component is used to build modern Android user interfaces with Kotlin?",
        options = listOf(
            "Jetpack Compose",
            "NumPy",
            "Django",
            "MongoDB"
        ),
        correctAnswerIndex = 0,
        explanation = "Jetpack Compose is Android's modern toolkit for building native user interfaces."
    )

)
