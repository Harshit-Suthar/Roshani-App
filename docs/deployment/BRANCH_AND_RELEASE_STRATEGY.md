# Branch & Release Strategy Guide

## 1. Branching Model

LearnHub enforces a feature-branch workflow. Commits are never pushed directly to `main`:

```
main ──────────────────────────────────────────────────────────> [Production Release Tag]
  │                                                                 ▲
  ├──────> feat/feature-name ───> [Pull Request & CI Quality Gate] ──┤
  │                                                                 │
  └──────> fix/bug-fix-name ────> [Pull Request & CI Quality Gate] ──┘
```

| Branch Pattern | Purpose | Target Merge Branch |
| :--- | :--- | :--- |
| `main` | Production-ready code line. | N/A |
| `feat/*` | New feature implementation. | `main` |
| `fix/*` | Bug fixes, security, and hygiene remediation. | `main` |
| `ci/*` | Workflow and build pipeline updates. | `main` |
| `docs/*` | Documentation updates. | `main` |

---

## 2. Pull Request & Quality Gate Requirements

Before any Pull Request is merged into `main`, the following automated CI checks must pass:
1. **Deno Verification (`deno-verification`):** Type-checks Deno Edge Functions and runs 28 security unit tests.
2. **Android JVM Tests & Lint (`android-build-and-unit-tests`):**
   - `./gradlew :app:ktlintCheck`
   - `./gradlew :app:detekt`
   - `./gradlew :app:testDebugUnitTest` (90+ JVM unit tests)
   - `./gradlew :app:dependencyCheckAnalyze` (OWASP security audit)
   - `./gradlew :app:lintDebug :app:lintRelease`
3. **Android Release AAB (`android-release-bundle`):** Compiles signed release AAB (`:app:bundleRelease`) and verifies R8 obfuscation mapping file.

---

## 3. Play Store Release Tracks & Versioning

- **Version Code (`VERSION_CODE`):** Monotonically increasing integer (e.g. `1`, `2`, `3`). Set via environment variable in CI.
- **Version Name (`VERSION_NAME`):** Semantic version string (e.g. `1.0.0`, `1.0.1`).
- **Release Tracks:**
  - **Internal Testing:** Nightly developer builds.
  - **Staging / Closed Beta:** Staging APK/AAB tested against Supabase Staging environment.
  - **Production:** Signed AAB with R8 obfuscation submitted to Google Play Console.
