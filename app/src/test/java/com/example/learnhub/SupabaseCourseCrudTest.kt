package com.example.learnhub

import com.example.learnhub.data.CourseDao
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.CourseInput
import com.example.learnhub.data.CourseOperationError
import com.example.learnhub.data.CourseOperationResult
import com.example.learnhub.data.CourseRemoteDataSource
import com.example.learnhub.data.SupabaseCourse
import com.example.learnhub.data.SupabaseCourseRepository
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.UUID

class SupabaseCourseCrudTest {

    private val courseUuid1 = "11111111-1111-4111-8111-111111111111"
    private val courseUuid2 = "22222222-2222-4222-8222-222222222222"
    private val missingUuid = "99999999-9999-4999-8999-999999999999"

    private class FakeCourseRemoteDataSource(
        override val supportsCloudArchiving: Boolean = false
    ) : CourseRemoteDataSource {
        val courses = LinkedHashMap<String, SupabaseCourse>()
        val archivedAtById = LinkedHashMap<String, String?>()

        var failNextOperationWith: Exception? = null
        var forceEmptyUpdateResult: Boolean = false
        var forceEmptyDeleteResult: Boolean = false
        var deleteCallCount: Int = 0
        var archiveCallCount: Int = 0
        var restoreCallCount: Int = 0
        private var createdCounter = 0

        private fun consumeFailure() {
            val failure = failNextOperationWith
            failNextOperationWith = null
            if (failure != null) throw failure
        }

        override suspend fun fetchRange(from: Long, to: Long): List<SupabaseCourse> {
            consumeFailure()
            val ordered = courses.values.sortedWith(
                compareBy<SupabaseCourse, String?>(nullsLast()) { it.createdAt }
                    .thenBy { it.id }
            )
            val start = from.toInt()
            if (start >= ordered.size) return emptyList()
            val endExclusive = minOf(to.toInt() + 1, ordered.size)
            return ordered.subList(start, endExclusive)
        }

        override suspend fun getCourseById(id: String): SupabaseCourse? {
            consumeFailure()
            return courses[id.trim().lowercase()]
        }

        override suspend fun findCoursesByTitle(title: String): List<SupabaseCourse> {
            consumeFailure()
            val normalized = title.trim()
            return courses.values.filter { it.title.trim().equals(normalized, ignoreCase = true) }
        }

        override suspend fun createCourse(input: CourseInput, id: String?): SupabaseCourse {
            consumeFailure()
            val assignedId = id?.trim()?.lowercase() ?: UUID.randomUUID().toString()
            createdCounter++
            val created = SupabaseCourse(
                id = assignedId,
                title = input.title,
                instructor = input.instructor,
                description = input.description,
                duration = input.duration,
                category = input.category,
                createdAt = "2026-12-11T10:00:0${createdCounter}Z"
            )
            courses[assignedId] = created
            return created
        }

        override suspend fun updateCourse(id: String, input: CourseInput): SupabaseCourse? {
            consumeFailure()
            if (forceEmptyUpdateResult) return null
            val key = id.trim().lowercase()
            val existing = courses[key] ?: return null
            val updated = existing.copy(
                title = input.title,
                instructor = input.instructor,
                description = input.description,
                duration = input.duration,
                category = input.category
            )
            courses[key] = updated
            return updated
        }

        override suspend fun deleteCourse(id: String): Boolean {
            deleteCallCount++
            consumeFailure()
            if (forceEmptyDeleteResult) return false
            return courses.remove(id.trim().lowercase()) != null
        }

        override suspend fun archiveCourse(id: String, archivedAtIso: String): SupabaseCourse? {
            archiveCallCount++
            if (!supportsCloudArchiving) {
                return super.archiveCourse(id, archivedAtIso)
            }
            consumeFailure()
            val key = id.trim().lowercase()
            val existing = courses[key] ?: return null
            archivedAtById[key] = archivedAtIso
            return existing
        }

        override suspend fun restoreCourse(id: String): SupabaseCourse? {
            restoreCallCount++
            if (!supportsCloudArchiving) {
                return super.restoreCourse(id)
            }
            consumeFailure()
            val key = id.trim().lowercase()
            val existing = courses[key] ?: return null
            archivedAtById[key] = null
            return existing
        }
    }

    private class FakeCourseDao : CourseDao {
        private val coursesMap = LinkedHashMap<String, CourseEntity>()
        private val stateFlow = MutableStateFlow<List<CourseEntity>>(emptyList())

