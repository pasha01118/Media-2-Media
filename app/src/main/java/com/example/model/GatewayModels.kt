package com.example.model

/**
 * Rootless container execution strategy inside Termux on non-rooted Android 7+ (API 24+).
 */
enum class RootlessEngineMode(
    val displayName: String,
    val badge: String,
    val summary: String,
    val ramOverheadMb: Int
) {
    QEMU_ALPINE_DOCKER(
        displayName = "Rootless Docker Engine (Alpine QEMU VM)",
        badge = "FULL DOCKER",
        summary = "Runs official dockerd & docker compose inside a lightweight Alpine Linux ARM64 QEMU user-mode VM inside Termux. Full OCI compatibility without Android root.",
        ramOverheadMb = 512
    ),
    UDOCKER_PROOT(
        displayName = "uDocker Rootless OCI (Termux PRoot)",
        badge = "LIGHTWEIGHT",
        summary = "Pulls multi-arch Docker Hub/GHCR OCI layers and executes containers directly in Android userspace via PRoot without a VM kernel. Lowest RAM footprint.",
        ramOverheadMb = 128
    )
}

/**
 * Curated multi-architecture (linux/arm64 + linux/amd64) AI Gateway container presets.
 */
data class GatewayPreset(
    val id: String,
    val name: String,
    val image: String,
    val defaultPort: Int,
    val defaultHealthPath: String,
    val modelsContainerPath: String,
    val outputsContainerPath: String,
    val description: String,
    val architectures: String = "linux/arm64, linux/amd64"
)

object GatewayPresets {
    val all = listOf(
        GatewayPreset(
            id = "litellm",
            name = "LiteLLM AI Gateway",
            image = "ghcr.io/berriai/litellm:main-latest",
            defaultPort = 4000,
            defaultHealthPath = "/health/liveliness",
            modelsContainerPath = "/app/models",
            outputsContainerPath = "/app/outputs",
            description = "Unified OpenAI-compatible AI proxy & multi-provider model router with built-in health endpoints."
        ),
        GatewayPreset(
            id = "ollama",
            name = "Ollama Local Inference",
            image = "ollama/ollama:latest",
            defaultPort = 11434,
            defaultHealthPath = "/api/tags",
            modelsContainerPath = "/root/.ollama",
            outputsContainerPath = "/data/outputs",
            description = "Native ARM64 local LLM runner & REST gateway with persistent GGUF model cache."
        ),
        GatewayPreset(
            id = "openwebui",
            name = "Open WebUI Gateway",
            image = "ghcr.io/open-webui/open-webui:main",
            defaultPort = 8080,
            defaultHealthPath = "/health",
            modelsContainerPath = "/app/backend/data/models",
            outputsContainerPath = "/app/backend/data/outputs",
            description = "Self-hosted AI gateway & browser chat interface supporting ARM64 edge devices."
        ),
        GatewayPreset(
            id = "localai",
            name = "LocalAI ARM64 CPU",
            image = "localai/localai:latest-aio-cpu",
            defaultPort = 8080,
            defaultHealthPath = "/readyz",
            modelsContainerPath = "/build/models",
            outputsContainerPath = "/tmp/generated",
            description = "Drop-in OpenAI-compatible multi-modal local AI API container optimized for ARM64 CPUs."
        )
    )
}

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

data class CacheStats(
    val webViewCacheBytes: Long = 0L,
    val sharedImagesBytes: Long = 0L,
    val totalCacheBytes: Long = 0L
) {
    fun formatSize(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
            else -> String.format(java.util.Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
        }
    }
}

data class UrlValidationResult(
    val isValid: Boolean,
    val isLocalLoopback: Boolean,
    val isHttps: Boolean,
    val normalizedUrl: String,
    val statusLabel: String,
    val message: String
)

