package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.View
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import java.io.File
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.model.ServerUrlValidator
import com.example.ui.components.DockCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.BridgeDispatchEvent
import com.example.viewmodel.TermuxDockUiState
import com.example.webui.GatewayJsBridge
import org.json.JSONObject
import java.net.URLEncoder

enum class GatewayWebTab(val label: String) {
    AI_GATEWAY("AI Gateway"),
    TERMUX_CONSOLE("Termux Console")
}

private fun shouldPreferSoftwareWebViewLayer(): Boolean {
    val isEmulator = Build.FINGERPRINT.startsWith("generic") ||
        Build.FINGERPRINT.contains("emulator", ignoreCase = true) ||
        Build.MODEL.contains("Emulator", ignoreCase = true) ||
        Build.MODEL.contains("Android SDK built for", ignoreCase = true) ||
        Build.HARDWARE.contains("ranchu", ignoreCase = true) ||
        Build.HARDWARE.contains("goldfish", ignoreCase = true) ||
        Build.PRODUCT.contains("sdk", ignoreCase = true) ||
        Build.PRODUCT.contains("cutf", ignoreCase = true)
    if (!isEmulator) return false
    return !File("/dev/dri/renderD128").exists()
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebUiScreen(
    state: TermuxDockUiState,
    jsBridge: GatewayJsBridge,
    pendingBridgeEvent: BridgeDispatchEvent?,
    onConsumeBridgeEvent: () -> Unit,
    onWebFileChooser: (ValueCallback<Array<Uri>>, Array<String>) -> Unit,
    onStartServer: () -> Unit,
    onStopServer: () -> Unit,
    onReloadWebView: () -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onLaunchTermuxPythonWebUi: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(GatewayWebTab.AI_GATEWAY) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadProgress by remember { mutableIntStateOf(100) }
    var canGoBack by remember { mutableStateOf(false) }
    var showingOfflinePwa by remember { mutableStateOf(false) }
    var forceSoftwareLayer by remember { mutableStateOf(shouldPreferSoftwareWebViewLayer()) }
    var rendererRecoveryToken by remember { mutableIntStateOf(0) }

    val configuredGatewayUrl = state.config.gatewayBaseUrl
    val latestConfiguredUrl by rememberUpdatedState(configuredGatewayUrl)
    val latestSelectedTab by rememberUpdatedState(selectedTab)
    val latestActivePort by rememberUpdatedState(state.activeWebUiPort)
    val latestServerRunning by rememberUpdatedState(state.isWebUiServerRunning)
    val consoleUrl = state.activeWebUiPort?.let { "http://127.0.0.1:$it" } ?: state.config.localWebUiUrl
    val livePwaBaseUrl = if (state.isWebUiServerRunning && state.activeWebUiPort != null) {
        "http://127.0.0.1:${state.activeWebUiPort}/pwa/index.html"
    } else {
        "file:///android_asset/offline_pwa/index.html"
    }
    val activeTargetUrl = when (selectedTab) {
        GatewayWebTab.AI_GATEWAY -> configuredGatewayUrl
        GatewayWebTab.TERMUX_CONSOLE -> consoleUrl
    }

    // Intercept system back inside WebView history before leaving tab
    BackHandler(enabled = canGoBack) {
        webViewRef?.goBack()
    }

    // Deliver native ActivityResult responses back into JS via window.__onAndroidBridgeResult
    LaunchedEffect(pendingBridgeEvent) {
        val event = pendingBridgeEvent ?: return@LaunchedEffect
        val safeCbId = JSONObject.quote(GatewayJsBridge.sanitizeCallbackId(event.callbackId))
        val script = "window.__onAndroidBridgeResult && window.__onAndroidBridgeResult($safeCbId, ${event.jsonPayload});"
        webViewRef?.evaluateJavascript(script, null)
        onConsumeBridgeEvent()
    }

    // Cleanly stop and destroy WebView on disposal to prevent leaking native GPU/EGL contexts
    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                onPause()
                removeJavascriptInterface("AndroidBridge")
                destroy()
            }
            webViewRef = null
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 940.dp)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Mode Switcher: AI Gateway (localhost:3000) vs Termux Console (127.0.0.1:8088)
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("gateway_web_tab_switcher")
            ) {
                GatewayWebTab.entries.forEachIndexed { index, tab ->
                    SegmentedButton(
                        selected = selectedTab == tab,
                        onClick = {
                            selectedTab = tab
                            showingOfflinePwa = false
                        },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = GatewayWebTab.entries.size
                        ),
                        modifier = Modifier.testTag("web_tab_${tab.name.lowercase()}")
                    ) {
                        Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // Compact Control Bar
            DockCard(
                borderColor = when {
                    !state.isOnline || showingOfflinePwa -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
                    else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = if (selectedTab == GatewayWebTab.AI_GATEWAY) "AI Gateway WebView" else "TermuxDock Console",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            StatusPill(
                                label = when {
                                    showingOfflinePwa -> "OFFLINE PWA"
                                    !state.isOnline -> "CACHED MODE"
                                    selectedTab == GatewayWebTab.TERMUX_CONSOLE && !state.isWebUiServerRunning -> "STOPPED"
                                    else -> "BRIDGE ACTIVE"
                                },
                                color = when {
                                    showingOfflinePwa || !state.isOnline -> MaterialTheme.colorScheme.tertiary
                                    selectedTab == GatewayWebTab.TERMUX_CONSOLE && !state.isWebUiServerRunning -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.secondary
                                }
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = activeTargetUrl,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (selectedTab == GatewayWebTab.TERMUX_CONSOLE) {
                        Switch(
                            checked = state.isWebUiServerRunning,
                            onCheckedChange = { enable ->
                                if (enable) onStartServer() else onStopServer()
                            },
                            modifier = Modifier.testTag("webui_server_toggle")
                        )
                    } else {
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("gateway_open_settings_button")
                        ) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Configure Server URL")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { webViewRef?.goBack() },
                        enabled = canGoBack,
                        modifier = Modifier.testTag("webview_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "WebView back")
                    }
                    IconButton(
                        onClick = {
                            showingOfflinePwa = false
                            onReloadWebView()
                            webViewRef?.loadUrl(activeTargetUrl)
                        },
                        modifier = Modifier.testTag("reload_webui_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reload gateway")
                    }

                    if (selectedTab == GatewayWebTab.AI_GATEWAY) {
                        FilledTonalButton(
                            onClick = {
                                val encoded = URLEncoder.encode(configuredGatewayUrl, "UTF-8")
                                showingOfflinePwa = true
                                webViewRef?.loadUrl(
                                    "$livePwaBaseUrl?target=$encoded&reason=Workbox+PWA+Shell"
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_offline_pwa_button")
                        ) {
                            Icon(Icons.Rounded.CloudOff, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Workbox PWA", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onLaunchTermuxPythonWebUi,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("launch_termux_py_webui_button")
                        ) {
                            Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Run Termux Server", maxLines = 1)
                        }
                    }

                    IconButton(
                        onClick = {
                            val externalUrl = if (showingOfflinePwa && state.isWebUiServerRunning && state.activeWebUiPort != null) {
                                "http://127.0.0.1:${state.activeWebUiPort}/pwa/index.html"
                            } else {
                                activeTargetUrl
                            }
                            onOpenInBrowser(externalUrl)
                        },
                        modifier = Modifier.testTag("open_webui_browser_button")
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = "Open in external browser")
                    }
                }
            }

            // Embedded WebView with Native AndroidBridge + Offline PWA Cache
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                val showStoppedConsole = selectedTab == GatewayWebTab.TERMUX_CONSOLE && !state.isWebUiServerRunning
                if (showStoppedConsole) {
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
                            text = "Loopback Console Server Stopped",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = onStartServer,
                            modifier = Modifier.testTag("start_webui_empty_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Start Console Server")
                        }
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize()) {
                        val loadKey = "$selectedTab|$activeTargetUrl|${state.webUiReloadToken}|$rendererRecoveryToken"
                        AndroidView(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(MaterialTheme.shapes.large)
                                .testTag("embedded_webui_webview"),
                            factory = { context ->
                                WebView(context).apply {
                                    if (forceSoftwareLayer) {
                                        setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                                    }
                                    settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = state.config.enableOfflinePwaCache
                                        databaseEnabled = state.config.enableOfflinePwaCache
                                        cacheMode = if (!state.isOnline && state.config.enableOfflinePwaCache) {
                                            WebSettings.LOAD_CACHE_ELSE_NETWORK
                                        } else {
                                            WebSettings.LOAD_DEFAULT
                                        }
                                        allowFileAccess = false
                                        allowContentAccess = false
                                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    }

                                    // Expose native bridge strictly on trusted origins
                                    addJavascriptInterface(jsBridge, "AndroidBridge")

                                    webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                            loadProgress = newProgress
                                        }

                                        override fun onShowFileChooser(
                                            webView: WebView?,
                                            filePathCallback: ValueCallback<Array<Uri>>?,
                                            fileChooserParams: FileChooserParams?
                                        ): Boolean {
                                            if (filePathCallback == null) return false
                                            val accept = fileChooserParams?.acceptTypes
                                                ?.filter { it.isNotBlank() }
                                                ?.toTypedArray()
                                                ?: arrayOf("*/*")
                                            onWebFileChooser(filePathCallback, accept)
                                            return true
                                        }

                                        override fun onPermissionRequest(request: PermissionRequest?) {
                                            // Deny sensitive web hardware requests by default unless explicitly handled
                                            request?.deny()
                                        }
                                    }

                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean {
                                            val target = request?.url?.toString() ?: return true
                                            // Keep configured gateway, localhost, and offline PWA inside bridged WebView
                                            if (ServerUrlValidator.isOriginAllowedForBridge(target, latestConfiguredUrl)) {
                                                return false
                                            }
                                            // Open external links in system browser outside the privileged bridge
                                            runCatching {
                                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                context.startActivity(intent)
                                            }
                                            return true
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            canGoBack = view?.canGoBack() == true
                                            showingOfflinePwa = url?.startsWith("file:///android_asset/offline_pwa/") == true ||
                                                url?.contains("/pwa/") == true
                                        }

                                        override fun onReceivedError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            error: WebResourceError?
                                        ) {
                                            if (request?.isForMainFrame == true && latestSelectedTab == GatewayWebTab.AI_GATEWAY) {
                                                val reason = error?.description?.toString() ?: "Server Unreachable"
                                                val encodedTarget = URLEncoder.encode(latestConfiguredUrl, "UTF-8")
                                                val encodedReason = URLEncoder.encode(reason, "UTF-8")
                                                val fallbackBase = if (latestServerRunning && latestActivePort != null) {
                                                    "http://127.0.0.1:$latestActivePort/pwa/index.html"
                                                } else {
                                                    "file:///android_asset/offline_pwa/index.html"
                                                }
                                                showingOfflinePwa = true
                                                view?.loadUrl(
                                                    "$fallbackBase?target=$encodedTarget&reason=$encodedReason"
                                                )
                                            }
                                        }

                                        override fun onRenderProcessGone(
                                            view: WebView?,
                                            detail: RenderProcessGoneDetail?
                                        ): Boolean {
                                            // Recover gracefully in software mode instead of letting Android kill the app
                                            forceSoftwareLayer = true
                                            view?.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                                            rendererRecoveryToken += 1
                                            return true
                                        }
                                    }

                                    webViewRef = this
                                    tag = loadKey
                                    loadUrl(activeTargetUrl)
                                }
                            },
                            update = { webView ->
                                webViewRef = webView
                                if (forceSoftwareLayer && webView.layerType != View.LAYER_TYPE_SOFTWARE) {
                                    webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                                }
                                webView.settings.domStorageEnabled = state.config.enableOfflinePwaCache
                                webView.settings.databaseEnabled = state.config.enableOfflinePwaCache
                                webView.settings.cacheMode = if (!state.isOnline && state.config.enableOfflinePwaCache) {
                                    WebSettings.LOAD_CACHE_ELSE_NETWORK
                                } else {
                                    WebSettings.LOAD_DEFAULT
                                }
                                if (webView.tag != loadKey) {
                                    webView.tag = loadKey
                                    showingOfflinePwa = false
                                    webView.loadUrl(activeTargetUrl)
                                }
                            }
                        )

                        if (loadProgress in 1..99) {
                            LinearProgressIndicator(
                                progress = { loadProgress / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.TopCenter)
                            )
                        }
                    }
                }
            }
        }
    }
}
