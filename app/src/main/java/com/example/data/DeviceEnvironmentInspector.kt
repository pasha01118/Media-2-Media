package com.example.data

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.example.model.DeviceEnvironment

/**
 * Queries real device hardware, OS version, ABI architecture, and Termux package presence.
 */
class DeviceEnvironmentInspector(private val context: Context) {

    companion object {
        const val PKG_TERMUX = "com.termux"
        const val PKG_TERMUX_BOOT = "com.termux.boot"
        const val PKG_TERMUX_API = "com.termux.api"
    }

    fun inspect(savedSafUri: String?): DeviceEnvironment {
        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val primaryAbi = abis.firstOrNull() ?: "unknown"
        val isArm64 = abis.any { it.equals("arm64-v8a", ignoreCase = true) }

        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memInfo)

        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val availRamMb = memInfo.availMem / (1024L * 1024L)
        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        val hasPersistedSaf = savedSafUri != null && hasPersistedGrant(savedSafUri)

        return DeviceEnvironment(
            androidRelease = Build.VERSION.RELEASE ?: "Unknown",
            apiLevel = Build.VERSION.SDK_INT,
            isAndroid7Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N,
            primaryAbi = primaryAbi,
            supportedAbis = abis,
            isArm64Compatible = isArm64,
            cpuCores = cpuCores,
            totalRamMb = totalRamMb,
            availableRamMb = availRamMb,
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            termuxInstalled = isPackageInstalled(PKG_TERMUX),
            termuxBootInstalled = isPackageInstalled(PKG_TERMUX_BOOT),
            termuxApiInstalled = isPackageInstalled(PKG_TERMUX_API),
            hasPersistedSafGrant = hasPersistedSaf
        )
    }

    private fun isPackageInstalled(packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun hasPersistedGrant(uriString: String): Boolean {
        val target = Uri.parse(uriString)
        return context.contentResolver.persistedUriPermissions.any { perm ->
            perm.uri == target && perm.isReadPermission && perm.isWritePermission
        }
    }
}
