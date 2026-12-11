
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
        EnrollmentEntity::class,
        LegacyCourseProgressEntity::class
    ],
    version = 9,
    exportSchema = true
)
abstract class LearnHubDatabase : RoomDatabase() {

    abstract fun courseDao(): CourseDao

    abstract fun lessonProgressDao(): LessonProgressDao

    abstract fun quizResultDao(): QuizResultDao

    abstract fun userDao(): UserDao

    abstract fun announcementDao(): AnnouncementDao

    abstract fun enrollmentDao(): EnrollmentDao

    abstract fun legacyCourseProgressDao(): LegacyCourseProgressDao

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

        // Migration from database version 8 to version 9
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val oldCoursesCount = queryCount(db, "SELECT COUNT(*) FROM `courses`")

                db.execSQL("""
                    CREATE TABLE `courses_new` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `instructor` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `duration` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `createdAt` TEXT,
                        `isArchived` INTEGER NOT NULL,
                        `archivedAt` INTEGER,
                        `syncSource` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """)

                db.execSQL("""
                    INSERT INTO `courses_new` (
                        `id`,
                        `title`,
                        `instructor`,
                        `description`,
                        `duration`,
                        `category`,
                        `createdAt`,
                        `isArchived`,
                        `archivedAt`,
                        `syncSource`
                    )
                    SELECT
                        lower(
                            hex(randomblob(4)) || '-' ||
                            hex(randomblob(2)) || '-' ||
                            '4' || substr(hex(randomblob(2)), 2) || '-' ||
                            substr('89ab', 1 + abs(random() % 4), 1) || substr(hex(randomblob(2)), 2) || '-' ||
                            hex(randomblob(6))
                        ),
                        `title`,
                        `instructor`,
                        `description`,
                        `duration`,
                        `category`,
                        NULL,
                        0,
                        NULL,
                        'LEGACY_LOCAL'
                    FROM `courses`
                """)

                val newCoursesCount = queryCount(db, "SELECT COUNT(*) FROM `courses_new`")
                val uniqueCourseIdsCount = queryCount(db, "SELECT COUNT(DISTINCT `id`) FROM `courses_new`")
                check((oldCoursesCount == newCoursesCount) && (newCoursesCount == uniqueCourseIdsCount)) {
                    "MIGRATION_8_9 courses count/UUID mismatch: old=$oldCoursesCount, new=$newCoursesCount, uniqueIds=$uniqueCourseIdsCount"
                }

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `legacy_course_progress` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `courseId` TEXT NOT NULL,
                        `sourceCourseTitle` TEXT NOT NULL,
                        `legacyProgress` REAL NOT NULL,
                        `claimedByUserEmail` TEXT,
                        `resolutionStatus` TEXT NOT NULL,
                        `resolvedAt` INTEGER
                    )
                """)

                db.execSQL("""
                    INSERT INTO `legacy_course_progress` (
                        `courseId`,
                        `sourceCourseTitle`,
                        `legacyProgress`,
                        `claimedByUserEmail`,
                        `resolutionStatus`,
                        `resolvedAt`
                    )
                    SELECT
                        c_new.`id`,
                        c_old.`title`,
                        c_old.`progress`,
                        NULL,
                        'PENDING',
                        NULL
                    FROM `courses` c_old
                    INNER JOIN `courses_new` c_new
                        ON c_new.`title` = c_old.`title`
                """)

                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_legacy_course_progress_courseId` ON `legacy_course_progress` (`courseId`)"
                )

                val legacyProgressCount = queryCount(db, "SELECT COUNT(*) FROM `legacy_course_progress`")
                val linkedLegacyProgressCount = queryCount(
                    db,
                    "SELECT COUNT(*) FROM `legacy_course_progress` lcp INNER JOIN `courses_new` c ON c.`id` = lcp.`courseId`"
                )
                check((legacyProgressCount == oldCoursesCount) && (linkedLegacyProgressCount == oldCoursesCount)) {
                    "MIGRATION_8_9 legacy_course_progress count mismatch: old=$oldCoursesCount, legacy=$legacyProgressCount, linked=$linkedLegacyProgressCount"
                }

                db.execSQL("DROP TABLE `courses`")
                db.execSQL("ALTER TABLE `courses_new` RENAME TO `courses`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_courses_title` ON `courses` (`title`)")

                val oldAnnouncementsCount = queryCount(db, "SELECT COUNT(*) FROM `announcements`")

                db.execSQL("""
                    CREATE TABLE `announcements_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `message` TEXT NOT NULL,
                        `courseId` TEXT,
                        `courseTitle` TEXT NOT NULL,
                        `date` INTEGER NOT NULL,
                        `isRead` INTEGER NOT NULL
                    )
                """)

                db.execSQL("""
                    INSERT INTO `announcements_new` (
                        `id`,
                        `title`,
                        `message`,
                        `courseId`,
                        `courseTitle`,
                        `date`,
                        `isRead`
                    )
                    SELECT
                        a.`id`,
                        a.`title`,
                        a.`message`,
                        CASE
                            WHEN (SELECT COUNT(*) FROM `courses` c WHERE c.`title` = a.`courseTitle`) = 1
                            THEN (SELECT c.`id` FROM `courses` c WHERE c.`title` = a.`courseTitle`)
                            ELSE NULL
                        END,
                        a.`courseTitle`,
                        a.`date`,
                        a.`isRead`
                    FROM `announcements` a
                """)

                val newAnnouncementsCount = queryCount(db, "SELECT COUNT(*) FROM `announcements_new`")
                check(oldAnnouncementsCount == newAnnouncementsCount) {
                    "MIGRATION_8_9 announcements count mismatch: old=$oldAnnouncementsCount, new=$newAnnouncementsCount"
                }

                db.execSQL("DROP TABLE `announcements`")
                db.execSQL("ALTER TABLE `announcements_new` RENAME TO `announcements`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_announcements_courseId` ON `announcements` (`courseId`)")
            }
        }

        private fun queryCount(db: SupportSQLiteDatabase, sql: String): Long {
            return db.query(sql).use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else 0L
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
                        MIGRATION_7_8,
                        MIGRATION_8_9
                    )
                    .build()

                INSTANCE = instance
                instance
            }
        }
    }
}
