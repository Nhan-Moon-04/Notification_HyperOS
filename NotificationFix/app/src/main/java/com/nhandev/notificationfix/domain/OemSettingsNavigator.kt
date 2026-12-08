package com.nhandev.notificationfix.domain

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.nhandev.notificationfix.R

/**
 * Safe 1-tap system settings navigator supporting Xiaomi HyperOS (1..4),
 * Lenovo ZUI / ZUXOS tablets, and standard AOSP Android.
 */
object OemSettingsNavigator {

    fun openWriteSettings(context: Context) {
        launchFirstAvailable(
            context,
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            },
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            },
        )
    }

    fun openBatterySettings(context: Context, packageName: String = context.packageName) {
        launchFirstAvailable(
            context,
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            },
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            },
        )
    }

    fun openOemAutostart(context: Context, isLenovoZui: Boolean) {
        val candidates = if (isLenovoZui) {
            listOf(
                componentIntent("com.zui.safecenter", "com.lenovo.safecenter.MainTab.LeSafeMainActivity"),
                componentIntent("com.zui.safecenter", "com.zui.safecenter.MainActivity"),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                },
            )
        } else {
            listOf(
                componentIntent("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                componentIntent("com.miui.securitycenter", "com.miui.powercenter.PowerSettings"),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                },
            )
        }
        launchFirstAvailable(context, *candidates.toTypedArray())
    }

    fun openDeveloperOptions(context: Context) {
        launchFirstAvailable(
            context,
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
    }

    fun openShizukuApp(context: Context) {
        val launch = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(launch) }
        } else {
            val market = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://shizuku.rikka.app/download/"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(market) }
        }
    }

    fun openOverlayPermission(context: Context) {
        launchFirstAvailable(
            context,
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                data = Uri.parse("package:${context.packageName}")
            },
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            },
        )
    }

    fun openUsageAccessSettings(context: Context) {
        launchFirstAvailable(
            context,
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            },
        )
    }

    /**
     * One-tap system sheet on Android 13+ (API 33-37, HyperOS 4 / Lenovo ZUXOS) to pin
     * our "Hẹn giờ ngủ" Quick Settings Tile directly to Control Center.
     */
    fun requestAddSleepTile(context: Context, onFeedback: (String) -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val sbm = context.getSystemService(StatusBarManager::class.java)
            if (sbm != null) {
                try {
                    sbm.requestAddTileService(
                        ComponentName(context, SleepTimerTileService::class.java),
                        "Hẹn giờ ngủ",
                        Icon.createWithResource(context, R.drawable.ic_tile_sleep),
                        context.mainExecutor,
                    ) { result ->
                        val msg = when (result) {
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                                "Đã thêm nút Hẹn giờ ngủ vào Thanh điều khiển!"
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                                "Nút Hẹn giờ ngủ đã có sẵn trên Thanh điều khiển."
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED ->
                                "Bạn đã bỏ qua thêm nút. Có thể thêm lại bất cứ lúc nào."
                            else ->
                                "Hãy kéo Thanh điều khiển → Sửa → thêm nút 'Hẹn giờ ngủ'."
                        }
                        onFeedback(msg)
                    }
                    return
                } catch (_: Exception) {
                }
            }
        }
        onFeedback("Vuốt Thanh điều khiển xuống → chọn Sửa → thêm nút 'Hẹn giờ ngủ'")
    }

    private fun componentIntent(pkg: String, cls: String): Intent =
        Intent().setComponent(ComponentName(pkg, cls))

    private fun launchFirstAvailable(context: Context, vararg intents: Intent) {
        for (intent in intents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
    }
}
