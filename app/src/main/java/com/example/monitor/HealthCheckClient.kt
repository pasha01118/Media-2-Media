package com.example.monitor

import com.example.model.HealthCheckResult
import com.example.model.HealthStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Performs real loopback HTTP health probes against the configured local AI Gateway container.
 */
class HealthCheckClient {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun probe(
        healthUrl: String,
        previousFailures: Int,
        previousChecks: Int
    ): HealthCheckResult = withContext(Dispatchers.IO) {
        val started = System.nanoTime()
        val request = try {
            Request.Builder()
                .url(healthUrl)
                .get()
                .header("Accept", "application/json, text/plain, */*")
                .build()
        } catch (e: IllegalArgumentException) {
            return@withContext HealthCheckResult(
                status = HealthStatus.UNREACHABLE,
                endpointUrl = healthUrl,
                message = "Invalid health endpoint URL: ${e.message}",
                checkedAtMillis = System.currentTimeMillis(),
                consecutiveFailures = previousFailures + 1,
                totalChecks = previousChecks + 1
            )
        }

        try {
            client.newCall(request).execute().use { response ->
                val elapsedMs = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)
                val bodySnippet = runCatching {
                    response.body?.string()?.take(220)?.trim()
                }.getOrNull()

                if (response.isSuccessful) {
                    HealthCheckResult(
                        status = HealthStatus.HEALTHY,
                        httpStatusCode = response.code,
                        latencyMs = elapsedMs,
                        endpointUrl = healthUrl,
                        message = "Gateway healthy (HTTP ${response.code}) in ${elapsedMs}ms",
                        responseSnippet = bodySnippet?.ifEmpty { "OK" },
                        checkedAtMillis = System.currentTimeMillis(),
                        consecutiveFailures = 0,
                        totalChecks = previousChecks + 1
                    )
                } else {
                    HealthCheckResult(
                        status = HealthStatus.UNHEALTHY,
                        httpStatusCode = response.code,
                        latencyMs = elapsedMs,
                        endpointUrl = healthUrl,
                        message = "Gateway responded with HTTP ${response.code}",
                        responseSnippet = bodySnippet,
                        checkedAtMillis = System.currentTimeMillis(),
                        consecutiveFailures = previousFailures + 1,
                        totalChecks = previousChecks + 1
                    )
                }
            }
        } catch (e: IOException) {
            val elapsedMs = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)
            HealthCheckResult(
                status = HealthStatus.UNREACHABLE,
                httpStatusCode = null,
                latencyMs = elapsedMs,
                endpointUrl = healthUrl,
                message = "Container not reachable on $healthUrl (${e.javaClass.simpleName})",
                responseSnippet = "Start the container in Termux or verify port forwarding.",
                checkedAtMillis = System.currentTimeMillis(),
                consecutiveFailures = previousFailures + 1,
                totalChecks = previousChecks + 1
            )
        }
    }
}
