package com.example.learnhub.data

import com.example.learnhub.SupabaseClientProvider
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.CancellationException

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

fun interface CoursePageFetcher {
    suspend fun fetchRange(from: Long, to: Long): List<SupabaseCourse>
}

class SupabaseCourseRepository(
    private val pageFetcher: CoursePageFetcher = CoursePageFetcher { from, to ->
        SupabaseClientProvider.client
            .from("courses")
            .select {
                order(column = "created_at", order = Order.ASCENDING, nullsFirst = false)
                order(column = "id", order = Order.ASCENDING)
                range(from = from, to = to)
            }
            .decodeList<SupabaseCourse>()
    }
) {

    private val supabase
        get() = SupabaseClientProvider.client

    suspend fun getCoursesPage(
        page: Int,
        pageSize: Int = DEFAULT_PAGE_SIZE
    ): CoursePage {
        require(page >= 0) { "Page index must be >= 0." }
        require(pageSize > 0) { "Page size must be > 0." }

        val from = page.toLong() * pageSize.toLong()
        val to = from + pageSize.toLong()
        val rawRows = pageFetcher.fetchRange(from, to)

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
        pageSize: Int = DEFAULT_PAGE_SIZE
    ): CourseSyncResult {
        require(pageSize > 0) { "Page size must be > 0." }

        val seenIds = LinkedHashSet<String>()
        var pagesFetched = 0
        var syncedCoursesCount = 0
        var currentPage = 0

        return try {
            while (true) {
                val pageResult = getCoursesPage(page = currentPage, pageSize = pageSize)
                pagesFetched++

                val validEntities = pageResult.items.mapNotNull { course ->
                    val trimmedId = course.id.trim()
                    if (trimmedId.isEmpty() || !seenIds.add(trimmedId)) {
                        null
                    } else {
                        CourseEntity(
                            id = trimmedId,
                            title = course.title,
                            instructor = course.instructor,
                            description = course.description,
                            duration = course.duration,
                            category = course.category,
                            createdAt = course.createdAt,
                            syncSource = SYNC_SOURCE_SUPABASE
                        )
                    }
                }

                if (validEntities.isNotEmpty()) {
                    syncedCoursesCount += courseDao.upsertCloudCourses(validEntities)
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
                errorMessage = e.message ?: "Unable to sync courses from cloud."
            )
        }
    }

    suspend fun getCourseById(id: String): SupabaseCourse? {
        val trimmedId = id.trim()
        require(trimmedId.isNotEmpty()) {
            "Course id cannot be blank."
        }

        return supabase
            .from("courses")
            .select {
                filter {
                    eq("id", trimmedId)
                }
                limit(1)
            }
            .decodeSingleOrNull<SupabaseCourse>()
    }

    companion object {
        const val DEFAULT_PAGE_SIZE = 20
        const val SYNC_SOURCE_SUPABASE = "SUPABASE"
    }
}
