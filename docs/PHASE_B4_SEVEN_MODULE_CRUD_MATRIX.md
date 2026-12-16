# Phase B.4 — Seven-Module Live CRUD Matrix

**Target:** `jnkvtexlalmgmgmjnvec` (`learnhub-staging`) using real synthetic user JWTs and the staging publishable key (never committed).  
**Client APK (Phase B.4.1):** `com.example.learnhub.staging` (`app-staging.apk`, `21,691,283` bytes) on `emulator-5554` (Android 17 / API 37).  
**Hygiene:** All `b4000000-...` and `b4100000-...` fixture rows were cleaned up; post-cleanup query verified **`0` rows** across all 13 staging tables.

## Part 1 — Live Staging API / PostgREST / RPC Matrix (Phase B.4, `73/73` PASS)

| Module | Live Operation Tested | Actor | Result | Status |
|---|---|---|---|---|
| **Mod-A: Courses** | Create published Course A, draft Course B, approval Course C | Admin | `HTTP 201` ×3 | PASS |
| Mod-A | Archive Course B & restore to draft | Admin | `HTTP 200` (`archived` → `draft`) | PASS |
| Mod-A | Student reads catalogue | Student A | `HTTP 200`, `count=2` (published only; draft hidden) | PASS |
| Mod-A | Assigned `PRIMARY` faculty updates Course A | Faculty | `HTTP 200`, `updated_at` advanced | PASS |
| Mod-A | Assigned `REVIEWER` reads / attempts update on Course A | Reviewer | Read `HTTP 200 (1 row)`; write `HTTP 200 (0 rows)` | PASS |
| Mod-A | Unassigned faculty updates Course B | Faculty | `HTTP 200 (0 rows)` | PASS |
| Mod-A | Attempt course ownership reassignment | Faculty | `HTTP 403` | PASS |
| **Mod-B: Curriculum** | Create section, lessons (`text`, protected + preview), resource | Faculty | `HTTP 201` | PASS |
| Mod-B | Update section & lesson | Faculty | `HTTP 200 / 200` | PASS |
| Mod-B | Student & Reviewer attempt curriculum mutation | Student A / Reviewer | `HTTP 200 (0)` / `HTTP 200 (0)` | PASS |
| Mod-B | Unenrolled student reads restricted resource | Student B | `HTTP 200 (0 rows)` | PASS |
| Mod-B | Enrolled student reads restricted resource | Student A | `HTTP 200 (1 row)` | PASS |
| **Mod-C: Enrollments** | `enroll_in_course` (open → `active`) | Student A | `HTTP 200`, `status=active` | PASS |
| Mod-C | `enroll_in_course` (approval_required → `pending`) | Student A | `HTTP 200`, `status=pending` | PASS |
| Mod-C | Self-promote `pending -> completed` | Student A | `HTTP 403 (42501)` | PASS |
| Mod-C | Self-promote `active -> completed` (`B4-01` regression) | Student A | `HTTP 403` (fixed by `20261218000001`) | PASS |
| Mod-C | Faculty approves pending enrollment | Faculty | `HTTP 200`, `status=active` | PASS |
| Mod-C | Faculty marks active enrollment `completed` | Faculty | `HTTP 200`, `status=completed` | PASS |
| Mod-C | Student attempts `completed -> active` / `completed -> cancelled` | Student A | `HTTP 403` / `HTTP 403` | PASS |
| Mod-C | Cross-student enrollment read | Student B | `HTTP 200 (0 rows)` | PASS |
| **Mod-D: Lesson Progress** | Upsert lesson progress | Student A | `HTTP 201` | PASS |
| Mod-D | Cross-student progress read / update | Student B | `HTTP 200 (0)` / `HTTP 200 (0)` | PASS |
| **Mod-E: Quizzes** | Create quiz & question (column-scoped `select` omitting `explanation`) | Faculty | `HTTP 201 / 201` | PASS |
| Mod-E | Atomic `replace_quiz_options` (valid 2 options) | Faculty | `HTTP 200`, `replaced=2` | PASS |
| Mod-E | Atomic `replace_quiz_options` rollback on invalid payload | Faculty | `HTTP 400`, `survivingOptions=2` | PASS |
| Mod-E | Student attempts `is_correct` / `explanation` / `get_quiz_for_staff` / edit answer key | Student A | `403 / 403 / 403 / 403` | PASS |
| Mod-E | Idempotent `submit_quiz_attempt_idempotent` replay | Student A | `HTTP 200/200`, `sameId=True`, `passed=True` | PASS |
| **Mod-F: Assignments** | Create published assignment | Faculty | `HTTP 201` | PASS |
| Mod-F | Column-safe submission insert (server-assigned `id`) | Student A | `HTTP 201`, `hasServerId=True` | PASS |
| Mod-F | Duplicate submission with same `client_request_id` | Student A | `HTTP 409`, `code=23505` | PASS |
| Mod-F | Cross-student submission read | Student B | `HTTP 200 (0 rows)` | PASS |
| Mod-F | Student / Reviewer attempt grading RPC | Student A / Reviewer | `403 / 403` | PASS |
| Mod-F | Faculty grades submission via RPC | Faculty | `HTTP 200` | PASS |
| Mod-F | Student attempts score forgery | Student A | `HTTP 403` | PASS |
| **Mod-G: Announcements** | Admin org-wide + Faculty course-scoped announcements created | Admin / Faculty | `HTTP 201 / 201` | PASS |
| Mod-G | Visibility scoping (enrolled A vs unenrolled B) | Student A / B | `stuA=2`, `stuB=1` | PASS |
| Mod-G | Student / Reviewer attempt announcement create | Student A / Reviewer | `403 / 403` | PASS |

