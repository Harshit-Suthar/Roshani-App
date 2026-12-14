
package com.example.learnhub.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.learnhub.admin.data.AdminSettingsCacheEntity
import com.example.learnhub.admin.data.AuditLogCacheEntity
import com.example.learnhub.admin.data.BatchCacheEntity
import com.example.learnhub.admin.data.BatchMembershipCacheEntity
import com.example.learnhub.admin.data.CourseCategoryCacheEntity
import com.example.learnhub.admin.data.FacultyCourseAssignmentCacheEntity
import com.example.learnhub.admin.data.ManagementAlertCacheEntity
import com.example.learnhub.admin.data.Phase4CacheDao

@Database(
    entities = [
        CourseEntity::class,
        LessonProgressEntity::class,
        QuizResultEntity::class,
        UserEntity::class,
        AnnouncementEntity::class,
        EnrollmentEntity::class,
        LegacyCourseProgressEntity::class,
        LegacyUnresolvedEnrollmentEntity::class,
        LegacyUnresolvedLessonProgressEntity::class,
        FacultyCourseAssignmentCacheEntity::class,
        BatchCacheEntity::class,
        BatchMembershipCacheEntity::class,
        CourseCategoryCacheEntity::class,
        AdminSettingsCacheEntity::class,
        AuditLogCacheEntity::class,
        ManagementAlertCacheEntity::class
    ],
    version = 13,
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

    abstract fun legacyUnresolvedDao(): LegacyUnresolvedDao

    abstract fun phase4CacheDao(): Phase4CacheDao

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

        // Migration from database version 9 to version 10
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Create unresolved provenance tables (no FKs to courses)
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `legacy_unresolved_enrollments` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `userEmail` TEXT NOT NULL,
                        `sourceCourseTitle` TEXT NOT NULL,
                        `sourceCourseId` TEXT,
                        `candidateCourseIds` TEXT,
                        `progress` REAL NOT NULL,
                        `enrolledAt` INTEGER NOT NULL,
                        `resolutionReason` TEXT NOT NULL,
                        `resolvedCourseId` TEXT,
                        `resolutionStatus` TEXT NOT NULL,
                        `resolvedAt` INTEGER
                    )
                """)
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_legacy_unresolved_enrollments_resolvedCourseId` ON `legacy_unresolved_enrollments` (`resolvedCourseId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_legacy_unresolved_enrollments_sourceCourseId` ON `legacy_unresolved_enrollments` (`sourceCourseId`)"
                )

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `legacy_unresolved_lesson_progress` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `sourceCourseTitle` TEXT NOT NULL,
                        `sourceCourseId` TEXT,
                        `candidateCourseIds` TEXT,
                        `lessonId` INTEGER NOT NULL,
                        `lessonTitle` TEXT NOT NULL,
                        `completed` INTEGER NOT NULL,
                        `resolutionReason` TEXT NOT NULL,
                        `claimedByUserEmail` TEXT,
                        `resolvedCourseId` TEXT,
                        `resolutionStatus` TEXT NOT NULL,
                        `resolvedAt` INTEGER
                    )
                """)
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_legacy_unresolved_lesson_progress_resolvedCourseId` ON `legacy_unresolved_lesson_progress` (`resolvedCourseId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_legacy_unresolved_lesson_progress_sourceCourseId` ON `legacy_unresolved_lesson_progress` (`sourceCourseId`)"
                )

                // 2. Rebuild enrollments using (userEmail, courseId) PK + FK ON DELETE RESTRICT
                val oldEnrollmentsCount = queryCount(db, "SELECT COUNT(*) FROM `enrollments`")

                db.execSQL("""
                    CREATE TABLE `enrollments_new` (
                        `userEmail` TEXT NOT NULL,
                        `courseId` TEXT NOT NULL,
                        `progress` REAL NOT NULL,
                        `enrolledAt` INTEGER NOT NULL,
                        PRIMARY KEY(`userEmail`, `courseId`),
                        FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE CASCADE ON DELETE RESTRICT
                    )
                """)

                db.execSQL("""
                    INSERT INTO `enrollments_new` (
                        `userEmail`,
                        `courseId`,
                        `progress`,
                        `enrolledAt`
                    )
                    SELECT
                        e.`userEmail`,
                        (SELECT c.`id` FROM `courses` c WHERE c.`title` = e.`courseTitle`),
                        e.`progress`,
                        e.`enrolledAt`
                    FROM `enrollments` e
                    WHERE (SELECT COUNT(*) FROM `courses` c WHERE c.`title` = e.`courseTitle`) = 1
                """)

                db.execSQL("""
                    INSERT INTO `legacy_unresolved_enrollments` (
                        `userEmail`,
                        `sourceCourseTitle`,
                        `sourceCourseId`,
                        `candidateCourseIds`,
                        `progress`,
                        `enrolledAt`,
                        `resolutionReason`,
                        `resolvedCourseId`,
                        `resolutionStatus`,
                        `resolvedAt`
                    )
                    SELECT
                        e.`userEmail`,
                        e.`courseTitle`,
                        NULL,
                        CASE
                            WHEN (SELECT COUNT(*) FROM `courses` c WHERE c.`title` = e.`courseTitle`) > 1
                            THEN '[' || (
                                SELECT group_concat(
                                    '"' || replace(
                                        replace(
                                            replace(
                                                replace(
                                                    replace(c.`id`, '\', '\\'),
                                                    '"',
                                                    '\"'
                                                ),
                                                char(10),
                                                '\n'
                                            ),
                                            char(13),
                                            '\r'
                                        ),
                                        char(9),
                                        '\t'
                                    ) || '"',
                                    ','
                                )
                                FROM `courses` c
                                WHERE c.`title` = e.`courseTitle`
                            ) || ']'
                            ELSE NULL
                        END,
                        e.`progress`,
                        e.`enrolledAt`,
                        CASE
                            WHEN (SELECT COUNT(*) FROM `courses` c WHERE c.`title` = e.`courseTitle`) = 0
                            THEN 'ORPHAN_NO_COURSE'
                            ELSE 'AMBIGUOUS_TITLE'
                        END,
                        NULL,
                        'PENDING',
                        NULL
                    FROM `enrollments` e
                    WHERE (SELECT COUNT(*) FROM `courses` c WHERE c.`title` = e.`courseTitle`) != 1
                """)

                val newEnrollmentsCount = queryCount(db, "SELECT COUNT(*) FROM `enrollments_new`")
                val newUnresolvedEnrollmentsCount = queryCount(
                    db,
                    "SELECT COUNT(*) FROM `legacy_unresolved_enrollments`"
                )
                check(oldEnrollmentsCount == newEnrollmentsCount + newUnresolvedEnrollmentsCount) {
                    "MIGRATION_9_10 enrollments count mismatch: old=$oldEnrollmentsCount, migrated=$newEnrollmentsCount, unresolved=$newUnresolvedEnrollmentsCount"
                }

                db.execSQL("DROP TABLE `enrollments`")
                db.execSQL("ALTER TABLE `enrollments_new` RENAME TO `enrollments`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_enrollments_courseId` ON `enrollments` (`courseId`)")

                // 3. Rebuild lesson_progress with (userEmail, courseId, lessonId) PK and move 100% of v9 rows to legacy_unresolved_lesson_progress
                val oldLessonProgressCount = queryCount(db, "SELECT COUNT(*) FROM `lesson_progress`")

                db.execSQL("""
                    CREATE TABLE `lesson_progress_new` (
                        `userEmail` TEXT NOT NULL,
                        `courseId` TEXT NOT NULL,
                        `lessonId` INTEGER NOT NULL,
                        `lessonTitle` TEXT NOT NULL,
                        `completed` INTEGER NOT NULL,
                        PRIMARY KEY(`userEmail`, `courseId`, `lessonId`),
                        FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE CASCADE ON DELETE RESTRICT
                    )
                """)

                db.execSQL("""
                    INSERT INTO `legacy_unresolved_lesson_progress` (
                        `sourceCourseTitle`,
                        `sourceCourseId`,
                        `candidateCourseIds`,
                        `lessonId`,
                        `lessonTitle`,
                        `completed`,
                        `resolutionReason`,
                        `claimedByUserEmail`,
                        `resolvedCourseId`,
                        `resolutionStatus`,
                        `resolvedAt`
                    )
                    SELECT
                        lp.`courseTitle`,
                        CASE
                            WHEN (SELECT COUNT(*) FROM `courses` c WHERE c.`title` = lp.`courseTitle`) = 1
                            THEN (SELECT c.`id` FROM `courses` c WHERE c.`title` = lp.`courseTitle`)
                            ELSE NULL
                        END,
                        CASE
                            WHEN (SELECT COUNT(*) FROM `courses` c WHERE c.`title` = lp.`courseTitle`) > 1
                            THEN '[' || (
                                SELECT group_concat(
                                    '"' || replace(
                                        replace(
                                            replace(
                                                replace(
                                                    replace(c.`id`, '\', '\\'),
                                                    '"',
                                                    '\"'
                                                ),
                                                char(10),
                                                '\n'
                                            ),
                                            char(13),
                                            '\r'
                                        ),
                                        char(9),
                                        '\t'
                                    ) || '"',
                                    ','
                                )
                                FROM `courses` c
                                WHERE c.`title` = lp.`courseTitle`
                            ) || ']'
                            ELSE NULL
                        END,
                        lp.`lessonId`,
                        lp.`lessonTitle`,
                        lp.`completed`,
                        CASE
                            WHEN (SELECT COUNT(*) FROM `courses` c WHERE c.`title` = lp.`courseTitle`) = 0
                            THEN 'ORPHAN_NO_COURSE'
                            WHEN (SELECT COUNT(*) FROM `courses` c WHERE c.`title` = lp.`courseTitle`) > 1
                            THEN 'AMBIGUOUS_TITLE'
                            ELSE 'UNASSIGNED_USER'
                        END,
                        NULL,
                        CASE
                            WHEN (SELECT COUNT(*) FROM `courses` c WHERE c.`title` = lp.`courseTitle`) = 1
                            THEN (SELECT c.`id` FROM `courses` c WHERE c.`title` = lp.`courseTitle`)
                            ELSE NULL
                        END,
                        'PENDING',
                        NULL
                    FROM `lesson_progress` lp
                """)

                val newUnresolvedLessonProgressCount = queryCount(
                    db,
                    "SELECT COUNT(*) FROM `legacy_unresolved_lesson_progress`"
                )
                check(oldLessonProgressCount == newUnresolvedLessonProgressCount) {
                    "MIGRATION_9_10 lesson_progress count mismatch: old=$oldLessonProgressCount, unresolved=$newUnresolvedLessonProgressCount"
                }

                db.execSQL("DROP TABLE `lesson_progress`")
                db.execSQL("ALTER TABLE `lesson_progress_new` RENAME TO `lesson_progress`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lesson_progress_courseId` ON `lesson_progress` (`courseId`)")

                // 4. Rebuild quiz_results preserving existing id and courseTitle, adding nullable courseId FK ON DELETE RESTRICT
                val oldQuizResultsCount = queryCount(db, "SELECT COUNT(*) FROM `quiz_results`")

                db.execSQL("""
                    CREATE TABLE `quiz_results_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `courseId` TEXT,
                        `courseTitle` TEXT NOT NULL,
                        `userEmail` TEXT NOT NULL,
                        `totalQuestions` INTEGER NOT NULL,
                        `correctAnswers` INTEGER NOT NULL,
                        `incorrectAnswers` INTEGER NOT NULL,
                        `unanswered` INTEGER NOT NULL,
                        `percentage` REAL NOT NULL,
                        `attemptDate` INTEGER NOT NULL,
                        FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE CASCADE ON DELETE RESTRICT
                    )
                """)

                db.execSQL("""
                    INSERT INTO `quiz_results_new` (
                        `id`,
                        `courseId`,
                        `courseTitle`,
                        `userEmail`,
                        `totalQuestions`,
                        `correctAnswers`,
                        `incorrectAnswers`,
                        `unanswered`,
                        `percentage`,
                        `attemptDate`
                    )
                    SELECT
                        q.`id`,
                        CASE
                            WHEN (SELECT COUNT(*) FROM `courses` c WHERE c.`title` = q.`courseTitle`) = 1
                            THEN (SELECT c.`id` FROM `courses` c WHERE c.`title` = q.`courseTitle`)
                            ELSE NULL
                        END,
                        q.`courseTitle`,
                        q.`userEmail`,
                        q.`totalQuestions`,
                        q.`correctAnswers`,
                        q.`incorrectAnswers`,
                        q.`unanswered`,
                        q.`percentage`,
                        q.`attemptDate`
                    FROM `quiz_results` q
                """)

                val newQuizResultsCount = queryCount(db, "SELECT COUNT(*) FROM `quiz_results_new`")
                check(oldQuizResultsCount == newQuizResultsCount) {
                    "MIGRATION_9_10 quiz_results count mismatch: old=$oldQuizResultsCount, new=$newQuizResultsCount"
                }

                db.execSQL("DROP TABLE `quiz_results`")
                db.execSQL("ALTER TABLE `quiz_results_new` RENAME TO `quiz_results`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_quiz_results_courseId` ON `quiz_results` (`courseId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_quiz_results_userEmail` ON `quiz_results` (`userEmail`)")

                // 5. Rebuild announcements attaching nullable courseId FK ON DELETE SET NULL
                val oldAnnouncementsCount = queryCount(db, "SELECT COUNT(*) FROM `announcements`")

                db.execSQL("""
                    CREATE TABLE `announcements_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `message` TEXT NOT NULL,
                        `courseId` TEXT,
                        `courseTitle` TEXT NOT NULL,
                        `date` INTEGER NOT NULL,
                        `isRead` INTEGER NOT NULL,
                        FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE CASCADE ON DELETE SET NULL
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
                            WHEN a.`courseId` IS NOT NULL
                            THEN CASE
                                WHEN a.`courseId` IN (SELECT c.`id` FROM `courses` c)
                                THEN a.`courseId`
                                ELSE NULL
                            END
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
                    "MIGRATION_9_10 announcements count mismatch: old=$oldAnnouncementsCount, new=$newAnnouncementsCount"
                }

                db.execSQL("DROP TABLE `announcements`")
                db.execSQL("ALTER TABLE `announcements_new` RENAME TO `announcements`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_announcements_courseId` ON `announcements` (`courseId`)")

                // 6. Verify referential integrity across all tables
                db.query("PRAGMA foreign_key_check").use { cursor ->
                    check(!cursor.moveToFirst()) {
                        "MIGRATION_9_10 foreign_key_check failed for table=${cursor.getString(0)}"
                    }
                }
            }
        }

        // Migration from database version 10 to version 11
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val oldUsersCount = queryCount(db, "SELECT COUNT(*) FROM `users`")

                db.execSQL(
                    "ALTER TABLE `users` ADD COLUMN `supabaseUserId` TEXT DEFAULT NULL"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_users_supabaseUserId` ON `users` (`supabaseUserId`)"
                )

                val newUsersCount = queryCount(db, "SELECT COUNT(*) FROM `users`")
                check(oldUsersCount == newUsersCount) {
                    "MIGRATION_10_11 users count mismatch: old=$oldUsersCount, new=$newUsersCount"
                }

                db.query("PRAGMA foreign_key_check").use { cursor ->
                    check(!cursor.moveToFirst()) {
                        "MIGRATION_10_11 foreign_key_check failed for table=${cursor.getString(0)}"
                    }
                }
            }
        }

        // Migration from database version 11 to version 12
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val oldEnrollmentsCount = queryCount(db, "SELECT COUNT(*) FROM `legacy_unresolved_enrollments`")
                val oldLessonsCount = queryCount(db, "SELECT COUNT(*) FROM `legacy_unresolved_lesson_progress`")

                db.execSQL(
                    "ALTER TABLE `legacy_unresolved_enrollments` ADD COLUMN `claimedByUserEmail` TEXT DEFAULT NULL"
                )
                db.execSQL(
                    "ALTER TABLE `legacy_unresolved_enrollments` ADD COLUMN `claimedBySupabaseUserId` TEXT DEFAULT NULL"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_legacy_unresolved_enrollments_claimedBySupabaseUserId` ON `legacy_unresolved_enrollments` (`claimedBySupabaseUserId`)"
                )

                db.execSQL(
                    "ALTER TABLE `legacy_unresolved_lesson_progress` ADD COLUMN `claimedBySupabaseUserId` TEXT DEFAULT NULL"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_legacy_unresolved_lesson_progress_claimedBySupabaseUserId` ON `legacy_unresolved_lesson_progress` (`claimedBySupabaseUserId`)"
                )

                val newEnrollmentsCount = queryCount(db, "SELECT COUNT(*) FROM `legacy_unresolved_enrollments`")
                val newLessonsCount = queryCount(db, "SELECT COUNT(*) FROM `legacy_unresolved_lesson_progress`")
                check(oldEnrollmentsCount == newEnrollmentsCount && oldLessonsCount == newLessonsCount) {
                    "MIGRATION_11_12 unresolved counts mismatch"
                }

                db.query("PRAGMA foreign_key_check").use { cursor ->
                    check(!cursor.moveToFirst()) {
                        "MIGRATION_11_12 foreign_key_check failed for table=${cursor.getString(0)}"
                    }
                }
            }
        }

        // Migration from database version 12 to version 13 (Phase 4 Admin & Faculty offline caches)
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val oldUsersCount = queryCount(db, "SELECT COUNT(*) FROM `users`")

                db.execSQL(
                    "ALTER TABLE `users` ADD COLUMN `accountStatus` TEXT NOT NULL DEFAULT 'ACTIVE'"
                )
                db.execSQL(
                    "ALTER TABLE `users` ADD COLUMN `lastUpdatedAt` INTEGER NOT NULL DEFAULT 0"
                )

                val newUsersCount = queryCount(db, "SELECT COUNT(*) FROM `users`")
                check(oldUsersCount == newUsersCount) {
                    "MIGRATION_12_13 users count mismatch: old=$oldUsersCount, new=$newUsersCount"
                }

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `faculty_course_assignments_cache` (
                        `id` TEXT NOT NULL,
                        `facultyUserId` TEXT NOT NULL,
                        `facultyName` TEXT NOT NULL,
                        `facultyRole` TEXT NOT NULL,
                        `courseId` TEXT NOT NULL,
                        `courseTitle` TEXT NOT NULL,
                        `courseCategory` TEXT NOT NULL,
                        `assignmentRole` TEXT NOT NULL,
                        `isActive` INTEGER NOT NULL,
                        `assignedAt` TEXT NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """)
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_faculty_course_assignments_cache_facultyUserId` ON `faculty_course_assignments_cache` (`facultyUserId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_faculty_course_assignments_cache_courseId` ON `faculty_course_assignments_cache` (`courseId`)"
                )

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `batches_cache` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `code` TEXT NOT NULL,
                        `courseId` TEXT NOT NULL,
                        `courseTitle` TEXT NOT NULL,
                        `academicTerm` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `maxCapacity` INTEGER,
                        `studentCount` INTEGER NOT NULL,
                        `facultyCount` INTEGER NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """)
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_batches_cache_courseId` ON `batches_cache` (`courseId`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_batches_cache_code` ON `batches_cache` (`code`)"
                )

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `batch_memberships_cache` (
                        `id` TEXT NOT NULL,
                        `batchId` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `memberRole` TEXT NOT NULL,
                        `isActive` INTEGER NOT NULL,
                        `joinedAt` TEXT NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """)
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_batch_memberships_cache_batchId` ON `batch_memberships_cache` (`batchId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_batch_memberships_cache_userId` ON `batch_memberships_cache` (`userId`)"
                )

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `course_categories_cache` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `isActive` INTEGER NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """)
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_course_categories_cache_name` ON `course_categories_cache` (`name`)"
                )

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `admin_settings_cache` (
                        `settingKey` TEXT NOT NULL,
                        `organizationName` TEXT NOT NULL,
                        `academicYear` TEXT NOT NULL,
                        `defaultEnrollmentPolicy` TEXT NOT NULL,
                        `inAppAlertsEnabled` INTEGER NOT NULL,
                        `emailNotificationsEnabled` INTEGER NOT NULL,
                        `defaultMaxBatchSize` INTEGER NOT NULL,
                        `maintenanceMode` INTEGER NOT NULL,
                        `updatedAt` TEXT NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`settingKey`)
                    )
                """)

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `audit_logs_cache` (
                        `id` TEXT NOT NULL,
                        `actorUserId` TEXT,
                        `targetUserId` TEXT,
                        `eventType` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `metadataJson` TEXT NOT NULL,
                        `createdAt` TEXT NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """)
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_audit_logs_cache_createdAt` ON `audit_logs_cache` (`createdAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_audit_logs_cache_eventType` ON `audit_logs_cache` (`eventType`)"
                )

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `management_alerts_cache` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `message` TEXT NOT NULL,
                        `alertType` TEXT NOT NULL,
                        `severity` TEXT NOT NULL,
                        `targetRole` TEXT,
                        `recipientUserId` TEXT,
                        `courseId` TEXT,
                        `batchId` TEXT,
                        `isRead` INTEGER NOT NULL,
                        `createdAt` TEXT NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """)
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_management_alerts_cache_isRead` ON `management_alerts_cache` (`isRead`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_management_alerts_cache_createdAt` ON `management_alerts_cache` (`createdAt`)"
                )

                db.query("PRAGMA foreign_key_check").use { cursor ->
                    check(!cursor.moveToFirst()) {
                        "MIGRATION_12_13 foreign_key_check failed for table=${cursor.getString(0)}"
                    }
                }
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
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13
                    )
                    .build()

                INSTANCE = instance
                instance
            }
        }
    }
}
