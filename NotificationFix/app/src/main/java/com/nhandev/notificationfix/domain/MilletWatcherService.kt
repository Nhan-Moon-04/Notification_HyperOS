package com.nhandev.notificationfix.domain

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import com.nhandev.notificationfix.MainActivity
import com.nhandev.notificationfix.NotificationFixApp
import com.nhandev.notificationfix.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Ultra-Low-Battery Event-Driven Guardian Service (v6.0).
 *
 * Unlike legacy 30-45s WakeLock polling loops (which drained battery and triggered
 * HyperOS 4 / Lenovo ZUI abnormal-drain killers), this service stays at ~0% CPU
 * and reacts ONLY to real system transitions:
 * 1. ContentObserver on MILLET_NO_RESTRICT_APP (Xiaomi) -> <50ms instant self-heal
 * 2. ConnectivityManager.NetworkCallback -> debounced reconnect nudge for microG MCS & Zalo TCP
 *    whenever WiFi <-> 4G/5G switches or network returns
 * 3. Screen OFF / Doze transition -> ensures volatile Greezer/MILLET shields are armed before sleep
 * 4. Low-frequency AlarmManager backup (15m/30m in Balanced/Ultra Saver) -> minimal wakeups
 */
class MilletWatcherService : Service() {

    companion object {
        private const val TAG = "NotificationGuardian"
        const val CHANNEL_ID = "millet_watcher_silent_v2"
        private const val NOTIFICATION_ID = 2001
        private const val MILLET_KEY = "MILLET_NO_RESTRICT_APP"
        const val ACTION_MAINTENANCE_PING = "com.nhandev.notificationfix.ACTION_MAINTENANCE_PING"

        private val _isRunningFlow = MutableStateFlow(false)
        val isRunningFlow: StateFlow<Boolean> = _isRunningFlow.asStateFlow()

        @Volatile
        private var isExplicitlyStopped = false

        fun start(context: Context, maintenancePing: Boolean = false) {
            isExplicitlyStopped = false
            val intent = Intent(context, MilletWatcherService::class.java).apply {
                if (maintenancePing) action = ACTION_MAINTENANCE_PING
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "startForegroundService deferred (${e.message}), scheduling alarm fallback")
                scheduleServiceResurrection(context, 1500L)
            }
        }

        fun stop(context: Context) {
            isExplicitlyStopped = true
            WatchdogAlarmReceiver.cancelPeriodicCheck(context)
            context.stopService(Intent(context, MilletWatcherService::class.java))
        }

        fun canWriteSettings(context: Context): Boolean = Settings.System.canWrite(context)

