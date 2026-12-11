package com.example.webui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File

/**
 * Safely handles FileProvider-backed image sharing and SAF/PhotoPicker metadata reads
 * for the WebView JavaScript bridge.
 */
object ImageShareHelper {

    private const val MAX_IMAGE_BYTES = 15 * 1024 * 1024 // 15 MB safety limit
    private const val MAX_PREVIEW_DATA_URL_BYTES = 512 * 1024 // 512 KB cap for inline JS preview

    fun shareBase64Image(
        context: Context,
        rawDataUrlOrBase64: String,
        rawFileName: String,
        caption: String
    ): Result<String> = runCatching {
        val (mimeType, ext, base64Payload) = parseDataUrl(rawDataUrlOrBase64)
        val decoded = Base64.decode(base64Payload, Base64.DEFAULT)
        require(decoded.isNotEmpty()) { "Image payload is empty." }
        require(decoded.size <= MAX_IMAGE_BYTES) { "Image exceeds 15 MB sharing limit." }

        val safeBase = rawFileName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .substringBeforeLast('.')
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .trim('.')
            .ifEmpty { "generated_${System.currentTimeMillis()}" }
        val finalName = "$safeBase.$ext"

        val baseDir = File(context.cacheDir, "shared_images").apply { mkdirs() }
        val targetFile = File(baseDir, finalName)

        // Canonical path confinement check inside cacheDir/shared_images/
        val baseCanonical = baseDir.canonicalPath + File.separator
        val targetCanonical = targetFile.canonicalPath
        require(targetCanonical.startsWith(baseCanonical)) { "Invalid image filename." }

        targetFile.writeBytes(decoded)

        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, targetFile)

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, contentUri)
            if (caption.isNotBlank()) {
                putExtra(Intent.EXTRA_TEXT, caption.take(500))
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(shareIntent, "Share generated image").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        "Opened Android Share Sheet for $finalName (${decoded.size / 1024} KB)"
    }

    fun readSelectedUriMetadataJson(
        context: Context,
        uri: Uri,
        includeInlinePreview: Boolean
    ): String {
        val resolver = context.contentResolver
        var displayName = uri.lastPathSegment ?: "selected_file"
        var sizeBytes = -1L
        val mimeType = resolver.getType(uri) ?: "application/octet-stream"

        resolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
            }
        }

        var dataUrl: String? = null
        if (includeInlinePreview && mimeType.startsWith("image/") && sizeBytes in 1..MAX_PREVIEW_DATA_URL_BYTES) {
            runCatching {
                resolver.openInputStream(uri)?.use { stream ->
                    val bytes = stream.readBytes()
                    if (bytes.size <= MAX_PREVIEW_DATA_URL_BYTES) {
                        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
                        dataUrl = "data:$mimeType;base64,$encoded"
                    }
                }
            }
        }

        return JSONObject().apply {
            put("ok", true)
            put("uri", uri.toString())
            put("name", displayName)
            put("mimeType", mimeType)
            put("sizeBytes", sizeBytes)
            if (dataUrl != null) put("dataUrl", dataUrl)
        }.toString()
    }

    private fun parseDataUrl(input: String): Triple<String, String, String> {
        val trimmed = input.trim()
        if (trimmed.startsWith("data:", ignoreCase = true) && trimmed.contains(",")) {
            val header = trimmed.substringBefore(",")
            val payload = trimmed.substringAfter(",")
            val mime = header.removePrefix("data:").substringBefore(";").lowercase()
            return when (mime) {
                "image/jpeg", "image/jpg" -> Triple("image/jpeg", "jpg", payload)
                "image/webp" -> Triple("image/webp", "webp", payload)
                else -> Triple("image/png", "png", payload)
            }
        }
        return Triple("image/png", "png", trimmed)
    }
}
