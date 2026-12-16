package com.example.learnhub.data

import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteException
import com.example.learnhub.SupabaseClientProvider
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.util.UUID

data class CoursePage(
    val items: List<SupabaseCourse>,
    val page: Int,
    val pageSize: Int,
    val hasMore: Boolean,
    val nextPage: Int?
)

data class CourseSyncResult(
    val pagesFetched: Int,
    val syncedCoursesCount: Int,
    val isComplete: Boolean,
    val errorMessage: String? = null
)

sealed interface CourseOperationResult<out T> {
    data class Success<T>(val data: T) : CourseOperationResult<T>
    data class Failure(val error: CourseOperationError) : CourseOperationResult<Nothing>
}

sealed class CourseOperationError(
    open val message: String,
    open val cause: Throwable? = null
) {
    data class ValidationError(
        override val message: String,
        val field: String? = null,
        override val cause: Throwable? = null
    ) : CourseOperationError(message, cause)

    data class DuplicateCourse(
        override val message: String,
        val conflictingCourseId: String? = null,
        override val cause: Throwable? = null
    ) : CourseOperationError(message, cause)

    data class NotFound(
        override val message: String,
        val courseId: String,
        override val cause: Throwable? = null
    ) : CourseOperationError(message, cause)

    data class PermissionDenied(
        override val message: String,
        override val cause: Throwable? = null
    ) : CourseOperationError(message, cause)

    data class DeletionNotPermitted(
        override val message: String,
        override val cause: Throwable? = null
    ) : CourseOperationError(message, cause)

    data class UnsupportedOperation(
        override val message: String,
        override val cause: Throwable? = null
    ) : CourseOperationError(message, cause)

    data class NetworkError(
        override val message: String,
        override val cause: Throwable? = null
    ) : CourseOperationError(message, cause)

    data class DatabaseError(
        override val message: String,
        override val cause: Throwable? = null
    ) : CourseOperationError(message, cause)
}

fun interface CoursePageFetcher {
    suspend fun fetchRange(from: Long, to: Long): List<SupabaseCourse>
}

interface CourseRemoteDataSource {
    val supportsCloudArchiving: Boolean
        get() = false

    suspend fun fetchRange(from: Long, to: Long): List<SupabaseCourse>

    suspend fun getCourseById(id: String): SupabaseCourse?

    suspend fun findCoursesByTitle(title: String): List<SupabaseCourse>

    suspend fun createCourse(input: CourseInput, id: String? = null): SupabaseCourse

    suspend fun updateCourse(id: String, input: CourseInput): SupabaseCourse?

    suspend fun deleteCourse(id: String): Boolean

    suspend fun archiveCourse(id: String, archivedAtIso: String): SupabaseCourse? {
        throw UnsupportedOperationException(
            "Cloud course archiving is not supported by the verified public.courses schema."
        )
    }

    suspend fun restoreCourse(id: String): SupabaseCourse? {
        throw UnsupportedOperationException(
            "Cloud course restoring is not supported by the verified public.courses schema."
        )
    }

    suspend fun upsertCoursePhase3(id: String, input: CoursePhase3Input): SupabaseCourse {
        throw UnsupportedOperationException("Phase 3 course upsert is not implemented by this data source.")
    }

    suspend fun updateCoursePhase3(id: String, input: CoursePhase3Input): SupabaseCourse? {
        throw UnsupportedOperationException("Phase 3 course update is not implemented by this data source.")
    }
}

class PostgrestCourseRemoteDataSource : CourseRemoteDataSource {

    private val supabase
        get() = SupabaseClientProvider.client

    override suspend fun fetchRange(from: Long, to: Long): List<SupabaseCourse> {
        return supabase
            .from(COURSES_TABLE)
            .select {
                order(column = "created_at", order = Order.ASCENDING, nullsFirst = false)
                order(column = "id", order = Order.ASCENDING)
                range(from = from, to = to)
            }
            .decodeList<SupabaseCourse>()
    }

    override suspend fun getCourseById(id: String): SupabaseCourse? {
        return supabase
            .from(COURSES_TABLE)
            .select {
                filter {
                    eq("id", id)
                }
                limit(1)
            }
            .decodeSingleOrNull<SupabaseCourse>()
    }

