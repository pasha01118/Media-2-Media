package com.example.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import com.example.ui.screens.CleanupScreen
import com.example.ui.screens.ConfigureScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.ScriptsScreen
import com.example.ui.screens.WebUiScreen
import com.example.ui.theme.TermuxDockTheme
import com.example.viewmodel.TermuxDockViewModel

object Routes {
    const val DASHBOARD = "dashboard"
    const val CONFIGURE = "configure"
    const val SCRIPTS = "scripts"
    const val WEB_UI = "web_ui"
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
        route = Routes.WEB_UI,
        labelRes = R.string.nav_webui,
        selectedIcon = Icons.Rounded.Language,
        unselectedIcon = Icons.Outlined.Language,
        testTag = "nav_webui"
    ),
    NavDestination(
        route = Routes.CLEANUP,
        labelRes = R.string.nav_cleanup,
        selectedIcon = Icons.Rounded.CleaningServices,
        unselectedIcon = Icons.Outlined.CleaningServices,
        testTag = "nav_cleanup"
    )
)

@Composable
fun TermuxDockApp(viewModel: TermuxDockViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    // Android Storage Access Framework (SAF) zero-permission folder picker
    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        viewModel.onSafFolderSelected(uri)
    }

    // Android 13+ (API 33+) runtime notification permission launcher for optional in-app health alerts
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.updateConfig { it.copy(enableAndroidNotifications = granted) }
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeSnackbar()
    }

    TermuxDockTheme(darkTheme = state.config.darkTheme) {
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route ?: Routes.DASHBOARD

        val navigateTo: (String) -> Unit = { route ->
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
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
                                val selected = currentRoute == dest.route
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
                                val selected = currentRoute == dest.route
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
                        startDestination = Routes.DASHBOARD,
                        modifier = Modifier.weight(1f)
                    ) {
                        composable(Routes.DASHBOARD) {
                            DashboardScreen(
                                state = state,
                                onProbeHealth = { viewModel.probeGatewayHealth() },
                                onToggleAutoPoll = { enabled ->
                                    viewModel.updateConfig { it.copy(autoPollHealthInApp = enabled) }
                                },
                                onPickSafFolder = { safLauncher.launch(null) },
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
                                onToggleDarkTheme = {
                                    viewModel.updateConfig { it.copy(darkTheme = !it.darkTheme) }
                                },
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
                                onPickSafFolder = { safLauncher.launch(null) },
                                onExportSaf = { viewModel.exportAllScriptsToSaf() },
                                onToggleAndroidNotifications = { enable ->
                                    if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        viewModel.updateConfig { it.copy(enableAndroidNotifications = enable) }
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

                        composable(Routes.WEB_UI) {
                            WebUiScreen(
                                state = state,
                                onStartServer = { viewModel.startWebUiServer() },
                                onStopServer = { viewModel.stopWebUiServer() },
                                onReloadWebView = { viewModel.triggerWebUiReload() },
                                onOpenInBrowser = { url -> viewModel.openExternalUrl(url) },
                                onCopyUrl = { label, url -> viewModel.copyCommand(label, url) },
                                onLaunchTermuxPythonWebUi = {
                                    val pyScript = state.scripts.firstOrNull { it.id == "05_web_ui_server" }
                                    if (pyScript != null) {
                                        viewModel.launchScriptInTermux(pyScript)
                                    }
                                }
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
                                onResetAppDataAndSaf = { viewModel.resetAppPreferencesAndSaf() }
                            )
                        }
                    }
                }
            }
        }
    }
}
