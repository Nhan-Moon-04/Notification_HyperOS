package com.nhandev.notificationfix.domain.model

/**
 * Real-time notification & background survival status of one app.
 * Adapts scoring accurately between Xiaomi HyperOS (MILLET + Autostart + Greezer)
 * and Lenovo ZUI / Standard Android (Doze + Standby + Background + Netpolicy).
 */
data class AppStatus(
    val packageName: String,
    val wakeLockAllowed: Boolean = false,
    val runInBackgroundAllowed: Boolean = false,
    val autoStartAllowed: Boolean = false,
    val dozeWhitelisted: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val milletProtected: Boolean = false,
    val standbyActive: Boolean = false,
    val netpolicyWhitelisted: Boolean = false,
    val fullScreenIntentAllowed: Boolean = false,
    val isXiaomiDevice: Boolean = true,
) {
    /** True when all required layers for the current device ROM are applied. */
    val isFullyFixed: Boolean
        get() = if (isXiaomiDevice) {
            wakeLockAllowed && runInBackgroundAllowed && dozeWhitelisted &&
                autoStartAllowed && milletProtected
        } else {
            wakeLockAllowed && runInBackgroundAllowed && dozeWhitelisted &&
                (standbyActive || netpolicyWhitelisted)
        }

    val fixedCount: Int
        get() = if (isXiaomiDevice) {
            listOf(
                milletProtected,
                autoStartAllowed,
                runInBackgroundAllowed,
                dozeWhitelisted,
                wakeLockAllowed,
            ).count { it }
        } else {
            listOf(
                dozeWhitelisted,
                runInBackgroundAllowed,
                wakeLockAllowed,
                standbyActive,
                netpolicyWhitelisted,
            ).count { it }
        }

    val totalCount: Int = 5
}

/** Represents a single fix / restore / diagnostic event in local history. */
data class FixLogEntry(
    val id: Long = System.nanoTime(),
    val packageName: String,
    val appLabel: String,
    val action: FixAction,
    val success: Boolean,
    val message: String = "",
    val timestamp: Long = System.currentTimeMillis(),
)

enum class FixAction {
    FIX_WAKE_LOCK,
    FIX_RUN_IN_BG,
    FIX_AUTO_START,
    FIX_DOZE_WHITELIST,
    FIX_MILLET_PROTECT,
    FIX_GREEZER_LM,
    FIX_NON_FCM_PROTECT,
    FIX_MICROG_PROTECT,
    FIX_LENOVO_ZUI,
    FIX_DEVICE_PROFILE_OPTIMIZE,
    FIX_ZALO_VOIP,
    FIX_SELF_IMMUNITY,
    PING_PUSH_HEARTBEAT,
    START_WATCHDOG_DAEMON,
    SLEEP_TIMER_START,
    SLEEP_TIMER_STOP,
    SLEEP_TIMER_CANCEL,
    RESTORE_WAKE_LOCK,
    RESTORE_RUN_IN_BG,
    RESTORE_AUTO_START,
    RESTORE_DOZE_WHITELIST,
    FIX_ALL,
    RESTORE_ALL,
}

/** Privilege mode available on device. */
enum class PrivilegeMode {
    NONE,
    SHIZUKU,
    ROOT,
}

/** User theme choice persisted locally. */
enum class ThemePreference(val label: String) {
    SYSTEM("Theo hệ thống"),
    LIGHT("Sáng"),
    DARK("Tối"),
}

/**
 * Adaptive battery vs responsiveness profile for background watcher.
 * All profiles are event-driven (ContentObserver + NetworkCallback + Screen events),
 * avoiding high-frequency wake-lock polling loops that drain battery.
 */
enum class WatchdogProfile(
    val label: String,
    val description: String,
    val intervalMinutes: Long,
    val useExactAlarm: Boolean,
    val enableShellDaemon: Boolean,
) {
    ULTRA_SAVER(
        label = "Siêu tiết kiệm pin",
        description = "Chỉ chạy theo sự kiện (mạng / MILLET), kiểm tra dự phòng mỗi 30 phút",
        intervalMinutes = 30L,
        useExactAlarm = false,
        enableShellDaemon = false,
    ),
    BALANCED(
        label = "Cân bằng (Khuyên dùng)",
        description = "Tự nối lại mạng WiFi/4G + bảo vệ microG/Zalo, kiểm tra mỗi 15 phút",
        intervalMinutes = 15L,
        useExactAlarm = false,
        enableShellDaemon = false,
    ),
    BOOST(
        label = "Tăng cường tối đa",
        description = "Thêm lịch đánh thức chính xác 5 phút + daemon shell bảo vệ liên tục",
        intervalMinutes = 5L,
        useExactAlarm = true,
        enableShellDaemon = true,
    ),
}

/** Live health snapshot for push core & messaging apps. */
data class ConnectionHealth(
    val installedMicroGPackages: List<String> = emptyList(),
    val isGmsOrMicroGProtected: Boolean = false,
    val isMicroGAlive: Boolean = false,
    val isZaloInstalled: Boolean = false,
    val isZaloProtected: Boolean = false,
    val isZaloAlive: Boolean = false,
    val isZaloCallReady: Boolean = false,
    val isNetworkOnline: Boolean = true,
    val activeNetworkLabel: String = "Đang kiểm tra",
    val lastCheckTimestamp: Long = 0L,
    val repairCount: Int = 0,
)
