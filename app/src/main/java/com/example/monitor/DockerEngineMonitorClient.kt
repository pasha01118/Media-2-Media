package com.example.monitor

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Queries the local rootless Docker Engine HTTP API strictly on loopback (http://127.0.0.1:2375)
 * to fetch live container states, healthcheck results, and CPU/Memory/Network metrics.
 */
class DockerEngineMonitorClient {

    companion object {
        private const val DOCKER_LOOPBACK_BASE = "http://127.0.0.1:2375"
        private const val MAX_INSPECTED_CONTAINERS = 6
        private const val MAX_LOG_RESPONSE_BYTES = 256 * 1024
        private val VALID_CONTAINER_ID = Regex("^[a-fA-F0-9]{12,64}$")
        private val ANSI_ESCAPE_REGEX = Regex("\u001B\\[[;?0-9]*[A-Za-z]")
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .callTimeout(4, TimeUnit.SECONDS)
        .build()

    suspend fun fetchSnapshotJson(): String = withContext(Dispatchers.IO) {
        val checkedAt = System.currentTimeMillis()
        val started = System.nanoTime()

        val listResponse = getJson("$DOCKER_LOOPBACK_BASE/containers/json?all=true")
        val latencyMs = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)

        if (listResponse.error != null) {
            return@withContext JSONObject().apply {
                put("daemonReachable", false)
                put("endpoint", DOCKER_LOOPBACK_BASE)
                put("latencyMs", latencyMs)
                put("checkedAt", checkedAt)
                put("runningCount", 0)
                put("healthyCount", 0)
                put("totalCount", 0)
                put("totalCpuPercent", 0.0)
                put("totalMemUsageMb", 0.0)
                put("error", listResponse.error)
                put("containers", JSONArray())
            }.toString()
        }

        val versionObj = runCatching {
            val v = getJson("$DOCKER_LOOPBACK_BASE/version")
            if (v.body != null) JSONObject(v.body) else null
        }.getOrNull()

        val rawContainers = runCatching { JSONArray(listResponse.body ?: "[]") }.getOrElse { JSONArray() }
        val baseList = (0 until rawContainers.length()).mapNotNull { idx ->
            rawContainers.optJSONObject(idx)
        }

        // Enrich up to MAX_INSPECTED_CONTAINERS running containers with inspect health + stats in parallel
        val runningIds = baseList
            .filter { it.optString("State").equals("running", ignoreCase = true) }
            .mapNotNull { obj -> obj.optString("Id").takeIf { VALID_CONTAINER_ID.matches(it) } }
            .take(MAX_INSPECTED_CONTAINERS)

        val enrichedById: Map<String, Pair<JSONObject?, JSONObject?>> = coroutineScope {
            runningIds.map { id ->
                async(Dispatchers.IO) {
                    val inspectDeferred = async {
                        getJson("$DOCKER_LOOPBACK_BASE/containers/$id/json").body?.let {
                            runCatching { JSONObject(it) }.getOrNull()
                        }
                    }
                    val statsDeferred = async {
                        getJson("$DOCKER_LOOPBACK_BASE/containers/$id/stats?stream=false").body?.let {
                            runCatching { JSONObject(it) }.getOrNull()
                        }
                    }
                    id to (inspectDeferred.await() to statsDeferred.await())
                }
            }.awaitAll().toMap()
        }

        var runningCount = 0
        var healthyCount = 0
        var totalCpuPercent = 0.0
        var totalMemUsageBytes = 0L

        val outContainers = JSONArray()
        for (raw in baseList) {
            val id = raw.optString("Id")
            val shortId = id.take(12)
            val namesArr = raw.optJSONArray("Names")
            val rawName = namesArr?.optString(0)?.removePrefix("/")?.ifBlank { shortId } ?: shortId
            val image = raw.optString("Image", "unknown")
            val state = raw.optString("State", "unknown").lowercase()
            val statusText = raw.optString("Status", state)
            val isRunning = state == "running"
            if (isRunning) runningCount++

            val portsList = buildPortsSummary(raw.optJSONArray("Ports"))
            val (inspectObj, statsObj) = enrichedById[id] ?: (null to null)

            // Parse healthcheck state from container inspect
            val stateObj = inspectObj?.optJSONObject("State")
            val healthObj = stateObj?.optJSONObject("Health")
            val healthStatus = when {
                healthObj != null -> healthObj.optString("Status", "none").lowercase()
                isRunning && statusText.contains("(healthy)", ignoreCase = true) -> "healthy"
                isRunning && statusText.contains("(unhealthy)", ignoreCase = true) -> "unhealthy"
                isRunning && statusText.contains("(starting)", ignoreCase = true) -> "starting"
                isRunning -> "running"
                else -> "stopped"
            }
            if (healthStatus == "healthy") healthyCount++

            val restartCount = inspectObj?.optInt("RestartCount", 0) ?: 0
            val failingStreak = healthObj?.optInt("FailingStreak", 0) ?: 0
            val lastHealthLog = extractLastHealthLog(healthObj)

            // Parse CPU, Memory, Network, PIDs from Docker stats
            val metrics = parseContainerStats(statsObj)
            if (isRunning) {
                totalCpuPercent += metrics.cpuPercent
                totalMemUsageBytes += metrics.memUsageBytes
            }

            outContainers.put(
                JSONObject().apply {
                    put("id", shortId)
                    put("name", rawName)
                    put("image", image)
                    put("state", state)
                    put("status", statusText)
                    put("health", healthStatus)
                    put("restartCount", restartCount)
                    put("failingStreak", failingStreak)
                    put("lastHealthLog", lastHealthLog ?: JSONObject.NULL)
                    put("ports", portsList)
                    put("cpuPercent", round1(metrics.cpuPercent))
                    put("memUsageMb", round1(metrics.memUsageBytes / (1024.0 * 1024.0)))
                    put("memLimitMb", round1(metrics.memLimitBytes / (1024.0 * 1024.0)))
                    put("memPercent", round1(metrics.memPercent))
                    put("netRxBytes", metrics.netRxBytes)
                    put("netTxBytes", metrics.netTxBytes)
                    put("pids", metrics.pids)
                    put("hasStats", metrics.hasStats)
                }
            )
        }

        JSONObject().apply {
            put("daemonReachable", true)
            put("endpoint", DOCKER_LOOPBACK_BASE)
            put("dockerVersion", versionObj?.optString("Version", "unknown") ?: "unknown")
            put("apiVersion", versionObj?.optString("ApiVersion", "") ?: "")
            put("arch", versionObj?.optString("Arch", "") ?: "")
            put("latencyMs", latencyMs)
            put("checkedAt", checkedAt)
            put("runningCount", runningCount)
            put("healthyCount", healthyCount)
            put("totalCount", baseList.size)
            put("totalCpuPercent", round1(totalCpuPercent))
            put("totalMemUsageMb", round1(totalMemUsageBytes / (1024.0 * 1024.0)))
            put("error", JSONObject.NULL)
            put("containers", outContainers)
        }.toString()
    }

    private data class HttpFetchResult(val body: String? = null, val error: String? = null)

    private fun getJson(url: String): HttpFetchResult {
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .build()
        return try {
            client.newCall(req).execute().use { res ->
                val text = res.body?.string()
                if (res.isSuccessful && text != null) {
                    HttpFetchResult(body = text)
                } else {
                    HttpFetchResult(error = "Docker Engine returned HTTP ${res.code}")
                }
            }
        } catch (e: IOException) {
            HttpFetchResult(error = "Rootless Docker daemon unreachable on 127.0.0.1:2375 (${e.javaClass.simpleName})")
        }
    }

    private data class ParsedStats(
        val hasStats: Boolean = false,
        val cpuPercent: Double = 0.0,
        val memUsageBytes: Long = 0L,
        val memLimitBytes: Long = 0L,
        val memPercent: Double = 0.0,
        val netRxBytes: Long = 0L,
        val netTxBytes: Long = 0L,
        val pids: Int = 0
    )

    private fun parseContainerStats(stats: JSONObject?): ParsedStats {
        if (stats == null) return ParsedStats()

        val cpuStats = stats.optJSONObject("cpu_stats")
        val preCpuStats = stats.optJSONObject("precpu_stats")
        val totalUsage = cpuStats?.optJSONObject("cpu_usage")?.optLong("total_usage", 0L) ?: 0L
        val preTotalUsage = preCpuStats?.optJSONObject("cpu_usage")?.optLong("total_usage", 0L) ?: 0L
        val sysUsage = cpuStats?.optLong("system_cpu_usage", 0L) ?: 0L
        val preSysUsage = preCpuStats?.optLong("system_cpu_usage", 0L) ?: 0L

        val perCpuCount = cpuStats?.optJSONObject("cpu_usage")?.optJSONArray("percpu_usage")?.length() ?: 0
        val onlineCpus = cpuStats?.optInt("online_cpus", 0)?.takeIf { it > 0 }
            ?: perCpuCount.takeIf { it > 0 }
            ?: 1

        val cpuDelta = totalUsage - preTotalUsage
        val systemDelta = sysUsage - preSysUsage
        val cpuPercent = if (systemDelta > 0L && cpuDelta >= 0L) {
            ((cpuDelta.toDouble() / systemDelta.toDouble()) * onlineCpus.toDouble() * 100.0).coerceIn(0.0, onlineCpus * 100.0)
        } else {
            0.0
        }

        val memStats = stats.optJSONObject("memory_stats")
        val rawMemUsage = memStats?.optLong("usage", 0L) ?: 0L
        val memDetail = memStats?.optJSONObject("stats")
        val cacheBytes = memDetail?.optLong("inactive_file", -1L)?.takeIf { it >= 0L }
            ?: memDetail?.optLong("cache", 0L)
            ?: 0L
        val memUsageBytes = (rawMemUsage - cacheBytes).coerceAtLeast(0L)
        val memLimitBytes = memStats?.optLong("limit", 0L) ?: 0L
        val memPercent = if (memLimitBytes > 0L) {
            ((memUsageBytes.toDouble() / memLimitBytes.toDouble()) * 100.0).coerceIn(0.0, 100.0)
        } else {
            0.0
        }

        var rx = 0L
        var tx = 0L
        val networks = stats.optJSONObject("networks")
        if (networks != null) {
            val keys = networks.keys()
            while (keys.hasNext()) {
                val iface = networks.optJSONObject(keys.next())
                if (iface != null) {
                    rx += iface.optLong("rx_bytes", 0L)
                    tx += iface.optLong("tx_bytes", 0L)
                }
            }
        }

        val pids = stats.optJSONObject("pids_stats")?.optInt("current", 0) ?: 0

        return ParsedStats(
            hasStats = true,
            cpuPercent = cpuPercent,
            memUsageBytes = memUsageBytes,
            memLimitBytes = memLimitBytes,
            memPercent = memPercent,
            netRxBytes = rx,
            netTxBytes = tx,
            pids = pids
        )
    }

    private fun buildPortsSummary(portsArr: JSONArray?): String {
        if (portsArr == null || portsArr.length() == 0) return ""
        val formatted = linkedSetOf<String>()
        for (i in 0 until portsArr.length()) {
            val p = portsArr.optJSONObject(i) ?: continue
            val pub = p.optInt("PublicPort", 0)
            val priv = p.optInt("PrivatePort", 0)
            val type = p.optString("Type", "tcp")
            if (pub > 0 && priv > 0) {
                formatted.add(":$pub->$priv/$type")
            } else if (priv > 0) {
                formatted.add("$priv/$type")
            }
        }
        return formatted.take(4).joinToString(", ")
    }

    private fun extractLastHealthLog(healthObj: JSONObject?): String? {
        val logArr = healthObj?.optJSONArray("Log") ?: return null
        if (logArr.length() == 0) return null
        val last = logArr.optJSONObject(logArr.length() - 1) ?: return null
        val out = last.optString("Output", "").trim().replace(Regex("\\s+"), " ")
        return out.take(120).ifBlank { null }
    }

    private fun round1(value: Double): Double = (value * 10.0).roundToInt() / 10.0

    /**
     * Fetches stdout/stderr logs for a single local rootless Docker container (:2375),
     * properly demultiplexing Docker's 8-byte binary header frames (non-TTY) and falling
     * back cleanly to raw UTF-8 lines for TTY-allocated containers.
     */
    suspend fun fetchContainerLogsJson(
        containerId: String,
        tail: Int = 100,
        streamFilter: String = "all"
    ): String = withContext(Dispatchers.IO) {
        val fetchedAt = System.currentTimeMillis()
        val cleanId = containerId.trim()
        if (!VALID_CONTAINER_ID.matches(cleanId)) {
            return@withContext JSONObject().apply {
                put("ok", false)
                put("containerId", cleanId.take(24))
                put("fetchedAt", fetchedAt)
                put("error", "Invalid container ID format.")
                put("lines", JSONArray())
            }.toString()
        }

        val safeTail = tail.coerceIn(10, 500)
        val filter = streamFilter.lowercase()
        val wantStdout = filter != "stderr"
        val wantStderr = filter != "stdout"

        val url = "$DOCKER_LOOPBACK_BASE/containers/$cleanId/logs" +
            "?stdout=${if (wantStdout) 1 else 0}" +
            "&stderr=${if (wantStderr) 1 else 0}" +
            "&timestamps=1&tail=$safeTail"

        val req = Request.Builder()
            .url(url)
            .get()
            .build()

        try {
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    return@withContext JSONObject().apply {
                        put("ok", false)
                        put("containerId", cleanId.take(12))
                        put("fetchedAt", fetchedAt)
                        put("error", "Docker logs API returned HTTP ${res.code}")
                        put("lines", JSONArray())
                    }.toString()
                }
                val rawBytes = readBoundedBytes(res.body?.byteStream())
                val parsedEntries = demuxDockerLogs(rawBytes, defaultStream = if (!wantStdout && wantStderr) "stderr" else "stdout")
                val linesArr = JSONArray()
                val rawBuilder = StringBuilder()
                for ((stream, text) in parsedEntries) {
                    linesArr.put(
                        JSONObject().apply {
                            put("stream", stream)
                            put("text", text)
                        }
                    )
                    if (rawBuilder.isNotEmpty()) rawBuilder.append('\n')
                    rawBuilder.append(text)
                }

                JSONObject().apply {
                    put("ok", true)
                    put("containerId", cleanId.take(12))
                    put("tail", safeTail)
                    put("streamFilter", filter)
                    put("lineCount", parsedEntries.size)
                    put("fetchedAt", fetchedAt)
                    put("error", JSONObject.NULL)
                    put("lines", linesArr)
                    put("rawText", rawBuilder.toString())
                }.toString()
            }
        } catch (e: IOException) {
            JSONObject().apply {
                put("ok", false)
                put("containerId", cleanId.take(12))
                put("fetchedAt", fetchedAt)
                put("error", "Unable to read container logs from 127.0.0.1:2375 (${e.javaClass.simpleName})")
                put("lines", JSONArray())
            }.toString()
        }
    }

    private fun readBoundedBytes(stream: java.io.InputStream?): ByteArray {
        if (stream == null) return ByteArray(0)
        val buffer = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        var remaining = MAX_LOG_RESPONSE_BYTES
        stream.use { input ->
            while (remaining > 0) {
                val read = input.read(chunk, 0, minOf(chunk.size, remaining))
                if (read <= 0) break
                buffer.write(chunk, 0, read)
                remaining -= read
            }
        }
        return buffer.toByteArray()
    }

    private fun demuxDockerLogs(raw: ByteArray, defaultStream: String): List<Pair<String, String>> {
        if (raw.isEmpty()) return emptyList()

        // Detect Docker 8-byte multiplexed header: [stream(0|1|2), 0, 0, 0, size(uint32 BE)]
        val looksMultiplexed = raw.size >= 8 &&
            (raw[0].toInt() in 0..2) &&
            raw[1].toInt() == 0 &&
            raw[2].toInt() == 0 &&
            raw[3].toInt() == 0

        if (looksMultiplexed) {
            val entries = mutableListOf<Pair<String, String>>()
            var offset = 0
            var parsedAny = false
            while (offset + 8 <= raw.size) {
                val streamByte = raw[offset].toInt() and 0xFF
                val reservedOk = raw[offset + 1].toInt() == 0 &&
                    raw[offset + 2].toInt() == 0 &&
                    raw[offset + 3].toInt() == 0
                val payloadLen = ((raw[offset + 4].toInt() and 0xFF) shl 24) or
                    ((raw[offset + 5].toInt() and 0xFF) shl 16) or
                    ((raw[offset + 6].toInt() and 0xFF) shl 8) or
                    (raw[offset + 7].toInt() and 0xFF)
                if (streamByte !in 0..2 || !reservedOk || payloadLen < 0 || payloadLen > MAX_LOG_RESPONSE_BYTES) {
                    break
                }
                offset += 8
                val available = minOf(payloadLen, raw.size - offset)
                if (available > 0) {
                    val chunkText = String(raw, offset, available, Charsets.UTF_8)
                    val streamName = if (streamByte == 2) "stderr" else "stdout"
                    chunkText.split('\n').forEach { line ->
                        val cleaned = stripAnsi(line).trimEnd('\r')
                        if (cleaned.isNotEmpty()) {
                            entries.add(streamName to cleaned)
                        }
                    }
                    parsedAny = true
                }
                offset += available
            }
            if (parsedAny) return entries
        }

        // Plain-text fallback (TTY containers)
        val fullText = String(raw, Charsets.UTF_8)
        return fullText.split('\n').mapNotNull { line ->
            val cleaned = stripAnsi(line).trimEnd('\r')
            if (cleaned.isNotEmpty()) defaultStream to cleaned else null
        }
    }

    private fun stripAnsi(input: String): String = ANSI_ESCAPE_REGEX.replace(input, "")
}
