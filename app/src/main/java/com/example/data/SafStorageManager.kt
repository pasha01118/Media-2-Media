package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.example.model.GeneratedScript
import com.example.model.SafWorkspaceSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Manages persistent Android storage volumes (models/, outputs/, config/, scripts/)
 * using the zero-permission Storage Access Framework (SAF / OpenDocumentTree).
 */
class SafStorageManager(private val context: Context) {

    data class SafSelectionResult(
        val uriString: String,
        val displayLabel: String,
        val inferredTermuxSubfolder: String
    )

    fun persistTreePermission(treeUri: Uri): SafSelectionResult {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull().orEmpty()
        val inferredSubfolder = inferTermuxSharedSubfolder(docId)
        val displayLabel = if (docId.contains(":")) {
            val afterColon = docId.substringAfter(":")
            if (afterColon.isBlank()) "Internal Storage (Root)" else afterColon
        } else {
            treeUri.lastPathSegment ?: "Selected SAF Folder"
        }
        return SafSelectionResult(
            uriString = treeUri.toString(),
            displayLabel = displayLabel,
            inferredTermuxSubfolder = inferredSubfolder
        )
    }

    fun releasePersistedPermission(uriString: String?) {
        if (uriString.isNullOrBlank()) return
        val uri = Uri.parse(uriString)
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.releasePersistableUriPermission(uri, flags)
        }
    }

    suspend fun initializeAndExportSuite(
        treeUriString: String,
        scripts: List<GeneratedScript>,
        readmeMarkdown: String
    ): Result<SafWorkspaceSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val treeUri = Uri.parse(treeUriString)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)

            val modelsDir = findOrCreateDirectory(treeUri, rootDocId, rootDocUri, "models")
            val outputsDir = findOrCreateDirectory(treeUri, rootDocId, rootDocUri, "outputs")
            val configDir = findOrCreateDirectory(treeUri, rootDocId, rootDocUri, "config")
            val scriptsDir = findOrCreateDirectory(treeUri, rootDocId, rootDocUri, "scripts")

            // Write an educational placeholder README in models & outputs if empty
            writeTextFile(
                treeUri = treeUri,
                parentDocId = modelsDir.first,
                parentDocUri = modelsDir.second,
                fileName = "README_MODELS.txt",
                mimeType = "text/plain",
                content = "TermuxDock Persistent Models Volume\nPlace GGUF / ONNX / local model weights here.\nMounted inside the ARM64 AI Gateway container via Termux shared storage.\n"
            )
            writeTextFile(
                treeUri = treeUri,
                parentDocId = outputsDir.first,
                parentDocUri = outputsDir.second,
                fileName = "README_OUTPUTS.txt",
                mimeType = "text/plain",
                content = "TermuxDock Persistent Outputs Volume\nContainer logs, generated artifacts, and gateway traces are persisted here.\n"
            )
            writeTextFile(
                treeUri = treeUri,
                parentDocId = configDir.first,
                parentDocUri = configDir.second,
                fileName = "README.md",
                mimeType = "text/markdown",
                content = readmeMarkdown
            )

            val exportedNames = mutableListOf<String>()
            for (script in scripts) {
                val mime = when {
                    script.fileName.endsWith(".py") -> "text/x-python"
                    script.fileName.endsWith(".yml") || script.fileName.endsWith(".yaml") -> "text/yaml"
                    else -> "text/plain"
                }
                writeTextFile(
                    treeUri = treeUri,
                    parentDocId = scriptsDir.first,
                    parentDocUri = scriptsDir.second,
                    fileName = script.fileName,
                    mimeType = mime,
                    content = script.content
                )
                exportedNames.add(script.fileName)
            }

            SafWorkspaceSummary(
                isConnected = true,
                folderDisplayName = rootDocId.substringAfter(":").ifBlank { "Selected SAF Folder" },
                modelsFileCount = countChildren(treeUri, modelsDir.first),
                outputsFileCount = countChildren(treeUri, outputsDir.first),
                scriptsFileCount = countChildren(treeUri, scriptsDir.first),
                exportedFiles = exportedNames,
                lastExportTimestamp = System.currentTimeMillis()
            )
        }
    }

    suspend fun inspectWorkspace(treeUriString: String?): SafWorkspaceSummary = withContext(Dispatchers.IO) {
        if (treeUriString.isNullOrBlank()) {
            return@withContext SafWorkspaceSummary(isConnected = false)
        }
        runCatching {
            val treeUri = Uri.parse(treeUriString)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val children = listChildren(treeUri, rootDocId)

            val modelsId = children.firstOrNull { it.name == "models" && it.isDirectory }?.docId
            val outputsId = children.firstOrNull { it.name == "outputs" && it.isDirectory }?.docId
            val scriptsId = children.firstOrNull { it.name == "scripts" && it.isDirectory }?.docId

            val scriptNames = if (scriptsId != null) {
                listChildren(treeUri, scriptsId).filter { !it.isDirectory }.map { it.name }.sorted()
            } else {
                emptyList()
            }

            SafWorkspaceSummary(
                isConnected = true,
                folderDisplayName = rootDocId.substringAfter(":").ifBlank { "Selected SAF Folder" },
                modelsFileCount = if (modelsId != null) countChildren(treeUri, modelsId) else 0,
                outputsFileCount = if (outputsId != null) countChildren(treeUri, outputsId) else 0,
                scriptsFileCount = scriptNames.size,
                exportedFiles = scriptNames
            )
        }.getOrElse {
            SafWorkspaceSummary(isConnected = false, folderDisplayName = "SAF permission expired — please re-select")
        }
    }

    /**
     * Streams a model file from a validated HTTP(localhost)/HTTPS URL directly into the user's
     * SAF `models/` directory using DocumentsContract (zero broad storage permissions).
     */
    suspend fun downloadModelToSaf(
        treeUriString: String,
        downloadUrl: String,
        rawFileName: String,
        client: okhttp3.OkHttpClient = okhttp3.OkHttpClient()
    ): Result<Pair<String, Long>> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = rawFileName
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .trim('.')
                .ifEmpty { "model_${System.currentTimeMillis()}.bin" }

            val treeUri = Uri.parse(treeUriString)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val modelsDir = findOrCreateDirectory(treeUri, rootDocId, rootDocUri, "models")

            val request = okhttp3.Request.Builder().url(downloadUrl).get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("HTTP ${response.code} downloading model")
                }
                val body = response.body ?: error("Empty response body")

                val existing = listChildren(treeUri, modelsDir.first)
                    .firstOrNull { it.name == safeName && !it.isDirectory }
                val targetUri = if (existing != null) {
                    DocumentsContract.buildDocumentUriUsingTree(treeUri, existing.docId)
                } else {
                    DocumentsContract.createDocument(
                        context.contentResolver,
                        modelsDir.second,
                        "application/octet-stream",
                        safeName
                    ) ?: error("Unable to create SAF model file '$safeName'")
                }

                var totalBytes = 0L
                context.contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            totalBytes += read
                        }
                    }
                    out.flush()
                } ?: error("Unable to open SAF output stream for '$safeName'")

                safeName to totalBytes
            }
        }
    }

    private data class SafChild(
        val docId: String,
        val name: String,
        val isDirectory: Boolean
    )

    private fun listChildren(treeUri: Uri, parentDocId: String): List<SafChild> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val results = mutableListOf<SafChild>()
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                if (idIdx >= 0 && nameIdx >= 0 && mimeIdx >= 0) {
                    val docId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = cursor.getString(mimeIdx) ?: ""
                    results.add(
                        SafChild(
                            docId = docId,
                            name = name,
                            isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR
                        )
                    )
                }
            }
        }
        return results
    }

    private fun countChildren(treeUri: Uri, parentDocId: String): Int {
        return listChildren(treeUri, parentDocId).count { !it.isDirectory }
    }

    private fun findOrCreateDirectory(
        treeUri: Uri,
        parentDocId: String,
        parentDocUri: Uri,
        dirName: String
    ): Pair<String, Uri> {
        val existing = listChildren(treeUri, parentDocId)
            .firstOrNull { it.name == dirName && it.isDirectory }
        if (existing != null) {
            val existingUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, existing.docId)
            return existing.docId to existingUri
        }
        val createdUri = DocumentsContract.createDocument(
            context.contentResolver,
            parentDocUri,
            DocumentsContract.Document.MIME_TYPE_DIR,
            dirName
        ) ?: error("Unable to create SAF directory '$dirName'")
        val createdId = DocumentsContract.getDocumentId(createdUri)
        return createdId to createdUri
    }

    private fun writeTextFile(
        treeUri: Uri,
        parentDocId: String,
        parentDocUri: Uri,
        fileName: String,
        mimeType: String,
        content: String
    ) {
        val existing = listChildren(treeUri, parentDocId)
            .firstOrNull { it.name == fileName && !it.isDirectory }
        val targetUri = if (existing != null) {
            DocumentsContract.buildDocumentUriUsingTree(treeUri, existing.docId)
        } else {
            DocumentsContract.createDocument(
                context.contentResolver,
                parentDocUri,
                mimeType,
                fileName
            ) ?: error("Unable to create SAF file '$fileName'")
        }
        // Use "wt" (write + truncate) to cleanly overwrite existing content
        context.contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
            out.flush()
        } ?: error("Unable to open output stream for '$fileName'")
    }

    private fun inferTermuxSharedSubfolder(docId: String): String {
        val cleaned = docId.substringAfter(":", "").trim('/').replace("..", "")
        return cleaned.ifBlank { "TermuxDock" }
    }
}