        val enrolledCourseIds = mutableSetOf<String>()
        val lessonProgressCourseIds = mutableSetOf<String>()
        val quizResultCourseIds = mutableSetOf<String>()

        private fun emitSnapshot() {
            stateFlow.value = coursesMap.values.sortedWith(
                compareBy<CourseEntity> { it.isArchived }.thenBy { it.title }
            )
        }

        override suspend fun insertCourse(course: CourseEntity) {
            coursesMap[course.id] = course
            emitSnapshot()
        }

        override suspend fun insertCourseIfNotExists(course: CourseEntity) {
            coursesMap.putIfAbsent(course.id, course)
            emitSnapshot()
        }

        override suspend fun updateCloudCourseMetadata(
            courseId: String,
            title: String,
            instructor: String,
            description: String,
            duration: String,
            category: String,
            createdAt: String?,
            syncSource: String,
            status: String?,
            thumbnailUrl: String?,
            instructorId: String?,
            enrollmentType: String?,
            updatedAt: Long?
        ): Int {
            val existing = coursesMap[courseId] ?: return 0
            coursesMap[courseId] = existing.copy(
                title = title,
                instructor = instructor,
                description = description,
                duration = duration,
                category = category,
                createdAt = createdAt,
                syncSource = syncSource,
                status = status ?: existing.status,
                thumbnailUrl = thumbnailUrl ?: existing.thumbnailUrl,
                instructorId = instructorId ?: existing.instructorId,
                enrollmentType = enrollmentType ?: existing.enrollmentType,
                updatedAt = updatedAt ?: existing.updatedAt
            )
            emitSnapshot()
            return 1
        }

        override suspend fun getAllCoursesOnce(): List<CourseEntity> = coursesMap.values.toList()

        override fun getAllCourses(): Flow<List<CourseEntity>> =
            stateFlow.map { list -> list.filter { !it.isArchived }.sortedBy { it.title } }

        override suspend fun getCourseByIdOnce(courseId: String): CourseEntity? = coursesMap[courseId]

        override suspend fun getCourseByTitleOnce(title: String): CourseEntity? =
            coursesMap.values
                .filter { it.title == title }
                .sortedWith(compareBy<CourseEntity> { it.isArchived }.thenBy { it.id })
                .firstOrNull()

        override suspend fun countCoursesByTitle(title: String): Int =
            coursesMap.values.count { it.title == title }

        override suspend fun deleteCourse(course: CourseEntity) {
            check(countCourseDeletionBlockers(course.id) == 0) {
                "Simulated ON DELETE RESTRICT violation for ${course.id}"
            }
            coursesMap.remove(course.id)
            emitSnapshot()
        }

        override fun getAllCoursesForManagement(): Flow<List<CourseEntity>> = stateFlow

        override suspend fun archiveCourse(courseId: String, archivedAt: Long, updatedAt: Long?) {
            val existing = coursesMap[courseId] ?: return
            coursesMap[courseId] = existing.copy(isArchived = true, archivedAt = archivedAt, updatedAt = updatedAt ?: existing.updatedAt)
            emitSnapshot()
        }

        override suspend fun restoreCourse(courseId: String, updatedAt: Long?) {
            val existing = coursesMap[courseId] ?: return
            coursesMap[courseId] = existing.copy(isArchived = false, archivedAt = null, updatedAt = updatedAt ?: existing.updatedAt)
            emitSnapshot()
        }

        override suspend fun updateCourseDetailsById(
            courseId: String,
            title: String,
            instructor: String,
            description: String,
            duration: String,
            category: String,
            updatedAt: Long
        ) {
            val existing = coursesMap[courseId] ?: return
            coursesMap[courseId] = existing.copy(
                title = title,
                instructor = instructor,
                description = description,
                duration = duration,
                category = category,
                updatedAt = updatedAt
            )
            emitSnapshot()
        }

        override suspend fun deleteLessonProgressForCourse(courseId: String) {
            lessonProgressCourseIds.remove(courseId)
        }

        override suspend fun deleteQuizResultsForCourse(courseId: String) {
            quizResultCourseIds.remove(courseId)
        }

        override suspend fun deleteEnrollmentsForCourse(courseId: String) {
            enrolledCourseIds.remove(courseId)
        }

        override suspend fun clearAnnouncementCourseIds(courseId: String) = Unit

        override suspend fun countCourseDeletionBlockers(courseId: String): Int {
            var count = 0
            if (courseId in enrolledCourseIds) count++
            if (courseId in lessonProgressCourseIds) count++
            if (courseId in quizResultCourseIds) count++
            return count
        }