    override suspend fun findCoursesByTitle(title: String): List<SupabaseCourse> {
        val normalizedTitle = title.trim()
        val escapedPattern = escapeLikePattern(normalizedTitle)
        return supabase
            .from(COURSES_TABLE)
            .select {
                filter {
                    ilike("title", escapedPattern)
                }
            }
            .decodeList<SupabaseCourse>()
            .filter { it.title.trim().equals(normalizedTitle, ignoreCase = true) }
    }

    override suspend fun createCourse(input: CourseInput, id: String?): SupabaseCourse {
        val insertedRows = if (id == null) {
            supabase
                .from(COURSES_TABLE)
                .insert(
                    SupabaseCourseCreatePayload(
                        title = input.title,
                        instructor = input.instructor,
                        description = input.description,
                        duration = input.duration,
                        category = input.category
                    )
                ) {
                    select()
                }
                .decodeList<SupabaseCourse>()
        } else {
            supabase
                .from(COURSES_TABLE)
                .insert(
                    SupabaseCourseCreateWithIdPayload(
                        id = id,
                        title = input.title,
                        instructor = input.instructor,
                        description = input.description,
                        duration = input.duration,
                        category = input.category
                    )
                ) {
                    select()
                }
                .decodeList<SupabaseCourse>()
        }

        if (insertedRows.isEmpty()) {
            throw IllegalStateException(
                "Course creation returned no rows from Supabase. Check INSERT and SELECT RLS policies on public.courses."
            )
        }
        return insertedRows.first()
    }

    override suspend fun updateCourse(id: String, input: CourseInput): SupabaseCourse? {
        val updatedRows = supabase
            .from(COURSES_TABLE)
            .update(
                {
                    set("title", input.title)
                    set("instructor", input.instructor)
                    set("description", input.description)
                    set("duration", input.duration)
                    set("category", input.category)
                }
            ) {
                select()
                filter {
                    eq("id", id)
                }
            }
            .decodeList<SupabaseCourse>()

        return updatedRows.firstOrNull()
    }

    override suspend fun deleteCourse(id: String): Boolean {
        val deletedRows = supabase
            .from(COURSES_TABLE)
            .delete {
                select()
                filter {
                    eq("id", id)
                }
            }
            .decodeList<SupabaseCourse>()

        return deletedRows.isNotEmpty()
    }

    override suspend fun upsertCoursePhase3(id: String, input: CoursePhase3Input): SupabaseCourse {
        val payload = SupabaseCoursePhase3CreatePayload(
            id = id,
            title = input.title,
            instructor = input.instructor,
            description = input.description,
            duration = input.duration,
            category = input.category,
            status = input.status,
            thumbnailUrl = input.thumbnailUrl,
            instructorId = input.instructorId,
            enrollmentType = input.enrollmentType
        )
        val rows = supabase
            .from(COURSES_TABLE)
            .upsert(payload) {
                select()
            }
            .decodeList<SupabaseCourse>()
        if (rows.isEmpty()) {
            throw IllegalStateException("Course upsert returned no rows from Supabase. Check RLS policies on public.courses.")
        }
        return rows.first()
    }

    override suspend fun updateCoursePhase3(id: String, input: CoursePhase3Input): SupabaseCourse? {
        val updatedRows = supabase
            .from(COURSES_TABLE)
            .update(
                {
                    set("title", input.title)
                    set("instructor", input.instructor)
                    set("description", input.description)
                    set("duration", input.duration)
                    set("category", input.category)
                    set("status", input.status)
                    set("thumbnail_url", input.thumbnailUrl)
                    set("enrollment_type", input.enrollmentType)
                    if (input.instructorId != null) {
                        set("instructor_id", input.instructorId)
                    }
                }
            ) {
                select()
                filter {
                    eq("id", id)
                }
            }
            .decodeList<SupabaseCourse>()
        return updatedRows.firstOrNull()
    }

    private companion object {
        const val COURSES_TABLE = "courses"

        fun escapeLikePattern(value: String): String {
            return buildString(value.length) {
                for (ch in value) {
                    when (ch) {
                        '\\', '%', '_' -> {
                            append('\\')
                            append(ch)
                        }
                        else -> append(ch)
                    }
                }
            }
        }
    }
}

object CourseValidator {

    private val UUID_REGEX = Regex(
        "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
    )

