package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppNotificationHelper
import com.example.data.DeviceEnvironmentInspector
import com.example.data.GatewayConfigRepository
import com.example.data.NetworkConnectivityObserver
import com.example.data.SafStorageManager
import com.example.data.TermuxBridge
import com.example.data.WebViewCacheManager
import com.example.model.ActivityLogEntry
import com.example.model.AppThemeMode
import com.example.model.CacheStats
import com.example.model.CleanupOptions
import com.example.model.DeviceEnvironment
import com.example.model.GatewayConfig
import com.example.model.GatewayPreset
import com.example.model.GeneratedScript
import com.example.model.HealthCheckResult
import com.example.model.HealthStatus
import com.example.model.LogLevel
import com.example.model.RootlessEngineMode
import com.example.model.SafWorkspaceSummary
import com.example.model.ScriptCategory
import com.example.model.ServerUrlValidator
import com.example.monitor.DockerEngineMonitorClient
import com.example.monitor.HealthCheckClient
import com.example.monitor.LocalWebUiServer
import com.example.scripts.RootlessDockerScriptGenerator
import com.example.webui.GatewayJsBridge
import com.example.webui.ImageShareHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

data class BridgeDispatchEvent(
    val id: Long = System.nanoTime(),
    val callbackId: String,
    val jsonPayload: String
)

sealed class NativeBridgeRequest {
    data class PickImage(val callbackId: String) : NativeBridgeRequest()
    data class PickModelFile(val callbackId: String) : NativeBridgeRequest()
    data class RequestSafFolder(val callbackId: String) : NativeBridgeRequest()
    data object RequestNotificationPermission : NativeBridgeRequest()
}

data class TermuxDockUiState(
    val config: GatewayConfig = GatewayConfig(),
    val environment: DeviceEnvironment = DeviceEnvironment(),
    val health: HealthCheckResult = HealthCheckResult(),
    val safSummary: SafWorkspaceSummary = SafWorkspaceSummary(),
    val cleanupOptions: CleanupOptions = CleanupOptions(),
    val scripts: List<GeneratedScript> = emptyList(),
    val selectedCategory: ScriptCategory = ScriptCategory.ALL,
    val selectedScriptId: String = "install_all",
    val isWebUiServerRunning: Boolean = false,
    val activeWebUiPort: Int? = null,
    val webUiReloadToken: Int = 0,
    val isExportingSaf: Boolean = false,
    val isOnline: Boolean = true,
    val hasNotificationPermission: Boolean = true,
    val cacheStats: CacheStats = CacheStats(),
    val pendingBridgeEvent: BridgeDispatchEvent? = null,
    val pendingNativeRequest: NativeBridgeRequest? = null,
    val snackbarMessage: String? = null,
    val activityLogs: List<ActivityLogEntry> = emptyList()
) {
    val filteredScripts: List<GeneratedScript>
        get() = if (selectedCategory == ScriptCategory.ALL) {
            scripts
        } else {
            scripts.filter { it.category == selectedCategory }
        }

    val selectedScript: GeneratedScript?
        get() = scripts.firstOrNull { it.id == selectedScriptId } ?: scripts.firstOrNull()
}

class TermuxDockViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val configRepository = GatewayConfigRepository(appContext)
    private val deviceInspector = DeviceEnvironmentInspector(appContext)
    private val safStorageManager = SafStorageManager(appContext)
    private val healthCheckClient = HealthCheckClient()
    private val dockerEngineMonitorClient = DockerEngineMonitorClient()
    private val notificationHelper = AppNotificationHelper(appContext)
    private val connectivityObserver = NetworkConnectivityObserver(appContext)
    private val cacheManager = WebViewCacheManager(appContext)

    private val _uiState = MutableStateFlow(TermuxDockUiState())
    val uiState: StateFlow<TermuxDockUiState> = _uiState.asStateFlow()

    private var healthPollJob: Job? = null

    private val localWebUiServer = LocalWebUiServer(
        assetManager = appContext.assets,
        stateProvider = {
            val s = _uiState.value
            LocalWebUiServer.Snapshot(
                config = s.config,
                env = s.environment,
                health = s.health,
                saf = s.safSummary,
                scripts = s.scripts,
                logs = s.activityLogs
            )
        },
        onTriggerHealthProbe = { probeHealthInternal(notifyOnChange = false) },
        onTriggerTermuxAction = { action -> handleWebUiAction(action) },
        onFetchDockerContainers = { dockerEngineMonitorClient.fetchSnapshotJson() },
        onFetchDockerLogs = { id, tail, stream ->
            dockerEngineMonitorClient.fetchContainerLogsJson(id, tail, stream)
        }
    )

    val gatewayJsBridge: GatewayJsBridge = GatewayJsBridge(
        capabilitiesProvider = { buildCapabilitiesJson() },
        onPickImage = { cbId ->
            _uiState.update { it.copy(pendingNativeRequest = NativeBridgeRequest.PickImage(cbId)) }
            appendLog(LogLevel.INFO, "JS Bridge: Pick Image", "Launching Android Photo Picker.")
        },
        onPickModelFile = { cbId ->
            _uiState.update { it.copy(pendingNativeRequest = NativeBridgeRequest.PickModelFile(cbId)) }
            appendLog(LogLevel.INFO, "JS Bridge: Pick Model", "Launching Android SAF Document Picker.")
        },
        onShareGeneratedImage = { dataUrl, fileName, caption ->
            val result = ImageShareHelper.shareBase64Image(appContext, dataUrl, fileName, caption)
            result.fold(
                onSuccess = { msg ->
                    appendLog(LogLevel.SUCCESS, "JS Bridge: Share Image", msg)
                    refreshCacheStats()
                    JSONObject().apply {
                        put("ok", true)
                        put("message", msg)
                    }.toString()
                },
                onFailure = { err ->
                    val errMsg = err.message ?: "Unable to share image."
                    appendLog(LogLevel.ERROR, "JS Bridge: Share Failed", errMsg)
                    JSONObject().apply {
                        put("ok", false)
                        put("error", errMsg)
                    }.toString()
                }
            )
        },
        onShareText = { title, text ->
            TermuxBridge.shareScript(appContext, title.ifBlank { "AI Output" }, text)
            appendLog(LogLevel.INFO, "JS Bridge: Share Text", "Opened Android Share Sheet.")
            JSONObject().apply {
                put("ok", true)
                put("message", "Opened Android Share Sheet.")
            }.toString()
        },
        onNotifyGenerationComplete = { title, summary ->
            handleBridgeGenerationNotification(title, summary)
        },
        onRequestSafStorage = { cbId ->
            _uiState.update { it.copy(pendingNativeRequest = NativeBridgeRequest.RequestSafFolder(cbId)) }
            appendLog(LogLevel.INFO, "JS Bridge: Request SAF", "Launching Android SAF Folder Picker.")
        },
        onDownloadModelToSaf = { downloadUrl, fileName, cbId ->
            startModelDownloadToSaf(downloadUrl, fileName, cbId)
        },
        onReloadConfiguredServer = {
            triggerWebUiReload()
        }
    )

    init {
        notificationHelper.ensureChannel()
        observeConfig()
        observeConnectivity()
        refreshCacheStats()
        refreshNotificationPermissionState()
        appendLog(
            LogLevel.INFO,
            "TermuxDock initialized",
            "Gateway WebView, AndroidBridge, SAF volumes & rootless Docker suite ready."
        )
    }

    private fun observeConfig() {
        viewModelScope.launch {
            configRepository.configFlow.collect { config ->
                val env = deviceInspector.inspect(config.safTreeUri)
                val cleanup = _uiState.value.cleanupOptions
                val scripts = RootlessDockerScriptGenerator.generateAllScripts(config, cleanup) +
                    com.example.scripts.TypeScriptLibraryAssetLoader.loadAll(appContext)
                val safSummary = safStorageManager.inspectWorkspace(config.safTreeUri)

                _uiState.update { current ->
                    current.copy(
                        config = config,
                        environment = env,
                        scripts = scripts,
                        safSummary = safSummary,
                        hasNotificationPermission = notificationHelper.hasNotificationPermission(),
                        health = if (current.health.endpointUrl.isBlank()) {
                            current.health.copy(endpointUrl = config.gatewayHealthUrl)
                        } else {
                            current.health
                        }
                    )
                }

                syncAutoHealthPolling(config)

                if (!localWebUiServer.isRunning) {
                    startWebUiServer(silent = true)
                }
            }
        }
    }

    private fun observeConnectivity() {
        viewModelScope.launch {
            connectivityObserver.observeOnlineStatus().collect { online ->
                _uiState.update { it.copy(isOnline = online) }
            }
        }
    }

    fun refreshNotificationPermissionState() {
        _uiState.update {
            it.copy(hasNotificationPermission = notificationHelper.hasNotificationPermission())
        }
    }

    fun openSystemNotificationSettings() {
        val opened = notificationHelper.openAppNotificationSettings()
        if (!opened) {
            showSnackbar("Could not open Android notification settings.")
        }
    }

    fun sendTestGenerationNotification() {
        val sent = notificationHelper.notifyGenerationComplete(
            title = "AI Generation Complete",
            body = "Sample notification verified on the Generation Complete channel."
        )
        if (sent) {
            appendLog(LogLevel.SUCCESS, "Test notification sent", "Dispatched to Generation Complete channel.")
            showSnackbar("Test notification dispatched")
        } else {
            _uiState.update { it.copy(pendingNativeRequest = NativeBridgeRequest.RequestNotificationPermission) }
            showSnackbar("Notification permission required on Android 13+")
        }
    }

    fun saveGatewayServerUrl(rawUrl: String) {
        val result = ServerUrlValidator.validate(rawUrl)
        if (!result.isValid) {
            showSnackbar(result.message)
            return
        }
        val parsedPort = runCatching { java.net.URI(result.normalizedUrl).port }.getOrNull()
        updateConfig { current ->
            current.copy(
                gatewayServerUrl = result.normalizedUrl,
                gatewayPort = if (parsedPort != null && parsedPort in 1024..65535) parsedPort else current.gatewayPort
            )
        }
        triggerWebUiReload()
        appendLog(LogLevel.SUCCESS, "Server URL updated", result.normalizedUrl)
        showSnackbar("Gateway URL saved: ${result.normalizedUrl}")
    }

    fun setThemeMode(mode: AppThemeMode) {
        updateConfig { it.copy(themeMode = mode) }
        appendLog(LogLevel.INFO, "Theme updated", "Switched theme mode to ${mode.label}.")
    }

    fun cycleThemeMode() {
        val next = when (_uiState.value.config.themeMode) {
            AppThemeMode.SYSTEM -> AppThemeMode.DARK
            AppThemeMode.DARK -> AppThemeMode.LIGHT
            AppThemeMode.LIGHT -> AppThemeMode.SYSTEM
        }
        setThemeMode(next)
    }

    fun refreshCacheStats() {
        viewModelScope.launch {
            val stats = cacheManager.measureCache()
            _uiState.update { it.copy(cacheStats = stats) }
        }
    }

    fun clearWebViewCache() {
        viewModelScope.launch {
            val stats = cacheManager.clearWebViewAndPwaCache()
            _uiState.update { it.copy(cacheStats = stats, webUiReloadToken = it.webUiReloadToken + 1) }
            appendLog(LogLevel.SUCCESS, "Cleared WebView & PWA cache", "Remaining cache: ${stats.formatSize(stats.totalCacheBytes)}")
            showSnackbar("Cleared WebView & shared image cache")
        }
    }

    fun clearOfflineStorageAndCookies() {
        viewModelScope.launch {
            val stats = cacheManager.clearOfflineStorageAndCookies()
            _uiState.update { it.copy(cacheStats = stats, webUiReloadToken = it.webUiReloadToken + 1) }
            appendLog(LogLevel.WARNING, "Cleared cookies & offline storage", "WebStorage, cookies, and HTTP cache reset.")
            showSnackbar("Cleared offline WebStorage, cookies & cache")
        }
    }

    fun onBridgeFileSelected(callbackId: String, uri: Uri?, includePreview: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val payload = if (uri == null) {
                JSONObject().apply {
                    put("ok", false)
                    put("cancelled", true)
                }.toString()
            } else {
                ImageShareHelper.readSelectedUriMetadataJson(appContext, uri, includePreview)
            }
            _uiState.update {
                it.copy(
                    pendingBridgeEvent = BridgeDispatchEvent(
                        callbackId = callbackId,
                        jsonPayload = payload
                    )
                )
            }
        }
    }

    fun consumePendingBridgeEvent() {
        _uiState.update { it.copy(pendingBridgeEvent = null) }
    }

    fun consumePendingNativeRequest() {
        _uiState.update { it.copy(pendingNativeRequest = null) }
    }

    fun refreshDeviceEnvironment() {
        viewModelScope.launch {
            val config = _uiState.value.config
            val env = deviceInspector.inspect(config.safTreeUri)
            val safSummary = safStorageManager.inspectWorkspace(config.safTreeUri)
            _uiState.update {
                it.copy(
                    environment = env,
                    safSummary = safSummary,
                    hasNotificationPermission = notificationHelper.hasNotificationPermission()
                )
            }
            refreshCacheStats()
            appendLog(
                LogLevel.INFO,
                "Environment refreshed",
                "ABI=${env.primaryAbi}, API=${env.apiLevel}, Termux=${env.termuxInstalled}, SAF=${env.hasPersistedSafGrant}"
            )
            showSnackbar("Device & Termux status refreshed")
        }
    }

    fun updateConfig(transform: (GatewayConfig) -> GatewayConfig) {
        viewModelScope.launch {
            val updated = transform(_uiState.value.config)
            configRepository.saveConfig(updated)
        }
    }

    fun applyPreset(preset: GatewayPreset) {
        updateConfig { current ->
            current.copy(
                presetId = preset.id,
                imageName = preset.image,
                gatewayPort = preset.defaultPort,
                gatewayServerUrl = "http://localhost:${preset.defaultPort}",
                healthEndpointPath = preset.defaultHealthPath,
                modelsContainerPath = preset.modelsContainerPath,
                outputsContainerPath = preset.outputsContainerPath
            )
        }
        appendLog(LogLevel.INFO, "Applied preset", "${preset.name} (${preset.image})")
        showSnackbar("Loaded ${preset.name} preset")
    }

    fun setEngineMode(mode: RootlessEngineMode) {
        updateConfig { it.copy(engineMode = mode) }
        appendLog(LogLevel.INFO, "Engine mode changed", mode.displayName)
    }

    fun onSafFolderSelected(treeUri: Uri?, bridgeCallbackId: String? = null) {
        if (treeUri == null) {
            if (bridgeCallbackId != null) {
                val payload = JSONObject().apply {
                    put("ok", false)
                    put("cancelled", true)
                }.toString()
                _uiState.update {
                    it.copy(pendingBridgeEvent = BridgeDispatchEvent(callbackId = bridgeCallbackId, jsonPayload = payload))
                }
            }
            return
        }
        viewModelScope.launch {
            val result = safStorageManager.persistTreePermission(treeUri)
            updateConfig { current ->
                current.copy(
                    safTreeUri = result.uriString,
                    safFolderLabel = result.displayLabel,
                    termuxStorageSubfolder = result.inferredTermuxSubfolder
                )
            }
            appendLog(
                LogLevel.SUCCESS,
                "SAF folder granted",
                "Persisted access to ${result.displayLabel} (Termux bridge: ~/storage/shared/${result.inferredTermuxSubfolder})"
            )
            showSnackbar("SAF storage linked: ${result.displayLabel}")
            if (bridgeCallbackId != null) {
                val payload = JSONObject().apply {
                    put("ok", true)
                    put("folder", result.displayLabel)
                    put("termuxSubfolder", result.inferredTermuxSubfolder)
                }.toString()
                _uiState.update {
                    it.copy(pendingBridgeEvent = BridgeDispatchEvent(callbackId = bridgeCallbackId, jsonPayload = payload))
                }
            }
            exportAllScriptsToSaf()
        }
    }

    fun exportAllScriptsToSaf() {
        val state = _uiState.value
        val safUri = state.config.safTreeUri
        if (safUri.isNullOrBlank()) {
            showSnackbar("Select an Android storage folder (SAF) first.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isExportingSaf = true) }
            val readme = RootlessDockerScriptGenerator.generateReadmeMarkdown(state.config)
            val result = safStorageManager.initializeAndExportSuite(
                treeUriString = safUri,
                scripts = state.scripts,
                readmeMarkdown = readme
            )
            result.onSuccess { summary ->
                _uiState.update { it.copy(isExportingSaf = false, safSummary = summary) }
                appendLog(
                    LogLevel.SUCCESS,
                    "Exported ${summary.exportedFiles.size} scripts to SAF",
                    "Created models/, outputs/, config/, and scripts/ in ${summary.folderDisplayName}"
                )
                showSnackbar("Exported ${summary.exportedFiles.size} scripts & volumes to ${summary.folderDisplayName}")
            }.onFailure { err ->
                _uiState.update { it.copy(isExportingSaf = false) }
                appendLog(LogLevel.ERROR, "SAF export failed", err.message ?: "Unknown I/O error")
                showSnackbar("SAF export error: ${err.message}")
            }
        }
    }

    fun probeGatewayHealth() {
        viewModelScope.launch {
            probeHealthInternal(notifyOnChange = true)
        }
    }

    private suspend fun probeHealthInternal(notifyOnChange: Boolean): HealthCheckResult {
        val config = _uiState.value.config
        val prev = _uiState.value.health
        _uiState.update {
            it.copy(
                health = it.health.copy(
                    status = HealthStatus.CHECKING,
                    endpointUrl = config.gatewayHealthUrl,
                    message = "Probing ${config.gatewayHealthUrl}..."
                )
            )
        }

        val result = healthCheckClient.probe(
            healthUrl = config.gatewayHealthUrl,
            previousFailures = prev.consecutiveFailures,
            previousChecks = prev.totalChecks
        )

        _uiState.update { it.copy(health = result) }

        val level = when (result.status) {
            HealthStatus.HEALTHY -> LogLevel.SUCCESS
            HealthStatus.UNHEALTHY -> LogLevel.WARNING
            else -> LogLevel.ERROR
        }
        appendLog(level, "Health probe: ${result.status.name}", result.message)

        if (notifyOnChange && config.enableAndroidNotifications && prev.status != result.status) {
            notificationHelper.notifyHealthEvent(
                title = "AI Gateway: ${result.status.name}",
                body = result.message
            )
        }
        return result
    }

    private fun syncAutoHealthPolling(config: GatewayConfig) {
        healthPollJob?.cancel()
        if (!config.autoPollHealthInApp) return
        healthPollJob = viewModelScope.launch {
            while (isActive) {
                probeHealthInternal(notifyOnChange = true)
                delay(config.healthIntervalSec.coerceAtLeast(10) * 1000L)
            }
        }
    }

    fun startWebUiServer(silent: Boolean = false) {
        val desiredPort = _uiState.value.config.webUiPort
        val result = localWebUiServer.start(viewModelScope, desiredPort)
        result.onSuccess { boundPort ->
            _uiState.update {
                it.copy(
                    isWebUiServerRunning = true,
                    activeWebUiPort = boundPort,
                    webUiReloadToken = it.webUiReloadToken + 1
                )
            }
            appendLog(
                LogLevel.SUCCESS,
                "Local Console Server online",
                "Listening strictly on http://127.0.0.1:$boundPort"
            )
            if (!silent) showSnackbar("Local Console running at http://127.0.0.1:$boundPort")
        }.onFailure { err ->
            val fallback = localWebUiServer.start(viewModelScope, 0)
            fallback.onSuccess { boundPort ->
                _uiState.update {
                    it.copy(
                        isWebUiServerRunning = true,
                        activeWebUiPort = boundPort,
                        webUiReloadToken = it.webUiReloadToken + 1
                    )
                }
                appendLog(
                    LogLevel.WARNING,
                    "Port $desiredPort in use; bound fallback",
                    "Local Console active on http://127.0.0.1:$boundPort"
                )
                if (!silent) showSnackbar("Port $desiredPort busy; Console started on http://127.0.0.1:$boundPort")
            }.onFailure { fallbackErr ->
                _uiState.update { it.copy(isWebUiServerRunning = false, activeWebUiPort = null) }
                appendLog(LogLevel.ERROR, "Console server failed", err.message ?: fallbackErr.message ?: "Bind failed")
                if (!silent) showSnackbar("Could not start Console server: ${err.message}")
            }
        }
    }

    fun stopWebUiServer() {
        localWebUiServer.stop()
        _uiState.update { it.copy(isWebUiServerRunning = false, activeWebUiPort = null) }
        appendLog(LogLevel.INFO, "Local Console Server stopped", "Loopback socket closed.")
        showSnackbar("Local Console server stopped")
    }

    fun triggerWebUiReload() {
        _uiState.update { it.copy(webUiReloadToken = it.webUiReloadToken + 1) }
    }

    fun selectScriptCategory(category: ScriptCategory) {
        _uiState.update { current ->
            val nextFiltered = if (category == ScriptCategory.ALL) {
                current.scripts
            } else {
                current.scripts.filter { it.category == category }
            }
            val nextSelected = if (nextFiltered.any { it.id == current.selectedScriptId }) {
                current.selectedScriptId
            } else {
                nextFiltered.firstOrNull()?.id ?: current.selectedScriptId
            }
            current.copy(selectedCategory = category, selectedScriptId = nextSelected)
        }
    }

    fun selectScript(scriptId: String) {
        _uiState.update { it.copy(selectedScriptId = scriptId) }
    }

    fun updateCleanupOptions(transform: (CleanupOptions) -> CleanupOptions) {
        _uiState.update { current ->
            val updated = transform(current.cleanupOptions)
            val refreshedScripts = RootlessDockerScriptGenerator.generateAllScripts(current.config, updated) +
                com.example.scripts.TypeScriptLibraryAssetLoader.loadAll(appContext)
            current.copy(cleanupOptions = updated, scripts = refreshedScripts)
        }
    }

    fun copyScript(script: GeneratedScript) {
        TermuxBridge.copyToClipboard(appContext, script.fileName, script.content)
        appendLog(LogLevel.INFO, "Copied ${script.fileName}", "Full script copied to Android clipboard.")
        showSnackbar("Copied ${script.fileName} to clipboard")
    }

    fun copyCommand(label: String, command: String) {
        TermuxBridge.copyToClipboard(appContext, label, command)
        appendLog(LogLevel.INFO, "Copied command", command)
        showSnackbar("Command copied to clipboard")
    }

    fun shareScript(script: GeneratedScript) {
        TermuxBridge.shareScript(appContext, script.fileName, script.content)
        appendLog(LogLevel.INFO, "Shared ${script.fileName}", "Opened Android share sheet.")
    }

    fun launchScriptInTermux(script: GeneratedScript) {
        val (sentDirectly, message) = TermuxBridge.runBashInTermux(
            context = appContext,
            bashCommand = script.termuxRunCommand,
            label = script.fileName
        )
        appendLog(
            if (sentDirectly) LogLevel.SUCCESS else LogLevel.WARNING,
            "Termux dispatch: ${script.fileName}",
            message
        )
        showSnackbar(message)
    }

    fun openExternalUrl(url: String) {
        val opened = TermuxBridge.openUrl(appContext, url)
        if (!opened) {
            showSnackbar("No browser available to open $url")
        }
    }

    fun openTermuxApp() {
        val opened = TermuxBridge.openTermuxApp(appContext)
        if (!opened) {
            showSnackbar("Termux not installed — opening F-Droid page")
            openExternalUrl(TermuxBridge.URL_FDROID_TERMUX)
        }
    }

    fun resetAppPreferencesAndSaf() {
        viewModelScope.launch {
            val currentSaf = _uiState.value.config.safTreeUri
            safStorageManager.releasePersistedPermission(currentSaf)
            configRepository.clearAllPreferences()
            _uiState.update {
                it.copy(
                    cleanupOptions = CleanupOptions(),
                    health = HealthCheckResult(),
                    safSummary = SafWorkspaceSummary()
                )
            }
            appendLog(
                LogLevel.WARNING,
                "App settings & SAF grant reset",
                "Released persisted SAF URI permission and restored default gateway configuration."
            )
            showSnackbar("App preferences and SAF permissions reset")
        }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun buildCapabilitiesJson(): String {
        val s = _uiState.value
        return JSONObject().apply {
            put("bridge", "AndroidBridge")
            put("version", "1.0")
            put("gatewayServerUrl", s.config.gatewayBaseUrl)
            put("online", s.isOnline)
            put("offlinePwaCacheEnabled", s.config.enableOfflinePwaCache)
            put("safLinked", s.safSummary.isConnected)
            put("safFolder", s.safSummary.folderDisplayName)
            put("themeMode", s.config.themeMode.name)
            put("notificationPermissionGranted", s.hasNotificationPermission)
            put("features", org.json.JSONArray(listOf(
                "pickImage",
                "pickModelFile",
                "shareGeneratedImage",
                "shareText",
                "notifyGenerationComplete",
                "requestSafStorage",
                "downloadModelToSaf"
            )))
        }.toString()
    }

    private fun handleBridgeGenerationNotification(title: String, summary: String): String {
        val config = _uiState.value.config
        if (!config.enableGenerationNotifications) {
            return JSONObject().apply {
                put("ok", false)
                put("reason", "Generation notifications are disabled in Settings.")
            }.toString()
        }
        if (!notificationHelper.hasNotificationPermission()) {
            _uiState.update { it.copy(pendingNativeRequest = NativeBridgeRequest.RequestNotificationPermission) }
            return JSONObject().apply {
                put("ok", false)
                put("permissionRequested", true)
                put("reason", "Requested Android notification permission.")
            }.toString()
        }
        val sent = notificationHelper.notifyGenerationComplete(title, summary)
        appendLog(LogLevel.SUCCESS, "JS Bridge: Notification", "$title — $summary")
        return JSONObject().apply {
            put("ok", sent)
            put("channel", AppNotificationHelper.CHANNEL_GENERATION)
        }.toString()
    }

    private fun startModelDownloadToSaf(downloadUrl: String, fileName: String, callbackId: String): String {
        val safUri = _uiState.value.config.safTreeUri
        if (safUri.isNullOrBlank()) {
            _uiState.update { it.copy(pendingNativeRequest = NativeBridgeRequest.RequestSafFolder(callbackId)) }
            return JSONObject().apply {
                put("ok", false)
                put("needsSafSelection", true)
                put("message", "Select an Android SAF folder first to store downloaded models.")
            }.toString()
        }

        viewModelScope.launch {
            appendLog(LogLevel.INFO, "Downloading model to SAF", "$fileName <- $downloadUrl")
            val result = safStorageManager.downloadModelToSaf(safUri, downloadUrl, fileName)
            val payload = result.fold(
                onSuccess = { (savedName, bytes) ->
                    appendLog(LogLevel.SUCCESS, "Model saved to SAF", "$savedName (${bytes / 1024} KB)")
                    if (_uiState.value.config.enableGenerationNotifications) {
                        notificationHelper.notifyGenerationComplete(
                            title = "Model Download Complete",
                            body = "Saved $savedName (${bytes / 1024} KB) to SAF models/ folder."
                        )
                    }
                    refreshDeviceEnvironment()
                    JSONObject().apply {
                        put("ok", true)
                        put("fileName", savedName)
                        put("bytes", bytes)
                    }.toString()
                },
                onFailure = { err ->
                    appendLog(LogLevel.ERROR, "Model download failed", err.message ?: "I/O error")
                    JSONObject().apply {
                        put("ok", false)
                        put("error", err.message ?: "Download failed")
                    }.toString()
                }
            )
            _uiState.update {
                it.copy(pendingBridgeEvent = BridgeDispatchEvent(callbackId = callbackId, jsonPayload = payload))
            }
        }

        return JSONObject().apply {
            put("ok", true)
            put("started", true)
            put("fileName", fileName)
        }.toString()
    }

    private fun handleWebUiAction(action: String): String {
        val config = _uiState.value.config
        val scripts = _uiState.value.scripts
        return when (action) {
            "deploy" -> {
                val script = scripts.firstOrNull { it.id == "02_deploy_ai_gateway" }
                if (script != null) {
                    TermuxBridge.runBashInTermux(appContext, script.termuxRunCommand, script.fileName).second
                } else {
                    "Deploy script unavailable."
                }
            }
            "restart" -> {
                val cmd = if (config.engineMode == RootlessEngineMode.QEMU_ALPINE_DOCKER) {
                    "tdocker restart \"${config.containerName}\""
                } else {
                    "bash \"${config.termuxScriptsHostPath}/02_deploy_ai_gateway.sh\""
                }
                TermuxBridge.runBashInTermux(appContext, cmd, "Restart Container").second
            }
            "boot" -> {
                val script = scripts.firstOrNull { it.id == "03_setup_termux_boot" }
                if (script != null) {
                    TermuxBridge.runBashInTermux(appContext, script.termuxRunCommand, script.fileName).second
                } else {
                    "Boot script unavailable."
                }
            }
            "cleanup" -> {
                val script = scripts.firstOrNull { it.id == "99_uninstall_cleanup" }
                if (script != null) {
                    TermuxBridge.runBashInTermux(appContext, script.termuxRunCommand, script.fileName).second
                } else {
                    "Cleanup script unavailable."
                }
            }
            else -> "Unknown action '$action'."
        }
    }

    private fun showSnackbar(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    private fun appendLog(level: LogLevel, title: String, detail: String) {
        val entry = ActivityLogEntry(level = level, title = title, detail = detail)
        _uiState.update { current ->
            current.copy(activityLogs = (listOf(entry) + current.activityLogs).take(30))
        }
    }

    override fun onCleared() {
        super.onCleared()
        healthPollJob?.cancel()
        localWebUiServer.stop()
    }
}