        override suspend fun deleteCourseById(courseId: String) {
            check(countCourseDeletionBlockers(courseId) == 0) {
                "Simulated ON DELETE RESTRICT violation for $courseId"
            }
            coursesMap.remove(courseId)
            emitSnapshot()
        }

        override suspend fun updateCourseMetadataV13(
            courseId: String,
            title: String,
            instructor: String,
            description: String,
            duration: String,
            category: String,
            status: String,
            thumbnailUrl: String?,
            instructorId: String?,
            enrollmentType: String,
            updatedAt: Long
        ) {
            val existing = coursesMap[courseId] ?: return
            coursesMap[courseId] = existing.copy(
                title = title,
                instructor = instructor,
                description = description,
                duration = duration,
                category = category,
                status = status,
                thumbnailUrl = thumbnailUrl,
                instructorId = instructorId,
                enrollmentType = enrollmentType,
                updatedAt = updatedAt
            )
            emitSnapshot()
        }

        override suspend fun updateCourseStatus(
            courseId: String,
            status: String,
            updatedAt: Long
        ) {
            val existing = coursesMap[courseId] ?: return
            coursesMap[courseId] = existing.copy(status = status, updatedAt = updatedAt)
            emitSnapshot()
        }

        override fun observeCategories(publishedOnly: Boolean): Flow<List<String>> =
            stateFlow.map { list ->
                list.filter { !it.isArchived && (!publishedOnly || it.status == "published") }
                    .map { it.category }
                    .distinct()
                    .sorted()
            }

        override suspend fun searchCoursesPaged(
            query: String,
            category: String?,
            status: String?,
            includeArchived: Boolean,
            limit: Int,
            offset: Int
        ): List<CourseEntity> = coursesMap.values
            .filter { c ->
                (includeArchived || !c.isArchived) &&
                    (status == null || c.status == status) &&
                    (category == null || c.category.trim().equals(category.trim(), ignoreCase = true)) &&
                    (query.isBlank() ||
                        c.title.contains(query, ignoreCase = true) ||
                        c.description.contains(query, ignoreCase = true) ||
                        c.instructor.contains(query, ignoreCase = true) ||
                        c.category.contains(query, ignoreCase = true))
            }
            .sortedWith(compareBy<CourseEntity> { it.isArchived }.thenBy { it.title })
            .drop(offset)
            .take(limit)

        override suspend fun countCoursesMatching(
            query: String,
            category: String?,
            status: String?,
            includeArchived: Boolean
        ): Int = searchCoursesPaged(query, category, status, includeArchived, Int.MAX_VALUE, 0).size
    }

    @Test
    fun createCourse_succeedsWithTrimmedFieldsAndSyncsToRoom() = runBlocking {
        val remote = FakeCourseRemoteDataSource()
        val dao = FakeCourseDao()
        val repo = SupabaseCourseRepository(remoteDataSource = remote)

        val result = repo.createCourse(
            title = "  Jetpack Compose Mastery  ",
            instructor = "  Ada Lovelace ",
            description = "  Declarative UI patterns for Android apps. ",
            duration = " 8 Weeks ",
            category = " Mobile Development ",
            courseDao = dao
        )

        assertTrue(result is CourseOperationResult.Success)
        val created = (result as CourseOperationResult.Success).data
        assertTrue(created.id.isNotBlank())
        assertEquals("Jetpack Compose Mastery", created.title)
        assertEquals("Ada Lovelace", created.instructor)
        assertEquals("Declarative UI patterns for Android apps.", created.description)
        assertEquals("8 Weeks", created.duration)
        assertEquals("Mobile Development", created.category)

        val cached = dao.getCourseByIdOnce(created.id)
        assertNotNull(cached)
        assertEquals(SupabaseCourseRepository.SYNC_SOURCE_SUPABASE, cached!!.syncSource)
        assertEquals("Jetpack Compose Mastery", cached.title)
        assertFalse(cached.isArchived)
    }

    @Test
    fun createCourse_normalizesExplicitUuid() = runBlocking {
        val remote = FakeCourseRemoteDataSource()
        val dao = FakeCourseDao()
        val repo = SupabaseCourseRepository(remoteDataSource = remote)

        val upperUuid = "AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE"
        val result = repo.createCourse(
            title = "Kotlin Coroutines",
            instructor = "Grace Hopper",
            description = "Structured concurrency and flows",
            duration = "12 hours",
            category = "Programming",
            id = "  $upperUuid  ",
            courseDao = dao
        )

        assertTrue(result is CourseOperationResult.Success)
        val created = (result as CourseOperationResult.Success).data
        assertEquals(upperUuid.lowercase(), created.id)
        assertNotNull(dao.getCourseByIdOnce(upperUuid.lowercase()))
    }

