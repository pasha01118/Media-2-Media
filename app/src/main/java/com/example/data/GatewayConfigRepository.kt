package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppThemeMode
import com.example.model.GatewayConfig
import com.example.model.RootlessEngineMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.gatewayDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "termuxdock_gateway_prefs"
)

class GatewayConfigRepository(private val context: Context) {

    private object Keys {
        val ENGINE_MODE = stringPreferencesKey("engine_mode")
        val PRESET_ID = stringPreferencesKey("preset_id")
        val IMAGE_NAME = stringPreferencesKey("image_name")
        val CONTAINER_NAME = stringPreferencesKey("container_name")
        val TARGET_PLATFORM = stringPreferencesKey("target_platform")
        val GATEWAY_SERVER_URL = stringPreferencesKey("gateway_server_url")
        val GATEWAY_PORT = intPreferencesKey("gateway_port")
        val WEB_UI_PORT = intPreferencesKey("web_ui_port")
        val HEALTH_ENDPOINT_PATH = stringPreferencesKey("health_endpoint_path")
        val HEALTH_INTERVAL_SEC = intPreferencesKey("health_interval_sec")
        val MAX_FAILED_PROBES = intPreferencesKey("max_failed_probes")
        val MEMORY_LIMIT_MB = intPreferencesKey("memory_limit_mb")
        val CPU_CORES_LIMIT = intPreferencesKey("cpu_cores_limit")
        val MODELS_CONTAINER_PATH = stringPreferencesKey("models_container_path")
        val OUTPUTS_CONTAINER_PATH = stringPreferencesKey("outputs_container_path")
        val TERMUX_STORAGE_SUBFOLDER = stringPreferencesKey("termux_storage_subfolder")
        val SAF_TREE_URI = stringPreferencesKey("saf_tree_uri")
        val SAF_FOLDER_LABEL = stringPreferencesKey("saf_folder_label")
        val ENABLE_TERMUX_BOOT = booleanPreferencesKey("enable_termux_boot")
        val ENABLE_WAKE_LOCK = booleanPreferencesKey("enable_wake_lock")
        val ENABLE_TERMUX_API_NOTIF = booleanPreferencesKey("enable_termux_api_notif")
        val ENABLE_ANDROID_NOTIF = booleanPreferencesKey("enable_android_notif")
        val ENABLE_GENERATION_NOTIF = booleanPreferencesKey("enable_generation_notif")
        val ENABLE_OFFLINE_PWA_CACHE = booleanPreferencesKey("enable_offline_pwa_cache")
        val AUTO_POLL_HEALTH = booleanPreferencesKey("auto_poll_health")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val configFlow: Flow<GatewayConfig> = context.gatewayDataStore.data.map { prefs ->
        val mode = prefs[Keys.ENGINE_MODE]?.let { raw ->
            runCatching { RootlessEngineMode.valueOf(raw) }.getOrNull()
        } ?: RootlessEngineMode.QEMU_ALPINE_DOCKER

        val themeMode = prefs[Keys.THEME_MODE]?.let { raw ->
            runCatching { AppThemeMode.valueOf(raw) }.getOrNull()
        } ?: AppThemeMode.SYSTEM

        GatewayConfig(
            engineMode = mode,
            presetId = prefs[Keys.PRESET_ID] ?: "litellm",
            imageName = prefs[Keys.IMAGE_NAME] ?: "ghcr.io/berriai/litellm:main-latest",
            containerName = prefs[Keys.CONTAINER_NAME] ?: "ai-gateway-arm64",
            targetPlatform = prefs[Keys.TARGET_PLATFORM] ?: "linux/arm64",
            gatewayServerUrl = prefs[Keys.GATEWAY_SERVER_URL] ?: "http://localhost:3000",
            gatewayPort = prefs[Keys.GATEWAY_PORT] ?: 3000,
            webUiPort = prefs[Keys.WEB_UI_PORT] ?: 8088,
            healthEndpointPath = prefs[Keys.HEALTH_ENDPOINT_PATH] ?: "/health/liveliness",
            healthIntervalSec = prefs[Keys.HEALTH_INTERVAL_SEC] ?: 30,
            maxFailedProbesBeforeRestart = prefs[Keys.MAX_FAILED_PROBES] ?: 3,
            memoryLimitMb = prefs[Keys.MEMORY_LIMIT_MB] ?: 2048,
            cpuCoresLimit = prefs[Keys.CPU_CORES_LIMIT] ?: 2,
            modelsContainerPath = prefs[Keys.MODELS_CONTAINER_PATH] ?: "/app/models",
            outputsContainerPath = prefs[Keys.OUTPUTS_CONTAINER_PATH] ?: "/app/outputs",
            termuxStorageSubfolder = prefs[Keys.TERMUX_STORAGE_SUBFOLDER] ?: "TermuxDock",
            safTreeUri = prefs[Keys.SAF_TREE_URI],
            safFolderLabel = prefs[Keys.SAF_FOLDER_LABEL] ?: "Not selected",
            enableTermuxBoot = prefs[Keys.ENABLE_TERMUX_BOOT] ?: true,
            enableWakeLock = prefs[Keys.ENABLE_WAKE_LOCK] ?: true,
            enableTermuxApiNotifications = prefs[Keys.ENABLE_TERMUX_API_NOTIF] ?: true,
            enableAndroidNotifications = prefs[Keys.ENABLE_ANDROID_NOTIF] ?: false,
            enableGenerationNotifications = prefs[Keys.ENABLE_GENERATION_NOTIF] ?: true,
            enableOfflinePwaCache = prefs[Keys.ENABLE_OFFLINE_PWA_CACHE] ?: true,
            autoPollHealthInApp = prefs[Keys.AUTO_POLL_HEALTH] ?: false,
            themeMode = themeMode
        )
    }

