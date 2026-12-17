package com.example.learnhub

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.EnrollmentEntity
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.phase3.AssignmentEntity
import com.example.learnhub.data.phase3.CourseSectionEntity
import com.example.learnhub.data.phase3.LessonEntity
import com.example.learnhub.data.phase3.LessonResourceEntity
import com.example.learnhub.files.FileTransferDirection
import com.example.learnhub.files.FileTransferEntity
import com.example.learnhub.files.FileTransferManager
import com.example.learnhub.files.FileTransferScope
import com.example.learnhub.files.FileTransferStatus
import com.example.learnhub.files.FileValidationPolicy
import com.example.learnhub.files.FileValidator
import com.example.learnhub.files.StorageContractConfig
import com.example.learnhub.files.StorageDownloadRequest
import com.example.learnhub.files.StorageErrorCode
import com.example.learnhub.files.StorageFileGateway
import com.example.learnhub.files.StorageGatewayResult
import com.example.learnhub.files.StorageObjectState
import com.example.learnhub.files.StorageUploadReceipt
import com.example.learnhub.files.StorageUploadRequest
import com.example.learnhub.lms.AssignmentRepository
import com.example.learnhub.lms.CurriculumRepository
import com.example.learnhub.lms.EnrollmentStatus
import com.example.learnhub.lms.LmsResult
import com.example.learnhub.lms.ResourceType
import com.example.learnhub.lms.SyncStatus
import com.example.learnhub.sync.SyncSessionProvider
import com.example.learnhub.ui.lms.AssignmentsScreen
import com.example.learnhub.ui.lms.CurriculumManagementScreen
import com.example.learnhub.ui.lms.EnhancedLessonViewerScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File