## Part 2 — Manual Android Compose UI Acceptance (Phase B.4.1, `emulator-5554` → Staging)

Every module below was manually tapped on `com.example.learnhub.staging` and cross-checked across Compose UI, Room SQLite (exported via `base64` + `python sqlite3`), and staging Supabase (`supabase db query --remote=jnkvtexlalmgmgmjnvec --yes`).

| Module | Live Manual UI Flow | UI / Room / Staging Evidence | Status |
|---|---|---|---|
| **Mod-A: Courses** | Launch Courses catalogue, tap `Sync Cloud Courses` (`B4.1-01` fix) | Zero raw `42501`/URL/header error banner; `B4.1 Live UI Course` displays `Enrolled` badge | **PASS** (Manual UI) |
| **Mod-B: Curriculum** | Tap `START LEARNING` → open lesson (`B4.1-03` fix) | Renders real cloud `MODULE 1: SETUP` → `Lesson 1: Architecture` (`10 min`) and `EnhancedLessonViewerScreen` (`Overview`, `Learning Resources`: `Architecture Reference`, `LINK`). No legacy fallback | **PASS** (Manual UI) |
| **Mod-C: Enrollments** | Student A taps `ENROLL NOW` | `My Learning`: `1 Enrolled`, `1 Active`; Staging `course_enrollments` = `active`; `sync_operations` = `SYNCED` | **PASS** (Manual UI) |
| **Mod-D: Lesson Progress** | Tap `Mark Lesson Complete` | UI shows `Completed ✓ (Tap to undo)` and `100% Completed`; Room `lesson_progress` = `(b4100000-...0021, 1, 'SYNCED')`; Staging `public.lesson_progress` = `true \| 2026-12-15 11:09:32.367+00` | **PASS** (Manual UI) |
| **Mod-E: Quizzes** | Open quiz → answer → tap `Submit Quiz` (`B4.1-06` fix) | Room `quiz_options.isCorrect` verified `null` (student-safe). Online submit immediately displayed `Quiz Passed! 🎉`, `Score: 1/1 pts (100%)`, `Correct: 1 • Incorrect: 0 • Unanswered: 0`, `Remaining attempts: 4`. Prior queued attempts also synced via RPC (`f2e964de-...`, `6c3f3ea6-...`, `100%`, `passed=true`) | **PASS** (Manual UI) |
| **Mod-F: Assignments** | Tap `Assignments` button (`B4.1-05` fix) → submit `B4.1_UI_sync_summary_verified` (`B4-02`) | UI button reads `Assignments` (not `Quiz History`); UI shows `Assignment submitted.`, `Your status: SUBMITTED`, `Resubmit`. Staging DB `4c62756e-...`; Room replaced provisional `4bee83ce-...` with `4c62756e-...` (`SYNCED`, **0 local duplicates**) | **PASS** (Manual UI; UX note `B4.1-07` on cold reopen showing `Submit`) |
| **Mod-G: Announcements** | Open `Notifications` & check Dashboard button RBAC (`B4.1-02` fix) | Displays `B4.1 Course Update` and `B4.1 Org Welcome` (`SYNCED` in Room). `Create Announcement` hidden for Student A & Student B; visible for Faculty, Reviewer (`Faculty` badge), and Admin | **PASS** (Manual UI) |
| **Admin / Faculty Workspaces** | Sign in as `faculty`, `admin`, `reviewer` | `Faculty Workspace` shows `Assigned Courses: 1`, `Enrolled Students: 1`, `B4.1 Live UI Course` (`PRIMARY`); `Admin` shows `Manage Users`, `Manage Courses`, `Legacy Reconciliation`, `Admin Console`; `reviewer` shows `Faculty Workspace` without `Manage Users` | **PASS** (Manual UI) |
