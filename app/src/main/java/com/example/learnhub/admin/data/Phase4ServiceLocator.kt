package com.example.learnhub.admin.data

import com.example.learnhub.SupabaseClientProvider
import com.example.learnhub.auth.LearnHubAuthRepository
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.phase3contract.RoomAndSupabaseCourseOversightAdapter
import com.example.learnhub.phase3contract.RoomPhase3AssignmentOversightAdapter
import io.github.jan.supabase.auth.auth

object Phase4ServiceLocator {

    fun createRepository(
        database: LearnHubDatabase,
        authRepository: LearnHubAuthRepository,
        accessTokenProvider: () -> String? = {
            runCatching { SupabaseClientProvider.client.auth.currentAccessTokenOrNull() }.getOrNull()
        }
    ): AdminManagementRepository {
        val gateway = SupabaseAdminManagementGateway()
        val courseOversight = RoomAndSupabaseCourseOversightAdapter(database.courseDao())
        val assignmentOversight = RoomPhase3AssignmentOversightAdapter(database.assignmentDao())
        return AdminManagementRepository(
            gateway = gateway,
            cacheDao = database.phase4CacheDao(),
            userDao = database.userDao(),
            courseDao = database.courseDao(),
            announcementDao = database.announcementDao(),
            courseOversight = courseOversight,
            assignmentOversight = assignmentOversight,
            authRepository = authRepository,
            accessTokenProvider = accessTokenProvider
        )
    }
}
