package com.nhandev.notificationfix.domain

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.nhandev.notificationfix.domain.model.ALL_PRESETS
import com.nhandev.notificationfix.domain.model.AppInfo
import com.nhandev.notificationfix.domain.model.AppPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AppScanner(context: Context) {
    private val pm: PackageManager = context.applicationContext.packageManager

    /**
     * Lists ALL apps installed on the device:
     * - When [includeHiddenSystem] = false (default "Tất cả"): ALL user apps + ALL updated system apps
     *   + ALL launchable system apps (Gmail, YouTube, Chrome, Messages, Clock, etc.) + all GMS/microG cores.
     * - When [includeHiddenSystem] = true: literally EVERY package on the device (including hidden system services).
     * Icons are loaded lazily by [AppIconImage] so scanning 150-450 packages stays instant (<150ms).
     */
    suspend fun getAllApps(includeHiddenSystem: Boolean = false): List<AppInfo> = withContext(Dispatchers.IO) {
        pm.getInstalledApplications(0)
            .filter { ai ->
                if (includeHiddenSystem) {
                    true
                } else {
                    val isUser = (ai.flags and ApplicationInfo.FLAG_SYSTEM) == 0
                    val isUpdatedSystem = (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                    val isPushCore = ai.packageName in ProtectedAppsStorage.PUSH_CORE_PACKAGES
                    val isLaunchable = !isUser && !isUpdatedSystem && !isPushCore &&
                        pm.getLaunchIntentForPackage(ai.packageName) != null
                    isUser || isUpdatedSystem || isPushCore || isLaunchable
                }
            }
            .map { ai ->
                AppInfo(
                    packageName = ai.packageName,
                    label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(ai.packageName),
                    icon = null,
                    isSystemApp = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                )
            }
            .sortedWith(compareBy<AppInfo> { it.isSystemApp }.thenBy { it.label.lowercase() })
    }

    suspend fun getPresetApps(preset: AppPreset): List<AppInfo> = withContext(Dispatchers.IO) {
        preset.packages.mapNotNull { pkg ->
            try {
                val ai = pm.getApplicationInfo(pkg, 0)
                AppInfo(
                    packageName = pkg,
                    label = pm.getApplicationLabel(ai).toString(),
                    icon = null,
                    isSystemApp = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                )
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }
    }

    suspend fun getRecommendedApps(): List<AppInfo> = withContext(Dispatchers.IO) {
        ALL_PRESETS
            .flatMap { preset ->
                preset.packages.mapNotNull { pkg ->
                    try {
                        val ai = pm.getApplicationInfo(pkg, 0)
                        AppInfo(
                            packageName = pkg,
                            label = pm.getApplicationLabel(ai).toString(),
                            icon = null,
                            isSystemApp = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                        )
                    } catch (_: PackageManager.NameNotFoundException) {
                        null
                    }
                }
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }
}
