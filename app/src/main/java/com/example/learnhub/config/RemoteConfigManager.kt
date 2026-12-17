package com.example.learnhub.config

import com.example.learnhub.BuildConfig
import com.example.learnhub.observability.LearnHubLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

@Serializable
data class RemoteConfigTemplate(
    val minSupportedVersionCode: Int = 1,
    val latestVersionName: String = "1.0.0",
    val isMaintenanceMode: Boolean = false,
    val isStorageUploadEnabled: Boolean = true,
    val isAssignmentsEnabled: Boolean = true,
    val forceUpdateMessage: String = "A required app update is available. Please update to continue using LearnHub."
)

object RemoteConfigManager {

    private val _config = MutableStateFlow(RemoteConfigTemplate())
    val config: StateFlow<RemoteConfigTemplate> = _config.asStateFlow()

    fun updateConfig(newConfig: RemoteConfigTemplate) {
        _config.value = newConfig
        LearnHubLogger.i("RemoteConfig", "Remote config updated: minVersion=${newConfig.minSupportedVersionCode}, maintenance=${newConfig.isMaintenanceMode}")
    }

    fun isForceUpdateRequired(currentVersionCode: Int = BuildConfig.VERSION_CODE): Boolean {
        return currentVersionCode < _config.value.minSupportedVersionCode
    }

    fun isMaintenanceMode(): Boolean = _config.value.isMaintenanceMode

    fun isFeatureEnabled(featureName: String): Boolean {
        if (_config.value.isMaintenanceMode) return false
        return when (featureName.lowercase()) {
            "storage_upload" -> _config.value.isStorageUploadEnabled
            "assignments" -> _config.value.isAssignmentsEnabled
            else -> true
        }
    }
}