@RunWith(AndroidJUnit4::class)
class PhaseCAndroidFilesInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class TestSessionProvider(
        var uid: String? = null,
        var email: String? = null,
        var authenticated: Boolean = true
    ) : SyncSessionProvider {
        override fun currentUserId(): String? = uid
        override fun currentUserEmail(): String? = email
        override fun isAuthenticated(): Boolean = authenticated && !uid.isNullOrBlank()
    }

    private class FakeContractConfig : StorageContractConfig {
        override val isConfigured: Boolean = true
        override val courseResourceBucket: String = "test-course-resources"
        override val assignmentSubmissionBucket: String = "test-assignment-submissions"

        override fun buildCourseResourcePath(
            courseId: String,
            lessonId: String,
            fileUuid: String,
            extension: String
        ): String = "$courseId/$lessonId/$fileUuid.$extension"

        override fun buildAssignmentSubmissionPath(
            courseId: String,
            assignmentId: String,
            studentId: String,
            fileUuid: String,
            extension: String
        ): String = "$courseId/$assignmentId/$studentId/$fileUuid.$extension"

        override fun buildCanonicalObjectUrl(bucket: String, objectPath: String): String =
            "https://example.supabase.co/storage/v1/object/authenticated/$bucket/$objectPath"
    }

    private class FakeStorageFileGateway : StorageFileGateway {
        var nextUploadFailure: StorageGatewayResult.Failure? = null
        var nextDownloadFailure: StorageGatewayResult.Failure? = null
        val uploadedKeys = mutableListOf<String>()
        val deletedKeys = mutableListOf<String>()
        val downloadedContent = mutableMapOf<String, ByteArray>()

        override suspend fun uploadFile(
            request: StorageUploadRequest,
            onProgress: suspend (Float) -> Unit
        ): StorageGatewayResult<StorageUploadReceipt> {
            nextUploadFailure?.let { return it }
            onProgress(0.5f)
            val key = "${request.bucket}/${request.objectPath}"
            uploadedKeys.add(key)
            downloadedContent[key] = request.localFile.readBytes()
            onProgress(1.0f)
            return StorageGatewayResult.Success(
                StorageUploadReceipt(
                    bucket = request.bucket,
                    objectPath = request.objectPath,
                    canonicalReferenceUrl = "https://example.supabase.co/storage/v1/object/authenticated/$key"
                )
            )
        }

        override suspend fun downloadFile(
            request: StorageDownloadRequest,
            targetFile: File,
            onProgress: suspend (Float) -> Unit
        ): StorageGatewayResult<File> {
            nextDownloadFailure?.let { return it }
            val key = "${request.bucket}/${request.objectPath}"
            val bytes = downloadedContent[key]
                ?: return StorageGatewayResult.Failure(StorageErrorCode.NOT_FOUND, "Object not found")
            onProgress(0.5f)
            targetFile.parentFile?.mkdirs()
            targetFile.writeBytes(bytes)
            onProgress(1.0f)
            return StorageGatewayResult.Success(targetFile)
        }

        override suspend fun deleteFile(bucket: String, objectPath: String): StorageGatewayResult<Unit> {
            deletedKeys.add("$bucket/$objectPath")
            downloadedContent.remove("$bucket/$objectPath")
            return StorageGatewayResult.Success(Unit)
        }

        override suspend fun getAuthorizedDownloadReference(
            bucket: String,
            objectPath: String,
            ttlSeconds: Int
        ): StorageGatewayResult<String> =
            StorageGatewayResult.Success("https://example.supabase.co/storage/v1/object/sign/$bucket/$objectPath")

        override suspend fun queryUploadState(bucket: String, objectPath: String): StorageGatewayResult<StorageObjectState> {
            val key = "$bucket/$objectPath"
            return StorageGatewayResult.Success(
                if (downloadedContent.containsKey(key)) StorageObjectState.EXISTS else StorageObjectState.NOT_FOUND
            )
        }
    }

    private fun seedCourseAndLesson(db: LearnHubDatabase, facultyId: String = "faculty-1") {
        runBlocking {
            db.courseDao().insertCourse(
                CourseEntity(
                    id = "course-1",
                    title = "CAD Fundamentals",
                    instructor = "Prof. Test",
                    description = "Intro CAD",
                    duration = "4 Weeks",
                    category = "PDM",
                    instructorId = facultyId,
                    status = "published"
                )
            )
            db.courseSectionDao().upsertSection(
                CourseSectionEntity(
                    id = "sec-1",
                    courseId = "course-1",
                    title = "Module 1",
                    sortOrder = 0
                )
            )
            db.lessonDao().upsertLesson(
                LessonEntity(
                    id = "lesson-1",
                    sectionId = "sec-1",
                    courseId = "course-1",
                    title = "Sketching Basics",
                    sortOrder = 0,
                    isPublished = true
                )
            )
            db.enrollmentDao().insertEnrollment(
                EnrollmentEntity(
                    userEmail = "student@test.com",
                    courseId = "course-1",
                    status = EnrollmentStatus.ACTIVE
                )
            )
            db.assignmentDao().upsertAssignment(
                AssignmentEntity(
                    id = "assign-1",
                    courseId = "course-1",
                    title = "Part Drawing 1",
                    description = "Upload PDF drawing",
                    maxScore = 100,
                    isPublished = true
                )
            )
        }
    }

    @Test
    fun offlineQueue_preservesLocalFileAcrossRestartAndRecoversWhenOnline() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "phase_c_restart_test.db"
        context.deleteDatabase(dbName)
        val stagingDir = File(context.cacheDir, "test_staging_restart").apply { deleteRecursively(); mkdirs() }

        try {
            val session = TestSessionProvider(uid = "faculty-1", email = "faculty@test.com")
            val gateway = FakeStorageFileGateway().apply {
                nextUploadFailure = StorageGatewayResult.Failure(
                    code = StorageErrorCode.TRANSIENT_NETWORK,
                    message = "Offline",
                    retryable = true
                )
            }
            var now = 1_700_000_000_000L

            val db1 = Room.databaseBuilder(context, LearnHubDatabase::class.java, dbName)
                .allowMainThreadQueries()
                .build()
            seedCourseAndLesson(db1)

            val pdfBytes = "%PDF-1.4\nCourse Handout".toByteArray()
            val draft = (FileValidator.validateAndStageStream(
                inputStream = ByteArrayInputStream(pdfBytes),
                rawFileName = "handout.pdf",
                declaredMimeType = "application/pdf",
                reportedSizeBytes = pdfBytes.size.toLong(),
                policy = FileValidationPolicy.COURSE_RESOURCE,
                stagingDirectory = stagingDir,
                fileUuid = "file-uuid-restart-1"
            ) as LmsResult.Success).data

            val manager1 = FileTransferManager(
                database = db1,
                storageGateway = gateway,
                contractConfig = FakeContractConfig(),
                sessionProvider = session,
                clockMs = { now }
            )

            runBlocking {
                val enqueued = manager1.enqueueCourseResourceUpload(
                    actorRole = "faculty",
                    actorUserId = "faculty-1",
                    actorEmail = "faculty@test.com",
                    courseId = "course-1",
                    lessonId = "lesson-1",
                    title = "Week 1 Handout",
                    resourceType = ResourceType.PDF,
                    draft = draft
                )
                assertTrue(enqueued is LmsResult.Success)
                val failReport = manager1.processPendingUploads("faculty-1")
                assertEquals(1, failReport.retried)
                assertTrue("Local staged file must remain after transient failure", draft.stagedFile.exists())
            }
            db1.close()

            // Simulate process restart + network recovery
            now += 120_000L
            gateway.nextUploadFailure = null
            val db2 = Room.databaseBuilder(context, LearnHubDatabase::class.java, dbName)
                .allowMainThreadQueries()
                .build()
            val manager2 = FileTransferManager(
                database = db2,
                storageGateway = gateway,
                contractConfig = FakeContractConfig(),
                sessionProvider = session,
                clockMs = { now }
            )

            runBlocking {
                val persisted = db2.fileTransferDao().getByIdOnce("file-uuid-restart-1")
                assertNotNull(persisted)
                assertEquals(FileTransferStatus.RETRY_SCHEDULED, persisted?.status)

                val recoverReport = manager2.processPendingUploads("faculty-1")
                assertEquals(1, recoverReport.succeeded)
                assertEquals(1, gateway.uploadedKeys.size)

                // Idempotency check: second run must not re-upload
                val secondReport = manager2.processPendingUploads("faculty-1")
                assertEquals(0, secondReport.attempted)
                assertEquals(1, gateway.uploadedKeys.size)

                val updated = db2.fileTransferDao().getByIdOnce("file-uuid-restart-1")
                assertEquals(FileTransferStatus.SYNCED, updated?.status)
                assertFalse("Staged file cleaned after confirmed upload", draft.stagedFile.exists())
            }
            db2.close()
        } finally {
            context.deleteDatabase(dbName)
            stagingDir.deleteRecursively()
        }
    }

    @Test
    fun accountIsolation_blocksCrossUserProcessingRetryAndDeletion() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val stagingDir = File(context.cacheDir, "test_staging_isolation").apply { deleteRecursively(); mkdirs() }

        try {
            seedCourseAndLesson(db, facultyId = "user-a")
            val session = TestSessionProvider(uid = "user-a", email = "usera@test.com")
            val gateway = FakeStorageFileGateway()
            val manager = FileTransferManager(
                database = db,
                storageGateway = gateway,
                contractConfig = FakeContractConfig(),
                sessionProvider = session
            )

            val pdfBytes = "%PDF-1.4\nPrivate".toByteArray()
            val draft = (FileValidator.validateAndStageStream(
                inputStream = ByteArrayInputStream(pdfBytes),
                rawFileName = "private.pdf",
                declaredMimeType = "application/pdf",
                reportedSizeBytes = pdfBytes.size.toLong(),
                policy = FileValidationPolicy.COURSE_RESOURCE,
                stagingDirectory = stagingDir,
                fileUuid = "file-uuid-iso-1"
            ) as LmsResult.Success).data

            runBlocking {
                val res = manager.enqueueCourseResourceUpload(
                    actorRole = "faculty",
                    actorUserId = "user-a",
                    actorEmail = "usera@test.com",
                    courseId = "course-1",
                    lessonId = "lesson-1",
                    title = "Private Resource",
                    resourceType = ResourceType.PDF,
                    draft = draft
                )
                assertTrue(res is LmsResult.Success)

                // Switch active session to User B
                session.uid = "user-b"
                session.email = "userb@test.com"

                val userBRun = manager.processPendingUploads("user-b")
                assertEquals(0, userBRun.attempted)
                assertEquals(0, gateway.uploadedKeys.size)

                val mismatchedRun = manager.processPendingUploads("user-a")
                assertTrue(mismatchedRun.pausedForAccountMismatch)
                assertEquals(0, gateway.uploadedKeys.size)

                val unauthorizedRetry = manager.retryTransfer("user-b", "file-uuid-iso-1")
                assertTrue(unauthorizedRetry is LmsResult.Failure)

                val unauthorizedDelete = manager.cancelOrDeleteTransfer("user-b", "file-uuid-iso-1", deleteRemote = true)
                assertTrue(unauthorizedDelete is LmsResult.Failure)
                assertNotNull(db.fileTransferDao().getByIdOnce("file-uuid-iso-1"))
            }
        } finally {
            db.close()
            stagingDir.deleteRecursively()
        }
    }

    @Test
    fun assignmentAttachment_resubmissionPreservesSubmissionUuidAndDeleteRemovesRemote() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val stagingDir = File(context.cacheDir, "test_staging_assign").apply { deleteRecursively(); mkdirs() }

        try {
            seedCourseAndLesson(db)
            val session = TestSessionProvider(uid = "student-1", email = "student@test.com")
            val gateway = FakeStorageFileGateway()
            val manager = FileTransferManager(
                database = db,
                storageGateway = gateway,
                contractConfig = FakeContractConfig(),
                sessionProvider = session
            )

            val pdfBytes1 = "%PDF-1.4\nDraft 1".toByteArray()
            val pdfBytes2 = "%PDF-1.4\nDraft 2".toByteArray()
            val draft1 = (FileValidator.validateAndStageStream(
                inputStream = ByteArrayInputStream(pdfBytes1),
                rawFileName = "attempt1.pdf",
                declaredMimeType = "application/pdf",
                reportedSizeBytes = pdfBytes1.size.toLong(),
                policy = FileValidationPolicy.ASSIGNMENT_ATTACHMENT,
                stagingDirectory = stagingDir,
                fileUuid = "att-uuid-1"
            ) as LmsResult.Success).data
            val draft2 = (FileValidator.validateAndStageStream(
                inputStream = ByteArrayInputStream(pdfBytes2),
                rawFileName = "attempt2.pdf",
                declaredMimeType = "application/pdf",
                reportedSizeBytes = pdfBytes2.size.toLong(),
                policy = FileValidationPolicy.ASSIGNMENT_ATTACHMENT,
                stagingDirectory = stagingDir,
                fileUuid = "att-uuid-2"
            ) as LmsResult.Success).data

            runBlocking {
                val first = manager.enqueueAssignmentAttachmentUpload(
                    userEmail = "student@test.com",
                    userId = "student-1",
                    assignmentId = "assign-1",
                    submissionText = "Initial draft",
                    draft = draft1
                ) as LmsResult.Success
                val firstSubId = first.data.first.id

                val second = manager.enqueueAssignmentAttachmentUpload(
                    userEmail = "student@test.com",
                    userId = "student-1",
                    assignmentId = "assign-1",
                    submissionText = "Updated draft",
                    draft = draft2
                ) as LmsResult.Success
                val secondSubId = second.data.first.id

                assertEquals("Resubmission must preserve existing submission UUID", firstSubId, secondSubId)

                val allSubs = db.assignmentDao().getLatestSubmissionForAssignmentAndUserOnce("assign-1", "student@test.com")
                assertEquals(firstSubId, allSubs?.id)
                assertEquals("attempt2.pdf", allSubs?.attachmentName)

                val report = manager.processPendingUploads("student-1")
                assertEquals(2, report.succeeded)
                assertEquals(2, gateway.uploadedKeys.size)

                // Delete first attachment remotely + locally
                val deleted = manager.cancelOrDeleteTransfer("student-1", "att-uuid-1", deleteRemote = true)
                assertTrue(deleted is LmsResult.Success)
                assertEquals(1, gateway.deletedKeys.size)
                assertNull(db.fileTransferDao().getByIdOnce("att-uuid-1"))
            }
        } finally {
            db.close()
            stagingDir.deleteRecursively()
        }
    }

    @Test
    fun curriculumManagementUi_displaysQueuedFailedUploadRetryAndRemove() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            seedCourseAndLesson(db)
            val course = runBlocking { db.courseDao().getCourseByIdOnce("course-1")!! }
            val gateway = FakeStorageFileGateway()
            val manager = FileTransferManager(
                database = db,
                storageGateway = gateway,
                contractConfig = FakeContractConfig(),
                sessionProvider = TestSessionProvider(uid = "faculty-1", email = "faculty@test.com")
            )
            val curriculumRepo = CurriculumRepository(
                courseDao = db.courseDao(),
                sectionDao = db.courseSectionDao(),
                lessonDao = db.lessonDao(),
                resourceDao = db.lessonResourceDao(),
                lessonProgressDao = db.lessonProgressDao(),
                enrollmentDao = db.enrollmentDao()
            )

            runBlocking {
                db.lessonResourceDao().upsertResource(
                    LessonResourceEntity(
                        id = "res-ui-1",
                        lessonId = "lesson-1",
                        courseId = "course-1",
                        title = "CAD Blueprint",
                        resourceType = ResourceType.PDF,
                        url = "https://example.supabase.co/storage/v1/object/authenticated/test-course-resources/course-1/lesson-1/res-ui-1.pdf",
                        mimeType = "application/pdf",
                        syncStatus = SyncStatus.SYNCED
                    )
                )
                db.fileTransferDao().upsert(
                    FileTransferEntity(
                        id = "ft-ui-1",
                        ownerUserId = "faculty-1",
                        ownerEmail = "faculty@test.com",
                        scopeType = FileTransferScope.COURSE_RESOURCE,
                        courseId = "course-1",
                        targetEntityId = "lesson-1",
                        linkedRecordId = "res-ui-1",
                        direction = FileTransferDirection.UPLOAD,
                        localFilePath = "/tmp/nonexistent.pdf",
                        originalFileName = "blueprint.pdf",
                        mimeType = "application/pdf",
                        fileExtension = "pdf",
                        fileSizeBytes = 1024L,
                        status = FileTransferStatus.FAILED,
                        lastErrorMessage = "Network timeout"
                    )
                )
            }

            composeRule.setContent {
                CurriculumManagementScreen(
                    course = course,
                    curriculumRepository = curriculumRepo,
                    actorRole = "faculty",
                    actorUserId = "faculty-1",
                    actorEmail = "faculty@test.com",
                    fileTransferManager = manager,
                    onPreviewLesson = {},
                    onBack = {}
                )
            }
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithText("CAD Blueprint", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Sketching Basics", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("CAD Blueprint", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("Retry").assertIsDisplayed()
            composeRule.onNodeWithText("Remove").assertIsDisplayed()
        } finally {
            // In-memory DB: avoid closing while Compose composition is still active during test teardown
        }
    }

    @Test
    fun enhancedLessonViewerUi_displaysStudentDownloadButton() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            seedCourseAndLesson(db)
            val course = runBlocking { db.courseDao().getCourseByIdOnce("course-1")!! }
            val curriculumRepo = CurriculumRepository(
                courseDao = db.courseDao(),
                sectionDao = db.courseSectionDao(),
                lessonDao = db.lessonDao(),
                resourceDao = db.lessonResourceDao(),
                lessonProgressDao = db.lessonProgressDao(),
                enrollmentDao = db.enrollmentDao()
            )
            val lessons = runBlocking {
                db.lessonResourceDao().upsertResource(
                    LessonResourceEntity(
                        id = "res-ui-1",
                        lessonId = "lesson-1",
                        courseId = "course-1",
                        title = "CAD Blueprint",
                        resourceType = ResourceType.PDF,
                        url = "https://example.supabase.co/storage/v1/object/authenticated/test-course-resources/course-1/lesson-1/res-ui-1.pdf",
                        mimeType = "application/pdf",
                        syncStatus = SyncStatus.SYNCED
                    )
                )
                curriculumRepo.getOrderedLessons("course-1", includeUnpublished = true)
            }
            val manager = FileTransferManager(
                database = db,
                storageGateway = FakeStorageFileGateway(),
                contractConfig = FakeContractConfig(),
                sessionProvider = TestSessionProvider(uid = "student-1", email = "student@test.com")
            )

            composeRule.setContent {
                EnhancedLessonViewerScreen(
                    course = course,
                    orderedLessons = lessons,
                    initialLesson = lessons.first(),
                    curriculumRepository = curriculumRepo,
                    userEmail = "student@test.com",
                    userId = "student-1",
                    canMarkComplete = true,
                    fileTransferManager = manager,
                    onBack = {}
                )
            }
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithText("CAD Blueprint", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("CAD Blueprint").assertIsDisplayed()
            composeRule.onNodeWithText("Download").assertIsDisplayed()
        } finally {
            // In-memory DB: avoid closing while Compose composition is still active during test teardown
        }
    }

    @Test
    fun assignmentsScreenUi_studentShowsQueuedAttachmentAndResubmit() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val stagingDir = File(context.cacheDir, "test_staging_ui_student").apply { deleteRecursively(); mkdirs() }
        try {
            seedCourseAndLesson(db)
            val course = runBlocking { db.courseDao().getCourseByIdOnce("course-1")!! }
            val session = TestSessionProvider(uid = "student-1", email = "student@test.com")
            val manager = FileTransferManager(
                database = db,
                storageGateway = FakeStorageFileGateway(),
                contractConfig = FakeContractConfig(),
                sessionProvider = session
            )
            val assignmentRepo = AssignmentRepository(
                courseDao = db.courseDao(),
                assignmentDao = db.assignmentDao(),
                enrollmentDao = db.enrollmentDao()
            )
            val draft = (FileValidator.validateAndStageStream(
                inputStream = ByteArrayInputStream("%PDF-1.4\nSolution".toByteArray()),
                rawFileName = "solution.pdf",
                declaredMimeType = "application/pdf",
                reportedSizeBytes = 17L,
                policy = FileValidationPolicy.ASSIGNMENT_ATTACHMENT,
                stagingDirectory = stagingDir,
                fileUuid = "att-ui-1"
            ) as LmsResult.Success).data

            runBlocking {
                manager.enqueueAssignmentAttachmentUpload(
                    userEmail = "student@test.com",
                    userId = "student-1",
                    assignmentId = "assign-1",
                    submissionText = "Attached solution",
                    draft = draft
                )
            }

            composeRule.setContent {
                AssignmentsScreen(
                    course = course,
                    assignmentRepository = assignmentRepo,
                    userEmail = "student@test.com",
                    userId = "student-1",
                    userRole = "student",
                    canManage = false,
                    fileTransferManager = manager,
                    onBack = {}
                )
            }
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithText("Resubmit").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Resubmit").assertIsDisplayed()
            composeRule.onNodeWithText("solution.pdf").assertIsDisplayed()
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    @Test
    fun assignmentsScreenUi_facultyShowsReviewSubmissionsAndDownload() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val stagingDir = File(context.cacheDir, "test_staging_ui_faculty").apply { deleteRecursively(); mkdirs() }
        try {
            seedCourseAndLesson(db)
            val course = runBlocking { db.courseDao().getCourseByIdOnce("course-1")!! }
            val session = TestSessionProvider(uid = "faculty-1", email = "faculty@test.com")
            val manager = FileTransferManager(
                database = db,
                storageGateway = FakeStorageFileGateway(),
                contractConfig = FakeContractConfig(),
                sessionProvider = session
            )
            val assignmentRepo = AssignmentRepository(
                courseDao = db.courseDao(),
                assignmentDao = db.assignmentDao(),
                enrollmentDao = db.enrollmentDao()
            )
            val draft = (FileValidator.validateAndStageStream(
                inputStream = ByteArrayInputStream("%PDF-1.4\nSolution".toByteArray()),
                rawFileName = "solution.pdf",
                declaredMimeType = "application/pdf",
                reportedSizeBytes = 17L,
                policy = FileValidationPolicy.ASSIGNMENT_ATTACHMENT,
                stagingDirectory = stagingDir,
                fileUuid = "att-ui-2"
            ) as LmsResult.Success).data

            runBlocking {
                manager.enqueueAssignmentAttachmentUpload(
                    userEmail = "student@test.com",
                    userId = "student-1",
                    assignmentId = "assign-1",
                    submissionText = "Attached solution",
                    draft = draft
                )
            }

            composeRule.setContent {
                AssignmentsScreen(
                    course = course,
                    assignmentRepository = assignmentRepo,
                    userEmail = "faculty@test.com",
                    userId = "faculty-1",
                    userRole = "faculty",
                    canManage = true,
                    fileTransferManager = manager,
                    onBack = {}
                )
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Review Submissions").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Download").assertIsDisplayed()
        } finally {
            stagingDir.deleteRecursively()
        }
    }
}