    @Test
    fun updateCourse_succeedsAndPreservesLocalArchiveAndLearningProgress() = runBlocking {
        val remote = FakeCourseRemoteDataSource()
        remote.courses[courseUuid1] = SupabaseCourse(
            id = courseUuid1,
            title = "Android Fundamentals",
            instructor = "John Smith",
            description = "Original description",
            duration = "6 Weeks",
            category = "Mobile",
            createdAt = "2026-12-10T10:00:00Z"
        )
        val dao = FakeCourseDao()
        dao.insertCourse(
            CourseEntity(
                id = courseUuid1,
                title = "Android Fundamentals",
                instructor = "John Smith",
                description = "Original description",
                duration = "6 Weeks",
                category = "Mobile",
                isArchived = true,
                archivedAt = 1700000005000L,
                syncSource = SupabaseCourseRepository.SYNC_SOURCE_SUPABASE
            )
        )
        dao.enrolledCourseIds.add(courseUuid1)
        dao.lessonProgressCourseIds.add(courseUuid1)

        val repo = SupabaseCourseRepository(remoteDataSource = remote)

        // Updating description/duration while keeping same title must succeed
        val result = repo.updateCourse(
            courseId = courseUuid1.uppercase(),
            title = "Android Fundamentals",
            instructor = "John Smith Jr.",
            description = "Updated Android fundamentals curriculum",
            duration = "1.5 months",
            category = "Mobile Development",
            courseDao = dao
        )

        assertTrue(result is CourseOperationResult.Success)
        val updated = (result as CourseOperationResult.Success).data
        assertEquals("John Smith Jr.", updated.instructor)
        assertEquals("1.5 months", updated.duration)

        val cached = dao.getCourseByIdOnce(courseUuid1)!!
        assertEquals("Updated Android fundamentals curriculum", cached.description)
        assertEquals("Mobile Development", cached.category)
        assertTrue(cached.isArchived)
        assertEquals(1700000005000L, cached.archivedAt)
        assertTrue(courseUuid1 in dao.enrolledCourseIds)
        assertTrue(courseUuid1 in dao.lessonProgressCourseIds)
    }

    @Test
    fun validation_rejectsInvalidFieldsAndInvalidUuids() = runBlocking {
        val remote = FakeCourseRemoteDataSource()
        val repo = SupabaseCourseRepository(remoteDataSource = remote)

        val emptyTitle = repo.createCourse("", "Inst", "Valid desc", "4 Weeks", "Cat")
        assertEquals("title", ((emptyTitle as CourseOperationResult.Failure).error as CourseOperationError.ValidationError).field)

        val missingInstructor = repo.createCourse("Title", "   ", "Valid desc", "4 Weeks", "Cat")
        assertEquals("instructor", ((missingInstructor as CourseOperationResult.Failure).error as CourseOperationError.ValidationError).field)

        val shortDescription = repo.createCourse("Title", "Inst", "ab", "4 Weeks", "Cat")
        assertEquals("description", ((shortDescription as CourseOperationResult.Failure).error as CourseOperationError.ValidationError).field)

        val missingCategory = repo.createCourse("Title", "Inst", "Valid desc", "4 Weeks", " ")
        assertEquals("category", ((missingCategory as CourseOperationResult.Failure).error as CourseOperationError.ValidationError).field)

        val invalidDurations = listOf("", "  ", "0 weeks", "-4 hours", "abc", "10", "5 bananas")
        for (badDuration in invalidDurations) {
            val res = repo.createCourse("Title", "Inst", "Valid desc", badDuration, "Cat")
            assertTrue("Expected failure for duration '$badDuration'", res is CourseOperationResult.Failure)
            val err = (res as CourseOperationResult.Failure).error
            assertTrue("Expected ValidationError for '$badDuration'", err is CourseOperationError.ValidationError)
            assertEquals("duration", (err as CourseOperationError.ValidationError).field)
        }

        val validDurations = listOf("8 Weeks", "12 hours", "1.5 hrs", "30 min", "2 months", "4 modules")
        for ((index, goodDuration) in validDurations.withIndex()) {
            val res = repo.createCourse("Title $index", "Inst", "Valid desc", goodDuration, "Cat")
            assertTrue("Expected success for duration '$goodDuration'", res is CourseOperationResult.Success)
        }

        val invalidUuids = listOf("", "   ", "not-a-uuid", "1-2-3-4-5", "11111111-1111-4111-8111-11111111111Z")
        for (badUuid in invalidUuids) {
            val fetchRes = repo.fetchCourseById(badUuid)
            assertTrue((fetchRes as CourseOperationResult.Failure).error is CourseOperationError.ValidationError)

            val updateRes = repo.updateCourse(badUuid, "T", "I", "Valid desc", "4 Weeks", "C")
            assertTrue((updateRes as CourseOperationResult.Failure).error is CourseOperationError.ValidationError)

            val deleteRes = repo.deleteCourse(badUuid)
            assertTrue((deleteRes as CourseOperationResult.Failure).error is CourseOperationError.ValidationError)

            val archiveRes = repo.archiveCourse(badUuid)
            assertTrue((archiveRes as CourseOperationResult.Failure).error is CourseOperationError.ValidationError)

            val restoreRes = repo.restoreCourse(badUuid)
            assertTrue((restoreRes as CourseOperationResult.Failure).error is CourseOperationError.ValidationError)
        }

        val badPage = repo.fetchCoursesPage(page = -1, pageSize = 10)
        assertTrue((badPage as CourseOperationResult.Failure).error is CourseOperationError.ValidationError)
    }

