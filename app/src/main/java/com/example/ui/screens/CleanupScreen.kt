package com.example.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.CleanupOptions
import com.example.model.GeneratedScript
import com.example.ui.components.DockCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.SyntaxHighlightedCodeBlock
import com.example.ui.components.TerminalCommandBar
import com.example.viewmodel.TermuxDockUiState

@Composable
fun CleanupScreen(
    state: TermuxDockUiState,
    onUpdateCleanupOptions: ((CleanupOptions) -> CleanupOptions) -> Unit,
    onRunCleanupInTermux: (GeneratedScript) -> Unit,
    onCopyScript: (GeneratedScript) -> Unit,
    onExportAllToSaf: () -> Unit,
    onCopyCommand: (String, String) -> Unit,
    onResetAppDataAndSaf: () -> Unit,
    onNavigateBack: (() -> Unit)? = null
) {
    val opts = state.cleanupOptions
    val cleanupScript = state.scripts.firstOrNull { it.id == "99_uninstall_cleanup" }
    var showResetAppDialog by remember { mutableStateOf(false) }

    if (showResetAppDialog) {
        AlertDialog(
            onDismissRequest = { showResetAppDialog = false },
            icon = { Icon(Icons.Rounded.RestartAlt, contentDescription = null) },
            title = { Text("Reset TermuxDock App Data?") },
            text = {
                Text(
                    "This revokes this app's persisted Android SAF folder permission and resets container settings to defaults. Files already saved on your storage will NOT be deleted."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetAppDialog = false
                        onResetAppDataAndSaf()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_reset_app_button")
                ) {
                    Text("Reset Settings")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetAppDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onNavigateBack != null) {
                        TextButton(
                            onClick = onNavigateBack,
                            modifier = Modifier.testTag("cleanup_back_button")
                        ) {
                            Text("← Back")
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Uninstall & Cleanup",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Safely remove containers, Termux:Boot hooks, daemons, or the rootless runtime.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Granular Cleanup Checklist Card
            item {
                DockCard {
                    SectionHeader(
                        title = "Cleanup Scope",
                        subtitle = "Customize 99_uninstall_cleanup.sh before running",
                        icon = Icons.Rounded.CleaningServices,
                        trailing = {
                            StatusPill(
                                label = if (opts.dryRunPreview) "DRY-RUN" else "LIVE MODE",
                                color = if (opts.dryRunPreview) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary
                            )
                        }
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    CleanupCheckRow(
                        title = "Stop & Remove AI Gateway Container",
                        subtitle = "Removes container '${state.config.containerName}'",
                        checked = opts.stopAndRemoveContainer,
                        onCheckedChange = { onUpdateCleanupOptions { o -> o.copy(stopAndRemoveContainer = it) } },
                        testTag = "cleanup_check_container"
                    )
                    CleanupCheckRow(
                        title = "Prune Container Images & Networks",
                        subtitle = "Reclaims Android storage used by cached ARM64 image layers",
                        checked = opts.pruneContainerImages,
                        onCheckedChange = { onUpdateCleanupOptions { o -> o.copy(pruneContainerImages = it) } },
                        testTag = "cleanup_check_images"
                    )
                    CleanupCheckRow(
                        title = "Remove Termux:Boot Auto-Start Hook",
                        subtitle = "Deletes ~/.termux/boot/00-termuxdock-gateway.sh",
                        checked = opts.removeBootScript,
                        onCheckedChange = { onUpdateCleanupOptions { o -> o.copy(removeBootScript = it) } },
                        testTag = "cleanup_check_boot"
                    )
                    CleanupCheckRow(
                        title = "Stop Health Watchdog & Web UI + Wake-Lock",
                        subtitle = "Stops background PIDs and calls termux-wake-unlock",
                        checked = opts.removeWatchdogAndWebUi,
                        onCheckedChange = { onUpdateCleanupOptions { o -> o.copy(removeWatchdogAndWebUi = it) } },
                        testTag = "cleanup_check_daemons"
                    )
                    CleanupCheckRow(
                        title = "Uninstall Rootless Runtime (~/.termuxdock)",
                        subtitle = "Deletes Alpine QEMU VM disk or uDocker workspace & tdocker wrapper",
                        checked = opts.removeRootlessRuntime,
                        onCheckedChange = { onUpdateCleanupOptions { o -> o.copy(removeRootlessRuntime = it) } },
                        testTag = "cleanup_check_runtime"
                    )

                    Spacer(modifier = Modifier.height(8.dp))
                    // Dry-run safety switch
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = "Dry-Run Preview (--dry-run)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Prints every cleanup command without deleting anything",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = opts.dryRunPreview,
                            onCheckedChange = { onUpdateCleanupOptions { o -> o.copy(dryRunPreview = it) } },
                            modifier = Modifier.testTag("cleanup_dry_run_switch")
                        )
                    }
                }
            }

            // Danger Zone: Persistent Volumes
            item {
                DockCard(
                    borderColor = if (opts.wipePersistentVolumes) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    containerColor = if (opts.wipePersistentVolumes) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    }
                ) {
                    SectionHeader(
                        title = "Persistent Models & Outputs Protection",
                        subtitle = if (opts.wipePersistentVolumes) {
                            "DANGER: models/ and outputs/ WILL be deleted!"
                        } else {
                            "Protected by default — your downloaded AI models stay intact"
                        },
                        icon = Icons.Rounded.Warning
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    CleanupCheckRow(
                        title = "Also Wipe Persistent Volumes (models/ & outputs/)",
                        subtitle = "Deletes ${state.config.termuxModelsHostPath} and outputs",
                        checked = opts.wipePersistentVolumes,
                        onCheckedChange = { onUpdateCleanupOptions { o -> o.copy(wipePersistentVolumes = it) } },
                        testTag = "cleanup_check_wipe_volumes"
                    )
                }
            }

            // Live 99_uninstall_cleanup.sh Preview & Execution
            if (cleanupScript != null) {
                item {
                    DockCard {
                        SectionHeader(
                            title = cleanupScript.fileName,
                            subtitle = cleanupScript.subtitle,
                            icon = Icons.Rounded.DeleteForever
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        TerminalCommandBar(
                            command = cleanupScript.termuxRunCommand,
                            onCopy = { onCopyCommand(cleanupScript.fileName, cleanupScript.termuxRunCommand) },
                            testTag = "copy_cleanup_cmd"
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onRunCleanupInTermux(cleanupScript) },
                                colors = if (opts.dryRunPreview) {
                                    ButtonDefaults.buttonColors()
                                } else {
                                    ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("run_cleanup_termux_button")
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (opts.dryRunPreview) "Run Dry-Run" else "Run Cleanup")
                            }
                            FilledTonalButton(
                                onClick = onExportAllToSaf,
                                modifier = Modifier.testTag("export_cleanup_saf_button")
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Save SAF")
                            }
                            OutlinedButton(
                                onClick = { onCopyScript(cleanupScript) },
                                modifier = Modifier.testTag("copy_cleanup_script_button")
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy cleanup script", modifier = Modifier.size(16.dp))
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        SyntaxHighlightedCodeBlock(
                            code = cleanupScript.content,
                            language = cleanupScript.language
                        )
                    }
                }
            }

            // App-side Reset (SAF grant + DataStore)
            item {
                DockCard {
                    SectionHeader(
                        title = "Reset TermuxDock App State",
                        subtitle = "Revoke persisted Android SAF grant & restore default settings",
                        icon = Icons.Rounded.RestartAlt
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { showResetAppDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reset_app_state_button")
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Revoke SAF Permission & Reset App Preferences")
                    }
                }
            }
        }
    }
}

@Composable
private fun CleanupCheckRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
        Spacer(modifier = Modifier.width(6.dp))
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
    }
}
