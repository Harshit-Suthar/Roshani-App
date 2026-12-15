# Phase B.1 — Live Integration Results & Seven-Module Coverage Audit

## Live Staging Execution Status: **NOT RUN (BLOCKED — NO STAGING PROJECT)**

Because no non-production staging Supabase project exists (only production `kwglzrrtjukqjdwzcprn` is available), **zero live Android-to-Supabase integration tests were executed**. No HTTP/RPC responses or SQLSTATE values are fabricated here; all live integration cells are explicitly marked `NOT RUN (BLOCKED)`.

## Discrepancy Resolved: "7 Modules" vs "6 LMS Repositories"

Phase B documentation referred to 7 in-scope LMS modules while mentioning 6 LMS repositories. Tracing the actual source code resolves this cleanly:

- **Module D (Lesson Progress)** does **not** have its own repository class; it lives inside **`CurriculumRepository`** (`recordLessonAccess`, `setLessonCompletion`, `observeCompletedLessonUuids`).
- **Module A (Courses)** splits responsibilities: `CourseCatalogRepository` handles search and metadata/status updates (`updateCourseMetadata`, `setCourseStatus`), while `MainActivity.kt` handles course `CREATE` / `UPDATE` / `ARCHIVE` / `RESTORE` directly via `CourseDao` + `SyncServiceLocator.syncEngine`.
- `LearningDashboardRepository` is a read-only aggregator (no queued mutations).

## Full Seven-Module Code-to-Cloud Trace Matrix

