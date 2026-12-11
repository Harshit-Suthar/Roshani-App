package com.example.learnhub

import android.database.sqlite.SQLiteConstraintException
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
    fun deleteCourseAndRelatedData_enforcesRestrictAndPreservesAnnouncements() = runBlocking {
        val courseId = "temp-course-uuid-1"
        val courseTitle = "Temp Course"
        val studentEmail = "student@learnhub.com"
        val courseDao = database.courseDao()
        val enrollmentDao = database.enrollmentDao()
        val lessonProgressDao = database.lessonProgressDao()
        val quizResultDao = database.quizResultDao()
        val announcementDao = database.announcementDao()

        val course = CourseEntity(
            id = courseId,
            title = courseTitle,
            instructor = "Test Instructor",
            description = "Temporary test course",
            duration = "4 Weeks",
            category = "Testing"
        )
        courseDao.insertCourse(course)
        enrollmentDao.insertEnrollment(
            EnrollmentEntity(
                userEmail = studentEmail,
                courseId = courseId,
                progress = 0.5f
            )
        )
        lessonProgressDao.markLessonCompleted(
            LessonProgressEntity(
                userEmail = studentEmail,
                courseId = courseId,
                lessonId = 1,
                lessonTitle = "Lesson 1",
                completed = true
            )
        )
        quizResultDao.insertQuizResult(
            QuizResultEntity(
                courseId = courseId,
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
                courseId = courseId,
                courseTitle = courseTitle
            )
        )

        // Direct deletion must fail due to ON DELETE RESTRICT
        try {
            courseDao.deleteCourse(course)
            fail("Expected SQLiteConstraintException due to ON DELETE RESTRICT")
        } catch (_: SQLiteConstraintException) {
            // Expected
        }

        courseDao.deleteCourseAndRelatedData(courseId)

        assertTrue(courseDao.getAllCoursesForManagement().first().isEmpty())
        assertTrue(enrollmentDao.getEnrollmentsForUser(studentEmail).first().isEmpty())
        assertTrue(lessonProgressDao.getCompletedLessonIds(studentEmail, courseId).first().isEmpty())
        assertTrue(quizResultDao.getResultsForCourse(courseId, studentEmail).first().isEmpty())

        val announcements = announcementDao.getAllAnnouncements().first()
        assertEquals(1, announcements.size)
        assertNull(announcements.first().courseId)
        assertEquals(courseTitle, announcements.first().courseTitle)
    }
}