object ServerUrlValidator {
    private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "10.0.2.2")

    fun validate(rawInput: String): UrlValidationResult {
        val trimmed = rawInput.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            return UrlValidationResult(
                isValid = false,
                isLocalLoopback = false,
                isHttps = false,
                normalizedUrl = "",
                statusLabel = "INVALID",
                message = "Enter a local (http://localhost:3000) or remote (https://...) server URL."
            )
        }
        val parsed = runCatching { java.net.URI(trimmed) }.getOrNull()
        val scheme = parsed?.scheme?.lowercase().orEmpty()
        val host = parsed?.host?.lowercase().orEmpty()

        if (parsed == null || host.isBlank() || (scheme != "http" && scheme != "https")) {
            return UrlValidationResult(
                isValid = false,
                isLocalLoopback = false,
                isHttps = false,
                normalizedUrl = trimmed,
                statusLabel = "INVALID URL",
                message = "URL must start with http:// (localhost) or https:// (remote)."
            )
        }

        val isLocal = host in LOCAL_HOSTS
        val isHttps = scheme == "https"

        if (scheme == "http" && !isLocal) {
            return UrlValidationResult(
                isValid = false,
                isLocalLoopback = false,
                isHttps = false,
                normalizedUrl = trimmed,
                statusLabel = "HTTPS REQUIRED",
                message = "Android 9+ network security restricts cleartext HTTP to localhost, 127.0.0.1, and 10.0.2.2. Use https:// for remote servers."
            )
        }

        return UrlValidationResult(
            isValid = true,
            isLocalLoopback = isLocal,
            isHttps = isHttps,
            normalizedUrl = trimmed,
            statusLabel = if (isLocal) "LOCAL LOOPBACK" else "REMOTE HTTPS",
            message = if (isLocal) {
                "Local cleartext HTTP permitted by Android 9+ network security config."
            } else {
                "Encrypted HTTPS remote gateway connection."
            }
        )
    }

    fun isOriginAllowedForBridge(url: String?, configuredServerUrl: String): Boolean {
        if (url.isNullOrBlank()) return false
        if (url.startsWith("file:///android_asset/offline_pwa/")) return true
        val target = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        val host = target.host?.lowercase().orEmpty()
        if (host in LOCAL_HOSTS && (target.scheme == "http" || target.scheme == "https")) return true
        val configured = runCatching { java.net.URI(configuredServerUrl) }.getOrNull() ?: return false
        return target.scheme.equals(configured.scheme, ignoreCase = true) &&
            host == configured.host?.lowercase() &&
            target.port == configured.port
    }
}

/**
 * Persistent user configuration stored in Jetpack DataStore Preferences.
 */
data class GatewayConfig(
    val engineMode: RootlessEngineMode = RootlessEngineMode.QEMU_ALPINE_DOCKER,
    val presetId: String = "litellm",
    val imageName: String = "ghcr.io/berriai/litellm:main-latest",
    val containerName: String = "ai-gateway-arm64",
    val targetPlatform: String = "linux/arm64",
    val gatewayServerUrl: String = "http://localhost:3000",
    val gatewayPort: Int = 3000,
    val webUiPort: Int = 8088,
    val healthEndpointPath: String = "/health/liveliness",
    val healthIntervalSec: Int = 30,
    val maxFailedProbesBeforeRestart: Int = 3,
    val memoryLimitMb: Int = 2048,
    val cpuCoresLimit: Int = 2,
    val modelsContainerPath: String = "/app/models",
    val outputsContainerPath: String = "/app/outputs",
    val termuxStorageSubfolder: String = "TermuxDock",
    val safTreeUri: String? = null,
    val safFolderLabel: String = "Not selected",
    val enableTermuxBoot: Boolean = true,
    val enableWakeLock: Boolean = true,
    val enableTermuxApiNotifications: Boolean = true,
    val enableAndroidNotifications: Boolean = false,
    val enableGenerationNotifications: Boolean = true,
    val enableOfflinePwaCache: Boolean = true,
    val autoPollHealthInApp: Boolean = false,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM
) {
    val darkTheme: Boolean
        get() = themeMode == AppThemeMode.DARK

    val gatewayBaseUrl: String
        get() = gatewayServerUrl.trim().trimEnd('/').ifEmpty { "http://localhost:$gatewayPort" }

    val gatewayHealthUrl: String
        get() {
            val cleanPath = if (healthEndpointPath.startsWith("/")) healthEndpointPath else "/$healthEndpointPath"
            return "$gatewayBaseUrl$cleanPath"
        }

    val localWebUiUrl: String
        get() = "http://127.0.0.1:$webUiPort"

    val termuxModelsHostPath: String
        get() = "\$HOME/storage/shared/$termuxStorageSubfolder/models"

    val termuxOutputsHostPath: String
        get() = "\$HOME/storage/shared/$termuxStorageSubfolder/outputs"

    val termuxScriptsHostPath: String
        get() = "\$HOME/storage/shared/$termuxStorageSubfolder/scripts"
}

