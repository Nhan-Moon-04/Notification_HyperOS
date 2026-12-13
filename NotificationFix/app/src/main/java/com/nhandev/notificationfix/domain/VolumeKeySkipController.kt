package com.nhandev.notificationfix.domain

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.KeyEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.lang.reflect.Method
import java.lang.reflect.Proxy

enum class VolumeLongPressAction {
    NONE,
    NEXT,
    PREVIOUS,
}

internal data class EvdevVolumeEvent(
    val keyCode: Int,
    val isDown: Boolean,
)

/**
 * Pure parsers for `getevent -pl` (device discovery) and `getevent -ql <dev>` (live key stream).
 * Kept pure Kotlin so every Xiaomi/Lenovo/AOSP output format is unit-tested in JVM JUnit.
 */
internal object EvdevVolumeParser {
    private val DEVICE_LINE_REGEX = Regex("""add device \d+:\s*(/dev/input/event\d+)""")

    fun parseVolumeKeyDevicePaths(geteventPlOutput: String): List<String> {
        val result = LinkedHashSet<String>()
        var currentDevice: String? = null
        var inKeySection = false

        for (rawLine in geteventPlOutput.lineSequence()) {
            val trimmed = rawLine.trim()
            val devMatch = DEVICE_LINE_REGEX.find(trimmed)
            if (devMatch != null) {
                currentDevice = devMatch.groupValues[1]
                inKeySection = false
                continue
            }
            if (trimmed.startsWith("KEY (0001):")) {
                inKeySection = true
            } else if (
                trimmed.startsWith("ABS (") ||
                trimmed.startsWith("REL (") ||
                trimmed.startsWith("SW (") ||
                trimmed.startsWith("MSC (") ||
                trimmed.startsWith("LED (") ||
                trimmed.startsWith("input props:")
            ) {
                inKeySection = false
            }

            if (currentDevice != null && (trimmed.contains("KEY_VOLUMEUP") || trimmed.contains("KEY_VOLUMEDOWN"))) {
                result.add(currentDevice)
            } else if (
                currentDevice != null &&
                inKeySection &&
                Regex("""\b007[23]\b""").containsMatchIn(trimmed)
            ) {
                result.add(currentDevice)
            }
        }
        return result.take(4)
    }

    /**
     * Parses a single line from `getevent -ql /dev/input/eventX` (or numeric `getevent -q`):
     * - `EV_KEY       KEY_VOLUMEUP         DOWN`
     * - `EV_KEY       KEY_VOLUMEDOWN       UP`
     * - `/dev/input/event0: EV_KEY KEY_VOLUMEUP DOWN`
     * - `0001 0073 00000001` (hex fallback)
     *
     * Ignores `REPEAT` (`00000002`) and non-volume lines.
     */
    fun parseGetEventLine(line: String): EvdevVolumeEvent? {
        val cleaned = line.substringAfter(':', line).trim()
        if (cleaned.isEmpty()) return null
        val tokens = cleaned.split(Regex("""\s+"""))
        if (tokens.size < 3) return null

        val type = tokens[0]
        val code = tokens[1]
        val value = tokens[2]

        val isEvKey = type == "EV_KEY" || type == "0001"
        if (!isEvKey) return null

        val keyCode = when (code) {
            "KEY_VOLUMEUP", "0073" -> VolumeKeyGestureTracker.KEYCODE_VOLUME_UP
            "KEY_VOLUMEDOWN", "0072" -> VolumeKeyGestureTracker.KEYCODE_VOLUME_DOWN
            else -> return null
        }

        val isDown = when (value) {
            "DOWN", "00000001", "1" -> true
            "UP", "00000000", "0" -> false
            else -> return null // Ignore REPEAT / 00000002
        }

        return EvdevVolumeEvent(keyCode = keyCode, isDown = isDown)
    }

