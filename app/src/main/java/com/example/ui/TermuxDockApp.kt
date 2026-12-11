package com.example.ui

import android.Manifest
import android.net.Uri
import android.os.Build
import android.webkit.ValueCallback
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.model.AppThemeMode
import com.example.ui.screens.CleanupScreen
import com.example.ui.screens.ConfigureScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.ScriptsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.WebUiScreen
import com.example.ui.theme.TermuxDockTheme
import com.example.viewmodel.NativeBridgeRequest
import com.example.viewmodel.TermuxDockViewModel

object Routes {
    const val WEB_UI = "web_ui"
    const val DASHBOARD = "dashboard"
    const val CONFIGURE = "configure"
    const val SCRIPTS = "scripts"
    const val SETTINGS = "settings"
    const val CLEANUP = "cleanup"
}

private data class NavDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TopDestinations = listOf(
    NavDestination(
        route = Routes.WEB_UI,
        labelRes = R.string.nav_webui,
        selectedIcon = Icons.Rounded.Language,
        unselectedIcon = Icons.Outlined.Language,
        testTag = "nav_webui"
    ),
    NavDestination(
        route = Routes.DASHBOARD,
        labelRes = R.string.nav_dashboard,
        selectedIcon = Icons.Rounded.Dashboard,
        unselectedIcon = Icons.Outlined.Dashboard,
        testTag = "nav_dashboard"
    ),
    NavDestination(
        route = Routes.CONFIGURE,
        labelRes = R.string.nav_configure,
        selectedIcon = Icons.Rounded.Tune,
        unselectedIcon = Icons.Outlined.Tune,
        testTag = "nav_configure"
    ),
    NavDestination(
        route = Routes.SCRIPTS,
        labelRes = R.string.nav_scripts,
        selectedIcon = Icons.Rounded.Code,
        unselectedIcon = Icons.Outlined.Code,
        testTag = "nav_scripts"
    ),
    NavDestination(
        route = Routes.SETTINGS,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_settings"
    )
)