    suspend fun saveConfig(config: GatewayConfig) {
        context.gatewayDataStore.edit { prefs ->
            prefs[Keys.ENGINE_MODE] = config.engineMode.name
            prefs[Keys.PRESET_ID] = config.presetId
            prefs[Keys.IMAGE_NAME] = config.imageName.trim()
            prefs[Keys.CONTAINER_NAME] = sanitizeContainerName(config.containerName)
            prefs[Keys.TARGET_PLATFORM] = config.targetPlatform.trim()
            prefs[Keys.GATEWAY_SERVER_URL] = config.gatewayServerUrl.trim().ifEmpty { "http://localhost:3000" }
            prefs[Keys.GATEWAY_PORT] = config.gatewayPort.coerceIn(1024, 65535)
            prefs[Keys.WEB_UI_PORT] = config.webUiPort.coerceIn(1024, 65535)
            prefs[Keys.HEALTH_ENDPOINT_PATH] = config.healthEndpointPath.trim().ifEmpty { "/health" }
            prefs[Keys.HEALTH_INTERVAL_SEC] = config.healthIntervalSec.coerceIn(10, 600)
            prefs[Keys.MAX_FAILED_PROBES] = config.maxFailedProbesBeforeRestart.coerceIn(1, 10)
            prefs[Keys.MEMORY_LIMIT_MB] = config.memoryLimitMb.coerceIn(512, 16384)
            prefs[Keys.CPU_CORES_LIMIT] = config.cpuCoresLimit.coerceIn(1, 16)
            prefs[Keys.MODELS_CONTAINER_PATH] = config.modelsContainerPath.trim().ifEmpty { "/app/models" }
            prefs[Keys.OUTPUTS_CONTAINER_PATH] = config.outputsContainerPath.trim().ifEmpty { "/app/outputs" }
            prefs[Keys.TERMUX_STORAGE_SUBFOLDER] = sanitizeSubfolder(config.termuxStorageSubfolder)
            if (config.safTreeUri != null) {
                prefs[Keys.SAF_TREE_URI] = config.safTreeUri
            } else {
                prefs.remove(Keys.SAF_TREE_URI)
            }
            prefs[Keys.SAF_FOLDER_LABEL] = config.safFolderLabel
            prefs[Keys.ENABLE_TERMUX_BOOT] = config.enableTermuxBoot
            prefs[Keys.ENABLE_WAKE_LOCK] = config.enableWakeLock
            prefs[Keys.ENABLE_TERMUX_API_NOTIF] = config.enableTermuxApiNotifications
            prefs[Keys.ENABLE_ANDROID_NOTIF] = config.enableAndroidNotifications
            prefs[Keys.ENABLE_GENERATION_NOTIF] = config.enableGenerationNotifications
            prefs[Keys.ENABLE_OFFLINE_PWA_CACHE] = config.enableOfflinePwaCache
            prefs[Keys.AUTO_POLL_HEALTH] = config.autoPollHealthInApp
            prefs[Keys.THEME_MODE] = config.themeMode.name
        }
    }

    suspend fun clearAllPreferences() {
        context.gatewayDataStore.edit { it.clear() }
    }

    private fun sanitizeContainerName(raw: String): String {
        val cleaned = raw.lowercase().replace(Regex("[^a-z0-9._-]"), "-")
            .trim('-', '.')
        return cleaned.ifEmpty { "ai-gateway-arm64" }
    }

    private fun sanitizeSubfolder(raw: String): String {
        val cleaned = raw.trim().trim('/').replace("..", "")
        return cleaned.ifEmpty { "TermuxDock" }
    }
}