    /**
     * Checks whether `currentVol` shifted by a single hardware volume step in the pressed key's
     * direction. Handles both standard Android 15-step (`±1`) and Xiaomi HyperOS 150-step (`±10`).
     */
    fun shouldRestoreScreenOffVolume(
        keyCode: Int,
        baselineVol: Int,
        currentVol: Int,
        maxVol: Int,
    ): Boolean {
        if (baselineVol < 0 || currentVol == baselineVol) return false
        val maxSingleStep = (maxVol / 5).coerceAtLeast(2)
        return when (keyCode) {
            VolumeKeyGestureTracker.KEYCODE_VOLUME_UP ->
                currentVol > baselineVol && (currentVol - baselineVol) <= maxSingleStep
            VolumeKeyGestureTracker.KEYCODE_VOLUME_DOWN ->
                currentVol < baselineVol && (baselineVol - currentVol) <= maxSingleStep
            else -> false
        }
    }
}

/**
 * Pure, deterministic state machine that deduplicates Android's `onVolumeKeyLongPress` callback stream.
 *
 * Uses monotonic `elapsedRealtime` (`nowMs`) so deep-sleep clock pauses never cause false bounce
 * rejections, and auto-expires `activeKeyCode` if a ROM drops `ACTION_UP` while screen-off.
 */
internal class VolumeKeyGestureTracker(
    private val minTriggerIntervalMs: Long = 250L,
    private val staleHoldTimeoutMs: Long = 1_200L,
) {
    companion object {
        const val KEYCODE_VOLUME_UP = 24
        const val KEYCODE_VOLUME_DOWN = 25
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
    }

    private var activeKeyCode: Int? = null
    private var lastHandledKeyCode: Int = -1
    private var lastHandledDownTime: Long = -1L
    private var lastTriggeredAtMs: Long = -1L
    private var lastEventAtMs: Long = -1L

    fun onKeyEvent(
        action: Int,
        keyCode: Int,
        downTime: Long,
        nowMs: Long,
    ): VolumeLongPressAction {
        if (keyCode != KEYCODE_VOLUME_UP && keyCode != KEYCODE_VOLUME_DOWN) {
            return VolumeLongPressAction.NONE
        }

        if (action == ACTION_UP) {
            if (activeKeyCode == keyCode) {
                activeKeyCode = null
            }
            if (lastHandledKeyCode == keyCode && (downTime <= 0L || downTime == lastHandledDownTime)) {
                lastHandledDownTime = -1L
            }
            lastEventAtMs = nowMs
            return VolumeLongPressAction.NONE
        }

        if (action != ACTION_DOWN) {
            return VolumeLongPressAction.NONE
        }

        // Auto-recover if a previous ACTION_UP was dropped while screen was off
        if (activeKeyCode != null && lastEventAtMs >= 0L && (nowMs - lastEventAtMs) > staleHoldTimeoutMs) {
            activeKeyCode = null
        }

        // Ignore repeats belonging to the same physical button hold
        if (downTime > 0L && downTime == lastHandledDownTime && keyCode == lastHandledKeyCode) {
            lastEventAtMs = nowMs
            return VolumeLongPressAction.NONE
        }
        if (downTime <= 0L && activeKeyCode == keyCode) {
            lastEventAtMs = nowMs
            return VolumeLongPressAction.NONE
        }

        // Bounce protection between consecutive holds
        if (lastTriggeredAtMs >= 0L && (nowMs - lastTriggeredAtMs) in 0L until minTriggerIntervalMs) {
            activeKeyCode = keyCode
            lastHandledKeyCode = keyCode
            if (downTime > 0L) lastHandledDownTime = downTime
            lastEventAtMs = nowMs
            return VolumeLongPressAction.NONE
        }

        activeKeyCode = keyCode
        lastHandledKeyCode = keyCode
        lastHandledDownTime = downTime
        lastTriggeredAtMs = nowMs
        lastEventAtMs = nowMs

        return if (keyCode == KEYCODE_VOLUME_UP) {
            VolumeLongPressAction.NEXT
        } else {
            VolumeLongPressAction.PREVIOUS
        }
    }

    fun reset() {
        activeKeyCode = null
        lastHandledKeyCode = -1
        lastHandledDownTime = -1L
        lastTriggeredAtMs = -1L
        lastEventAtMs = -1L
    }
}

