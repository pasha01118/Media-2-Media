package com.example.data

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import com.example.model.CacheStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Measures and clears WebView HTTP/PWA cache, offline WebStorage/cookies, and shared image cache.
 */
class WebViewCacheManager(private val context: Context) {

    suspend fun measureCache(): CacheStats = withContext(Dispatchers.IO) {
        val sharedImagesDir = File(context.cacheDir, "shared_images")
        val sharedBytes = directorySize(sharedImagesDir)

        val cacheDirTotal = directorySize(context.cacheDir)
        val webViewDataDir = File(context.dataDir, "app_webview")
        val webViewCacheDir = File(webViewDataDir, "Default/Cache")
        val webViewBytes = (cacheDirTotal - sharedBytes).coerceAtLeast(0L) + directorySize(webViewCacheDir)

        CacheStats(
            webViewCacheBytes = webViewBytes,
            sharedImagesBytes = sharedBytes,
            totalCacheBytes = webViewBytes + sharedBytes
        )
    }

    suspend fun clearWebViewAndPwaCache(): CacheStats {
        withContext(Dispatchers.Main) {
            runCatching {
                val tempWebView = WebView(context)
                tempWebView.clearCache(true)
                tempWebView.destroy()
            }
        }
        withContext(Dispatchers.IO) {
            val sharedDir = File(context.cacheDir, "shared_images")
            deleteChildren(sharedDir)
            context.cacheDir.listFiles()?.forEach { child ->
                if (child.name.contains("WebView", ignoreCase = true) ||
                    child.name.contains("http", ignoreCase = true) ||
                    child.name == "shared_images"
                ) {
                    child.deleteRecursively()
                }
            }
        }
        return measureCache()
    }

    suspend fun clearOfflineStorageAndCookies(): CacheStats {
        withContext(Dispatchers.Main) {
            runCatching {
                WebStorage.getInstance().deleteAllData()
                val cookieManager = CookieManager.getInstance()
                cookieManager.removeAllCookies(null)
                cookieManager.flush()
            }
        }
        return clearWebViewAndPwaCache()
    }

    private fun directorySize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { directorySize(it) } ?: 0L
    }

    private fun deleteChildren(dir: File) {
        if (!dir.exists() || !dir.isDirectory) return
        dir.listFiles()?.forEach { it.deleteRecursively() }
    }
}
