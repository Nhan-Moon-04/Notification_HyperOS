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

    suspend fun getAllApps(): List<AppInfo> = withContext(Dispatchers.IO) {
        pm.getInstalledApplications(PackageManager.GET_META_DATA)
            .filter { ai ->
                val isUser = (ai.flags and ApplicationInfo.FLAG_SYSTEM) == 0
                isUser || ai.packageName in ProtectedAppsStorage.PUSH_CORE_PACKAGES
            }
            .map { ai ->
                AppInfo(
                    packageName = ai.packageName,
                    label = pm.getApplicationLabel(ai).toString(),
                    icon = runCatching { pm.getApplicationIcon(ai) }.getOrNull(),
                    isSystemApp = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                )
            }
            .sortedBy { it.label.lowercase() }
    }

    suspend fun getPresetApps(preset: AppPreset): List<AppInfo> = withContext(Dispatchers.IO) {
        preset.packages.mapNotNull { pkg ->
            try {
                val ai = pm.getApplicationInfo(pkg, 0)
                AppInfo(
                    packageName = pkg,
                    label = pm.getApplicationLabel(ai).toString(),
                    icon = runCatching { pm.getApplicationIcon(ai) }.getOrNull(),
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
                            icon = runCatching { pm.getApplicationIcon(ai) }.getOrNull(),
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
