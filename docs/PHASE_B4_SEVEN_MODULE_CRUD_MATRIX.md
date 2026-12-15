# Phase B.4 — Seven-Module Live CRUD Matrix

**Target:** `jnkvtexlalmgmgmjnvec` (`learnhub-staging`) using real user JWTs and the staging publishable key (never committed). All fixture rows (`b4000000-...`) were cleaned up after execution.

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

## Note on Interactive UI Matrix

Live backend CRUD operations above ran directly against staging (`jnkvtexlalmgmgmjnvec`) via HTTP/PostgREST/RPC/Edge Functions using the exact column lists and least-privilege constraints of the Android repositories. Full manual tap-through of every Compose screen on `emulator-5554` was not performed; see `PHASE_B4_FINAL_REPORT.md` Section M.
