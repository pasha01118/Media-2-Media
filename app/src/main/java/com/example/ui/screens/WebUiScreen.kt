package com.example.ui.screens

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.ui.components.DockCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.TermuxDockUiState

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebUiScreen(
    state: TermuxDockUiState,
    onStartServer: () -> Unit,
    onStopServer: () -> Unit,
    onReloadWebView: () -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onCopyUrl: (String, String) -> Unit,
    onLaunchTermuxPythonWebUi: () -> Unit
) {
    val activeUrl = state.activeWebUiPort?.let { "http://127.0.0.1:$it" } ?: state.config.localWebUiUrl

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 900.dp)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top controller card
            DockCard(
                borderColor = if (state.isWebUiServerRunning) {
                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                }
            ) {
                SectionHeader(
                    title = "Local Container Web UI",
                    subtitle = activeUrl,
                    icon = Icons.Rounded.Language,
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusPill(
                                label = if (state.isWebUiServerRunning) "LIVE" else "STOPPED",
                                color = if (state.isWebUiServerRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = state.isWebUiServerRunning,
                                onCheckedChange = { enable ->
                                    if (enable) onStartServer() else onStopServer()
                                },
                                modifier = Modifier.testTag("webui_server_toggle")
                            )
                        }
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { onOpenInBrowser(activeUrl) },
                        enabled = state.isWebUiServerRunning,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_webui_browser_button")
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open Browser", maxLines = 1)
                    }
                    FilledTonalButton(
                        onClick = onLaunchTermuxPythonWebUi,
                        modifier = Modifier.testTag("launch_termux_py_webui_button")
                    ) {
                        Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Termux Server")
                    }
                    IconButton(
                        onClick = { onCopyUrl("Web UI URL", activeUrl) },
                        modifier = Modifier.testTag("copy_webui_url_button")
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy Web UI URL")
                    }
                    IconButton(
                        onClick = onReloadWebView,
                        enabled = state.isWebUiServerRunning,
                        modifier = Modifier.testTag("reload_webui_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reload Web UI")
                    }
                }
            }

            // Live embedded WebView rendering http://127.0.0.1:<port>
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                if (state.isWebUiServerRunning && state.activeWebUiPort != null) {
                    val targetUrl = "http://127.0.0.1:${state.activeWebUiPort}/?r=${state.webUiReloadToken}"
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(MaterialTheme.shapes.large)
                            .testTag("embedded_webui_webview"),
                        factory = { context ->
                            WebView(context).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = false
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val host = request?.url?.host
                                        // Allow navigation strictly on loopback 127.0.0.1 / localhost
                                        return host != "127.0.0.1" && host != "localhost"
                                    }
                                }
                                loadUrl(targetUrl)
                            }
                        },
                        update = { webView ->
                            if (webView.tag != targetUrl) {
                                webView.tag = targetUrl
                                webView.loadUrl(targetUrl)
                            }
                        }
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Language,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Loopback Web UI Server Stopped",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Start the loopback server on 127.0.0.1:${state.config.webUiPort} to manage your container from this console or any browser on your phone.",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedButton(
                            onClick = onStartServer,
                            modifier = Modifier.testTag("start_webui_empty_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Start Local Web UI")
                        }
                    }
                }
            }
        }
    }
}
