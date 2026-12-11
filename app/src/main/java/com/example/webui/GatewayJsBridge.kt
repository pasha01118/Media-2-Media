package com.example.webui

import android.webkit.JavascriptInterface
import androidx.annotation.Keep
import com.example.model.ServerUrlValidator
import org.json.JSONObject

/**
 * Native JavaScript bridge exposed as `window.AndroidBridge` inside the AI Gateway WebView.
 * Preserved by ProGuard/R8 release rules via @Keep and @JavascriptInterface.
 */
@Keep
class GatewayJsBridge(
    private val capabilitiesProvider: () -> String,
    private val onPickImage: (callbackId: String) -> Unit,
    private val onPickModelFile: (callbackId: String) -> Unit,
    private val onShareGeneratedImage: (dataUrl: String, fileName: String, caption: String) -> String,
    private val onShareText: (title: String, text: String) -> String,
    private val onNotifyGenerationComplete: (title: String, summary: String) -> String,
    private val onRequestSafStorage: (callbackId: String) -> Unit,
    private val onDownloadModelToSaf: (downloadUrl: String, fileName: String, callbackId: String) -> String,
    private val onReloadConfiguredServer: () -> Unit
) {

    companion object {
        private val SAFE_CALLBACK_ID = Regex("^[a-zA-Z0-9_-]{1,64}$")

        fun sanitizeCallbackId(raw: String?): String {
            val candidate = raw?.trim().orEmpty()
            return if (SAFE_CALLBACK_ID.matches(candidate)) candidate else "cb_default"
        }
    }

    @JavascriptInterface
    fun getBridgeCapabilities(): String {
        return capabilitiesProvider()
    }

    @JavascriptInterface
    fun pickImage(callbackId: String) {
        onPickImage(sanitizeCallbackId(callbackId))
    }

    @JavascriptInterface
    fun pickModelFile(callbackId: String) {
        onPickModelFile(sanitizeCallbackId(callbackId))
    }

    @JavascriptInterface
    fun shareGeneratedImage(dataUrlOrBase64: String, fileName: String, caption: String): String {
        return onShareGeneratedImage(
            dataUrlOrBase64,
            fileName.take(120),
            caption.take(500)
        )
    }

    @JavascriptInterface
    fun shareText(title: String, text: String): String {
        return onShareText(title.take(120), text.take(4000))
    }

    @JavascriptInterface
    fun notifyGenerationComplete(title: String, summary: String): String {
        return onNotifyGenerationComplete(title.take(80), summary.take(300))
    }

    @JavascriptInterface
    fun requestSafStorage(callbackId: String) {
        onRequestSafStorage(sanitizeCallbackId(callbackId))
    }

    @JavascriptInterface
    fun downloadModelToSaf(downloadUrl: String, fileName: String, callbackId: String): String {
        val validation = ServerUrlValidator.validate(downloadUrl)
        if (!validation.isValid) {
            return JSONObject().apply {
                put("ok", false)
                put("error", validation.message)
            }.toString()
        }
        return onDownloadModelToSaf(
            validation.normalizedUrl,
            fileName.take(120),
            sanitizeCallbackId(callbackId)
        )
    }

    @JavascriptInterface
    fun reloadConfiguredServer() {
        onReloadConfiguredServer()
    }
}
