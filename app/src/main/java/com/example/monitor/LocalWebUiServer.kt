package com.example.monitor

import android.content.res.AssetManager
import com.example.model.ActivityLogEntry
import com.example.model.DeviceEnvironment
import com.example.model.GatewayConfig
import com.example.model.GeneratedScript
import com.example.model.HealthCheckResult
import com.example.model.SafWorkspaceSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

/**
 * Lightweight, zero-dependency HTTP/1.1 loopback management Web UI & PWA server running
 * strictly on 127.0.0.1:<port>. Powers the in-app WebView, Workbox Service Worker,
 * installable manifest.json, and external browsers (Chrome, Firefox, Termux browser).
 */
class LocalWebUiServer(
    private val assetManager: AssetManager,
    private val stateProvider: () -> Snapshot,
    private val onTriggerHealthProbe: suspend () -> HealthCheckResult,
    private val onTriggerTermuxAction: (action: String) -> String,
    private val onFetchDockerContainers: suspend () -> String,
    private val onFetchDockerLogs: suspend (containerId: String, tail: Int, stream: String) -> String
) {
    data class Snapshot(
        val config: GatewayConfig,
        val env: DeviceEnvironment,
        val health: HealthCheckResult,
        val saf: SafWorkspaceSummary,
        val scripts: List<GeneratedScript>,
        val logs: List<ActivityLogEntry>
    )

    companion object {
        private const val MAX_REQUEST_BODY_BYTES = 32 * 1024

        // Strict static allowlist prevents path traversal while serving full PWA + icons
        private val PWA_STATIC_ALLOWLIST: Map<String, Pair<String, String>> = mapOf(
            "/pwa" to ("offline_pwa/index.html" to "text/html; charset=utf-8"),
            "/pwa/" to ("offline_pwa/index.html" to "text/html; charset=utf-8"),
            "/pwa/index.html" to ("offline_pwa/index.html" to "text/html; charset=utf-8"),
            "/pwa/offline.html" to ("offline_pwa/offline.html" to "text/html; charset=utf-8"),
            "/pwa/manifest.json" to ("offline_pwa/manifest.json" to "application/manifest+json; charset=utf-8"),
            "/pwa/sw.js" to ("offline_pwa/sw.js" to "application/javascript; charset=utf-8"),
            "/pwa/styles.css" to ("offline_pwa/styles.css" to "text/css; charset=utf-8"),
            "/pwa/app.js" to ("offline_pwa/app.js" to "application/javascript; charset=utf-8"),
            "/pwa/pwa-client.js" to ("offline_pwa/pwa-client.js" to "application/javascript; charset=utf-8"),
            "/pwa/model-cache-idb.js" to ("offline_pwa/model-cache-idb.js" to "application/javascript; charset=utf-8"),
            "/pwa/ai-router-runtime.js" to ("offline_pwa/ai-router-runtime.js" to "application/javascript; charset=utf-8"),
            "/pwa/icons/icon-192.png" to ("offline_pwa/icons/icon-192.png" to "image/png"),
            "/pwa/icons/icon-512.png" to ("offline_pwa/icons/icon-512.png" to "image/png"),
            "/pwa/icons/icon-maskable-192.png" to ("offline_pwa/icons/icon-maskable-192.png" to "image/png"),
            "/pwa/icons/icon-maskable-512.png" to ("offline_pwa/icons/icon-maskable-512.png" to "image/png")
        )
    }

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    var activePort: Int? = null
        private set

    val isRunning: Boolean
        get() = serverSocket?.isClosed == false

    fun start(scope: CoroutineScope, port: Int): Result<Int> {
        stop()
        return runCatching {
            val loopback = InetAddress.getByName("127.0.0.1")
            val socket = ServerSocket(port, 16, loopback)
            serverSocket = socket
            activePort = socket.localPort

            acceptJob = scope.launch(Dispatchers.IO) {
                while (isActive && !socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    launch(Dispatchers.IO) {
                        runCatching { handleClient(client) }
                    }
                }
            }
            socket.localPort
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        activePort = null
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 5000
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawPath = parts[1]

            var contentLength = 0
            var header = reader.readLine()
            while (!header.isNullOrEmpty()) {
                if (header.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = header.substringAfter(":").trim().toIntOrNull()?.coerceIn(0, MAX_REQUEST_BODY_BYTES) ?: 0
                }
                header = reader.readLine()
            }

            val requestBody = if (method == "POST" && contentLength > 0) {
                val chars = CharArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val count = reader.read(chars, readTotal, contentLength - readTotal)
                    if (count <= 0) break
                    readTotal += count
                }
                String(chars, 0, readTotal)
            } else {
                ""
            }

            val path = rawPath.substringBefore("?")
            val query = rawPath.substringAfter("?", "")

            when {
                method == "GET" && (path == "/" || path == "/index.html") -> {
                    writeResponse(client, 200, "text/html; charset=utf-8", renderDashboardHtml(stateProvider()))
                }
                method == "GET" && PWA_STATIC_ALLOWLIST.containsKey(path) -> {
                    val (assetPath, mimeType) = PWA_STATIC_ALLOWLIST.getValue(path)
                    val bytes = runCatching {
                        assetManager.open(assetPath).use { it.readBytes() }
                    }.getOrNull()
                    if (bytes != null) {
                        val extraHeaders = mutableMapOf<String, String>()
                        if (path == "/pwa/sw.js") {
                            extraHeaders["Service-Worker-Allowed"] = "/pwa/"
                            extraHeaders["Cache-Control"] = "no-cache"
                        } else if (path.startsWith("/pwa/icons/")) {
                            extraHeaders["Cache-Control"] = "public, max-age=86400"
                        }
                        writeBinaryResponse(client, 200, mimeType, bytes, extraHeaders)
                    } else {
                        writeResponse(client, 404, "text/plain; charset=utf-8", "PWA asset missing")
                    }
                }
                method == "GET" && path == "/api/status" -> {
                    writeResponse(client, 200, "application/json; charset=utf-8", buildStatusJson(stateProvider()))
                }
                method == "GET" && path == "/api/docker/containers" -> {
                    writeResponse(client, 200, "application/json; charset=utf-8", onFetchDockerContainers())
                }
                method == "GET" && path == "/api/docker/logs" -> {
                    val paramsMap = query.split("&")
                        .mapNotNull { kv ->
                            val idx = kv.indexOf('=')
                            if (idx > 0) {
                                kv.substring(0, idx) to runCatching {
                                    URLDecoder.decode(kv.substring(idx + 1), "UTF-8")
                                }.getOrDefault("")
                            } else {
                                null
                            }
                        }
                        .toMap()
                    val containerId = paramsMap["id"].orEmpty()
                    val tail = paramsMap["tail"]?.toIntOrNull() ?: 100
                    val stream = paramsMap["stream"].orEmpty().ifBlank { "all" }
                    writeResponse(
                        client,
                        200,
                        "application/json; charset=utf-8",
                        onFetchDockerLogs(containerId, tail, stream)
                    )
                }
                method == "POST" && path == "/api/generate" -> {
                    val parsed = runCatching { JSONObject(requestBody) }.getOrNull()
                    val task = parsed?.optString("task", "textToImage") ?: "textToImage"
                    val jobId = parsed?.optString("id", "gen_${System.currentTimeMillis()}") ?: "gen_${System.currentTimeMillis()}"
                    val ack = JSONObject().apply {
                        put("ok", true)
                        put("jobId", jobId)
                        put("task", task)
                        put("replayedAt", System.currentTimeMillis())
                        put("message", "Accepted by TermuxDock loopback gateway for $task.")
                    }
                    writeResponse(client, 200, "application/json; charset=utf-8", ack.toString())
                }
                method == "POST" && path == "/api/healthcheck" -> {
                    val result = onTriggerHealthProbe()
                    val json = JSONObject().apply {
                        put("status", result.status.name)
                        put("httpStatusCode", result.httpStatusCode ?: JSONObject.NULL)
                        put("latencyMs", result.latencyMs ?: JSONObject.NULL)
                        put("message", result.message)
                        put("endpointUrl", result.endpointUrl)
                    }
                    writeResponse(client, 200, "application/json; charset=utf-8", json.toString())
                }
                method == "POST" && path == "/api/action" -> {
                    val actionName = query.split("&")
                        .mapNotNull { kv ->
                            val idx = kv.indexOf('=')
                            if (idx > 0) kv.substring(0, idx) to URLDecoder.decode(kv.substring(idx + 1), "UTF-8") else null
                        }
                        .toMap()["name"].orEmpty()
                    val msg = onTriggerTermuxAction(actionName)
                    val json = JSONObject().apply {
                        put("ok", true)
                        put("message", msg)
                    }
                    writeResponse(client, 200, "application/json; charset=utf-8", json.toString())
                }
                method == "GET" && path.startsWith("/api/scripts/") -> {
                    val requestedName = path.removePrefix("/api/scripts/")
                    val script = stateProvider().scripts.firstOrNull { it.fileName == requestedName }
                    if (script != null) {
                        writeResponse(
                            client,
                            200,
                            "text/plain; charset=utf-8",
                            script.content,
                            extraHeaders = mapOf("Content-Disposition" to "attachment; filename=\"${script.fileName}\"")
                        )
                    } else {
                        writeResponse(client, 404, "text/plain; charset=utf-8", "Script not found")
                    }
                }
                else -> {
                    writeResponse(client, 404, "application/json; charset=utf-8", """{"error":"Not Found"}""")
                }
            }
        }
    }

    private fun buildStatusJson(snap: Snapshot): String {
        val logsArr = JSONArray()
        snap.logs.take(15).forEach { entry ->
            logsArr.put(
                JSONObject().apply {
                    put("level", entry.level.name)
                    put("title", entry.title)
                    put("detail", entry.detail)
                    put("timestamp", entry.timestampMillis)
                }
            )
        }
        val scriptsArr = JSONArray()
        snap.scripts.forEach { s ->
            scriptsArr.put(
                JSONObject().apply {
                    put("fileName", s.fileName)
                    put("title", s.title)
                    put("command", s.termuxRunCommand)
                }
            )
        }
        return JSONObject().apply {
            put("containerName", snap.config.containerName)
            put("imageName", snap.config.imageName)
            put("engineMode", snap.config.engineMode.displayName)
            put("platform", snap.config.targetPlatform)
            put("gatewayUrl", snap.config.gatewayBaseUrl)
            put("healthUrl", snap.config.gatewayHealthUrl)
            put("arm64", snap.env.isArm64Compatible)
            put("primaryAbi", snap.env.primaryAbi)
            put("androidVersion", "Android ${snap.env.androidRelease} (API ${snap.env.apiLevel})")
            put("ramMb", "${snap.env.availableRamMb} / ${snap.env.totalRamMb} MB")
            put("safConnected", snap.saf.isConnected)
            put("safFolder", snap.saf.folderDisplayName)
            put("termuxInstalled", snap.env.termuxInstalled)
            put("termuxBootInstalled", snap.env.termuxBootInstalled)
            put("termuxApiInstalled", snap.env.termuxApiInstalled)
            put("healthStatus", snap.health.status.name)
            put("healthMessage", snap.health.message)
            put("healthLatencyMs", snap.health.latencyMs ?: JSONObject.NULL)
            put("scripts", scriptsArr)
            put("logs", logsArr)
        }.toString()
    }

    private fun renderDashboardHtml(snap: Snapshot): String {
        val container = escapeHtml(snap.config.containerName)
        val image = escapeHtml(snap.config.imageName)
        val engine = escapeHtml(snap.config.engineMode.displayName)
        val healthUrl = escapeHtml(snap.config.gatewayHealthUrl)
        val safFolder = escapeHtml(snap.saf.folderDisplayName)
        val abi = escapeHtml(snap.env.primaryAbi)
        val androidVer = escapeHtml("Android ${snap.env.androidRelease} (API ${snap.env.apiLevel})")

        val scriptItemsHtml = snap.scripts.joinToString("\n") { s ->
            val fname = escapeHtml(s.fileName)
            val title = escapeHtml(s.title)
            """<a class="script-row" href="/api/scripts/$fname"><span>$title</span><code>$fname</code></a>"""
        }

        return """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1" />
              <link rel="manifest" href="/pwa/manifest.json" />
              <title>TermuxDock · Local Container Console</title>
              <style>
                :root {
                  --bg: #0b0f14; --card: #121923; --hi: #1a2432; --border: #2b3b50;
                  --cyan: #22d3ee; --emerald: #34d399; --amber: #fbbf24; --red: #f87171;
                  --text: #f1f5f9; --muted: #94a3b8;
                }
                * { box-sizing: border-box; }
                body { margin: 0; padding: 16px; background: var(--bg); color: var(--text); font-family: system-ui, -apple-system, sans-serif; }
                .wrap { max-width: 780px; margin: 0 auto; }
                .top { display: flex; justify-content: space-between; align-items: center; gap: 12px; margin-bottom: 14px; }
                .brand { font-size: 20px; font-weight: 800; letter-spacing: -0.02em; }
                .pill { font-family: monospace; font-size: 11px; padding: 5px 10px; border-radius: 999px; border: 1px solid var(--border); background: var(--hi); color: var(--cyan); }
                .card { background: var(--card); border: 1px solid var(--border); border-radius: 16px; padding: 16px; margin-bottom: 14px; }
                .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(150px, 1fr)); gap: 10px; margin-top: 10px; }
                .metric { background: var(--hi); border: 1px solid var(--border); border-radius: 12px; padding: 10px 12px; }
                .metric .k { font-size: 11px; color: var(--muted); text-transform: uppercase; letter-spacing: 0.06em; }
                .metric .v { font-family: monospace; font-size: 13px; margin-top: 4px; color: var(--text); word-break: break-word; }
                .actions { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 12px; }
                button { border: none; border-radius: 10px; padding: 10px 14px; font-weight: 700; font-size: 13px; cursor: pointer; }
                .btn-primary { background: var(--cyan); color: #00363f; }
                .btn-sec { background: var(--hi); color: var(--text); border: 1px solid var(--border); }
                .btn-danger { background: #5c1119; color: #fecaca; border: 1px solid #f87171; }
                .status-box { margin-top: 12px; padding: 12px; border-radius: 12px; background: #080c11; border: 1px solid var(--border); font-family: monospace; font-size: 12px; color: #a5f3fc; white-space: pre-wrap; }
                .script-row { display: flex; justify-content: space-between; align-items: center; padding: 10px 12px; margin-top: 8px; background: var(--hi); border: 1px solid var(--border); border-radius: 10px; color: var(--text); text-decoration: none; font-size: 13px; }
                .script-row code { color: var(--emerald); font-size: 11px; }
                h3 { margin: 0 0 8px 0; font-size: 15px; }
                p.sub { margin: 0; font-size: 12px; color: var(--muted); }
              </style>
            </head>
            <body>
              <div class="wrap">
                <div class="top">
                  <div class="brand">TermuxDock Web Console</div>
                  <span class="pill">127.0.0.1 · LOOPBACK ONLY</span>
                </div>

                <div class="card">
                  <h3>AI Gateway Container</h3>
                  <p class="sub">$engine</p>
                  <div class="grid">
                    <div class="metric"><div class="k">Container</div><div class="v">$container</div></div>
                    <div class="metric"><div class="k">Image</div><div class="v">$image</div></div>
                    <div class="metric"><div class="k">Health Probe</div><div class="v" id="h-state">${escapeHtml(snap.health.status.name)}</div></div>
                    <div class="metric"><div class="k">Host ABI / OS</div><div class="v">$abi · $androidVer</div></div>
                    <div class="metric"><div class="k">SAF Volume</div><div class="v">$safFolder</div></div>
                    <div class="metric"><div class="k">Endpoint</div><div class="v">$healthUrl</div></div>
                  </div>
                  <div class="actions">
                    <button class="btn-primary" onclick="probeHealth()">Probe Health Now</button>
                    <button class="btn-sec" onclick="window.location.href='/pwa/index.html'">Open Installable PWA</button>
                    <button class="btn-sec" onclick="triggerAction('deploy')">Start / Deploy in Termux</button>
                    <button class="btn-sec" onclick="triggerAction('restart')">Restart Container</button>
                    <button class="btn-sec" onclick="triggerAction('boot')">Install Termux:Boot</button>
                    <button class="btn-danger" onclick="triggerAction('cleanup')">Run Cleanup</button>
                  </div>
                  <div class="status-box" id="console-out">${escapeHtml(snap.health.message)}</div>
                </div>

                <div class="card">
                  <h3>Download Generated Scripts</h3>
                  <p class="sub">Well-commented rootless Docker &amp; Termux scripts synced with your current configuration.</p>
                  $scriptItemsHtml
                </div>
              </div>
              <script>
                async function probeHealth() {
                  const out = document.getElementById('console-out');
                  const st = document.getElementById('h-state');
                  out.textContent = 'Probing $healthUrl ...';
                  try {
                    const res = await fetch('/api/healthcheck', { method: 'POST' });
                    const data = await res.json();
                    st.textContent = data.status;
                    out.textContent = data.message + (data.latencyMs ? ' (' + data.latencyMs + ' ms)' : '');
                  } catch (err) {
                    out.textContent = 'Probe error: ' + err;
                  }
                }
                async function triggerAction(name) {
                  const out = document.getElementById('console-out');
                  out.textContent = 'Dispatching ' + name + ' action...';
                  try {
                    const res = await fetch('/api/action?name=' + encodeURIComponent(name), { method: 'POST' });
                    const data = await res.json();
                    out.textContent = data.message || 'Action sent.';
                  } catch (err) {
                    out.textContent = 'Action error: ' + err;
                  }
                }
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun writeResponse(
        socket: Socket,
        statusCode: Int,
        contentType: String,
        body: String,
        extraHeaders: Map<String, String> = emptyMap()
    ) {
        writeBinaryResponse(
            socket = socket,
            statusCode = statusCode,
            contentType = contentType,
            bodyBytes = body.toByteArray(Charsets.UTF_8),
            extraHeaders = extraHeaders
        )
    }

    private fun writeBinaryResponse(
        socket: Socket,
        statusCode: Int,
        contentType: String,
        bodyBytes: ByteArray,
        extraHeaders: Map<String, String> = emptyMap()
    ) {
        val statusText = when (statusCode) {
            200 -> "OK"
            404 -> "Not Found"
            else -> "Error"
        }
        val headers = buildString {
            append("HTTP/1.1 $statusCode $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            if (!extraHeaders.containsKey("Cache-Control")) {
                append("Cache-Control: no-store\r\n")
            }
            append("Connection: close\r\n")
            extraHeaders.forEach { (k, v) -> append("$k: $v\r\n") }
            append("\r\n")
        }
        val out = socket.getOutputStream()
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.write(bodyBytes)
        out.flush()
    }

    private fun escapeHtml(input: String): String {
        return input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }
}