    @Test
    fun duplicateCourseHandling_blocksDuplicateTitlesAndUuidsOnCreateAndUpdate() = runBlocking {
        val remote = FakeCourseRemoteDataSource()
        remote.courses[courseUuid1] = SupabaseCourse(
            id = courseUuid1,
            title = "Android Development",
            instructor = "Prof A",
            description = "Build Android apps",
            duration = "8 Weeks",
            category = "Mobile"
        )
        remote.courses[courseUuid2] = SupabaseCourse(
            id = courseUuid2,
            title = "Kotlin Basics",
            instructor = "Prof B",
            description = "Learn Kotlin",
            duration = "4 Weeks",
            category = "Programming"
        )
        val dao = FakeCourseDao()
        val repo = SupabaseCourseRepository(remoteDataSource = remote)

        // Duplicate title (case-insensitive + whitespace) on create
        val dupTitleCreate = repo.createCourse(
            title = "  android development  ",
            instructor = "Prof C",
            description = "Another Android course",
            duration = "6 Weeks",
            category = "Mobile",
            courseDao = dao
        )
        assertTrue(dupTitleCreate is CourseOperationResult.Failure)
        val dupErr = (dupTitleCreate as CourseOperationResult.Failure).error
        assertTrue(dupErr is CourseOperationError.DuplicateCourse)
        assertEquals(courseUuid1, (dupErr as CourseOperationError.DuplicateCourse).conflictingCourseId)

        // Duplicate explicit UUID on create
        val dupUuidCreate = repo.createCourse(
            title = "Brand New Course",
            instructor = "Prof C",
            description = "Unique title, conflicting UUID",
            duration = "6 Weeks",
            category = "Mobile",
            id = courseUuid1,
            courseDao = dao
        )
        assertTrue((dupUuidCreate as CourseOperationResult.Failure).error is CourseOperationError.DuplicateCourse)

        // Duplicate title when updating course 2 to match course 1's title within the same category
        val dupTitleUpdate = repo.updateCourse(
            courseId = courseUuid2,
            title = "ANDROID DEVELOPMENT",
            instructor = "Prof B",
            description = "Learn Kotlin",
            duration = "4 Weeks",
            category = "Mobile",
            courseDao = dao
        )
        assertTrue((dupTitleUpdate as CourseOperationResult.Failure).error is CourseOperationError.DuplicateCourse)
        assertEquals("Kotlin Basics", remote.courses[courseUuid2]!!.title)

        // Same title across distinct categories (e.g., Autodesk Infraworks in PDM vs AEC) is allowed
        val crossCat1 = repo.createCourse(
            title = "Autodesk Infraworks",
            instructor = "Roshani Technologies",
            description = "PDM InfraWorks description",
            duration = "8 Weeks",
            category = "PDM",
            courseDao = dao
        )
        val crossCat2 = repo.createCourse(
            title = "Autodesk Infraworks",
            instructor = "Roshani Technologies",
            description = "AEC InfraWorks description",
            duration = "8 Weeks",
            category = "AEC",
            courseDao = dao
        )
        assertTrue(crossCat1 is CourseOperationResult.Success)
        assertTrue(crossCat2 is CourseOperationResult.Success)
    }

