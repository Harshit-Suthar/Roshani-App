package com.example.learnhub.config

import android.content.Context
import android.content.SharedPreferences
import com.example.learnhub.BuildConfig
import com.example.learnhub.observability.LearnHubLogger
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class RemoteConfigTemplate(
    @SerialName("min_supported_version_code") val minSupportedVersionCode: Int = 1,
    @SerialName("latest_version_name") val latestVersionName: String = "1.0.0",
    @SerialName("is_maintenance_mode") val isMaintenanceMode: Boolean = false,
    @SerialName("is_storage_upload_enabled") val isStorageUploadEnabled: Boolean = true,
    @SerialName("is_assignments_enabled") val isAssignmentsEnabled: Boolean = true,
    @SerialName("force_update_message") val forceUpdateMessage: String = "A required app update is available. Please update to continue using LearnHub."
)

object RemoteConfigManager {

    private const val PREFS_NAME = "learnhub_remote_config_cache"
    private const val KEY_CONFIG_JSON = "cached_remote_config_json"

    private val json = Json { ignoreUnknownKeys = true }
    private val _config = MutableStateFlow(RemoteConfigTemplate())
    val config: StateFlow<RemoteConfigTemplate> = _config.asStateFlow()

    fun initialize(context: Context) {
        loadFromCache(context)
    }

    fun updateConfig(newConfig: RemoteConfigTemplate, context: Context? = null) {
        _config.value = newConfig
        LearnHubLogger.i("RemoteConfig", "Remote config updated: minVersion=${newConfig.minSupportedVersionCode}, maintenance=${newConfig.isMaintenanceMode}")
        if (context != null) {
            saveToCache(context, newConfig)
        }
    }

    suspend fun fetchRemoteConfig(supabase: SupabaseClient?, context: Context? = null) {
        if (supabase == null) return
        withContext(Dispatchers.IO) {
            try {
                val fetched = supabase.from("app_remote_config")
                    .select()
                    .decodeSingleOrNull<RemoteConfigTemplate>()
                if (fetched != null) {
                    _config.value = fetched
                    if (context != null) {
                        saveToCache(context, fetched)
                    }
                    LearnHubLogger.i("RemoteConfig", "Remote config fetched from Supabase successfully.")
                }
            } catch (e: Exception) {
                LearnHubLogger.w("RemoteConfig", "Remote config fetch failed, using cached/local defaults: ${e.message}")
            }
        }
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

    private fun loadFromCache(context: Context) {
        try {
            val prefs = getPrefs(context)
            val cachedJson = prefs.getString(KEY_CONFIG_JSON, null)
            if (!cachedJson.isNullOrBlank()) {
                val parsed = json.decodeFromString<RemoteConfigTemplate>(cachedJson)
                _config.value = parsed
                LearnHubLogger.i("RemoteConfig", "Loaded remote config from disk cache.")
            }
        } catch (e: Exception) {
            LearnHubLogger.w("RemoteConfig", "Failed to load cached remote config: ${e.message}")
        }
    }

    private fun saveToCache(context: Context, template: RemoteConfigTemplate) {
        try {
            val serialized = json.encodeToString(RemoteConfigTemplate.serializer(), template)
            getPrefs(context).edit().putString(KEY_CONFIG_JSON, serialized).apply()
        } catch (e: Exception) {
            LearnHubLogger.w("RemoteConfig", "Failed to save remote config to disk cache: ${e.message}")
        }
    }

    private fun getPrefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
}
