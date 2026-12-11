package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.TermuxBridge
import com.example.model.HealthStatus
import com.example.model.LogLevel
import com.example.ui.components.DockCard
import com.example.ui.components.MetricTile
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCommandBar
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.TermuxDockUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    state: TermuxDockUiState,
    onProbeHealth: () -> Unit,
    onToggleAutoPoll: (Boolean) -> Unit,
    onPickSafFolder: () -> Unit,
    onExportSaf: () -> Unit,
    onRunMasterInstaller: () -> Unit,
    onOpenTermux: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyCommand: (String, String) -> Unit,
    onRefreshEnvironment: () -> Unit,
    onToggleDarkTheme: () -> Unit,
    onNavigateToWebUi: () -> Unit,
    onNavigateToScripts: () -> Unit
) {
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
            // Top bar header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "TermuxDock",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Rootless Docker • ARM64 AI Gateway Control",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = onRefreshEnvironment,
                            modifier = Modifier.testTag("refresh_env_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.cd_refresh_status)
                            )
                        }
                        IconButton(
                            onClick = onToggleDarkTheme,
                            modifier = Modifier.testTag("toggle_theme_button")
                        ) {
                            Icon(
                                imageVector = if (state.config.darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = "Toggle color theme"
                            )
                        }
                    }
                }
            }

            // Hero Banner Card with generated architectural graphic
            item {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = Color(0xFF0B0F14),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Image(
                            painter = painterResource(id = R.drawable.img_gateway_hero_1796998473827),
                            contentDescription = stringResource(R.string.cd_hero_illustration),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .matchParentSize()
                                .clip(MaterialTheme.shapes.extraLarge)
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(
                                    Brush.horizontalGradient(
                                        0.0f to Color(0xF00B0F14),
                                        0.62f to Color(0xCC0B0F14),
                                        1.0f to Color(0x550B0F14)
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StatusPill(
                                    label = stringResource(R.string.hero_badge),
                                    color = Color(0xFF22D3EE)
                                )
                                StatusPill(
                                    label = state.config.engineMode.badge,
                                    color = Color(0xFF34D399),
                                    showDot = false
                                )
                            }
                            Text(
                                text = state.config.containerName,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = Color(0xFFF8FAFC)
                                )
                            )
                            Text(
                                text = state.config.imageName,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = Color(0xFFA5F3FC)
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.hero_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFFCBD5E1)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onRunMasterInstaller,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("hero_run_setup_button"),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF22D3EE),
                                        contentColor = Color(0xFF00363F)
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.RocketLaunch,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Deploy in Termux", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onNavigateToWebUi,
                                    modifier = Modifier.testTag("hero_open_webui_button"),
                                    border = androidx.compose.foundation.BorderStroke(
                                        1.dp,
                                        Color(0xFF34D399).copy(alpha = 0.7f)
                                    ),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = Color(0xFF34D399)
                                    )
                                ) {
                                    Text("Web UI")
                                }
                            }
                        }
                    }
                }
            }

            // Live Health Check & Auto-Restart Card
            item {
                val healthColor = when (state.health.status) {
                    HealthStatus.HEALTHY -> MaterialTheme.colorScheme.secondary
                    HealthStatus.CHECKING -> MaterialTheme.colorScheme.primary
                    HealthStatus.UNHEALTHY -> MaterialTheme.colorScheme.tertiary
                    HealthStatus.UNREACHABLE -> MaterialTheme.colorScheme.error
                    HealthStatus.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                DockCard(borderColor = healthColor.copy(alpha = 0.45f)) {
                    SectionHeader(
                        title = "Gateway Health & Auto-Restart",
                        subtitle = "Endpoint: ${state.config.gatewayHealthUrl}",
                        icon = Icons.Rounded.HealthAndSafety,
                        trailing = {
                            StatusPill(
                                label = state.health.status.name,
                                color = healthColor
                            )
                        }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = state.health.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!state.health.responseSnippet.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = state.health.responseSnippet,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricTile(
                            label = "Latency",
                            value = state.health.latencyMs?.let { "${it} ms" } ?: "—",
                            accentColor = healthColor,
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Auto-Restart",
                            value = "${state.health.consecutiveFailures}/${state.config.maxFailedProbesBeforeRestart} fails",
                            accentColor = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Interval",
                            value = "${state.config.healthIntervalSec}s",
                            accentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onProbeHealth,
                            enabled = state.health.status != HealthStatus.CHECKING,
                            modifier = Modifier.testTag("probe_health_button")
                        ) {
                            if (state.health.status == HealthStatus.CHECKING) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_run_health_check))
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Auto-poll",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = state.config.autoPollHealthInApp,
                                onCheckedChange = onToggleAutoPoll,
                                modifier = Modifier.testTag("auto_poll_health_switch")
                            )
                        }
                    }
                }
            }

            // Hardware & Termux Ecosystem Readiness Card
            item {
                val env = state.environment
                DockCard {
                    SectionHeader(
                        title = "Device & Termux Readiness",
                        subtitle = env.deviceModel.ifBlank { "Android Host" },
                        icon = Icons.Rounded.Memory,
                        trailing = {
                            StatusPill(
                                label = if (env.isArm64Compatible) "ARM64 READY" else env.primaryAbi.uppercase(),
                                color = if (env.isArm64Compatible) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary
                            )
                        }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricTile(
                            label = "Android OS",
                            value = "${env.androidRelease} (API ${env.apiLevel})",
                            accentColor = if (env.isAndroid7Plus) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "RAM Avail",
                            value = "${env.availableRamMb}/${env.totalRamMb} MB",
                            accentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricTile(
                            label = "CPU Cores",
                            value = "${env.cpuCores} cores (${env.primaryAbi})",
                            accentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Privilege",
                            value = "No Root Required",
                            accentColor = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(12.dp))

                    EcosystemRow(
                        title = "Termux Terminal",
                        subtitle = "Core Linux userspace environment",
                        installed = env.termuxInstalled,
                        actionLabel = if (env.termuxInstalled) "Open" else "F-Droid",
                        onAction = {
                            if (env.termuxInstalled) onOpenTermux() else onOpenUrl(TermuxBridge.URL_FDROID_TERMUX)
                        },
                        testTag = "termux_status_action"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    EcosystemRow(
                        title = "Termux:Boot",
                        subtitle = "Auto-starts AI Gateway on device reboot",
                        installed = env.termuxBootInstalled,
                        actionLabel = if (env.termuxBootInstalled) "Ready" else "Get Add-on",
                        onAction = { onOpenUrl(TermuxBridge.URL_FDROID_TERMUX_BOOT) },
                        testTag = "termux_boot_action"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    EcosystemRow(
                        title = "Termux:API",
                        subtitle = "Native notifications & wake-lock hooks",
                        installed = env.termuxApiInstalled,
                        actionLabel = if (env.termuxApiInstalled) "Ready" else "Get Add-on",
                        onAction = { onOpenUrl(TermuxBridge.URL_FDROID_TERMUX_API) },
                        testTag = "termux_api_action"
                    )
                }
            }

            // SAF Persistent Volumes Card
            item {
                DockCard {
                    SectionHeader(
                        title = "Persistent Volumes (Android SAF)",
                        subtitle = state.safSummary.folderDisplayName,
                        icon = Icons.Rounded.Storage,
                        trailing = {
                            StatusPill(
                                label = if (state.safSummary.isConnected) "GRANTED" else "PICK FOLDER",
                                color = if (state.safSummary.isConnected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary
                            )
                        }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Uses Android Storage Access Framework (no broad storage permissions). Maps models/ and outputs/ into Termux shared storage.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricTile(
                            label = "models/",
                            value = "${state.safSummary.modelsFileCount} files",
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "outputs/",
                            value = "${state.safSummary.outputsFileCount} files",
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "scripts/",
                            value = "${state.safSummary.scriptsFileCount} files",
                            accentColor = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onPickSafFolder,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dashboard_pick_saf_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Select SAF Folder", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            onClick = onExportSaf,
                            enabled = state.safSummary.isConnected && !state.isExportingSaf,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dashboard_export_saf_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                if (state.isExportingSaf) "Exporting..." else "Export Scripts",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    val quickRunCmd = "termux-setup-storage && bash \"${state.config.termuxScriptsHostPath}/install_all.sh\""
                    TerminalCommandBar(
                        command = quickRunCmd,
                        onCopy = { onCopyCommand("Master Install", quickRunCmd) },
                        testTag = "copy_quick_install_cmd"
                    )
                }
            }

            // Recent Activity Log Card
            item {
                DockCard {
                    SectionHeader(
                        title = "Activity Console",
                        subtitle = "Live telemetry & script export events",
                        icon = Icons.Rounded.Terminal,
                        trailing = {
                            OutlinedButton(
                                onClick = onNavigateToScripts,
                                modifier = Modifier.testTag("view_all_scripts_button")
                            ) {
                                Text("Scripts (${state.scripts.size})")
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    if (state.activityLogs.isEmpty()) {
                        Text(
                            text = "No activity recorded yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        val formatter = SimpleDateFormat("HH:mm:ss", Locale.US)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.activityLogs.take(6).forEach { entry ->
                                val color = when (entry.level) {
                                    LogLevel.SUCCESS -> MaterialTheme.colorScheme.secondary
                                    LogLevel.WARNING -> MaterialTheme.colorScheme.tertiary
                                    LogLevel.ERROR -> MaterialTheme.colorScheme.error
                                    LogLevel.INFO -> MaterialTheme.colorScheme.primary
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Schedule,
                                        contentDescription = null,
                                        tint = color,
                                        modifier = Modifier
                                            .padding(top = 2.dp)
                                            .size(14.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = entry.title,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = formatter.format(Date(entry.timestampMillis)),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = entry.detail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EcosystemRow(
    title: String,
    subtitle: String,
    installed: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (installed) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                contentDescription = if (installed) "$title installed" else "$title not detected",
                tint = if (installed) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(20.dp)
            )
            Column {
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
        }
        Spacer(modifier = Modifier.width(8.dp))
        OutlinedButton(
            onClick = onAction,
            modifier = Modifier.testTag(testTag),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(text = actionLabel, style = MaterialTheme.typography.labelLarge)
        }
    }
}