    @Test
    fun networkFailuresAndRlsDenials_returnErrorsAndNeverDeleteCachedCourses() = runBlocking {
        val remote = FakeCourseRemoteDataSource()
        remote.courses[courseUuid1] = SupabaseCourse(
            id = courseUuid1,
            title = "Cached Course",
            instructor = "Prof",
            description = "Keep in cache on error",
            duration = "5 Weeks",
            category = "Cloud",
            createdAt = "2026-12-11T00:00:00Z"
        )
        val dao = FakeCourseDao()
        dao.insertCourse(
            CourseEntity(
                id = courseUuid1,
                title = "Cached Course",
                instructor = "Prof",
                description = "Keep in cache on error",
                duration = "5 Weeks",
                category = "Cloud",
                syncSource = SupabaseCourseRepository.SYNC_SOURCE_SUPABASE
            )
        )
        val repo = SupabaseCourseRepository(remoteDataSource = remote)

        remote.failNextOperationWith = IOException("Connection reset")
        val createFail = repo.createCourse("New", "Inst", "Desc here", "4 Weeks", "Cat", courseDao = dao)
        assertTrue((createFail as CourseOperationResult.Failure).error is CourseOperationError.NetworkError)

        remote.failNextOperationWith = HttpRequestTimeoutException("https://example.supabase.co", 5000L)
        val fetchFail = repo.fetchCourseById(courseUuid1, courseDao = dao)
        assertTrue((fetchFail as CourseOperationResult.Failure).error is CourseOperationError.NetworkError)
        assertNotNull(dao.getCourseByIdOnce(courseUuid1))

        remote.failNextOperationWith = IOException("Offline")
        val deleteFail = repo.deleteCourse(courseUuid1, courseDao = dao)
        assertTrue((deleteFail as CourseOperationResult.Failure).error is CourseOperationError.NetworkError)
        assertNotNull("Cached course must not be deleted on network failure", dao.getCourseByIdOnce(courseUuid1))

        // RLS denial (0 rows affected while course exists)
        remote.forceEmptyUpdateResult = true
        val rlsUpdate = repo.updateCourse(courseUuid1, "Cached Course", "Prof", "Updated", "5 Weeks", "Cloud", dao)
        assertTrue((rlsUpdate as CourseOperationResult.Failure).error is CourseOperationError.PermissionDenied)
        remote.forceEmptyUpdateResult = false

        remote.forceEmptyDeleteResult = true
        val rlsDelete = repo.deleteCourse(courseUuid1, dao)
        assertTrue((rlsDelete as CourseOperationResult.Failure).error is CourseOperationError.PermissionDenied)
        assertNotNull(dao.getCourseByIdOnce(courseUuid1))
    }

    @Test
    fun missingRecords_returnNotFoundWithoutAffectingCache() = runBlocking {
        val remote = FakeCourseRemoteDataSource()
        val dao = FakeCourseDao()
        val repo = SupabaseCourseRepository(remoteDataSource = remote)

        val fetchMissing = repo.fetchCourseById(missingUuid, courseDao = dao)
        assertTrue((fetchMissing as CourseOperationResult.Failure).error is CourseOperationError.NotFound)

        val updateMissing = repo.updateCourse(missingUuid, "Title", "Inst", "Valid desc", "4 Weeks", "Cat", dao)
        assertTrue((updateMissing as CourseOperationResult.Failure).error is CourseOperationError.NotFound)

        val deleteMissing = repo.deleteCourse(missingUuid, dao)
        assertTrue((deleteMissing as CourseOperationResult.Failure).error is CourseOperationError.NotFound)
    }