/**
 * Dual-layer, Bank-Mode-safe hardware volume key long-press interceptor for Sleep Timer:
 *
 * 1. **Primary layer (`MediaSessionManager.setOnVolumeKeyLongPressListener`)**:
 *    - Works natively with Screen ON, Lockscreen, and AOD ON (0 volume change, works without Shizuku
 *      once `SET_VOLUME_KEY_LONG_PRESS_LISTENER` is granted).
 * 2. **Deep-Black Screen-Off layer (`getevent -ql` on discovered volume evdev nodes via Shizuku/Root)**:
 *    - On HyperOS 4 / Android 15-16, once AOD turns completely off, `PhoneWindowManager` sends raw
 *      `ACTION_DOWN (repeatCount=0)` + `ACTION_UP` without generating `repeatCount=1`, so
 *      `MediaSessionService` never invokes `onVolumeKeyLongPress` and instead flushes a ±1 volume
 *      step on key release.
 *    - While Sleep Timer is active AND screen is OFF, this layer watches ONLY the physical volume
 *      evdev nodes (`0.0%` CPU blocking kernel `poll()`), triggers `MEDIA_NEXT` / `MEDIA_PREVIOUS`
 *      at 430ms (only if `MediaSessionService` didn't already fire at 400ms), and silently reverts
 *      `MediaSessionService`'s ±1 release flush so volume stays unchanged across unlimited skips.
 *    - Immediately destroyed on `ACTION_SCREEN_ON`, timer expiry, cancel, or toggle-off.
 */
