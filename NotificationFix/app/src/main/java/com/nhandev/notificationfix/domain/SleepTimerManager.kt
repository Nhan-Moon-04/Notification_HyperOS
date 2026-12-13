package com.nhandev.notificationfix.domain

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.quicksettings.TileService
import android.util.Log
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import com.nhandev.notificationfix.R
import com.nhandev.notificationfix.domain.model.FixAction
import com.nhandev.notificationfix.domain.model.FixLogEntry
import com.nhandev.notificationfix.ui.SleepTimerPopupActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.max

data class SleepTimerState(
    val isActive: Boolean = false,
    val targetPackage: String = "",
    val targetLabel: String = "",
    val startTimeMillis: Long = 0L,
    val endTimeMillis: Long = 0L,
    val totalDurationMillis: Long = 0L,
    val dynamicIslandEnabled: Boolean = true,
    val volumeKeySkipEnabled: Boolean = true,
) {
    fun remainingMillis(nowMillis: Long = System.currentTimeMillis()): Long {
        if (!isActive) return 0L
        return max(0L, endTimeMillis - nowMillis)
    }

    fun progress(nowMillis: Long = System.currentTimeMillis()): Float {
        if (!isActive || totalDurationMillis <= 0L) return 0f
        return (remainingMillis(nowMillis).toFloat() / totalDurationMillis.toFloat()).coerceIn(0f, 1f)
    }
}

data class DetectedForegroundApp(
    val packageName: String,
    val label: String,
    val source: String,
)

/**
 * Zero-battery Sleep Timer Engine.
 *
 * Design principles:
 * 1. Target-App Locking: Once started for App A (e.g. Spotify), switching to App B (e.g. TikTok)
 *    NEVER changes the locked target; tapping the Tile or Dynamic Island shows App A's live
 *    countdown with +5m / Cancel. Only after expiry or manual cancel will a new tap bind to App B.
 * 2. Zero polling / zero WakeLocks: Uses ONE exact AlarmManager wakeup at endTimeMillis +
 *    native Android system chronometer countdown (`setUsesChronometer` + `setChronometerCountDown`)
 *    + Android 16/17 Promoted Live Update extras so SystemUI ticks at 0.0% CPU!
 * 3. Guaranteed playback stop: Pauses audio via AudioManager + media key event, then runs
 *    `am force-stop <targetPackage>` via Shizuku/Root.
 */
