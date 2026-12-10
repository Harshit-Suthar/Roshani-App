
package com.example.learnhub.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CourseEntity::class,
        LessonProgressEntity::class,
        QuizResultEntity::class,
        UserEntity::class,
        AnnouncementEntity::class,
        EnrollmentEntity::class
    ],
    version = 8,
    exportSchema = false
)
abstract class LearnHubDatabase : RoomDatabase() {

    abstract fun courseDao(): CourseDao

    abstract fun lessonProgressDao(): LessonProgressDao

    abstract fun quizResultDao(): QuizResultDao

    abstract fun userDao(): UserDao

    abstract fun announcementDao(): AnnouncementDao

    abstract fun enrollmentDao(): EnrollmentDao

    companion object {

        @Volatile
        private var INSTANCE: LearnHubDatabase? = null

        // Migration from database version 1 to version 2
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `lesson_progress` (
                        `courseTitle` TEXT NOT NULL,
                        `lessonId` INTEGER NOT NULL,
                        `lessonTitle` TEXT NOT NULL,
                        `completed` INTEGER NOT NULL,
                        PRIMARY KEY(`courseTitle`, `lessonId`)
                    )
                """)
            }
        }

        // Migration from database version 2 to version 3
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `quiz_results` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `courseTitle` TEXT NOT NULL,
                        `totalQuestions` INTEGER NOT NULL,
                        `correctAnswers` INTEGER NOT NULL,
                        `incorrectAnswers` INTEGER NOT NULL,
                        `unanswered` INTEGER NOT NULL,
                        `percentage` REAL NOT NULL,
                        `attemptDate` INTEGER NOT NULL
                    )
                """)
            }
        }

        // Migration from database version 3 to version 4
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `users` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `email` TEXT NOT NULL,
                        `phone` TEXT NOT NULL,
                        `bio` TEXT NOT NULL
                    )
                """)
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {

            override fun migrate(db: SupportSQLiteDatabase) {

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `announcements` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `message` TEXT NOT NULL,
                        `courseTitle` TEXT NOT NULL,
                        `date` INTEGER NOT NULL,
                        `isRead` INTEGER NOT NULL
                    )
                """)
            }
        }


        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `quiz_results` ADD COLUMN `userEmail` TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `users` ADD COLUMN `role` TEXT NOT NULL DEFAULT 'Student'"
                )
            }
        }

        // Migration from database version 7 to version 8
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `enrollments` (
                        `userEmail` TEXT NOT NULL,
                        `courseTitle` TEXT NOT NULL,
                        `progress` REAL NOT NULL,
                        `enrolledAt` INTEGER NOT NULL,
                        PRIMARY KEY(`userEmail`, `courseTitle`)
                    )
                """)
            }
        }

        fun getDatabase(context: Context): LearnHubDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    LearnHubDatabase::class.java,
                    "learnhub_database"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8
                    )
                    .build()

                INSTANCE = instance
                instance
            }
        }
    }
}