@Composable
fun TermuxDockApp(viewModel: TermuxDockViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    // Pending callback IDs for async native ActivityResult launchers invoked by AndroidBridge
    var pendingImageCbId by remember { mutableStateOf<String?>(null) }
    var pendingModelCbId by remember { mutableStateOf<String?>(null) }
    var pendingSafCbId by remember { mutableStateOf<String?>(null) }
    var pendingWebFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var showNotifDeniedDialog by remember { mutableStateOf(false) }

    // 1. Zero-permission Android Photo Picker (images)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val cbId = pendingImageCbId
        pendingImageCbId = null
        if (cbId != null) {
            viewModel.onBridgeFileSelected(cbId, uri, includePreview = true)
        }
    }

    // 2. Android SAF Document Picker (models & WebView <input type="file">)
    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val webCb = pendingWebFileCallback
        if (webCb != null) {
            pendingWebFileCallback = null
            webCb.onReceiveValue(if (uri != null) arrayOf(uri) else null)
        }
        val modelCb = pendingModelCbId
        if (modelCb != null) {
            pendingModelCbId = null
            viewModel.onBridgeFileSelected(modelCb, uri, includePreview = false)
        }
    }

    // 3. Android SAF Folder Picker (persistent volumes & model downloads)
    val safTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val cbId = pendingSafCbId
        pendingSafCbId = null
        viewModel.onSafFolderSelected(uri, bridgeCallbackId = cbId)
    }

    // 4. Graceful Android 13+ (API 33+) runtime notification permission launcher
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshNotificationPermissionState()
        if (!granted) {
            showNotifDeniedDialog = true
        }
    }

    // Handle native requests triggered from WebView JavaScript bridge
    LaunchedEffect(state.pendingNativeRequest) {
        when (val req = state.pendingNativeRequest) {
            is NativeBridgeRequest.PickImage -> {
                pendingImageCbId = req.callbackId
                viewModel.consumePendingNativeRequest()
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
            is NativeBridgeRequest.PickModelFile -> {
                pendingModelCbId = req.callbackId
                viewModel.consumePendingNativeRequest()
                documentPickerLauncher.launch(arrayOf("*/*"))
            }
            is NativeBridgeRequest.RequestSafFolder -> {
                pendingSafCbId = req.callbackId
                viewModel.consumePendingNativeRequest()
                safTreeLauncher.launch(null)
            }
            is NativeBridgeRequest.RequestNotificationPermission -> {
                viewModel.consumePendingNativeRequest()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            null -> Unit
        }
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeSnackbar()
    }

    val resolvedDarkTheme = when (state.config.themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }

    TermuxDockTheme(darkTheme = resolvedDarkTheme) {
        if (showNotifDeniedDialog) {
            AlertDialog(
                onDismissRequest = { showNotifDeniedDialog = false },
                icon = { Icon(Icons.Rounded.NotificationsActive, contentDescription = null) },
                title = { Text("Notifications Disabled") },
                text = {
                    Text("Notifications are optional, but enabling them lets TermuxDock alert you when AI image/text generation or model downloads finish. You can enable them anytime in Android Settings.")
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showNotifDeniedDialog = false
                            viewModel.openSystemNotificationSettings()
                        }
                    ) {
                        Text("Open Settings")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showNotifDeniedDialog = false }) {
                        Text("Not Now")
                    }
                }
            )
        }

        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route ?: Routes.WEB_UI

        val navigateTo: (String) -> Unit = { route ->
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }

        val requestNotificationPermSafely: () -> Unit = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.refreshNotificationPermissionState()
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    if (!useNavigationRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            TopDestinations.forEach { dest ->
                                val selected = currentRoute == dest.route ||
                                    (dest.route == Routes.SETTINGS && currentRoute == Routes.CLEANUP)
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(dest.labelRes), maxLines = 1) },
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavigationRail) {
                        NavigationRail(
                            modifier = Modifier.fillMaxHeight(),
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            TopDestinations.forEach { dest ->
                                val selected = currentRoute == dest.route ||
                                    (dest.route == Routes.SETTINGS && currentRoute == Routes.CLEANUP)
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(dest.labelRes), maxLines = 1) },
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = Routes.WEB_UI,
                        modifier = Modifier.weight(1f)
                    ) {
                        composable(Routes.WEB_UI) {
                            WebUiScreen(
                                state = state,
                                jsBridge = viewModel.gatewayJsBridge,
                                pendingBridgeEvent = state.pendingBridgeEvent,
                                onConsumeBridgeEvent = { viewModel.consumePendingBridgeEvent() },
                                onWebFileChooser = { callback, acceptTypes ->
                                    pendingWebFileCallback?.onReceiveValue(null)
                                    pendingWebFileCallback = callback
                                    documentPickerLauncher.launch(
                                        if (acceptTypes.isEmpty()) arrayOf("*/*") else acceptTypes
                                    )
                                },
                                onStartServer = { viewModel.startWebUiServer() },
                                onStopServer = { viewModel.stopWebUiServer() },
                                onReloadWebView = { viewModel.triggerWebUiReload() },
                                onOpenInBrowser = { url -> viewModel.openExternalUrl(url) },
                                onOpenSettings = { navigateTo(Routes.SETTINGS) },
                                onLaunchTermuxPythonWebUi = {
                                    val pyScript = state.scripts.firstOrNull { it.id == "05_web_ui_server" }
                                    if (pyScript != null) {
                                        viewModel.launchScriptInTermux(pyScript)
                                    }
                                }
                            )
                        }

                        composable(Routes.DASHBOARD) {
                            DashboardScreen(
                                state = state,
                                onProbeHealth = { viewModel.probeGatewayHealth() },
                                onToggleAutoPoll = { enabled ->
                                    viewModel.updateConfig { it.copy(autoPollHealthInApp = enabled) }
                                },
                                onPickSafFolder = { safTreeLauncher.launch(null) },
                                onExportSaf = { viewModel.exportAllScriptsToSaf() },
                                onRunMasterInstaller = {
                                    val master = state.scripts.firstOrNull { it.id == "install_all" }
                                    if (master != null) {
                                        viewModel.launchScriptInTermux(master)
                                    }
                                },
                                onOpenTermux = { viewModel.openTermuxApp() },
                                onOpenUrl = { url -> viewModel.openExternalUrl(url) },
                                onCopyCommand = { label, cmd -> viewModel.copyCommand(label, cmd) },
                                onRefreshEnvironment = { viewModel.refreshDeviceEnvironment() },
                                onToggleDarkTheme = { viewModel.cycleThemeMode() },
                                onNavigateToWebUi = { navigateTo(Routes.WEB_UI) },
                                onNavigateToScripts = { navigateTo(Routes.SCRIPTS) }
                            )
                        }

                        composable(Routes.CONFIGURE) {
                            ConfigureScreen(
                                state = state,
                                onSelectEngineMode = { viewModel.setEngineMode(it) },
                                onSelectPreset = { viewModel.applyPreset(it) },
                                onUpdateConfig = { viewModel.updateConfig(it) },
                                onPickSafFolder = { safTreeLauncher.launch(null) },
                                onExportSaf = { viewModel.exportAllScriptsToSaf() },
                                onToggleAndroidNotifications = { enable ->
                                    viewModel.updateConfig { it.copy(enableAndroidNotifications = enable) }
                                    if (enable && !state.hasNotificationPermission) {
                                        requestNotificationPermSafely()
                                    }
                                }
                            )
                        }

                        composable(Routes.SCRIPTS) {
                            ScriptsScreen(
                                state = state,
                                onSelectCategory = { viewModel.selectScriptCategory(it) },
                                onSelectScript = { viewModel.selectScript(it) },
                                onCopyScript = { viewModel.copyScript(it) },
                                onShareScript = { viewModel.shareScript(it) },
                                onExportAllToSaf = { viewModel.exportAllScriptsToSaf() },
                                onRunInTermux = { viewModel.launchScriptInTermux(it) },
                                onCopyCommand = { label, cmd -> viewModel.copyCommand(label, cmd) }
                            )
                        }

                        composable(Routes.SETTINGS) {
                            SettingsScreen(
                                state = state,
                                onSaveServerUrl = { viewModel.saveGatewayServerUrl(it) },
                                onProbeServerConnection = { viewModel.probeGatewayHealth() },
                                onSelectThemeMode = { viewModel.setThemeMode(it) },
                                onToggleGenerationNotifications = { enable ->
                                    viewModel.updateConfig { it.copy(enableGenerationNotifications = enable) }
                                    if (enable && !state.hasNotificationPermission) {
                                        requestNotificationPermSafely()
                                    }
                                },
                                onToggleHealthNotifications = { enable ->
                                    viewModel.updateConfig { it.copy(enableAndroidNotifications = enable) }
                                    if (enable && !state.hasNotificationPermission) {
                                        requestNotificationPermSafely()
                                    }
                                },
                                onToggleTermuxApiNotifications = { enable ->
                                    viewModel.updateConfig { it.copy(enableTermuxApiNotifications = enable) }
                                },
                                onRequestNotificationPermission = requestNotificationPermSafely,
                                onOpenNotificationSettings = { viewModel.openSystemNotificationSettings() },
                                onSendTestNotification = { viewModel.sendTestGenerationNotification() },
                                onToggleOfflinePwaCache = { enable ->
                                    viewModel.updateConfig { it.copy(enableOfflinePwaCache = enable) }
                                },
                                onRefreshCacheStats = { viewModel.refreshCacheStats() },
                                onClearWebViewCache = { viewModel.clearWebViewCache() },
                                onClearOfflineStorageAndCookies = { viewModel.clearOfflineStorageAndCookies() },
                                onPickSafFolder = { safTreeLauncher.launch(null) },
                                onNavigateToCleanup = { navController.navigate(Routes.CLEANUP) }
                            )
                        }

                        composable(Routes.CLEANUP) {
                            CleanupScreen(
                                state = state,
                                onUpdateCleanupOptions = { viewModel.updateCleanupOptions(it) },
                                onRunCleanupInTermux = { viewModel.launchScriptInTermux(it) },
                                onCopyScript = { viewModel.copyScript(it) },
                                onExportAllToSaf = { viewModel.exportAllScriptsToSaf() },
                                onCopyCommand = { label, cmd -> viewModel.copyCommand(label, cmd) },
                                onResetAppDataAndSaf = { viewModel.resetAppPreferencesAndSaf() },
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