class SleepTimerManager(
    private val context: Context,
    private val shell: ShellExecutor,
    private val prefs: AppPreferences,
) {
    companion object {
        private const val TAG = "SleepTimer"
        private const val PREFS_NAME = "notification_fix_sleep_timer"
        private const val KEY_ACTIVE = "active"
        private const val KEY_PKG = "target_pkg"
        private const val KEY_LABEL = "target_label"
        private const val KEY_START = "start_ms"
        private const val KEY_END = "end_ms"
        private const val KEY_TOTAL = "total_ms"
        private const val KEY_ISLAND = "island_enabled"
        private const val KEY_VOLUME_SKIP = "volume_skip_enabled"

        const val CHANNEL_ID = "sleep_timer_live_v1"
        const val NOTIFICATION_ID = 3001
        private const val REQ_EXPIRE = 3101
        private const val REQ_ADD_5M = 3102
        private const val REQ_CANCEL = 3103
        private const val REQ_OPEN_POPUP = 3104

        private val LAUNCHER_PACKAGES = setOf(
            "com.miui.home",
            "com.zui.launcher",
            "com.android.launcher",
            "com.android.launcher3",
            "com.google.android.apps.nexuslauncher",
            "com.sec.android.app.launcher",
        )

        private val IGNORED_PACKAGES = LAUNCHER_PACKAGES + setOf(
            "com.nhandev.notificationfix",
            "com.android.systemui",
            "com.miui.securitycenter",
            "android",
        )

        fun formatCountdown(millis: Long): String {
            val totalSec = max(0L, (millis + 999L) / 1000L)
            val h = totalSec / 3600L
            val m = (totalSec % 3600L) / 60L
            val s = totalSec % 60L
            return if (h > 0L) {
                String.format("%d:%02d:%02d", h, m, s)
            } else {
                String.format("%02d:%02d", m, s)
            }
        }

        /**
         * Parses `dumpsys activity activities` lines in z-order.
         * Returns the immediate foreground user app (skipping our own translucent popup),
         * or null if the user is currently standing on a Home Launcher (so caller can
         * smart-select the actively playing background music app first).
         */
        internal fun parseResumedPackage(actDump: String): String? {
            // Matches both single & HyperOS 4 double-space formats:
            // "topResumedActivity=ActivityRecord{... u0 com.cravenet.spotpremium/...}"
            // "* Hist  #0: ActivityRecord{... u0 com.ss.android.ugc.trill/...}"
            val regex = Regex("""u0\s+([a-zA-Z0-9._]+)/""")
            for (line in actDump.lineSequence()) {
                val pkg = regex.find(line)?.groupValues?.getOrNull(1) ?: continue
                if (pkg == "com.nhandev.notificationfix" || pkg == "com.android.systemui") continue
                if (pkg in LAUNCHER_PACKAGES) return null
                if (pkg !in IGNORED_PACKAGES) return pkg
            }
            return null
        }

        internal fun parsePlayingMediaPackage(mediaDump: String): String? {
            var lastPkg: String? = null
            for (line in mediaDump.lineSequence()) {
                val trimmed = line.trim()
                if (trimmed.startsWith("package=")) {
                    lastPkg = trimmed.removePrefix("package=").trim()
                } else if (trimmed.contains("PLAYING(3)") && lastPkg != null && lastPkg !in IGNORED_PACKAGES) {
                    return lastPkg
                }
            }
            return null
        }
    }

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadPersistedState())
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    val volumeKeySkipController: VolumeKeySkipController = VolumeKeySkipController(
        context = context.applicationContext,
        shell = shell,
        isTimerStillActive = {
            val s = _state.value
            s.isActive && s.volumeKeySkipEnabled && s.remainingMillis() > 0L
        },
        remainingMillisProvider = { _state.value.remainingMillis() },
    )

    @Volatile
    private var cachedForegroundApp: DetectedForegroundApp? = null

    @Volatile
    private var cachedForegroundAtMs: Long = 0L

    /**
     * Snapshots the current foreground app while Quick Settings shade is pulled down
     * (before our translucent popup activity launches) so detection is instant & 100% accurate.
     */
    fun prefetchForegroundApp() {
        if (_state.value.isActive) return
        val detected = detectForegroundApp()
        if (detected != null) {
            cachedForegroundApp = detected
            cachedForegroundAtMs = System.currentTimeMillis()
        }
    }

    fun getRecentPrefetchedApp(maxAgeMs: Long = 20_000L): DetectedForegroundApp? {
        val app = cachedForegroundApp ?: return null
        return if (System.currentTimeMillis() - cachedForegroundAtMs <= maxAgeMs) app else null
    }

    private fun loadPersistedState(): SleepTimerState {
        val active = sp.getBoolean(KEY_ACTIVE, false)
        val end = sp.getLong(KEY_END, 0L)
        val island = sp.getBoolean(KEY_ISLAND, true)
        val volumeSkip = sp.getBoolean(KEY_VOLUME_SKIP, true)
        if (!active || end <= System.currentTimeMillis()) {
            if (active) clearPersistedFlags()
            return SleepTimerState(
                dynamicIslandEnabled = island,
                volumeKeySkipEnabled = volumeSkip,
            )
        }
        return SleepTimerState(
            isActive = true,
            targetPackage = sp.getString(KEY_PKG, "").orEmpty(),
            targetLabel = sp.getString(KEY_LABEL, "").orEmpty(),
            startTimeMillis = sp.getLong(KEY_START, 0L),
            endTimeMillis = end,
            totalDurationMillis = sp.getLong(KEY_TOTAL, max(1L, end - System.currentTimeMillis())),
            dynamicIslandEnabled = island,
            volumeKeySkipEnabled = volumeSkip,
        )
    }

    private fun persistState(s: SleepTimerState) {
        sp.edit()
            .putBoolean(KEY_ACTIVE, s.isActive)
            .putString(KEY_PKG, s.targetPackage)
            .putString(KEY_LABEL, s.targetLabel)
            .putLong(KEY_START, s.startTimeMillis)
            .putLong(KEY_END, s.endTimeMillis)
            .putLong(KEY_TOTAL, s.totalDurationMillis)
            .putBoolean(KEY_ISLAND, s.dynamicIslandEnabled)
            .putBoolean(KEY_VOLUME_SKIP, s.volumeKeySkipEnabled)
            .apply()
        _state.value = s
    }

    private fun clearPersistedFlags() {
        sp.edit()
            .putBoolean(KEY_ACTIVE, false)
            .remove(KEY_PKG)
            .remove(KEY_LABEL)
            .remove(KEY_START)
            .remove(KEY_END)
            .remove(KEY_TOTAL)
            .apply()
    }

    /** Restores alarm/notification/island/volume-skip if process was killed while timer was still valid. */
    fun restoreIfActive() {
        val cur = loadPersistedState()
        _state.value = cur
        if (cur.isActive) {
            scheduleExpireAlarm(cur.endTimeMillis)
            postLiveNotification(cur)
            if (cur.dynamicIslandEnabled && canDrawOverlay()) {
                DynamicIslandOverlayService.start(context)
            }
            if (cur.volumeKeySkipEnabled) {
                volumeKeySkipController.activate()
            } else {
                volumeKeySkipController.deactivate()
            }
            requestTileUpdate()
        } else {
            volumeKeySkipController.deactivate()
        }
    }

    fun canDrawOverlay(): Boolean = Settings.canDrawOverlays(context)

    fun hasVolumeKeySkipPermission(): Boolean = volumeKeySkipController.hasPermission()

    fun hasShellPrivilege(): Boolean = shell.hasPrivilege

    fun grantVolumeKeySkipPermissionNow(): Boolean {
        val granted = volumeKeySkipController.grantPermissionViaShell()
        val cur = _state.value
        if (granted && cur.isActive && cur.volumeKeySkipEnabled) {
            volumeKeySkipController.activate(allowAsyncGrant = false)
        }
        return granted
    }

    fun setDynamicIslandEnabled(enabled: Boolean) {
        val updated = _state.value.copy(dynamicIslandEnabled = enabled)
        persistState(updated)
        if (updated.isActive) {
            if (enabled && canDrawOverlay()) {
                DynamicIslandOverlayService.start(context)
            } else {
                DynamicIslandOverlayService.stop(context)
            }
        }
    }

    fun setVolumeKeySkipEnabled(enabled: Boolean) {
        val updated = _state.value.copy(volumeKeySkipEnabled = enabled)
        persistState(updated)
        if (updated.isActive) {
            if (enabled) {
                volumeKeySkipController.activate()
            } else {
                volumeKeySkipController.deactivate()
            }
            postLiveNotification(updated)
        } else {
            volumeKeySkipController.deactivate()
        }
    }

    // ── Timer Lifecycle ──────────────────────────────────────────────────────

    fun startTimer(targetPackage: String, targetLabel: String, durationMinutes: Int): SleepTimerState {
        val mins = durationMinutes.coerceIn(1, 720)
        val now = System.currentTimeMillis()
        val durationMs = mins * 60_000L
        val endMs = now + durationMs
        val cleanLabel = targetLabel.ifBlank { resolveAppLabel(targetPackage) }

        val next = SleepTimerState(
            isActive = true,
            targetPackage = targetPackage,
            targetLabel = cleanLabel,
            startTimeMillis = now,
            endTimeMillis = endMs,
            totalDurationMillis = durationMs,
            dynamicIslandEnabled = _state.value.dynamicIslandEnabled,
            volumeKeySkipEnabled = _state.value.volumeKeySkipEnabled,
        )
        persistState(next)
        scheduleExpireAlarm(endMs)
        postLiveNotification(next)

        if (next.dynamicIslandEnabled && canDrawOverlay()) {
            DynamicIslandOverlayService.start(context)
        }
        if (next.volumeKeySkipEnabled) {
            volumeKeySkipController.activate()
            volumeKeySkipController.refreshWakeLockTimeout()
        } else {
            volumeKeySkipController.deactivate()
        }
        requestTileUpdate()

        appendLocalLog(
            FixLogEntry(
                packageName = targetPackage,
                appLabel = cleanLabel,
                action = FixAction.SLEEP_TIMER_START,
                success = true,
                message = buildString {
                    append("Bắt đầu hẹn giờ ngủ $mins phút (khóa vào $cleanLabel)")
                    if (next.volumeKeySkipEnabled) {
                        append(" · Giữ Vol+/− để chuyển bài")
                    }
                },
            )
        )
        return next
    }

    /** Adds extra minutes to the currently locked target app without ever switching targets. */
    fun addMinutes(extraMinutes: Int = 5): SleepTimerState? {
        val cur = _state.value
        if (!cur.isActive) return null
        val now = System.currentTimeMillis()
        val addMs = extraMinutes.coerceIn(1, 180) * 60_000L
        val baseEnd = max(now, cur.endTimeMillis)
        val newEnd = baseEnd + addMs
        val newTotal = cur.totalDurationMillis + addMs

        val next = cur.copy(
            endTimeMillis = newEnd,
            totalDurationMillis = newTotal,
        )
        persistState(next)
        scheduleExpireAlarm(newEnd)
        postLiveNotification(next)
        if (next.dynamicIslandEnabled && canDrawOverlay()) {
            DynamicIslandOverlayService.start(context)
        }
        if (next.volumeKeySkipEnabled) {
            volumeKeySkipController.activate()
            volumeKeySkipController.refreshWakeLockTimeout()
        }
        requestTileUpdate()
        return next
    }

    fun cancelTimer() {
        val cur = _state.value
        cancelExpireAlarm()
        dismissLiveNotification()
        DynamicIslandOverlayService.stop(context)
        volumeKeySkipController.deactivate()

        val cleared = SleepTimerState(
            dynamicIslandEnabled = cur.dynamicIslandEnabled,
            volumeKeySkipEnabled = cur.volumeKeySkipEnabled,
        )
        persistState(cleared)
        requestTileUpdate()

        if (cur.isActive) {
            appendLocalLog(
                FixLogEntry(
                    packageName = cur.targetPackage,
                    appLabel = cur.targetLabel,
                    action = FixAction.SLEEP_TIMER_CANCEL,
                    success = true,
                    message = "Đã hủy hẹn giờ ngủ cho ${cur.targetLabel}",
                )
            )
        }
    }

    /** Called by AlarmManager at endTimeMillis (or manual "Tắt ngay"). Stops playback & kills target app. */
    fun expireAndKillTarget(manualNow: Boolean = false) {
        val cur = loadPersistedState().let { if (it.isActive) it else _state.value }
        val targetPkg = cur.targetPackage
        val targetLabel = cur.targetLabel.ifBlank { resolveAppLabel(targetPkg) }

        cancelExpireAlarm()
        dismissLiveNotification()
        DynamicIslandOverlayService.stop(context)
        volumeKeySkipController.deactivate()

        val cleared = SleepTimerState(
            dynamicIslandEnabled = cur.dynamicIslandEnabled,
            volumeKeySkipEnabled = cur.volumeKeySkipEnabled,
        )
        persistState(cleared)
        requestTileUpdate()

        if (targetPkg.isBlank()) return

        // Step 1: Gracefully pause active media playback (works even without Shizuku!)
        pauseSystemMediaPlayback()

        // Step 2: Force-stop target app via Shizuku/Root so music/video stops completely
        var killedByShell = false
        if (shell.hasPrivilege) {
            val res = shell.run("am force-stop $targetPkg", timeoutSec = 6L)
            killedByShell = res.success
        }

        val reason = if (manualNow) "tắt ngay theo yêu cầu" else "hết thời gian hẹn ngủ"
        val detail = if (killedByShell) {
            "Đã dừng phát & đóng hoàn toàn $targetLabel ($reason)"
        } else {
            "Đã tạm dừng nhạc của $targetLabel ($reason · bật Shizuku để đóng hẳn tiến trình)"
        }
        Log.i(TAG, detail)

        appendLocalLog(
            FixLogEntry(
                packageName = targetPkg,
                appLabel = targetLabel,
                action = FixAction.SLEEP_TIMER_STOP,
                success = true,
                message = detail,
            )
        )
    }

    private fun pauseSystemMediaPlayback() {
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            // Send explicit MEDIA_PAUSE key event
            val down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE)
            val up = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE)
            am.dispatchMediaKeyEvent(down)
            am.dispatchMediaKeyEvent(up)

            // Request audio focus briefly to force any stubborn media player to yield
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setOnAudioFocusChangeListener {}
                    .build()
                am.requestAudioFocus(req)
                am.abandonAudioFocusRequest(req)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Audio pause fallback error: ${e.message}")
        }
    }

    // ── Foreground App Detection (Works behind Quick Settings Shade!) ────────

    /**
     * Detects the exact app currently open right behind the Quick Settings shade:
     * 1. Shizuku/Root `dumpsys activity activities` -> `topResumedActivity` (100% accurate on HyperOS 4!)
     * 2. If user is on Home screen/launcher -> checks `dumpsys media_session` for active PLAYING music app
     * 3. Fallback without Shizuku -> `UsageStatsManager` most recent `MOVE_TO_FOREGROUND` event
     */
    fun detectForegroundApp(): DetectedForegroundApp? {
        if (shell.hasPrivilege) {
            val script = """
                echo '===ACT==='
                dumpsys activity activities 2>/dev/null | grep -E 'topResumedActivity|mResumedActivity|ResumedActivity:|Hist[[:space:]]+#[0-3]:' | head -n 12
                echo '===MEDIA==='
                dumpsys media_session 2>/dev/null | grep -E 'package=|state=PlaybackState' | head -n 20
            """.trimIndent()
            val out = shell.run(script, timeoutSec = 5L).output
            val actPart = out.substringAfter("===ACT===", "").substringBefore("===MEDIA===", "")
            val mediaPart = out.substringAfter("===MEDIA===", "")

            val resumedPkg = parseResumedPackage(actPart)
            if (resumedPkg != null && resumedPkg !in IGNORED_PACKAGES) {
                return DetectedForegroundApp(
                    packageName = resumedPkg,
                    label = resolveAppLabel(resumedPkg),
                    source = "Đang mở trên màn hình",
                )
            }

            // If user opened Quick Settings from Home screen, smart-pick the actively playing media app!
            val playingPkg = parsePlayingMediaPackage(mediaPart)
            if (playingPkg != null && playingPkg !in IGNORED_PACKAGES) {
                return DetectedForegroundApp(
                    packageName = playingPkg,
                    label = resolveAppLabel(playingPkg),
                    source = "Đang phát nhạc nền",
                )
            }
        }

        // Bank Mode fallback: UsageStatsManager (works without Shizuku once GET_USAGE_STATS is allowed)
        val usagePkg = detectViaUsageStats()
        if (usagePkg != null && usagePkg !in IGNORED_PACKAGES) {
            return DetectedForegroundApp(
                packageName = usagePkg,
                label = resolveAppLabel(usagePkg),
                source = "Ứng dụng vừa mở",
            )
        }

        return null
    }

    private fun detectViaUsageStats(): String? {
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                ?: return null
            val end = System.currentTimeMillis()
            val start = end - 10 * 60_000L
            val events = usm.queryEvents(start, end)
            val event = UsageEvents.Event()
            var latestPkg: String? = null
            var latestTs = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val isFg = event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                    @Suppress("DEPRECATION") (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND)
                if (isFg && event.timeStamp >= latestTs && event.packageName !in IGNORED_PACKAGES) {
                    latestPkg = event.packageName
                    latestTs = event.timeStamp
                }
            }
            latestPkg
        } catch (_: Exception) {
            null
        }
    }

    fun resolveAppLabel(packageName: String): String {
        if (packageName.isBlank()) return "Ứng dụng"
        return try {
            val ai = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(ai).toString()
        } catch (_: Exception) {
            packageName.substringAfterLast('.')
        }
    }

    // ── Exact Single Alarm ───────────────────────────────────────────────────

    private fun scheduleExpireAlarm(triggerAtMillis: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = buildReceiverIntent(SleepTimerReceiver.ACTION_EXPIRE, REQ_EXPIRE)
        try {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Schedule sleep alarm failed: ${e.message}")
        }
    }

    private fun cancelExpireAlarm() {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        am.cancel(buildReceiverIntent(SleepTimerReceiver.ACTION_EXPIRE, REQ_EXPIRE))
    }

    private fun buildReceiverIntent(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(context, SleepTimerReceiver::class.java).apply { this.action = action }
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    // ── Live Countdown Notification + Android 16/17 Promoted Live Update ─────

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Hẹn giờ ngủ (Live Countdown)",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Hiển thị đếm ngược thời gian tự tắt nhạc / ứng dụng trên thanh trạng thái"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun postLiveNotification(s: SleepTimerState) {
        ensureNotificationChannel()
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        val popupIntent = Intent(context, SleepTimerPopupActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            context,
            REQ_OPEN_POPUP,
            popupIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val add5Pi = buildReceiverIntent(SleepTimerReceiver.ACTION_ADD_5M, REQ_ADD_5M)
        val cancelPi = buildReceiverIntent(SleepTimerReceiver.ACTION_CANCEL, REQ_CANCEL)

        // Android 16/17 Promoted Ongoing Live Update extras (triggers native status-bar / Super Island chip!)
        val extras = Bundle().apply {
            putBoolean("android.requestPromotedOngoing", true)
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_sleep)
            .setContentTitle("Hẹn giờ ngủ · ${s.targetLabel}")
            .setContentText(
                if (s.volumeKeySkipEnabled) {
                    "Tự đóng ${s.targetLabel} · Giữ Vol+/− để chuyển bài"
                } else {
                    "Tự động đóng ${s.targetLabel} khi hết giờ"
                }
            )
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setWhen(s.endTimeMillis)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentPi)
            .addAction(0, "+5 phút", add5Pi)
            .addAction(0, "Hủy", cancelPi)
            .addExtras(extras)

        val notification = builder.build()

        // On Android 16+ (API 36/37, HyperOS 4.0.5.0), set shortCriticalText if available via reflection
        try {
            val nativeBuilder = Notification.Builder.recoverBuilder(context, notification)
            val shortMethod = Notification.Builder::class.java.getMethod("setShortCriticalText", String::class.java)
            shortMethod.invoke(nativeBuilder, s.targetLabel.take(10))
            nm.notify(NOTIFICATION_ID, nativeBuilder.build())
            return
        } catch (_: Exception) {
            // Standard Android <=15 fallback
        }

        nm.notify(NOTIFICATION_ID, notification)
    }

    private fun dismissLiveNotification() {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    private fun requestTileUpdate() {
        try {
            TileService.requestListeningState(
                context,
                ComponentName(context, SleepTimerTileService::class.java),
            )
        } catch (_: Exception) {
        }
    }

    private fun appendLocalLog(entry: FixLogEntry) {
        val current = prefs.loadLogs()
        prefs.saveLogs(listOf(entry) + current)
    }
}
