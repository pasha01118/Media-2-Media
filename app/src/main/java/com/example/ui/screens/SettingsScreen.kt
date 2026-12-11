package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.AppThemeMode
import com.example.model.ServerUrlValidator
import com.example.ui.components.DockCard
import com.example.ui.components.MetricTile
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.viewmodel.TermuxDockUiState

private val ServerUrlPresets = listOf(
    "Localhost :3000" to "http://localhost:3000",
    "Loopback :4000" to "http://127.0.0.1:4000",
    "Emulator :3000" to "http://10.0.2.2:3000",
    "Remote HTTPS" to "https://ai.example.com"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: TermuxDockUiState,
    onSaveServerUrl: (String) -> Unit,
    onProbeServerConnection: () -> Unit,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onToggleGenerationNotifications: (Boolean) -> Unit,
    onToggleHealthNotifications: (Boolean) -> Unit,
    onToggleTermuxApiNotifications: (Boolean) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onSendTestNotification: () -> Unit,
    onToggleOfflinePwaCache: (Boolean) -> Unit,
    onRefreshCacheStats: () -> Unit,
    onClearWebViewCache: () -> Unit,
    onClearOfflineStorageAndCookies: () -> Unit,
    onPickSafFolder: () -> Unit,
    onNavigateToCleanup: () -> Unit
) {
    var serverUrlDraft by remember(state.config.gatewayServerUrl) {
        mutableStateOf(state.config.gatewayServerUrl)
    }
    val urlValidation = remember(serverUrlDraft) { ServerUrlValidator.validate(serverUrlDraft) }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Column {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Gateway URL, appearance, notifications, offline PWA cache & storage.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 1. Server URL (Local / Remote)
            item {
                val badgeColor = when {
                    !urlValidation.isValid -> MaterialTheme.colorScheme.error
                    urlValidation.isLocalLoopback -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.primary
                }
                DockCard(borderColor = badgeColor.copy(alpha = 0.45f)) {
                    SectionHeader(
                        title = "AI Gateway Server URL",
                        subtitle = "Localhost cleartext HTTP (Android 9+) or remote HTTPS",
                        icon = Icons.Rounded.CloudQueue,
                        trailing = {
                            StatusPill(
                                label = urlValidation.statusLabel,
                                color = badgeColor
                            )
                        }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ServerUrlPresets.forEach { (label, presetUrl) ->
                            FilterChip(
                                selected = serverUrlDraft.trimEnd('/') == presetUrl,
                                onClick = { serverUrlDraft = presetUrl },
                                label = { Text(label) },
                                modifier = Modifier.testTag("url_preset_${label.lowercase().replace(" ", "_")}")
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = serverUrlDraft,
                        onValueChange = { serverUrlDraft = it },
                        label = { Text("Server URL (Local or Remote)") },
                        placeholder = { Text("http://localhost:3000") },
                        singleLine = true,
                        isError = !urlValidation.isValid,
                        supportingText = { Text(urlValidation.message) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_server_url_input")
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onSaveServerUrl(urlValidation.normalizedUrl) },
                            enabled = urlValidation.isValid,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_save_url_button")
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save Server URL")
                        }
                        FilledTonalButton(
                            onClick = onProbeServerConnection,
                            modifier = Modifier.testTag("settings_test_url_button")
                        ) {
                            Text("Test")
                        }
                    }
                }
            }

            // 2. Theme (Light / Dark / System)
            item {
                DockCard {
                    SectionHeader(
                        title = "Appearance & Theme",
                        subtitle = "Material 3 color scheme (API 24+)",
                        icon = Icons.Rounded.Palette
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_theme_selector")
                    ) {
                        AppThemeMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = state.config.themeMode == mode,
                                onClick = { onSelectThemeMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = AppThemeMode.entries.size
                                ),
                                modifier = Modifier.testTag("theme_mode_${mode.name.lowercase()}")
                            ) {
                                Text(mode.label)
                            }
                        }
                    }
                }
            }

            // 3. Notification Preferences & Permission Management
            item {
                DockCard {
                    SectionHeader(
                        title = "Notification Preferences",
                        subtitle = "Android notification channels & Termux:API",
                        icon = Icons.Rounded.NotificationsActive,
                        trailing = {
                            StatusPill(
                                label = if (state.hasNotificationPermission) "ALLOWED" else "PERMISSION NEEDED",
                                color = if (state.hasNotificationPermission) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary
                            )
                        }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    SettingsToggleRow(
                        title = "Generation Complete Channel",
                        subtitle = "High-priority alerts when AI outputs or model downloads finish",
                        checked = state.config.enableGenerationNotifications,
                        onCheckedChange = onToggleGenerationNotifications,
                        testTag = "settings_toggle_gen_notif"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsToggleRow(
                        title = "Gateway Health Alerts",
                        subtitle = "Notify when local container changes healthy/unreachable status",
                        checked = state.config.enableAndroidNotifications,
                        onCheckedChange = onToggleHealthNotifications,
                        testTag = "settings_toggle_health_notif"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsToggleRow(
                        title = "Termux:API Shell Notifications",
                        subtitle = "Include termux-notification hooks in exported Termux scripts",
                        checked = state.config.enableTermuxApiNotifications,
                        onCheckedChange = onToggleTermuxApiNotifications,
                        testTag = "settings_toggle_termux_notif"
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!state.hasNotificationPermission) {
                            Button(
                                onClick = onRequestNotificationPermission,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_request_notif_perm_button")
                            ) {
                                Text("Grant Permission")
                            }
                        } else {
                            FilledTonalButton(
                                onClick = onSendTestNotification,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_test_notif_button")
                            ) {
                                Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Test Alert")
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenNotificationSettings,
                            modifier = Modifier.testTag("settings_open_system_notif_button")
                        ) {
                            Text("System Channels")
                        }
                    }
                }
            }

            // 4. Cache & Offline PWA Management
            item {
                val stats = state.cacheStats
                DockCard {
                    SectionHeader(
                        title = "Offline Mode & Cache Management",
                        subtitle = "Cached PWA assets, WebView HTTP cache & shared images",
                        icon = Icons.Rounded.Cached,
                        trailing = {
                            IconButton(
                                onClick = onRefreshCacheStats,
                                modifier = Modifier.testTag("settings_refresh_cache_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Recalculate cache size")
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    SettingsToggleRow(
                        title = "Enable Offline Cached PWA Mode",
                        subtitle = "Serves cached PWA assets & fallback bridge shell when offline",
                        checked = state.config.enableOfflinePwaCache,
                        onCheckedChange = onToggleOfflinePwaCache,
                        testTag = "settings_toggle_offline_pwa"
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricTile(
                            label = "WebView / PWA",
                            value = stats.formatSize(stats.webViewCacheBytes),
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Shared Images",
                            value = stats.formatSize(stats.sharedImagesBytes),
                            accentColor = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Total Cache",
                            value = stats.formatSize(stats.totalCacheBytes),
                            accentColor = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onClearWebViewCache,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_clear_cache_button")
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Clear Cache")
                        }
                        OutlinedButton(
                            onClick = onClearOfflineStorageAndCookies,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_clear_storage_button")
                        ) {
                            Text("Clear Cookies & Data")
                        }
                    }
                }
            }

            // 5. Storage (SAF) & Uninstall/Cleanup
            item {
                DockCard {
                    SectionHeader(
                        title = "SAF Model Storage & Cleanup",
                        subtitle = "Zero-permission Storage Access Framework + Release ProGuard",
                        icon = Icons.Rounded.Security
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onPickSafFolder,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_pick_saf_button")
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("SAF Folder")
                        }
                        OutlinedButton(
                            onClick = onNavigateToCleanup,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_open_cleanup_button")
                        ) {
                            Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Uninstall / Cleanup")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
