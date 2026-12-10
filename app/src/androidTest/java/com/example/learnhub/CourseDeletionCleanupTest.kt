package com.example.learnhub

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.EnrollmentEntity
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.LessonProgressEntity
import com.example.learnhub.data.QuizResultEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CourseDeletionCleanupTest {

    private lateinit var database: LearnHubDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = Room.inMemoryDatabaseBuilder(
            context,
            LearnHubDatabase::class.java
        ).build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun deleteCourseAndRelatedData_removesCourseEnrollmentsProgressAndQuizHistory() = runBlocking {
        val courseTitle = "Temp Course"
        val studentEmail = "student@learnhub.com"
        val courseDao = database.courseDao()
        val enrollmentDao = database.enrollmentDao()
        val lessonProgressDao = database.lessonProgressDao()
        val quizResultDao = database.quizResultDao()
        val announcementDao = database.announcementDao()

        courseDao.insertCourse(
            CourseEntity(
                title = courseTitle,
                instructor = "Test Instructor",
                description = "Temporary test course",
                duration = "4 Weeks",
                category = "Testing"
            )
        )
        enrollmentDao.insertEnrollment(
            EnrollmentEntity(
                userEmail = studentEmail,
                courseTitle = courseTitle,
                progress = 0.5f
            )
        )
        lessonProgressDao.markLessonCompleted(
            LessonProgressEntity(
                courseTitle = courseTitle,
                lessonId = 1,
                lessonTitle = "Lesson 1",
                completed = true
            )
        )
        quizResultDao.insertQuizResult(
            QuizResultEntity(
                courseTitle = courseTitle,
                userEmail = studentEmail,
                totalQuestions = 5,
                correctAnswers = 4,
                incorrectAnswers = 1,
                unanswered = 0,
                percentage = 80f
            )
        )
        announcementDao.insertAnnouncement(
            AnnouncementEntity(
                title = "Course Notice",
                message = "Keep announcements intact",
                courseTitle = courseTitle
            )
        )

        courseDao.deleteCourseAndRelatedData(courseTitle)

        assertTrue(courseDao.getAllCoursesForManagement().first().isEmpty())
        assertTrue(enrollmentDao.getEnrollmentsForUser(studentEmail).first().isEmpty())
        assertTrue(lessonProgressDao.getCompletedLessonIds(courseTitle).first().isEmpty())
        assertTrue(quizResultDao.getResultsForCourse(courseTitle, studentEmail).first().isEmpty())
        assertEquals(1, announcementDao.getAllAnnouncements().first().size)
    }
}
