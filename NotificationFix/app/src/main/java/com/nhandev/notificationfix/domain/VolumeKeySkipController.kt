package com.nhandev.notificationfix.domain

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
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

/**
 * Pure, deterministic state machine that deduplicates Android's `onVolumeKeyLongPress` callback stream.
 *
 * Android's `MediaSessionService` delivers multiple `KeyEvent`s for a single physical hold:
 * 1. Initial long-press `ACTION_DOWN` (same `downTime`)
 * 2. Zero or more repeat `ACTION_DOWN` events while still held (same `downTime`)
 * 3. Final `ACTION_UP` on release (same `downTime`)
 *
 * This tracker guarantees exactly ONE track skip per physical hold and ignores `ACTION_UP`,
 * repeat bursts, and rapid bounce events.
 */
internal class VolumeKeyGestureTracker(
    private val minTriggerIntervalMs: Long = 350L,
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
            return VolumeLongPressAction.NONE
        }

        if (action != ACTION_DOWN) {
            return VolumeLongPressAction.NONE
        }

        // Ignore repeats belonging to the same physical button hold
        if (downTime > 0L && downTime == lastHandledDownTime && keyCode == lastHandledKeyCode) {
            return VolumeLongPressAction.NONE
        }
        if (downTime <= 0L && activeKeyCode == keyCode) {
            return VolumeLongPressAction.NONE
        }

        // Bounce protection between consecutive holds
        if (lastTriggeredAtMs >= 0L && (nowMs - lastTriggeredAtMs) in 0L until minTriggerIntervalMs) {
            activeKeyCode = keyCode
            lastHandledKeyCode = keyCode
            if (downTime > 0L) lastHandledDownTime = downTime
            return VolumeLongPressAction.NONE
        }

        activeKeyCode = keyCode
        lastHandledKeyCode = keyCode
        lastHandledDownTime = downTime
        lastTriggeredAtMs = nowMs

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
    }
}

/**
 * Zero-battery, Bank-Mode-safe hardware volume key long-press interceptor for Sleep Timer.
 *
 * Uses Android's native `MediaSessionManager.setOnVolumeKeyLongPressListener(...)` system hook
 * (guarded by `SET_VOLUME_KEY_LONG_PRESS_LISTENER`, auto-granted once via Shizuku/Root and
 * persisted permanently even after disabling Developer Options for VN banking apps):
 *
 * - **Works Screen OFF and Screen ON** with 0% polling and 0 WakeLocks.
 * - **Hold Volume Up** -> skips to **Next track** (`KEYCODE_MEDIA_NEXT`) with **ZERO volume increase**.
 * - **Hold Volume Down** -> skips to **Previous track** (`KEYCODE_MEDIA_PREVIOUS`) with **ZERO volume decrease**.
 * - **Short tap Volume Up / Down** -> Android's `MediaSessionService` still adjusts volume normally (+/- 1 step).
 * - **Active ONLY while Sleep Timer is running**; immediately unregistered on expiry, cancel, or toggle-off.
 */
class VolumeKeySkipController(
    private val context: Context,
    private val shell: ShellExecutor,
    private val isTimerStillActive: () -> Boolean,
) {
    companion object {
        private const val TAG = "VolumeKeySkip"
        const val PERMISSION_VOLUME_LONG_PRESS =
            "android.permission.SET_VOLUME_KEY_LONG_PRESS_LISTENER"
        private const val LISTENER_INTERFACE_NAME =
            "android.media.session.MediaSessionManager\$OnVolumeKeyLongPressListener"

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
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gestureTracker = VolumeKeyGestureTracker()

    @Volatile
    private var desiredActive: Boolean = false

    @Volatile
    private var isRegistered: Boolean = false

    private var cachedSetMethod: Method? = null
    private var cachedListenerInterface: Class<*>? = null
    private var activeProxy: Any? = null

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
            if (isRegistered) return true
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

    /** Immediately restores stock Android volume-hold behavior. */
    fun deactivate() {
        synchronized(lock) {
            desiredActive = false
            gestureTracker.reset()
            if (isRegistered) {
                unregisterSystemListenerLocked()
            }
        }
    }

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

            gestureTracker.reset()
            setMethod.invoke(msm, proxy, mainHandler)
            isRegistered = true
            _isListening.value = true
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

        val decision = synchronized(lock) {
            gestureTracker.onKeyEvent(
                action = event.action,
                keyCode = event.keyCode,
                downTime = event.downTime,
                nowMs = SystemClock.uptimeMillis(),
            )
        }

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
            val up = KeyEvent(now, now + 15L, KeyEvent.ACTION_UP, mediaKey, 0)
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