    private val DURATION_REGEX = Regex(
        "^\\s*(\\d+(?:\\.\\d+)?)\\s*([a-zA-Z]+)\\s*$"
    )

    private val VALID_DURATION_UNITS = setOf(
        "h", "hr", "hrs", "hour", "hours",
        "m", "min", "mins", "minute", "minutes",
        "d", "day", "days",
        "w", "wk", "wks", "week", "weeks",
        "mo", "mos", "month", "months",
        "yr", "yrs", "year", "years",
        "module", "modules",
        "lesson", "lessons",
        "session", "sessions"
    )

    private const val MAX_TITLE_LENGTH = 200
    private const val MAX_INSTRUCTOR_LENGTH = 150
    private const val MIN_DESCRIPTION_LENGTH = 3
    private const val MAX_DESCRIPTION_LENGTH = 5000
    private const val MAX_CATEGORY_LENGTH = 100

    fun validateCourseId(rawId: String): CourseOperationResult<String> {
        val trimmed = rawId.trim()
        if (trimmed.isEmpty()) {
            return CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Course UUID cannot be blank.",
                    field = "id"
                )
            )
        }
        if (!UUID_REGEX.matches(trimmed)) {
            return CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Invalid course UUID format: '$trimmed'. Expected canonical UUID.",
                    field = "id"
                )
            )
        }
        return try {
            UUID.fromString(trimmed)
            CourseOperationResult.Success(trimmed.lowercase())
        } catch (e: IllegalArgumentException) {
            CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Invalid course UUID: '$trimmed'.",
                    field = "id",
                    cause = e
                )
            )
        }
    }

    fun validateCourseInput(
        title: String,
        instructor: String,
        description: String,
        duration: String,
        category: String
    ): CourseOperationResult<CourseInput> {
        val trimmedTitle = title.trim()
        if (trimmedTitle.isEmpty()) {
            return CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Course title cannot be empty.",
                    field = "title"
                )
            )
        }
        if (trimmedTitle.length > MAX_TITLE_LENGTH) {
            return CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Course title must not exceed $MAX_TITLE_LENGTH characters.",
                    field = "title"
                )
            )
        }

        val trimmedInstructor = instructor.trim()
        if (trimmedInstructor.isEmpty()) {
            return CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Instructor information is required.",
                    field = "instructor"
                )
            )
        }
        if (trimmedInstructor.length > MAX_INSTRUCTOR_LENGTH) {
            return CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Instructor name must not exceed $MAX_INSTRUCTOR_LENGTH characters.",
                    field = "instructor"
                )
            )
        }

        val trimmedDescription = description.trim()
        if (trimmedDescription.isEmpty()) {
            return CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Course description cannot be empty.",
                    field = "description"
                )
            )
        }
        if (trimmedDescription.length < MIN_DESCRIPTION_LENGTH) {
            return CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Course description must be at least $MIN_DESCRIPTION_LENGTH characters.",
                    field = "description"
                )
            )
        }
        if (trimmedDescription.length > MAX_DESCRIPTION_LENGTH) {
            return CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Course description must not exceed $MAX_DESCRIPTION_LENGTH characters.",
                    field = "description"
                )
            )
        }

        val trimmedDuration = duration.trim()
        if (trimmedDuration.isEmpty()) {
            return CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Course duration cannot be empty.",
                    field = "duration"
                )
            )
        }
        val durationMatch = DURATION_REGEX.matchEntire(trimmedDuration)
            ?: return CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Invalid course duration '$trimmedDuration'. Specify a positive amount and unit (e.g., '8 Weeks' or '12 hours').",
                    field = "duration"
                )
            )
        val numericAmount = durationMatch.groupValues[1].toDoubleOrNull()
        val unit = durationMatch.groupValues[2].lowercase()
        if (numericAmount == null || numericAmount <= 0.0 || unit !in VALID_DURATION_UNITS) {
            return CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Invalid course duration '$trimmedDuration'. Amount must be greater than zero with a valid time unit (e.g., '8 Weeks' or '12 hours').",
                    field = "duration"
                )
            )
        }

        val trimmedCategory = category.trim()
        if (trimmedCategory.isEmpty()) {
            return CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Course category cannot be empty.",
                    field = "category"
                )
            )
        }
        if (trimmedCategory.length > MAX_CATEGORY_LENGTH) {
            return CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Course category must not exceed $MAX_CATEGORY_LENGTH characters.",
                    field = "category"
                )
            )
        }

        return CourseOperationResult.Success(
            CourseInput(
                title = trimmedTitle,
                instructor = trimmedInstructor,
                description = trimmedDescription,
                duration = trimmedDuration,
                category = trimmedCategory
            )
        )
    }
}