        fun scheduleServiceResurrection(context: Context, delayMs: Long = 1500L) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val restartIntent = Intent(context, WatchdogAlarmReceiver::class.java).apply {
                action = WatchdogAlarmReceiver.ACTION_RESTART_SERVICE
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                1002,
                restartIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val triggerAt = SystemClock.elapsedRealtime() + delayMs
            try {
                val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
                if (canExact) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Resurrection alarm failed: ${e.message}")
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var milletObserver: ContentObserver? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var powerReceiver: BroadcastReceiver? = null

    private var networkDebounceJob: Job? = null
    @Volatile
    private var lastMilletWriteMs: Long = 0L
    @Volatile
    private var lastMaintenanceMs: Long = 0L
    @Volatile
    private var lastNotificationText: String = ""

    private val container get() = NotificationFixApp.from(applicationContext).container

    override fun onCreate() {
        super.onCreate()
        isExplicitlyStopped = false
        _isRunningFlow.value = true

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Bảo vệ thông báo theo sự kiện · Tiết kiệm pin"))

        registerMilletObserver()
        registerNetworkCallback()
        registerPowerReceiver()
        WatchdogAlarmReceiver.schedulePeriodicCheck(applicationContext)

        serviceScope.launch {
            runMaintenance(reason = "khởi động", forcePushPing = false)
        }
        Log.i(TAG, "Event-driven NotificationGuardian active")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        isExplicitlyStopped = false
        _isRunningFlow.value = true
        if (intent?.action == ACTION_MAINTENANCE_PING) {
            serviceScope.launch {
                runMaintenance(reason = "định kỳ", forcePushPing = true)
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (!isExplicitlyStopped && container.prefs.isWatcherEnabled) {
            scheduleServiceResurrection(applicationContext, 1500L)
        }
    }

    override fun onDestroy() {
        _isRunningFlow.value = false
        unregisterMilletObserver()
        unregisterNetworkCallback()
        unregisterPowerReceiver()
        networkDebounceJob?.cancel()
        serviceScope.cancel()

        if (!isExplicitlyStopped && container.prefs.isWatcherEnabled) {
            scheduleServiceResurrection(applicationContext, 2000L)
        }
        super.onDestroy()
    }

    // ── Event 1: MILLET ContentObserver (Xiaomi HyperOS instant repair) ──────

    private fun registerMilletObserver() {
        if (!container.deviceProfileManager.detectDeviceProfile().supportsMillet) return
        try {
            val uri = Settings.System.getUriFor(MILLET_KEY)
            milletObserver = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    super.onChange(selfChange)
                    // Ignore our own write within 2.5s to prevent self-trigger loop
                    if (SystemClock.elapsedRealtime() - lastMilletWriteMs < 2500L) return
                    serviceScope.launch {
                        repairMilletList(countAsRepair = true)
                    }
                }
            }
            contentResolver.registerContentObserver(uri, false, milletObserver!!)
        } catch (e: Exception) {
            Log.w(TAG, "ContentObserver registration skipped: ${e.message}")
        }
    }

    private fun unregisterMilletObserver() {
        milletObserver?.let {
            runCatching { contentResolver.unregisterContentObserver(it) }
            milletObserver = null
        }
    }

    // ── Event 2: Network Transitions (WiFi <-> 4G/5G reconnect for microG/Zalo) ─

    private fun registerNetworkCallback() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // Debounce 6s so rapid WiFi/5G handoffs only trigger ONE clean reconnect nudge
                networkDebounceJob?.cancel()
                networkDebounceJob = serviceScope.launch {
                    delay(6_000L)
                    runMaintenance(reason = "chuyển mạng", forcePushPing = true)
                }
            }
        }
        try {
            cm.registerNetworkCallback(request, cb)
            networkCallback = cb
        } catch (e: Exception) {
            Log.w(TAG, "NetworkCallback registration failed: ${e.message}")
        }
    }

    private fun unregisterNetworkCallback() {
        val cb = networkCallback ?: return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        runCatching { cm?.unregisterNetworkCallback(cb) }
        networkCallback = null
    }

    // ── Event 3: Screen OFF / Doze Transition (Zero WakeLock overhead) ───────

    private fun registerPowerReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                // Rate-limit to at most once every 3 minutes to keep battery drain near zero
                if (SystemClock.elapsedRealtime() - lastMaintenanceMs < 180_000L) return
                serviceScope.launch {
                    runMaintenance(reason = "tiết kiệm pin", forcePushPing = false)
                }
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(receiver, filter)
            }
            powerReceiver = receiver
        } catch (e: Exception) {
            Log.w(TAG, "PowerReceiver register failed: ${e.message}")
        }
    }

    private fun unregisterPowerReceiver() {
        powerReceiver?.let {
            runCatching { unregisterReceiver(it) }
            powerReceiver = null
        }
    }

    // ── Lightweight Batched Maintenance ──────────────────────────────────────

    private fun runMaintenance(reason: String, forcePushPing: Boolean) {
        try {
            lastMaintenanceMs = SystemClock.elapsedRealtime()
            val profile = container.deviceProfileManager.detectDeviceProfile()

            // 1. Ensure MILLET whitelist (Xiaomi HyperOS — works even in Bank Mode via WRITE_SETTINGS)
            if (profile.supportsMillet) {
                repairMilletList(countAsRepair = false)
            }

            // 2. If Shizuku or Root is available, batch volatile Greezer + push health in ONE fork
            if (container.shell.hasPrivilege) {
                if (profile.supportsGreezer) {
                    val pushPkgs = container.fixEngine.getInstalledPushCorePackages()
                    val cmds = mutableListOf(
                        "dumpsys greezer IM GMS disable 2>/dev/null",
                        "dumpsys greezer IM APP disable ${FixEngine.SELF_PACKAGE} 2>/dev/null",
                        "dumpsys greezer LM add ${FixEngine.SELF_PACKAGE} 2>/dev/null",
                    )
                    for (p in pushPkgs) {
                        cmds += "dumpsys greezer LM add $p 2>/dev/null"
                    }
                    if (container.fixEngine.isPackageInstalled(FixEngine.ZALO_PACKAGE)) {
                        cmds += "dumpsys greezer IM APP disable ${FixEngine.ZALO_PACKAGE} 2>/dev/null"
                        cmds += "dumpsys greezer LM add ${FixEngine.ZALO_PACKAGE} 2>/dev/null"
                    }
                    container.shell.runBatch(cmds, timeoutSec = 8L)
                }

                if (forcePushPing) {
                    container.fixEngine.pingPushConnections()
                }
            }

            container.prefs.lastCheckTimestamp = System.currentTimeMillis()
            val modeLabel = container.prefs.getWatchdogProfile().label
            val statusLine = "Đang bảo vệ · $modeLabel · ${profile.badgeLabel}"
            if (statusLine != lastNotificationText) {
                lastNotificationText = statusLine
                updateNotification(statusLine)
            }
            Log.d(TAG, "Maintenance complete ($reason)")
        } catch (e: Exception) {
            Log.w(TAG, "Maintenance error ($reason): ${e.message}")
        }
    }

    private fun repairMilletList(countAsRepair: Boolean) {
        val protected = ProtectedAppsStorage.getProtectedPackages(applicationContext)
        val current = container.fixEngine.readMilletList()
        val missing = protected.filter { !current.contains(it) && container.fixEngine.isPackageInstalled(it) }
        if (missing.isEmpty()) return

        lastMilletWriteMs = SystemClock.elapsedRealtime()
        val ok = container.fixEngine.ensureMilletBatch(missing)
        if (ok && countAsRepair) {
            container.prefs.incrementRepairCount()
            Log.i(TAG, "Auto-repaired MILLET after PowerKeeper change: ${missing.joinToString()}")
        }
    }

    // ── Silent Foreground Notification ───────────────────────────────────────

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Bảo vệ chạy ngầm ẩn",
                NotificationManager.IMPORTANCE_MIN,
            ).apply {
                description = "Giữ kết nối Zalo, microG & thông báo ổn định với mức tiêu thụ pin thấp nhất"
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("NotificationFix")
            .setContentText(statusText)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setShowWhen(false)
            .setContentIntent(pi)
            .build()
    }

    private fun updateNotification(statusText: String) {
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildNotification(statusText))
    }
}
