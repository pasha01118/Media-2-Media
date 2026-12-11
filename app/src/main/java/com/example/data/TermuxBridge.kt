package com.example.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build

/**
 * Bridges TermuxDock with Termux (RUN_COMMAND intent), clipboard, share sheets, and browser links.
 */
object TermuxBridge {

    private const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
    private const val TERMUX_PACKAGE = "com.termux"
    private const val TERMUX_SERVICE = "com.termux.app.RunCommandService"

    private const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
    private const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    private const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
    private const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"

    const val URL_FDROID_TERMUX = "https://f-droid.org/packages/com.termux/"
    const val URL_FDROID_TERMUX_BOOT = "https://f-droid.org/packages/com.termux.boot/"
    const val URL_FDROID_TERMUX_API = "https://f-droid.org/packages/com.termux.api/"

    fun copyToClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun shareScript(context: Context, fileName: String, content: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, fileName)
            putExtra(Intent.EXTRA_TEXT, content)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(sendIntent, "Share $fileName").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun openUrl(context: Context, url: String): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openTermuxApp(context: Context): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE)
            ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    /**
     * Attempts to dispatch a bash command directly into Termux via com.termux.RUN_COMMAND.
     * Also copies the command to the clipboard so the user can paste immediately if
     * Termux's `allow-external-apps=true` property is not yet enabled.
     */
    fun runBashInTermux(
        context: Context,
        bashCommand: String,
        label: String
    ): Pair<Boolean, String> {
        copyToClipboard(context, label, bashCommand)

        val intent = Intent(ACTION_RUN_COMMAND).apply {
            setClassName(TERMUX_PACKAGE, TERMUX_SERVICE)
            putExtra(EXTRA_COMMAND_PATH, "/data/data/com.termux/files/usr/bin/bash")
            putExtra(EXTRA_ARGUMENTS, arrayOf("-lc", bashCommand))
            putExtra(EXTRA_BACKGROUND, false)
            putExtra(EXTRA_SESSION_ACTION, "0")
        }

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            true to "Sent command to Termux (and copied to clipboard)."
        } catch (_: SecurityException) {
            openTermuxApp(context)
            false to "Copied to clipboard. Enable allow-external-apps=true in ~/.termux/termux.properties or paste directly in Termux."
        } catch (_: Exception) {
            val opened = openTermuxApp(context)
            if (opened) {
                false to "Opened Termux & copied command to clipboard — paste to run."
            } else {
                false to "Command copied to clipboard. Install Termux from F-Droid to execute."
            }
        }
    }
}