class SupabaseCourseRepository(
    private val pageFetcher: CoursePageFetcher? = null,
    private val remoteDataSource: CourseRemoteDataSource = PostgrestCourseRemoteDataSource()
) {

    suspend fun getCoursesPage(
        page: Int,
        pageSize: Int = DEFAULT_PAGE_SIZE
    ): CoursePage {
        require(page >= 0) { "Page index must be >= 0." }
        require(pageSize > 0) { "Page size must be > 0." }

        val from = page.toLong() * pageSize.toLong()
        val to = from + pageSize.toLong()
        val rawRows = fetchRangeInternal(from, to)

        val hasMore = rawRows.size > pageSize
        val items = if (hasMore) rawRows.take(pageSize) else rawRows

        return CoursePage(
            items = items,
            page = page,
            pageSize = pageSize,
            hasMore = hasMore,
            nextPage = if (hasMore) page + 1 else null
        )
    }

    suspend fun fetchCoursesPage(
        page: Int,
        pageSize: Int = DEFAULT_PAGE_SIZE
    ): CourseOperationResult<CoursePage> {
        if (page < 0) {
            return CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Page index must be >= 0.",
                    field = "page"
                )
            )
        }
        if (pageSize <= 0) {
            return CourseOperationResult.Failure(
                CourseOperationError.ValidationError(
                    message = "Page size must be > 0.",
                    field = "pageSize"
                )
            )
        }
        return try {
            CourseOperationResult.Success(getCoursesPage(page = page, pageSize = pageSize))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            CourseOperationResult.Failure(mapExceptionToError(e, "retrieve paginated courses"))
        }
    }

    suspend fun getAllCourses(pageSize: Int = DEFAULT_PAGE_SIZE): List<SupabaseCourse> {
        require(pageSize > 0) { "Page size must be > 0." }

        val collectedById = LinkedHashMap<String, SupabaseCourse>()
        var currentPage = 0

        while (true) {
            val result = getCoursesPage(page = currentPage, pageSize = pageSize)
            if (result.items.isEmpty()) break

            val sizeBefore = collectedById.size
            for (course in result.items) {
                val trimmedId = course.id.trim()
                if (trimmedId.isNotEmpty()) {
                    collectedById.putIfAbsent(trimmedId, course.copy(id = trimmedId))
                }
            }

            if (!result.hasMore || collectedById.size == sizeBefore) {
                break
            }
            currentPage++
        }

        return collectedById.values.toList()
    }

    suspend fun syncCoursesToRoom(
        courseDao: CourseDao,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        excludedCourseIds: Set<String> = emptySet()
    ): CourseSyncResult = withContext(Dispatchers.IO) {
        require(pageSize > 0) { "Page size must be > 0." }

        val seenIds = LinkedHashSet<String>()
        var pagesFetched = 0
        var syncedCoursesCount = 0
        var currentPage = 0

        try {
            while (true) {
                val pageResult = getCoursesPage(page = currentPage, pageSize = pageSize)
                pagesFetched++

                val validEntities = pageResult.items.mapNotNull { course ->
                    val trimmedId = course.id.trim()
                    if (trimmedId.isEmpty() || !seenIds.add(trimmedId)) {
                        null
                    } else {
                        course.toCourseEntity()
                    }
                }

                // Never clobber courses that have unresolved local sync operations or conflicts.
                val entitiesToUpsert = if (excludedCourseIds.isEmpty()) {
                    validEntities
                } else {
                    validEntities.filter { it.id !in excludedCourseIds }
                }

                if (entitiesToUpsert.isNotEmpty()) {
                    syncedCoursesCount += courseDao.upsertCloudCourses(entitiesToUpsert)
                }

                if (!pageResult.hasMore || pageResult.items.isEmpty() || validEntities.isEmpty()) {
                    break
                }
                currentPage++
            }

            CourseSyncResult(
                pagesFetched = pagesFetched,
                syncedCoursesCount = syncedCoursesCount,
                isComplete = true,
                errorMessage = null
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            CourseSyncResult(
                pagesFetched = pagesFetched,
                syncedCoursesCount = syncedCoursesCount,
                isComplete = false,
                errorMessage = com.example.learnhub.sync.SyncPayloadSanitizer.sanitizeErrorMessage(
                    e.message ?: "Unable to sync courses from cloud."
                )
            )
        }
    }

    suspend fun getCourseById(id: String): SupabaseCourse? {
        val validatedId = when (val result = CourseValidator.validateCourseId(id)) {
            is CourseOperationResult.Success -> result.data
            is CourseOperationResult.Failure -> throw IllegalArgumentException(result.error.message)
        }
        return remoteDataSource.getCourseById(validatedId)
    }

    suspend fun fetchCourseById(
        id: String,
        courseDao: CourseDao? = null
    ): CourseOperationResult<SupabaseCourse> {
        val normalizedId = when (val idResult = CourseValidator.validateCourseId(id)) {
            is CourseOperationResult.Success -> idResult.data
            is CourseOperationResult.Failure -> return idResult
        }

        return try {
            val course = remoteDataSource.getCourseById(normalizedId)
                ?: return CourseOperationResult.Failure(
                    CourseOperationError.NotFound(
                        message = "Course '$normalizedId' was not found.",
                        courseId = normalizedId
                    )
                )

            if (courseDao != null) {
                upsertCourseIntoRoom(courseDao, course)
            }
            CourseOperationResult.Success(course)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            CourseOperationResult.Failure(mapExceptionToError(e, "retrieve course '$normalizedId'"))
        }
    }

    suspend fun createCourse(
        title: String,
        instructor: String,
        description: String,
        duration: String,
        category: String,
        id: String? = null,
        courseDao: CourseDao? = null
    ): CourseOperationResult<SupabaseCourse> {
        return createCourse(
            input = CourseInput(
                title = title,
                instructor = instructor,
                description = description,
                duration = duration,
                category = category
            ),
            id = id,
            courseDao = courseDao
        )
    }

    suspend fun createCourse(
        input: CourseInput,
        id: String? = null,
        courseDao: CourseDao? = null
    ): CourseOperationResult<SupabaseCourse> {
        val validatedId = if (id != null) {
            when (val idResult = CourseValidator.validateCourseId(id)) {
                is CourseOperationResult.Success -> idResult.data
                is CourseOperationResult.Failure -> return idResult
            }
        } else {
            null
        }

        val validatedInput = when (
            val inputResult = CourseValidator.validateCourseInput(
                title = input.title,
                instructor = input.instructor,
                description = input.description,
                duration = input.duration,
                category = input.category
            )
        ) {
            is CourseOperationResult.Success -> inputResult.data
            is CourseOperationResult.Failure -> return inputResult
        }

        return try {
            if (validatedId != null) {
                if (courseDao != null && courseDao.getCourseByIdOnce(validatedId) != null) {
                    return CourseOperationResult.Failure(
                        CourseOperationError.DuplicateCourse(
                            message = "A course with UUID '$validatedId' already exists in local storage.",
                            conflictingCourseId = validatedId
                        )
                    )
                }
                val existingById = remoteDataSource.getCourseById(validatedId)
                if (existingById != null) {
                    return CourseOperationResult.Failure(
                        CourseOperationError.DuplicateCourse(
                            message = "A course with UUID '$validatedId' already exists in Supabase.",
                            conflictingCourseId = existingById.id
                        )
                    )
                }
            }

            val conflictingTitle = remoteDataSource.findCoursesByTitle(validatedInput.title)
                .firstOrNull { isSameCourseCategory(it.category, validatedInput.category) }
            if (conflictingTitle != null) {
                return CourseOperationResult.Failure(
                    CourseOperationError.DuplicateCourse(
                        message = "A course titled '${validatedInput.title}' already exists in category '${validatedInput.category}'.",
                        conflictingCourseId = conflictingTitle.id
                    )
                )
            }

            val created = remoteDataSource.createCourse(validatedInput, validatedId)
            if (courseDao != null) {
                upsertCourseIntoRoom(courseDao, created)
            }
            CourseOperationResult.Success(created)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            CourseOperationResult.Failure(mapExceptionToError(e, "create course"))
        }
    }

    suspend fun updateCourse(
        courseId: String,
        title: String,
        instructor: String,
        description: String,
        duration: String,
        category: String,
        courseDao: CourseDao? = null
    ): CourseOperationResult<SupabaseCourse> {
        return updateCourse(
            courseId = courseId,
            input = CourseInput(
                title = title,
                instructor = instructor,
                description = description,
                duration = duration,
                category = category
            ),
            courseDao = courseDao
        )
    }

    suspend fun updateCourse(
        courseId: String,
        input: CourseInput,
        courseDao: CourseDao? = null
    ): CourseOperationResult<SupabaseCourse> {
        val normalizedId = when (val idResult = CourseValidator.validateCourseId(courseId)) {
            is CourseOperationResult.Success -> idResult.data
            is CourseOperationResult.Failure -> return idResult
        }

        val validatedInput = when (
            val inputResult = CourseValidator.validateCourseInput(
                title = input.title,
                instructor = input.instructor,
                description = input.description,
                duration = input.duration,
                category = input.category
            )
        ) {
            is CourseOperationResult.Success -> inputResult.data
            is CourseOperationResult.Failure -> return inputResult
        }

        return try {
            remoteDataSource.getCourseById(normalizedId)
                ?: return CourseOperationResult.Failure(
                    CourseOperationError.NotFound(
                        message = "Cannot update course '$normalizedId' because it was not found.",
                        courseId = normalizedId
                    )
                )

            val titleConflict = remoteDataSource.findCoursesByTitle(validatedInput.title)
                .firstOrNull {
                    !it.id.trim().equals(normalizedId, ignoreCase = true) &&
                        isSameCourseCategory(it.category, validatedInput.category)
                }
            if (titleConflict != null) {
                return CourseOperationResult.Failure(
                    CourseOperationError.DuplicateCourse(
                        message = "Another course titled '${validatedInput.title}' already exists in category '${validatedInput.category}'.",
                        conflictingCourseId = titleConflict.id
                    )
                )
            }

            val updated = remoteDataSource.updateCourse(normalizedId, validatedInput)
                ?: return CourseOperationResult.Failure(
                    CourseOperationError.PermissionDenied(
                        message = "Course update affected 0 rows. Check UPDATE RLS policies on public.courses."
                    )
                )

            if (courseDao != null) {
                upsertCourseIntoRoom(courseDao, updated)
            }
            CourseOperationResult.Success(updated)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            CourseOperationResult.Failure(mapExceptionToError(e, "update course '$normalizedId'"))
        }
    }

    suspend fun archiveCourse(
        courseId: String,
        courseDao: CourseDao? = null
    ): CourseOperationResult<SupabaseCourse> {
        val normalizedId = when (val idResult = CourseValidator.validateCourseId(courseId)) {
            is CourseOperationResult.Success -> idResult.data
            is CourseOperationResult.Failure -> return idResult
        }

        if (!remoteDataSource.supportsCloudArchiving) {
            return CourseOperationResult.Failure(
                CourseOperationError.UnsupportedOperation(
                    message = "Cloud archiving is not supported by the verified public.courses schema (missing is_archived/archived_at columns)."
                )
            )
        }

        return try {
            remoteDataSource.getCourseById(normalizedId)
                ?: return CourseOperationResult.Failure(
                    CourseOperationError.NotFound(
                        message = "Cannot archive course '$normalizedId' because it was not found.",
                        courseId = normalizedId
                    )
                )

            val archived = remoteDataSource.archiveCourse(
                id = normalizedId,
                archivedAtIso = Instant.now().toString()
            ) ?: return CourseOperationResult.Failure(
                CourseOperationError.PermissionDenied(
                    message = "Course archive affected 0 rows. Check UPDATE RLS policies on public.courses."
                )
            )

            if (courseDao != null) {
                upsertCourseIntoRoom(courseDao, archived)
                courseDao.archiveCourse(
                    courseId = normalizedId,
                    updatedAt = com.example.learnhub.sync.ConflictResolver.parseIsoToEpochMs(archived.updatedAt)
                )
            }
            CourseOperationResult.Success(archived)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            CourseOperationResult.Failure(mapExceptionToError(e, "archive course '$normalizedId'"))
        }
    }

    suspend fun restoreCourse(
        courseId: String,
        courseDao: CourseDao? = null
    ): CourseOperationResult<SupabaseCourse> {
        val normalizedId = when (val idResult = CourseValidator.validateCourseId(courseId)) {
            is CourseOperationResult.Success -> idResult.data
            is CourseOperationResult.Failure -> return idResult
        }

        if (!remoteDataSource.supportsCloudArchiving) {
            return CourseOperationResult.Failure(
                CourseOperationError.UnsupportedOperation(
                    message = "Cloud restoring is not supported by the verified public.courses schema (missing is_archived/archived_at columns)."
                )
            )
        }

        return try {
            remoteDataSource.getCourseById(normalizedId)
                ?: return CourseOperationResult.Failure(
                    CourseOperationError.NotFound(
                        message = "Cannot restore course '$normalizedId' because it was not found.",
                        courseId = normalizedId
                    )
                )

            val restored = remoteDataSource.restoreCourse(normalizedId)
                ?: return CourseOperationResult.Failure(
                    CourseOperationError.PermissionDenied(
                        message = "Course restore affected 0 rows. Check UPDATE RLS policies on public.courses."
                    )
                )

            if (courseDao != null) {
                upsertCourseIntoRoom(courseDao, restored)
                courseDao.restoreCourse(
                    courseId = normalizedId,
                    updatedAt = com.example.learnhub.sync.ConflictResolver.parseIsoToEpochMs(restored.updatedAt)
                )
            }
            CourseOperationResult.Success(restored)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            CourseOperationResult.Failure(mapExceptionToError(e, "restore course '$normalizedId'"))
        }
    }

    suspend fun deleteCourse(
        courseId: String,
        courseDao: CourseDao? = null
    ): CourseOperationResult<Unit> {
        val normalizedId = when (val idResult = CourseValidator.validateCourseId(courseId)) {
            is CourseOperationResult.Success -> idResult.data
            is CourseOperationResult.Failure -> return idResult
        }

        return try {
            if (courseDao != null) {
                val localCourse = courseDao.getCourseByIdOnce(normalizedId)
                if (localCourse != null && localCourse.syncSource != SYNC_SOURCE_SUPABASE) {
                    return CourseOperationResult.Failure(
                        CourseOperationError.DeletionNotPermitted(
                            message = "Course '$normalizedId' is a legacy local course (${localCourse.syncSource}) and cannot be deleted via cloud course operations."
                        )
                    )
                }

                val blockerCount = courseDao.countCourseDeletionBlockers(normalizedId)
                if (blockerCount > 0) {
                    return CourseOperationResult.Failure(
                        CourseOperationError.DeletionNotPermitted(
                            message = "Course '$normalizedId' cannot be deleted because $blockerCount local enrollment, lesson progress, or quiz result record(s) exist. Archive the course instead."
                        )
                    )
                }
            }

            val deleted = remoteDataSource.deleteCourse(normalizedId)
            if (!deleted) {
                val stillExists = remoteDataSource.getCourseById(normalizedId)
                return if (stillExists == null) {
                    CourseOperationResult.Failure(
                        CourseOperationError.NotFound(
                            message = "Course '$normalizedId' was not found.",
                            courseId = normalizedId
                        )
                    )
                } else {
                    CourseOperationResult.Failure(
                        CourseOperationError.PermissionDenied(
                            message = "Course deletion affected 0 rows. Check DELETE RLS policies on public.courses."
                        )
                    )
                }
            }

            if (courseDao != null) {
                courseDao.deleteCourseById(normalizedId)
            }
            CourseOperationResult.Success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            CourseOperationResult.Failure(mapExceptionToError(e, "delete course '$normalizedId'"))
        }
    }

    private suspend fun fetchRangeInternal(from: Long, to: Long): List<SupabaseCourse> {
        return pageFetcher?.fetchRange(from, to) ?: remoteDataSource.fetchRange(from, to)
    }

    private suspend fun upsertCourseIntoRoom(courseDao: CourseDao, course: SupabaseCourse) {
        val trimmedId = course.id.trim()
        if (trimmedId.isEmpty()) {
            throw IllegalStateException("Cloud course returned an empty id and cannot be synced to Room.")
        }
        courseDao.upsertCloudCourses(listOf(course.toCourseEntity()))
    }

    private fun mapExceptionToError(e: Exception, action: String): CourseOperationError {
        return when (e) {
            is PostgrestRestException -> when {
                e.code == "23505" || e.statusCode == 409 -> CourseOperationError.DuplicateCourse(
                    message = "Duplicate or conflicting course record while attempting to $action: ${e.error}",
                    cause = e
                )
                e.code == "42501" || e.statusCode == 401 || e.statusCode == 403 -> CourseOperationError.PermissionDenied(
                    message = "Permission denied by Supabase RLS while attempting to $action: ${e.error}",
                    cause = e
                )
                e.code == "23503" -> CourseOperationError.DeletionNotPermitted(
                    message = "Course cannot be deleted due to foreign key references in Supabase: ${e.error}",
                    cause = e
                )
                e.code == "22P02" -> CourseOperationError.ValidationError(
                    message = "Invalid course identifier or column format while attempting to $action: ${e.error}",
                    cause = e
                )
                e.statusCode == 404 -> CourseOperationError.NotFound(
                    message = "Course not found while attempting to $action.",
                    courseId = "",
                    cause = e
                )
                else -> CourseOperationError.DatabaseError(
                    message = "Supabase error while attempting to $action: ${e.error}",
                    cause = e
                )
            }
            is RestException -> when (e.statusCode) {
                401, 403 -> CourseOperationError.PermissionDenied(
                    message = "Permission denied while attempting to $action: ${e.error}",
                    cause = e
                )
                409 -> CourseOperationError.DuplicateCourse(
                    message = "Conflict while attempting to $action: ${e.error}",
                    cause = e
                )
                404 -> CourseOperationError.NotFound(
                    message = "Resource not found while attempting to $action.",
                    courseId = "",
                    cause = e
                )
                else -> CourseOperationError.DatabaseError(
                    message = "REST error (${e.statusCode}) while attempting to $action: ${e.error}",
                    cause = e
                )
            }
            is HttpRequestException, is IOException -> CourseOperationError.NetworkError(
                message = e.message ?: "Network failure while attempting to $action.",
                cause = e
            )
            is SQLiteConstraintException -> CourseOperationError.DeletionNotPermitted(
                message = "Local database constraint prevented operation to $action: ${e.message ?: "foreign key restriction"}",
                cause = e
            )
            is SQLiteException -> CourseOperationError.DatabaseError(
                message = "Local Room database failure while attempting to $action: ${e.message ?: "SQLite error"}",
                cause = e
            )
            is UnsupportedOperationException -> CourseOperationError.UnsupportedOperation(
                message = e.message ?: "Unsupported operation while attempting to $action.",
                cause = e
            )
            is IllegalArgumentException -> CourseOperationError.ValidationError(
                message = e.message ?: "Invalid input while attempting to $action.",
                cause = e
            )
            else -> CourseOperationError.DatabaseError(
                message = e.message ?: "Unexpected failure while attempting to $action.",
                cause = e
            )
        }
    }

    private fun SupabaseCourse.toCourseEntity(): CourseEntity = CourseEntity(
        id = id.trim(),
        title = title,
        instructor = instructor,
        description = description,
        duration = duration,
        category = category,
        createdAt = createdAt,
        syncSource = SYNC_SOURCE_SUPABASE,
        status = status?.takeIf { it.isNotBlank() } ?: "published",
        thumbnailUrl = thumbnailUrl,
        instructorId = instructorId,
        enrollmentType = enrollmentType?.takeIf { it.isNotBlank() } ?: "open",
        updatedAt = com.example.learnhub.sync.ConflictResolver.parseIsoToEpochMs(updatedAt)
    )

    private fun canonicalCategoryKey(rawCategory: String): String {
        return CourseCatalogueCategory.fromRawCategory(rawCategory)?.id?.lowercase()
            ?: rawCategory.trim().lowercase()
    }

    private fun isSameCourseCategory(first: String, second: String): Boolean {
        return canonicalCategoryKey(first) == canonicalCategoryKey(second)
    }

    companion object {
        const val DEFAULT_PAGE_SIZE = 20
        const val SYNC_SOURCE_SUPABASE = "SUPABASE"
    }
}