| Module | Repository / Caller | Room DAO | Remote Data Source Method(s) | Queue `entityType` / `operationType` | `SyncEngine` Handler | Live Staging Result |
|---|---|---|---|---|---|---|
| **A. Courses** | `MainActivity.kt` (`courseManagement`), `CourseCatalogRepository` | `CourseDao` | `CourseRemoteDataSource`: `fetchRange`, `getCourseById`, `upsertCoursePhase3`, `updateCoursePhase3`, `deleteCourse` | `COURSE` / `CREATE`, `UPDATE`, `DELETE` *(note: `enqueueCourseDelete` is NOT wired from UI/repo; UI uses Archive/Restore `UPDATE`)* | `executeCourseOp` + pull guard + `resolveConflictUseServer` | **NOT RUN (BLOCKED)** |
| **B. Curriculum** | `CurriculumRepository` | `CourseSectionDao`, `LessonDao`, `LessonResourceDao` | `LmsRemoteDataSource`: `fetchSections`/`upsertSection`/`deleteSection`, `fetchLessons`/`upsertLesson`/`deleteLesson`, `fetchResources`/`upsertResource`/`deleteResource` | `COURSE_SECTION`, `LESSON`, `LESSON_RESOURCE` / `CREATE`, `UPDATE`, `DELETE` | `executeSectionOp`, `executeLessonOp`, `executeResourceOp` *(no pull in `pullCloudStateForUser`; uses `syncCurriculumFromCloud` on demand; no timestamp conflict check on resources)* | **NOT RUN (BLOCKED)** |
| **C. Enrollments** | `EnrollmentRepository` | `EnrollmentDao` | `LmsRemoteDataSource`: `enrollInCourse` RPC, `fetchMyEnrollments`, `cancelOwnEnrollment`, `updateEnrollmentStatusAsStaff` | `ENROLLMENT` / `RPC_ENROLL` (`REQUEST`), `UPDATE` (`CANCEL`, `STAFF_STATUS`) | `executeEnrollmentOp` + pull guard | **NOT RUN (BLOCKED)** |
| **D. Lesson Progress** | **`CurriculumRepository`** *(shared with Module B)* | `LessonProgressDao` | `LmsRemoteDataSource`: `fetchMyLessonProgress`, `upsertLessonProgress` | `LESSON_PROGRESS` / `UPDATE` *(note: `recordLessonAccess` writes `LOCAL_ONLY` and does NOT enqueue; `setLessonCompletion` enqueues)* | `executeLessonProgressOp` + monotonic merge pull (now preserves unresolved `syncStatus`) | **NOT RUN (BLOCKED)** |
| **E. Quizzes & Attempts** | `QuizRepository` | `QuizDao` | `LmsRemoteDataSource`: `fetchQuizzes`/`fetchQuizById`/`upsertQuiz`/`deleteQuiz`, `upsertQuizQuestion`/`replaceQuizOptions`/`deleteQuizQuestion`, `submitQuizAttemptIdempotent` RPC, `fetchMyQuizAttempts` | `QUIZ`, `QUIZ_QUESTION` / `CREATE`, `UPDATE`, `DELETE`; `QUIZ_ATTEMPT` / `RPC_SUBMIT_QUIZ` *(note: `deleteQuiz` not wired from repo/UI)* | `executeQuizOp` *(conflict check added in B.1)*, `executeQuizQuestionOp`, `executeQuizAttemptOp` + pull (`fetchMyQuizAttempts`) | **NOT RUN (BLOCKED)** |
| **F. Assignments & Submissions** | `AssignmentRepository` | `AssignmentDao` | `LmsRemoteDataSource`: `fetchAssignments`/`fetchAssignmentById`/`upsertAssignment`/`deleteAssignment`, `fetchMySubmissions`/`insertSubmission`/`updateSubmission`/`gradeSubmission` | `ASSIGNMENT` / `CREATE`, `UPDATE`, `DELETE`; `ASSIGNMENT_SUBMISSION` / `CREATE`, `UPDATE`, `RPC_GRADE_SUBMISSION` *(note: `deleteAssignment` not wired from repo/UI; student submission edit `UPDATE` not exposed on repo)* | `executeAssignmentOp` *(conflict check added in B.1)*, `executeSubmissionOp` (`23505` → `SYNCED`) + pull guard *(added in B.1)* | **NOT RUN (BLOCKED)** |
| **G. Announcements** | `AnnouncementRepository` | `AnnouncementDao` | `LmsRemoteDataSource`: `fetchAnnouncements`/`fetchAnnouncementById`/`upsertAnnouncement`/`deleteAnnouncement` | `ANNOUNCEMENT` / `CREATE`, `UPDATE`, `DELETE` | `executeAnnouncementOp` + pull guard + `resolveConflictUseServer` | **NOT RUN (BLOCKED)** |

## Live Offline Sync & Scenario Checklist (Pending Staging)

All 16 scenarios from Phase B.1 Section 7 require a real non-production Supabase project and remain **NOT RUN (BLOCKED)**:
1. Offline create & reconnect — `NOT RUN` *(fake-remote tested in `PhaseBSyncInstrumentedTest`)*
2. Offline update & reconnect — `NOT RUN`
3. Offline delete & reconnect — `NOT RUN`
4. App termination with pending ops — `NOT RUN`
5. Device/emulator reboot resume — `NOT RUN`
6. Resumed sync after restart — `NOT RUN`
7. Mid-upload network interruption — `NOT RUN`
8. Retry after connectivity returns — `NOT RUN`
9. Forced duplicate worker execution — `NOT RUN`
10. Zero duplicate cloud records — `NOT RUN` *(SQL idempotency verified in CI Postgres `49475001411`)*
11. Real server `42501`/403 authorization failure — `NOT RUN` *(classified in unit + instrumented fake tests)*
12. Permanent failure does not loop — `NOT RUN` *(fake-remote tested)*
13. Real second-client conflict — `NOT RUN` *(fake-remote tested)*
14. Preserved server snapshot — `NOT RUN` *(fake-remote tested)*
15. Resolve using server data — `NOT RUN` *(fake-remote tested)*
16. Resolve using reviewed local retry — `NOT RUN` *(reset verified in B.1 instrumented test)*
