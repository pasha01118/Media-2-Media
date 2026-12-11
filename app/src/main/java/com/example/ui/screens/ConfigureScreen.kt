package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.model.GatewayConfig
import com.example.model.GatewayPreset
import com.example.model.GatewayPresets
import com.example.model.RootlessEngineMode
import com.example.ui.components.DockCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.TermuxDockUiState

@Composable
fun ConfigureScreen(
    state: TermuxDockUiState,
    onSelectEngineMode: (RootlessEngineMode) -> Unit,
    onSelectPreset: (GatewayPreset) -> Unit,
    onUpdateConfig: ((GatewayConfig) -> GatewayConfig) -> Unit,
    onPickSafFolder: () -> Unit,
    onExportSaf: () -> Unit,
    onToggleAndroidNotifications: (Boolean) -> Unit
) {
    val config = state.config

    var imageText by remember(config.imageName) { mutableStateOf(config.imageName) }
    var containerText by remember(config.containerName) { mutableStateOf(config.containerName) }
    var portText by remember(config.gatewayPort) { mutableStateOf(config.gatewayPort.toString()) }
    var webUiPortText by remember(config.webUiPort) { mutableStateOf(config.webUiPort.toString()) }
    var healthPathText by remember(config.healthEndpointPath) { mutableStateOf(config.healthEndpointPath) }
    var intervalText by remember(config.healthIntervalSec) { mutableStateOf(config.healthIntervalSec.toString()) }
    var ramText by remember(config.memoryLimitMb) { mutableStateOf(config.memoryLimitMb.toString()) }
    var cpuText by remember(config.cpuCoresLimit) { mutableStateOf(config.cpuCoresLimit.toString()) }
    var storageSubfolderText by remember(config.termuxStorageSubfolder) { mutableStateOf(config.termuxStorageSubfolder) }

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
                        text = "Container & Storage Setup",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Changes live-update every generated Bash, Python & Compose script.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 1. Rootless Docker Engine Mode
            item {
                DockCard {
                    SectionHeader(
                        title = "Rootless Container Runtime",
                        subtitle = "Android 7+ (API 24+) — Zero root required",
                        icon = Icons.Rounded.Dns
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        RootlessEngineMode.entries.forEach { mode ->
                            val selected = config.engineMode == mode
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectEngineMode(mode) }
                                    .testTag("engine_mode_${mode.name.lowercase()}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    RadioButton(
                                        selected = selected,
                                        onClick = { onSelectEngineMode(mode) }
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = mode.displayName,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f)
                                            )
                                            StatusPill(
                                                label = mode.badge,
                                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                showDot = false
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = mode.summary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Multi-Arch ARM64 AI Gateway Presets & Parameters
            item {
                DockCard {
                    SectionHeader(
                        title = "ARM64 AI Gateway Container",
                        subtitle = "Multi-architecture OCI images (linux/arm64)",
                        icon = Icons.Rounded.AutoAwesome
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GatewayPresets.all.forEach { preset ->
                            FilterChip(
                                selected = config.presetId == preset.id,
                                onClick = { onSelectPreset(preset) },
                                label = { Text(preset.name) },
                                modifier = Modifier.testTag("preset_chip_${preset.id}")
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = imageText,
                        onValueChange = {
                            imageText = it
                            onUpdateConfig { c -> c.copy(imageName = it) }
                        },
                        label = { Text("Multi-Arch Container Image") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_image_name")
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = containerText,
                        onValueChange = {
                            containerText = it
                            onUpdateConfig { c -> c.copy(containerName = it) }
                        },
                        label = { Text("Container Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_container_name")
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = portText,
                            onValueChange = { raw ->
                                portText = raw.filter { it.isDigit() }.take(5)
                                portText.toIntOrNull()?.let { p ->
                                    if (p in 1024..65535) onUpdateConfig { c -> c.copy(gatewayPort = p) }
                                }
                            },
                            label = { Text("Gateway Port") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("input_gateway_port")
                        )
                        OutlinedTextField(
                            value = webUiPortText,
                            onValueChange = { raw ->
                                webUiPortText = raw.filter { it.isDigit() }.take(5)
                                webUiPortText.toIntOrNull()?.let { p ->
                                    if (p in 1024..65535) onUpdateConfig { c -> c.copy(webUiPort = p) }
                                }
                            },
                            label = { Text("Web UI Port") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("input_webui_port")
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = healthPathText,
                            onValueChange = {
                                healthPathText = it
                                onUpdateConfig { c -> c.copy(healthEndpointPath = it) }
                            },
                            label = { Text("Health Path") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("input_health_path")
                        )
                        OutlinedTextField(
                            value = intervalText,
                            onValueChange = { raw ->
                                intervalText = raw.filter { it.isDigit() }.take(3)
                                intervalText.toIntOrNull()?.let { sec ->
                                    if (sec in 10..600) onUpdateConfig { c -> c.copy(healthIntervalSec = sec) }
                                }
                            },
                            label = { Text("Check (s)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .weight(0.8f)
                                .testTag("input_health_interval")
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = ramText,
                            onValueChange = { raw ->
                                ramText = raw.filter { it.isDigit() }.take(5)
                                ramText.toIntOrNull()?.let { mb ->
                                    if (mb in 512..16384) onUpdateConfig { c -> c.copy(memoryLimitMb = mb) }
                                }
                            },
                            label = { Text("RAM Limit (MB)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = cpuText,
                            onValueChange = { raw ->
                                cpuText = raw.filter { it.isDigit() }.take(2)
                                cpuText.toIntOrNull()?.let { cores ->
                                    if (cores in 1..16) onUpdateConfig { c -> c.copy(cpuCoresLimit = cores) }
                                }
                            },
                            label = { Text("CPU Cores") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 3. SAF Persistent Storage Volumes
            item {
                DockCard {
                    SectionHeader(
                        title = "Persistent Volumes (SAF)",
                        subtitle = "Zero-permission Storage Access Framework",
                        icon = Icons.Rounded.Storage,
                        trailing = {
                            StatusPill(
                                label = if (state.safSummary.isConnected) "LINKED" else "UNSET",
                                color = if (state.safSummary.isConnected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary
                            )
                        }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Selected Folder: ${state.safSummary.folderDisplayName}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = storageSubfolderText,
                        onValueChange = {
                            storageSubfolderText = it
                            onUpdateConfig { c -> c.copy(termuxStorageSubfolder = it) }
                        },
                        label = { Text("Termux Shared Path Subfolder (~/storage/shared/...)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_storage_subfolder")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Models mount:  ${config.termuxModelsHostPath} -> ${config.modelsContainerPath}\n" +
                            "Outputs mount: ${config.termuxOutputsHostPath} -> ${config.outputsContainerPath}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onPickSafFolder,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("config_pick_saf_button")
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Choose Folder")
                        }
                        Button(
                            onClick = onExportSaf,
                            enabled = state.safSummary.isConnected && !state.isExportingSaf,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("config_export_saf_button")
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (state.isExportingSaf) "Writing..." else "Sync Suite")
                        }
                    }
                }
            }

            // 4. Termux:Boot & Notifications
            item {
                DockCard {
                    SectionHeader(
                        title = "Termux:Boot & Notifications",
                        subtitle = "Auto-start on boot + Termux:API alerts",
                        icon = Icons.Rounded.NotificationsActive
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    ConfigToggleRow(
                        title = "Auto-start via Termux:Boot",
                        subtitle = "Generates ~/.termux/boot/00-termuxdock-gateway.sh",
                        checked = config.enableTermuxBoot,
                        onCheckedChange = { onUpdateConfig { c -> c.copy(enableTermuxBoot = it) } },
                        testTag = "toggle_termux_boot"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    ConfigToggleRow(
                        title = "Acquire Termux Wake-Lock",
                        subtitle = "Runs termux-wake-lock so Android Doze won't suspend containers",
                        checked = config.enableWakeLock,
                        onCheckedChange = { onUpdateConfig { c -> c.copy(enableWakeLock = it) } },
                        testTag = "toggle_wake_lock"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    ConfigToggleRow(
                        title = "Termux:API Notifications",
                        subtitle = "Uses termux-notification in boot, deploy, watchdog & cleanup scripts",
                        checked = config.enableTermuxApiNotifications,
                        onCheckedChange = { onUpdateConfig { c -> c.copy(enableTermuxApiNotifications = it) } },
                        testTag = "toggle_termux_api_notif"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    ConfigToggleRow(
                        title = "In-App Android Health Alerts",
                        subtitle = "Posts Android notification when in-app health check changes state",
                        checked = config.enableAndroidNotifications,
                        onCheckedChange = onToggleAndroidNotifications,
                        testTag = "toggle_android_notif"
                    )
                }
            }

            // Helpful Termux external-apps learning tip
            item {
                DockCard(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.25f),
                    borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
                ) {
                    SectionHeader(
                        title = "Tip: One-Tap Termux Execution",
                        subtitle = "Enable RUN_COMMAND bridge once inside Termux",
                        icon = Icons.Rounded.Bolt
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "To allow TermuxDock to execute scripts directly in Termux, add `allow-external-apps = true` to `~/.termux/termux.properties` and run `termux-reload-settings`. Even without it, every Run button copies the exact command to your clipboard automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ConfigToggleRow(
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