    @Test
    fun deleteCourse_respectsDeletionRulesAndPreservesUserLearningProgress() = runBlocking {
        val remote = FakeCourseRemoteDataSource()
        remote.courses[courseUuid1] = SupabaseCourse(
            id = courseUuid1,
            title = "Unused Cloud Course",
            instructor = "Prof",
            description = "Safe to delete",
            duration = "3 Weeks",
            category = "Misc"
        )
        remote.courses[courseUuid2] = SupabaseCourse(
            id = courseUuid2,
            title = "Enrolled Cloud Course",
            instructor = "Prof",
            description = "Has student progress",
            duration = "6 Weeks",
            category = "Core"
        )

        val dao = FakeCourseDao()
        dao.insertCourse(
            CourseEntity(
                id = courseUuid1,
                title = "Unused Cloud Course",
                instructor = "Prof",
                description = "Safe to delete",
                duration = "3 Weeks",
                category = "Misc",
                syncSource = SupabaseCourseRepository.SYNC_SOURCE_SUPABASE
            )
        )
        dao.insertCourse(
            CourseEntity(
                id = courseUuid2,
                title = "Enrolled Cloud Course",
                instructor = "Prof",
                description = "Has student progress",
                duration = "6 Weeks",
                category = "Core",
                syncSource = SupabaseCourseRepository.SYNC_SOURCE_SUPABASE
            )
        )
        dao.enrolledCourseIds.add(courseUuid2)

        val legacyId = "33333333-3333-4333-8333-333333333333"
        dao.insertCourse(
            CourseEntity(
                id = legacyId,
                title = "Legacy Course",
                instructor = "Local Prof",
                description = "Legacy local course",
                duration = "4 Weeks",
                category = "Legacy",
                syncSource = "LEGACY_LOCAL"
            )
        )

        val repo = SupabaseCourseRepository(remoteDataSource = remote)

        // Blocked when local enrollments / progress / quiz results exist; does not hit remote delete
        val blockedDelete = repo.deleteCourse(courseUuid2, dao)
        assertTrue((blockedDelete as CourseOperationResult.Failure).error is CourseOperationError.DeletionNotPermitted)
        assertEquals(0, remote.deleteCallCount)
        assertNotNull(remote.courses[courseUuid2])
        assertNotNull(dao.getCourseByIdOnce(courseUuid2))

        // Blocked for LEGACY_LOCAL courses
        val legacyBlocked = repo.deleteCourse(legacyId, dao)
        assertTrue((legacyBlocked as CourseOperationResult.Failure).error is CourseOperationError.DeletionNotPermitted)
        assertEquals(0, remote.deleteCallCount)
        assertNotNull(dao.getCourseByIdOnce(legacyId))

        // Allowed for cloud course with zero local blockers
        val allowedDelete = repo.deleteCourse(courseUuid1, dao)
        assertTrue(allowedDelete is CourseOperationResult.Success)
        assertEquals(1, remote.deleteCallCount)
        assertNull(remote.courses[courseUuid1])
        assertNull(dao.getCourseByIdOnce(courseUuid1))
    }

    @Test
    fun paginationAndRoomSync_viaRemoteDataSource_preservesOrderingAndArchivedState() = runBlocking {
        val remote = FakeCourseRemoteDataSource()
        remote.courses[courseUuid2] = SupabaseCourse(
            id = courseUuid2,
            title = "Second Course",
            instructor = "Inst 2",
            description = "Desc 2",
            duration = "4 Weeks",
            category = "Cat",
            createdAt = "2026-12-11T02:00:00Z"
        )
        remote.courses[courseUuid1] = SupabaseCourse(
            id = courseUuid1,
            title = "First Course",
            instructor = "Inst 1",
            description = "Desc 1",
            duration = "3 Weeks",
            category = "Cat",
            createdAt = "2026-12-11T01:00:00Z"
        )

        val dao = FakeCourseDao()
        dao.insertCourse(
            CourseEntity(
                id = courseUuid1,
                title = "Old First Title",
                instructor = "Inst 1",
                description = "Desc 1",
                duration = "3 Weeks",
                category = "Cat",
                isArchived = true,
                archivedAt = 1700000009000L,
                syncSource = SupabaseCourseRepository.SYNC_SOURCE_SUPABASE
            )
        )

        val repo = SupabaseCourseRepository(remoteDataSource = remote)

        val page0 = repo.fetchCoursesPage(page = 0, pageSize = 1)
        assertTrue(page0 is CourseOperationResult.Success)
        val p0Data = (page0 as CourseOperationResult.Success).data
        assertEquals(listOf(courseUuid1), p0Data.items.map { it.id })
        assertTrue(p0Data.hasMore)
        assertEquals(1, p0Data.nextPage)

        val syncResult = repo.syncCoursesToRoom(dao, pageSize = 1)
        assertTrue(syncResult.isComplete)
        assertEquals(2, syncResult.pagesFetched)
        assertEquals(2, syncResult.syncedCoursesCount)

        val syncedFirst = dao.getCourseByIdOnce(courseUuid1)!!
        assertEquals("First Course", syncedFirst.title)
        assertTrue(syncedFirst.isArchived)
        assertEquals(1700000009000L, syncedFirst.archivedAt)
    }