class VolumeKeySkipController(
    private val context: Context,
    private val shell: ShellExecutor,
    private val isTimerStillActive: () -> Boolean,
    private val remainingMillisProvider: () -> Long,
) {
    companion object {
        private const val TAG = "VolumeKeySkip"
        const val PERMISSION_VOLUME_LONG_PRESS =
            "android.permission.SET_VOLUME_KEY_LONG_PRESS_LISTENER"
        private const val LISTENER_INTERFACE_NAME =
            "android.media.session.MediaSessionManager\$OnVolumeKeyLongPressListener"
        private const val WAKELOCK_TAG = "NotificationFix:SleepVolSkip"
        private const val MAX_WAKELOCK_MS = 12 * 60 * 60_000L
        private const val WAKELOCK_GRACE_MS = 5_000L

        // Slightly > Android's 400ms long_press_timeout so MediaSessionService wins whenever AOD is on
        private const val EVDEV_HOLD_DELAY_MS = 430L
        private const val SHARED_SKIP_COOLDOWN_MS = 350L
        private const val RESTORE_CHECK_1_MS = 35L
        private const val RESTORE_CHECK_2_MS = 110L

        @Volatile
        private var hiddenApiExempted = false

        fun ensureHiddenApiExemption() {
            if (hiddenApiExempted) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching {
                    HiddenApiBypass.addHiddenApiExemptions("Landroid/media/session/")
                    hiddenApiExempted = true
                }.onFailure { e ->
                    Log.w(TAG, "HiddenApiBypass exemption failed: ${e.message}")
                }
            } else {
                hiddenApiExempted = true
            }
        }
    }

    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gestureTracker = VolumeKeyGestureTracker()

    @Volatile
    private var desiredActive: Boolean = false

    @Volatile
    private var isRegistered: Boolean = false

    private var cachedSetMethod: Method? = null
    private var cachedListenerInterface: Class<*>? = null
    private var activeProxy: Any? = null
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var screenReceiverRegistered: Boolean = false

    // Shared deduplication timestamp between MediaSessionManager and Evdev layers
    private var lastSkipTriggeredAtMs: Long = -1L

    // Screen-off kernel evdev watcher state (active ONLY while screen is OFF and Shizuku/Root available)
    @Volatile
    private var cachedVolumeDevices: List<String>? = null
    private var evdevGeneration: Int = 0
    private var evdevRunning: Boolean = false
    private val evdevProcesses = mutableListOf<java.lang.Process>()
    private var pendingEvdevHoldRunnable: Runnable? = null
    private var evdevTriggeredHoldKey: Int? = null
    private var evdevBaselineVolume: Int = -1
    private var pendingRestoreAction: (() -> Unit)? = null
    private val pendingRestoreRunnables = mutableListOf<Runnable>()

    private val screenOffWakeLock: PowerManager.WakeLock? by lazy {
        runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG)?.apply {
                setReferenceCounted(false)
            }
        }.getOrNull()
    }

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    synchronized(lock) {
                        if (desiredActive && isRegistered && isTimerStillActive()) {
                            acquireScreenOffWakeLockLocked(forceRefresh = true)
                            startEvdevWatcherLocked()
                        }
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    synchronized(lock) {
                        stopEvdevWatcherLocked()
                        releaseScreenOffWakeLockLocked()
                    }
                }
            }
        }
    }

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    fun hasPermission(): Boolean =
        context.checkSelfPermission(PERMISSION_VOLUME_LONG_PRESS) == PackageManager.PERMISSION_GRANTED

    /**
     * Grants `SET_VOLUME_KEY_LONG_PRESS_LISTENER` via Shizuku/Root once.
     * Because its protectionLevel includes `development`, the grant persists permanently
     * even after Developer Options / Shizuku are turned off (Bank Mode).
     */
    fun grantPermissionViaShell(): Boolean {
        if (hasPermission()) return true
        if (!shell.hasPrivilege) return false
        shell.run("pm grant ${context.packageName} $PERMISSION_VOLUME_LONG_PRESS 2>/dev/null", timeoutSec = 5L)
        return hasPermission()
    }

    /**
     * Enables volume long-press interception. Safe to call from Main or IO thread.
     * If permission is not yet granted and Shizuku/Root is available, auto-grants asynchronously
     * and attaches the listener immediately once granted.
     */
    fun activate(allowAsyncGrant: Boolean = true): Boolean {
        synchronized(lock) {
            desiredActive = true
            if (isRegistered) {
                syncScreenOffProtectionLocked(forceRefresh = true)
                return true
            }
            if (hasPermission()) {
                return registerSystemListenerLocked()
            }
        }

        if (allowAsyncGrant && shell.hasPrivilege) {
            ioScope.launch {
                val granted = grantPermissionViaShell()
                if (granted) {
                    synchronized(lock) {
                        if (desiredActive && !isRegistered && isTimerStillActive()) {
                            registerSystemListenerLocked()
                        }
                    }
                }
            }
        }
        return false
    }

    /** Extends the bounded screen-off WakeLock timeout when user adds +5m / +10m to Sleep Timer. */
    fun refreshWakeLockTimeout() {
        synchronized(lock) {
            if (desiredActive && isRegistered && isTimerStillActive()) {
                syncScreenOffProtectionLocked(forceRefresh = true)
            }
        }
    }

    /** Immediately restores stock Android volume-hold behavior and releases all power/thread/evdev resources. */
    fun deactivate() {
        synchronized(lock) {
            desiredActive = false
            gestureTracker.reset()
            lastSkipTriggeredAtMs = -1L
            unregisterScreenReceiverLocked()
            stopEvdevWatcherLocked()
            releaseScreenOffWakeLockLocked()
            if (isRegistered) {
                unregisterSystemListenerLocked()
            }
            stopWorkerThreadLocked()
        }
    }

    private fun ensureWorkerHandlerLocked(): Handler {
        val existing = workerHandler
        val thread = workerThread
        if (existing != null && thread != null && thread.isAlive) {
            return existing
        }
        val newThread = HandlerThread("NotificationFixVolSkip", Process.THREAD_PRIORITY_URGENT_AUDIO).apply {
            start()
        }
        val newHandler = Handler(newThread.looper)
        workerThread = newThread
        workerHandler = newHandler
        return newHandler
    }

    private fun stopWorkerThreadLocked() {
        val h = workerHandler
        if (h != null) {
            pendingEvdevHoldRunnable?.let { h.removeCallbacks(it) }
            pendingRestoreRunnables.forEach { h.removeCallbacks(it) }
        }
        pendingEvdevHoldRunnable = null
        pendingRestoreRunnables.clear()
        workerHandler = null
        workerThread?.let { t ->
            runCatching { t.quitSafely() }
        }
        workerThread = null
    }

    private fun registerScreenReceiverLocked() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(screenStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(screenStateReceiver, filter)
            }
            screenReceiverRegistered = true
        }.onFailure { e ->
            Log.w(TAG, "Screen receiver registration failed: ${e.message}")
        }
    }

    private fun unregisterScreenReceiverLocked() {
        if (!screenReceiverRegistered) return
        runCatching { context.unregisterReceiver(screenStateReceiver) }
        screenReceiverRegistered = false
    }

    private fun syncScreenOffProtectionLocked(forceRefresh: Boolean = false) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isInteractive = pm?.isInteractive ?: true
        if (!isInteractive) {
            acquireScreenOffWakeLockLocked(forceRefresh = forceRefresh)
            startEvdevWatcherLocked()
        } else {
            stopEvdevWatcherLocked()
            releaseScreenOffWakeLockLocked()
        }
    }

    private fun acquireScreenOffWakeLockLocked(forceRefresh: Boolean = false) {
        val wl = screenOffWakeLock ?: return
        if (!forceRefresh && wl.isHeld) return
        val remaining = remainingMillisProvider().coerceIn(5_000L, MAX_WAKELOCK_MS)
        val timeoutMs = remaining + WAKELOCK_GRACE_MS
        runCatching {
            wl.acquire(timeoutMs)
            Log.d(TAG, "Acquired screen-off WakeLock for ${timeoutMs / 1000L}s (Sleep Timer active)")
        }.onFailure { e ->
            Log.w(TAG, "Failed to acquire screen-off WakeLock: ${e.message}")
        }
    }

    private fun releaseScreenOffWakeLockLocked() {
        val wl = screenOffWakeLock ?: return
        runCatching {
            if (wl.isHeld) {
                wl.release()
                Log.d(TAG, "Released screen-off WakeLock")
            }
        }
    }

    // ── Screen-Off Kernel Evdev Volume Watcher (HyperOS 4 AOD-off fallback) ──

    private fun startEvdevWatcherLocked() {
        if (!shell.hasPrivilege) return
        if (evdevRunning) return // Already discovering or watching

        evdevRunning = true
        val gen = ++evdevGeneration
        val knownDevices = cachedVolumeDevices
        if (knownDevices != null) {
            if (knownDevices.isNotEmpty()) {
                launchEvdevReadersAsync(gen, knownDevices)
            } else {
                evdevRunning = false
            }
            return
        }

        ioScope.launch {
            val out = shell.run("getevent -pl 2>/dev/null", timeoutSec = 4L).output
            val discovered = EvdevVolumeParser.parseVolumeKeyDevicePaths(out)
            synchronized(lock) {
                if (discovered.isNotEmpty()) {
                    cachedVolumeDevices = discovered
                }
                if (gen != evdevGeneration || !desiredActive || !isRegistered || !isTimerStillActive()) {
                    return@launch
                }
                if (discovered.isEmpty()) {
                    evdevRunning = false
                    Log.w(TAG, "No volume evdev devices found via getevent -pl")
                    return@launch
                }
            }
            Log.i(TAG, "Discovered volume evdev nodes: ${discovered.joinToString()}")
            launchEvdevReadersAsync(gen, discovered)
        }
    }

    private fun launchEvdevReadersAsync(gen: Int, devices: List<String>) {
        devices.forEachIndexed { index, devPath ->
            val readerThread = Thread({
                val proc = shell.startProcess(arrayOf("getevent", "-ql", devPath)) ?: return@Thread
                val accepted = synchronized(lock) {
                    if (gen == evdevGeneration && desiredActive && isRegistered && isTimerStillActive()) {
                        evdevProcesses.add(proc)
                        true
                    } else {
                        false
                    }
                }
                if (!accepted) {
                    runCatching { proc.destroy() }
                    return@Thread
                }

                Log.d(TAG, "Evdev screen-off watcher listening on $devPath")
                try {
                    proc.inputStream.bufferedReader().use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            val ev = EvdevVolumeParser.parseGetEventLine(line) ?: continue
                            handleEvdevVolumeEvent(ev)
                        }
                    }
                } catch (_: Exception) {
                    // Normal when process is destroyed on ACTION_SCREEN_ON / deactivate()
                } finally {
                    synchronized(lock) {
                        evdevProcesses.remove(proc)
                    }
                    runCatching { proc.destroy() }
                }
            }, "VolEvdev-$index").apply {
                isDaemon = true
                priority = Thread.MAX_PRIORITY - 1
            }
            readerThread.start()
        }
    }

    private fun stopEvdevWatcherLocked() {
        evdevRunning = false
        evdevGeneration++
        cancelPendingEvdevHoldLocked()
        cancelPendingRestoreRunnablesLocked()
        evdevTriggeredHoldKey = null
        evdevBaselineVolume = -1

        if (evdevProcesses.isNotEmpty()) {
            val copy = evdevProcesses.toList()
            evdevProcesses.clear()
            copy.forEach { proc -> runCatching { proc.destroy() } }
            Log.d(TAG, "Stopped ${copy.size} evdev screen-off watcher(s)")
        }
    }

    private fun cancelPendingEvdevHoldLocked() {
        val r = pendingEvdevHoldRunnable ?: return
        workerHandler?.removeCallbacks(r)
        pendingEvdevHoldRunnable = null
    }

    private fun cancelPendingRestoreRunnablesLocked() {
        val h = workerHandler
        if (h != null) {
            pendingRestoreRunnables.forEach { h.removeCallbacks(it) }
        }
        pendingRestoreRunnables.clear()
        pendingRestoreAction = null
    }

    private fun handleEvdevVolumeEvent(ev: EvdevVolumeEvent) {
        if (!desiredActive || !isTimerStillActive()) {
            deactivate()
            return
        }

        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (isVoiceCallOrRingActive(audioManager)) return

        synchronized(lock) {
            val handler = ensureWorkerHandlerLocked()

            if (ev.isDown) {
                // Flush any pending silent volume restore from a just-finished hold before snapshotting baseline
                pendingRestoreAction?.invoke()
                cancelPendingEvdevHoldLocked()
                cancelPendingRestoreRunnablesLocked()

                val baselineVol = runCatching {
                    audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                }.getOrDefault(-1)
                evdevBaselineVolume = baselineVol
                evdevTriggeredHoldKey = null

                val holdRunnable = Runnable {
                    executeEvdevLongPress(ev.keyCode, baselineVol)
                }
                pendingEvdevHoldRunnable = holdRunnable
                handler.postDelayed(holdRunnable, EVDEV_HOLD_DELAY_MS)
            } else {
                // Key released
                cancelPendingEvdevHoldLocked()
                val triggeredKey = evdevTriggeredHoldKey
                val baselineVol = evdevBaselineVolume
                if (triggeredKey == ev.keyCode && baselineVol >= 0) {
                    evdevTriggeredHoldKey = null
                    evdevBaselineVolume = -1
                    scheduleSilentVolumeRestoreLocked(handler, audioManager, ev.keyCode, baselineVol)
                }
            }
        }
    }

    private fun executeEvdevLongPress(keyCode: Int, baselineVol: Int) {
        if (!desiredActive || !isTimerStillActive()) {
            deactivate()
            return
        }
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (isVoiceCallOrRingActive(audioManager)) return

        val now = SystemClock.elapsedRealtime()
        val shouldFire = synchronized(lock) {
            pendingEvdevHoldRunnable = null
            // If MediaSessionService ALREADY handled this hold (e.g. AOD was still glowing at 400ms), skip!
            if (lastSkipTriggeredAtMs >= 0L && (now - lastSkipTriggeredAtMs) in 0L until SHARED_SKIP_COOLDOWN_MS) {
                false
            } else {
                lastSkipTriggeredAtMs = now
                evdevTriggeredHoldKey = keyCode
                evdevBaselineVolume = baselineVol
                true
            }
        }
        if (!shouldFire) return

        val isNext = keyCode == VolumeKeyGestureTracker.KEYCODE_VOLUME_UP
        Log.i(
            TAG,
            "Evdev screen-off long-press key=$keyCode -> ${if (isNext) "NEXT" else "PREVIOUS"} (baselineVol=$baselineVol)",
        )
        dispatchMediaSkip(audioManager, isNext = isNext)
        performHapticTick()
    }

    /**
     * When AOD is off on HyperOS 4, `MediaSessionService` flushes its buffered `mInitialDownVolumeKeyEvent`
     * as a single music volume step on `ACTION_UP` (±1 on stock Android, ±10 on HyperOS 150-step scale).
     * We revert ONLY that single-step shift silently (`flags = 0`) within ~35ms so holding Vol+/Vol−
     * across unlimited skips never drifts volume.
     */
    private fun scheduleSilentVolumeRestoreLocked(
        handler: Handler,
        audioManager: AudioManager,
        keyCode: Int,
        baselineVol: Int,
    ) {
        val maxVol = runCatching {
            audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        }.getOrDefault(15)

        val restoreOnce: () -> Unit = {
            runCatching {
                val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                if (EvdevVolumeParser.shouldRestoreScreenOffVolume(keyCode, baselineVol, current, maxVol)) {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, baselineVol, 0)
                    Log.d(TAG, "Restored screen-off volume $current -> $baselineVol (silent)")
                }
            }
        }
        pendingRestoreAction = restoreOnce

        val check1 = Runnable { restoreOnce() }
        val check2 = Runnable {
            restoreOnce()
            synchronized(lock) {
                if (pendingRestoreAction === restoreOnce) {
                    pendingRestoreAction = null
                }
            }
        }
        pendingRestoreRunnables.add(check1)
        pendingRestoreRunnables.add(check2)
        handler.postDelayed(check1, RESTORE_CHECK_1_MS)
        handler.postDelayed(check2, RESTORE_CHECK_2_MS)
    }

    // ── Primary Layer: MediaSessionManager.setOnVolumeKeyLongPressListener ──

    private fun resolveReflectionTargets(): Pair<Class<*>, Method>? {
        val existingIface = cachedListenerInterface
        val existingMethod = cachedSetMethod
        if (existingIface != null && existingMethod != null) {
            return existingIface to existingMethod
        }

        ensureHiddenApiExemption()

        return try {
            val iface = Class.forName(LISTENER_INTERFACE_NAME)
            val method = try {
                MediaSessionManager::class.java.getMethod(
                    "setOnVolumeKeyLongPressListener",
                    iface,
                    Handler::class.java,
                )
            } catch (_: NoSuchMethodException) {
                MediaSessionManager::class.java.declaredMethods.firstOrNull {
                    it.name == "setOnVolumeKeyLongPressListener" && it.parameterTypes.size == 2
                }?.apply { isAccessible = true }
            } ?: return null

            cachedListenerInterface = iface
            cachedSetMethod = method
            iface to method
        } catch (e: Exception) {
            Log.e(TAG, "Unable to resolve MediaSessionManager.setOnVolumeKeyLongPressListener: ${e.message}")
            null
        }
    }

    private fun registerSystemListenerLocked(): Boolean {
        val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            ?: return false
        val (listenerIface, setMethod) = resolveReflectionTargets() ?: return false

        return try {
            val proxy = activeProxy ?: Proxy.newProxyInstance(
                listenerIface.classLoader,
                arrayOf(listenerIface),
            ) { proxyObj, method, args ->
                when (method.name) {
                    "onVolumeKeyLongPress" -> {
                        val event = args?.firstOrNull() as? KeyEvent
                        if (event != null) {
                            handleLongPressKeyEvent(event)
                        }
                        null
                    }
                    "hashCode" -> System.identityHashCode(proxyObj)
                    "equals" -> proxyObj === args?.firstOrNull()
                    "toString" -> "NotificationFixVolumeKeyLongPressListener"
                    else -> null
                }
            }.also { activeProxy = it }

            val handler = ensureWorkerHandlerLocked()
            gestureTracker.reset()
            setMethod.invoke(msm, proxy, handler)
            isRegistered = true
            _isListening.value = true
            registerScreenReceiverLocked()
            syncScreenOffProtectionLocked(forceRefresh = true)
            Log.i(TAG, "Volume key long-press track skip ACTIVE (Vol+ = Next, Vol- = Prev)")
            true
        } catch (e: Exception) {
            val cause = e.cause ?: e
            Log.e(TAG, "Failed to register volume key long-press listener: ${cause.message}", cause)
            isRegistered = false
            _isListening.value = false
            false
        }
    }

    private fun unregisterSystemListenerLocked() {
        val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        val targets = resolveReflectionTargets()
        try {
            if (msm != null && targets != null) {
                targets.second.invoke(msm, null, null)
                Log.i(TAG, "Volume key long-press track skip STOPPED (stock volume restored)")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to clear volume key long-press listener: ${(e.cause ?: e).message}")
        } finally {
            isRegistered = false
            _isListening.value = false
        }
    }

    private fun handleLongPressKeyEvent(event: KeyEvent) {
        if (!desiredActive || !isTimerStillActive()) {
            deactivate()
            return
        }

        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return

        // Never hijack volume keys during phone/Zalo calls or active ringtone
        if (isVoiceCallOrRingActive(audioManager)) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                val direction = when (event.keyCode) {
                    KeyEvent.KEYCODE_VOLUME_UP -> AudioManager.ADJUST_RAISE
                    KeyEvent.KEYCODE_VOLUME_DOWN -> AudioManager.ADJUST_LOWER
                    else -> return
                }
                runCatching { audioManager.adjustVolume(direction, AudioManager.FLAG_SHOW_UI) }
            }
            return
        }

        val now = SystemClock.elapsedRealtime()
        val decision = synchronized(lock) {
            syncScreenOffProtectionLocked(forceRefresh = false)
            // MediaSessionService handled this hold natively -> cancel any pending evdev fallback timer
            cancelPendingEvdevHoldLocked()
            val d = gestureTracker.onKeyEvent(
                action = event.action,
                keyCode = event.keyCode,
                downTime = event.downTime,
                nowMs = now,
            )
            if (d != VolumeLongPressAction.NONE) {
                if (lastSkipTriggeredAtMs >= 0L && (now - lastSkipTriggeredAtMs) in 0L until SHARED_SKIP_COOLDOWN_MS) {
                    VolumeLongPressAction.NONE
                } else {
                    lastSkipTriggeredAtMs = now
                    evdevTriggeredHoldKey = null
                    d
                }
            } else {
                d
            }
        }
        Log.d(
            TAG,
            "onVolumeKeyLongPress action=${event.action} key=${event.keyCode} downTime=${event.downTime} -> $decision",
        )

        when (decision) {
            VolumeLongPressAction.NEXT -> {
                dispatchMediaSkip(audioManager, isNext = true)
                performHapticTick()
            }
            VolumeLongPressAction.PREVIOUS -> {
                dispatchMediaSkip(audioManager, isNext = false)
                performHapticTick()
            }
            VolumeLongPressAction.NONE -> Unit
        }
    }

    private fun isVoiceCallOrRingActive(audioManager: AudioManager): Boolean {
        val mode = audioManager.mode
        return mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE
    }

    private fun dispatchMediaSkip(audioManager: AudioManager, isNext: Boolean) {
        val mediaKey = if (isNext) KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PREVIOUS
        val now = SystemClock.uptimeMillis()
        try {
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, mediaKey, 0)
            val up = KeyEvent(now, now, KeyEvent.ACTION_UP, mediaKey, 0)
            audioManager.dispatchMediaKeyEvent(down)
            audioManager.dispatchMediaKeyEvent(up)
            Log.d(TAG, "Dispatched ${if (isNext) "MEDIA_NEXT" else "MEDIA_PREVIOUS"} (volume unchanged)")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to dispatch media skip key: ${e.message}")
        }
    }

    private fun performHapticTick() {
        runCatching {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                vibrator.vibrate(VibrationEffect.createOneShot(24L, 110))
            }
        }
    }
}