/**
 * Live hardware, OS, and Termux ecosystem telemetry queried directly from Android APIs.
 */
data class DeviceEnvironment(
    val androidRelease: String = "",
    val apiLevel: Int = 0,
    val isAndroid7Plus: Boolean = true,
    val primaryAbi: String = "",
    val supportedAbis: List<String> = emptyList(),
    val isArm64Compatible: Boolean = false,
    val cpuCores: Int = 0,
    val totalRamMb: Long = 0L,
    val availableRamMb: Long = 0L,
    val deviceModel: String = "",
    val termuxInstalled: Boolean = false,
    val termuxBootInstalled: Boolean = false,
    val termuxApiInstalled: Boolean = false,
    val hasPersistedSafGrant: Boolean = false
)

enum class HealthStatus {
    UNKNOWN,
    CHECKING,
    HEALTHY,
    UNHEALTHY,
    UNREACHABLE
}

data class HealthCheckResult(
    val status: HealthStatus = HealthStatus.UNKNOWN,
    val httpStatusCode: Int? = null,
    val latencyMs: Long? = null,
    val endpointUrl: String = "",
    val message: String = "Tap Probe Health to test the local container gateway.",
    val responseSnippet: String? = null,
    val checkedAtMillis: Long = 0L,
    val consecutiveFailures: Int = 0,
    val totalChecks: Int = 0
)

enum class ScriptCategory(val label: String) {
    ALL("All"),
    PWA_CONFIG("PWA & Workbox"),
    TS_LIBRARY("AI Router TS"),
    DOCKER("Rootless Docker"),
    GATEWAY("AI Gateway"),
    BOOT("Termux:Boot"),
    MONITOR("Health & Web UI"),
    CLEANUP("Cleanup")
}

data class GeneratedScript(
    val id: String,
    val fileName: String,
    val title: String,
    val subtitle: String,
    val category: ScriptCategory,
    val language: String,
    val learningHighlights: List<String>,
    val content: String,
    val termuxRunCommand: String
)

data class CleanupOptions(
    val stopAndRemoveContainer: Boolean = true,
    val pruneContainerImages: Boolean = true,
    val removeRootlessRuntime: Boolean = false,
    val removeBootScript: Boolean = true,
    val removeWatchdogAndWebUi: Boolean = true,
    val wipePersistentVolumes: Boolean = false,
    val dryRunPreview: Boolean = false
)

data class SafWorkspaceSummary(
    val isConnected: Boolean = false,
    val folderDisplayName: String = "No SAF folder selected",
    val modelsFileCount: Int = 0,
    val outputsFileCount: Int = 0,
    val scriptsFileCount: Int = 0,
    val exportedFiles: List<String> = emptyList(),
    val lastExportTimestamp: Long? = null
)

enum class LogLevel { INFO, SUCCESS, WARNING, ERROR }

data class ActivityLogEntry(
    val id: Long = System.nanoTime(),
    val timestampMillis: Long = System.currentTimeMillis(),
    val level: LogLevel,
    val title: String,
    val detail: String
)