    @Test
    fun syncCoursesToRoom_skipsExcludedCourseIdsWithoutStoppingPagination() = runBlocking {
        val remote = FakeCourseRemoteDataSource()
        remote.courses[courseUuid1] = SupabaseCourse(
            id = courseUuid1,
            title = "Server Overwrite Attempt",
            instructor = "Inst 1",
            description = "Desc 1",
            duration = "4 Weeks",
            category = "Cat"
        )
        remote.courses[courseUuid2] = SupabaseCourse(
            id = courseUuid2,
            title = "Second Course",
            instructor = "Inst 2",
            description = "Desc 2",
            duration = "5 Weeks",
            category = "Cat"
        )
        val dao = FakeCourseDao()
        dao.insertCourse(
            CourseEntity(
                id = courseUuid1,
                title = "Local Unsynced Edit",
                instructor = "Inst 1",
                description = "Desc 1",
                duration = "4 Weeks",
                category = "Cat",
                syncSource = SupabaseCourseRepository.SYNC_SOURCE_SUPABASE
            )
        )

        val repo = SupabaseCourseRepository(remoteDataSource = remote)
        val result = repo.syncCoursesToRoom(
            courseDao = dao,
            pageSize = 1,
            excludedCourseIds = setOf(courseUuid1)
        )

        assertTrue(result.isComplete)
        assertEquals(2, result.pagesFetched)
        assertEquals(1, result.syncedCoursesCount)
        assertEquals("Local Unsynced Edit", dao.getCourseByIdOnce(courseUuid1)?.title)
        assertEquals("Second Course", dao.getCourseByIdOnce(courseUuid2)?.title)
    }

    @Test
    fun archiveAndRestore_respectsSchemaSupportAndUpdatesRoomWhenSupported() = runBlocking {
        // Default unverified backend schema: archive/restore reports UnsupportedOperation safely
        val unsupportedRemote = FakeCourseRemoteDataSource(supportsCloudArchiving = false)
        unsupportedRemote.courses[courseUuid1] = SupabaseCourse(
            id = courseUuid1,
            title = "Course",
            instructor = "Inst",
            description = "Desc",
            duration = "4 Weeks",
            category = "Cat"
        )
        val dao = FakeCourseDao()
        dao.insertCourse(
            CourseEntity(
                id = courseUuid1,
                title = "Course",
                instructor = "Inst",
                description = "Desc",
                duration = "4 Weeks",
                category = "Cat",
                syncSource = SupabaseCourseRepository.SYNC_SOURCE_SUPABASE
            )
        )
        val unsupportedRepo = SupabaseCourseRepository(remoteDataSource = unsupportedRemote)

        val archiveUnsupported = unsupportedRepo.archiveCourse(courseUuid1, dao)
        assertTrue((archiveUnsupported as CourseOperationResult.Failure).error is CourseOperationError.UnsupportedOperation)
        assertFalse(dao.getCourseByIdOnce(courseUuid1)!!.isArchived)

        val restoreUnsupported = unsupportedRepo.restoreCourse(courseUuid1, dao)
        assertTrue((restoreUnsupported as CourseOperationResult.Failure).error is CourseOperationError.UnsupportedOperation)

        // When backend schema supports archiving: archives & restores remotely and syncs Room
        val supportedRemote = FakeCourseRemoteDataSource(supportsCloudArchiving = true)
        supportedRemote.courses[courseUuid1] = unsupportedRemote.courses[courseUuid1]!!
        val supportedRepo = SupabaseCourseRepository(remoteDataSource = supportedRemote)

        val archiveSuccess = supportedRepo.archiveCourse(courseUuid1, dao)
        assertTrue(archiveSuccess is CourseOperationResult.Success)
        assertEquals(1, supportedRemote.archiveCallCount)
        assertNotNull(supportedRemote.archivedAtById[courseUuid1])
        assertTrue(dao.getCourseByIdOnce(courseUuid1)!!.isArchived)

        val restoreSuccess = supportedRepo.restoreCourse(courseUuid1, dao)
        assertTrue(restoreSuccess is CourseOperationResult.Success)
        assertEquals(1, supportedRemote.restoreCallCount)
        assertNull(supportedRemote.archivedAtById[courseUuid1])
        assertFalse(dao.getCourseByIdOnce(courseUuid1)!!.isArchived)

        // Missing course & network error on supported archive
        val archiveMissing = supportedRepo.archiveCourse(missingUuid, dao)
        assertTrue((archiveMissing as CourseOperationResult.Failure).error is CourseOperationError.NotFound)

        supportedRemote.failNextOperationWith = IOException("Timeout")
        val restoreNetFail = supportedRepo.restoreCourse(courseUuid1, dao)
        assertTrue((restoreNetFail as CourseOperationResult.Failure).error is CourseOperationError.NetworkError)
    }
}
