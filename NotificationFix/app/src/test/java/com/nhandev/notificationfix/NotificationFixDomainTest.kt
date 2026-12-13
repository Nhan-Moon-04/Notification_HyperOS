package com.nhandev.notificationfix

import com.nhandev.notificationfix.domain.EvdevVolumeEvent
import com.nhandev.notificationfix.domain.EvdevVolumeParser
import com.nhandev.notificationfix.domain.FixEngine
import com.nhandev.notificationfix.domain.ProtectedAppsStorage
import com.nhandev.notificationfix.domain.SleepTimerManager
import com.nhandev.notificationfix.domain.SleepTimerState
import com.nhandev.notificationfix.domain.StatusChecker
import com.nhandev.notificationfix.domain.VolumeKeyGestureTracker
import com.nhandev.notificationfix.domain.VolumeLongPressAction
import com.nhandev.notificationfix.domain.model.AppStatus
import com.nhandev.notificationfix.domain.model.WatchdogProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationFixDomainTest {

    @Test
    fun `Xiaomi AppStatus requires MILLET and Autostart for full protection`() {
        val partial = AppStatus(
            packageName = "com.zing.zalo",
            wakeLockAllowed = true,
            runInBackgroundAllowed = true,
            dozeWhitelisted = true,
            autoStartAllowed = true,
            milletProtected = false,
            isXiaomiDevice = true,
        )
        assertFalse(partial.isFullyFixed)
        assertEquals(4, partial.fixedCount)

        val full = partial.copy(milletProtected = true)
        assertTrue(full.isFullyFixed)
        assertEquals(5, full.fixedCount)
    }

    @Test
    fun `Lenovo ZUI tablet AppStatus succeeds without Xiaomi-only MILLET or 10008`() {
        val lenovoProtected = AppStatus(
            packageName = "com.zing.zalo",
            wakeLockAllowed = true,
            runInBackgroundAllowed = true,
            dozeWhitelisted = true,
            standbyActive = true,
            netpolicyWhitelisted = true,
            autoStartAllowed = false,
            milletProtected = false,
            isXiaomiDevice = false,
        )
        assertTrue(lenovoProtected.isFullyFixed)
        assertEquals(5, lenovoProtected.fixedCount)
    }

    @Test
    fun `Push core list covers modern ReVanced microG, Vanced microG, org microG and GMS`() {
        val cores = ProtectedAppsStorage.PUSH_CORE_PACKAGES
        assertTrue(cores.contains("com.google.android.gms"))
        assertTrue(cores.contains("com.google.android.gsf"))
        assertTrue(cores.contains("app.revanced.android.gms"))
        assertTrue(cores.contains("com.mgoogle.android.gms"))
        assertTrue(cores.contains("org.microg.gms"))
    }

    @Test
    fun `VoIP and persistent socket set covers Zalo and major messengers`() {
        assertTrue(FixEngine.VOIP_AND_SOCKET_APPS.contains("com.zing.zalo"))
        assertTrue(FixEngine.VOIP_AND_SOCKET_APPS.contains("com.facebook.orca"))
        assertTrue(FixEngine.VOIP_AND_SOCKET_APPS.contains("org.telegram.messenger"))
    }

    @Test
    fun `Watchdog profiles prioritize low battery by default`() {
        assertEquals(30L, WatchdogProfile.ULTRA_SAVER.intervalMinutes)
        assertFalse(WatchdogProfile.ULTRA_SAVER.enableShellDaemon)
        assertFalse(WatchdogProfile.ULTRA_SAVER.useExactAlarm)

        assertEquals(15L, WatchdogProfile.BALANCED.intervalMinutes)
        assertFalse(WatchdogProfile.BALANCED.enableShellDaemon)
        assertFalse(WatchdogProfile.BALANCED.useExactAlarm)

        assertEquals(5L, WatchdogProfile.BOOST.intervalMinutes)
        assertTrue(WatchdogProfile.BOOST.enableShellDaemon)
        assertTrue(WatchdogProfile.BOOST.useExactAlarm)
    }

    @Test
    fun `Bulk dumpsys appops parser reads User 0 accurately and ignores Xiaomi Dual Apps u999`() {
        val sample = """
          Uid u0a385:
              USE_FULL_SCREEN_INTENT: mode=allow
            Package com.zing.zalo:
              WAKE_LOCK (allow): 
              RUN_ANY_IN_BACKGROUND (allow): 
              MIUIOP(10008) (allow): 
          Uid u999a385:
            Package com.zing.zalo:
              MIUIOP(10008) (ignore): 
          Uid u0a381:
            Package com.facebook.katana:
              WAKE_LOCK (allow): 
              RUN_ANY_IN_BACKGROUND (allow): 
              MIUIOP(10008) (ignore): 
        """.trimIndent()

        val parsed = StatusChecker.parseAppOpsDump(sample)
        val zalo = parsed["com.zing.zalo"]!!
        assertEquals(true, zalo.wakeLock)
        assertEquals(true, zalo.runAnyInBg)
        assertEquals(true, zalo.miuiAutoStart)
        assertEquals(true, zalo.fullScreenIntent)

        val fb = parsed["com.facebook.katana"]!!
        assertEquals(true, fb.wakeLock)
        assertEquals(true, fb.runAnyInBg)
        assertEquals(false, fb.miuiAutoStart)
    }

    @Test
    fun `SleepTimer countdown formatting handles minutes and hours cleanly`() {
        assertEquals("00:00", SleepTimerManager.formatCountdown(0L))
        assertEquals("09:59", SleepTimerManager.formatCountdown(599_000L))
        assertEquals("25:00", SleepTimerManager.formatCountdown(25 * 60_000L))
        assertEquals("1:01:01", SleepTimerManager.formatCountdown(3_661_000L))
    }

    @Test
    fun `SleepTimer foreground parser skips NotificationFix translucent popup and handles HyperOS 4 double-space Hist`() {
        val dumpBehindPopup = """
            topResumedActivity=ActivityRecord{1a2b u0 com.nhandev.notificationfix/.ui.SleepTimerPopupActivity t90}
              * Hist  #0: ActivityRecord{1a2b u0 com.nhandev.notificationfix/.ui.SleepTimerPopupActivity t90}
              * Hist  #0: ActivityRecord{3c4d u0 com.cravenet.spotpremium/com.spotify.music.MainActivity t89}
              * Hist  #0: ActivityRecord{5e6f u0 com.miui.home/.launcher.Launcher t1}
        """.trimIndent()

        assertEquals("com.cravenet.spotpremium", SleepTimerManager.parseResumedPackage(dumpBehindPopup))

        val onHomeLauncher = """
            topResumedActivity=ActivityRecord{5e6f u0 com.miui.home/.launcher.Launcher t1}
              * Hist  #0: ActivityRecord{5e6f u0 com.miui.home/.launcher.Launcher t1}
              * Hist  #0: ActivityRecord{7a8b u0 com.ss.android.ugc.trill/.SplashActivity t88}
        """.trimIndent()
        assertNull(SleepTimerManager.parseResumedPackage(onHomeLauncher))
    }

    @Test
    fun `SleepTimer media session parser picks actively PLAYING app and ignores PAUSED`() {
        val dump = """
            package=com.ss.android.ugc.trill
            state=PlaybackState {state=PAUSED(2), position=1200}
            package=com.cravenet.spotpremium
            state=PlaybackState {state=PLAYING(3), position=45000}
        """.trimIndent()

        assertEquals("com.cravenet.spotpremium", SleepTimerManager.parsePlayingMediaPackage(dump))

        val pausedOnly = """
            package=com.cravenet.spotpremium
            state=PlaybackState {state=PAUSED(2), position=45000}
        """.trimIndent()
        assertNull(SleepTimerManager.parsePlayingMediaPackage(pausedOnly))
    }

    @Test
    fun `SleepTimerState computes remaining time and clamped progress accurately`() {
        val start = 1_000_000L
        val total = 30 * 60_000L
        val st = SleepTimerState(
            isActive = true,
            targetPackage = "com.cravenet.spotpremium",
            targetLabel = "Spotify",
            startTimeMillis = start,
            endTimeMillis = start + total,
            totalDurationMillis = total,
        )
        assertEquals(15 * 60_000L, st.remainingMillis(start + 15 * 60_000L))
        assertEquals(0.5f, st.progress(start + 15 * 60_000L), 0.001f)
        assertEquals(0L, st.remainingMillis(start + total + 5000L))
        assertEquals(0f, st.progress(start + total + 5000L), 0.001f)
        assertTrue(st.volumeKeySkipEnabled)
    }

    @Test
    fun `VolumeKeyGestureTracker triggers Next on VolUp hold once and ignores repeats and release`() {
        val tracker = VolumeKeyGestureTracker(minTriggerIntervalMs = 350L)

        // Initial long-press down fires NEXT
        assertEquals(
            VolumeLongPressAction.NEXT,
            tracker.onKeyEvent(
                action = VolumeKeyGestureTracker.ACTION_DOWN,
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_UP,
                downTime = 10_000L,
                nowMs = 10_400L,
            ),
        )
        // Repeat ACTION_DOWN events with same downTime must NOT double-skip
        assertEquals(
            VolumeLongPressAction.NONE,
            tracker.onKeyEvent(
                action = VolumeKeyGestureTracker.ACTION_DOWN,
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_UP,
                downTime = 10_000L,
                nowMs = 10_900L,
            ),
        )
        // Releasing the key (ACTION_UP) must NOT skip again
        assertEquals(
            VolumeLongPressAction.NONE,
            tracker.onKeyEvent(
                action = VolumeKeyGestureTracker.ACTION_UP,
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_UP,
                downTime = 10_000L,
                nowMs = 11_100L,
            ),
        )

        // A new separate hold on Vol- after cooldown triggers PREVIOUS
        assertEquals(
            VolumeLongPressAction.PREVIOUS,
            tracker.onKeyEvent(
                action = VolumeKeyGestureTracker.ACTION_DOWN,
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_DOWN,
                downTime = 12_000L,
                nowMs = 12_400L,
            ),
        )
        assertEquals(
            VolumeLongPressAction.NONE,
            tracker.onKeyEvent(
                action = VolumeKeyGestureTracker.ACTION_UP,
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_DOWN,
                downTime = 12_000L,
                nowMs = 12_700L,
            ),
        )
    }

    @Test
    fun `VolumeKeyGestureTracker enforces bounce cooldown and ignores non-volume keys`() {
        val tracker = VolumeKeyGestureTracker(minTriggerIntervalMs = 350L)

        // Non-volume key (e.g. VOLUME_MUTE = 164) is ignored
        assertEquals(
            VolumeLongPressAction.NONE,
            tracker.onKeyEvent(
                action = VolumeKeyGestureTracker.ACTION_DOWN,
                keyCode = 164,
                downTime = 1_000L,
                nowMs = 1_400L,
            ),
        )

        // First hold succeeds
        assertEquals(
            VolumeLongPressAction.NEXT,
            tracker.onKeyEvent(
                action = VolumeKeyGestureTracker.ACTION_DOWN,
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_UP,
                downTime = 2_000L,
                nowMs = 2_400L,
            ),
        )
        tracker.onKeyEvent(
            action = VolumeKeyGestureTracker.ACTION_UP,
            keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_UP,
            downTime = 2_000L,
            nowMs = 2_500L,
        )

        // Rapid bounce within 350ms is suppressed
        assertEquals(
            VolumeLongPressAction.NONE,
            tracker.onKeyEvent(
                action = VolumeKeyGestureTracker.ACTION_DOWN,
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_UP,
                downTime = 2_550L,
                nowMs = 2_600L,
            ),
        )

        // Reset allows immediate next hold
        tracker.reset()
        assertEquals(
            VolumeLongPressAction.PREVIOUS,
            tracker.onKeyEvent(
                action = VolumeKeyGestureTracker.ACTION_DOWN,
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_DOWN,
                downTime = 2_650L,
                nowMs = 2_700L,
            ),
        )
    }

    @Test
    fun `VolumeKeyGestureTracker recovers across consecutive screen-off holds even if ACTION_UP is dropped`() {
        val tracker = VolumeKeyGestureTracker(
            minTriggerIntervalMs = 250L,
            staleHoldTimeoutMs = 1_200L,
        )

        // Hold #1 with synthetic downTime = 0 (and NO ACTION_UP delivered!)
        assertEquals(
            VolumeLongPressAction.NEXT,
            tracker.onKeyEvent(
                action = VolumeKeyGestureTracker.ACTION_DOWN,
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_UP,
                downTime = 0L,
                nowMs = 50_000L,
            ),
        )
        // Repeat 200ms later during same hold is still suppressed
        assertEquals(
            VolumeLongPressAction.NONE,
            tracker.onKeyEvent(
                action = VolumeKeyGestureTracker.ACTION_DOWN,
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_UP,
                downTime = 0L,
                nowMs = 50_200L,
            ),
        )
        // Hold #2 two seconds later (even without ACTION_UP) must succeed via staleHoldTimeoutMs
        assertEquals(
            VolumeLongPressAction.NEXT,
            tracker.onKeyEvent(
                action = VolumeKeyGestureTracker.ACTION_DOWN,
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_UP,
                downTime = 0L,
                nowMs = 52_500L,
            ),
        )
        // Hold #3 with distinct downTime after normal ACTION_UP triggers immediately after 250ms
        tracker.onKeyEvent(
            action = VolumeKeyGestureTracker.ACTION_UP,
            keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_UP,
            downTime = 0L,
            nowMs = 52_600L,
        )
        assertEquals(
            VolumeLongPressAction.NEXT,
            tracker.onKeyEvent(
                action = VolumeKeyGestureTracker.ACTION_DOWN,
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_UP,
                downTime = 53_000L,
                nowMs = 53_400L,
            ),
        )
    }

    @Test
    fun `EvdevVolumeParser discovers split HyperOS volume evdev nodes and ignores touchscreen or power`() {
        val sample = """
            add device 7: /dev/input/event3
              name:     "pmic_resin"
              events:
                KEY (0001): KEY_VOLUMEDOWN
            add device 8: /dev/input/event2
              name:     "pmic_pwrkey"
              events:
                KEY (0001): KEY_POWER
            add device 9: /dev/input/event7
              name:     "Xiaomi_Touch_Input_0"
              events:
                ABS (0003): 0035  : value 0, min 0, max 1220
            add device 10: /dev/input/event0
              name:     "gpio-keys"
              events:
                KEY (0001): KEY_VOLUMEUP
        """.trimIndent()

        assertEquals(
            listOf("/dev/input/event3", "/dev/input/event0"),
            EvdevVolumeParser.parseVolumeKeyDevicePaths(sample),
        )
    }

    @Test
    fun `EvdevVolumeParser parses labeled and hex getevent volume lines and ignores repeats or syn`() {
        assertEquals(
            EvdevVolumeEvent(VolumeKeyGestureTracker.KEYCODE_VOLUME_UP, isDown = true),
            EvdevVolumeParser.parseGetEventLine("EV_KEY       KEY_VOLUMEUP         DOWN                "),
        )
        assertEquals(
            EvdevVolumeEvent(VolumeKeyGestureTracker.KEYCODE_VOLUME_UP, isDown = false),
            EvdevVolumeParser.parseGetEventLine("EV_KEY       KEY_VOLUMEUP         UP                  "),
        )
        assertEquals(
            EvdevVolumeEvent(VolumeKeyGestureTracker.KEYCODE_VOLUME_DOWN, isDown = true),
            EvdevVolumeParser.parseGetEventLine("/dev/input/event3: EV_KEY KEY_VOLUMEDOWN DOWN"),
        )
        assertEquals(
            EvdevVolumeEvent(VolumeKeyGestureTracker.KEYCODE_VOLUME_DOWN, isDown = false),
            EvdevVolumeParser.parseGetEventLine("0001 0072 00000000"),
        )
        assertNull(EvdevVolumeParser.parseGetEventLine("EV_KEY       KEY_VOLUMEUP         REPEAT"))
        assertNull(EvdevVolumeParser.parseGetEventLine("EV_SYN       SYN_REPORT           00000000"))
        assertNull(EvdevVolumeParser.parseGetEventLine("EV_KEY       KEY_POWER            DOWN"))
    }

    @Test
    fun `EvdevVolumeParser restores both HyperOS 150-step (+10) and stock 15-step (+1) volume flushes`() {
        // HyperOS 4 150-step scale (110 -> 120 on Vol+ release, 130 -> 120 on Vol- release)
        assertTrue(
            EvdevVolumeParser.shouldRestoreScreenOffVolume(
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_UP,
                baselineVol = 110,
                currentVol = 120,
                maxVol = 150,
            ),
        )
        assertTrue(
            EvdevVolumeParser.shouldRestoreScreenOffVolume(
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_DOWN,
                baselineVol = 130,
                currentVol = 120,
                maxVol = 150,
            ),
        )
        // Standard AOSP 15-step scale (8 -> 9 on Vol+ release, 8 -> 7 on Vol- release)
        assertTrue(
            EvdevVolumeParser.shouldRestoreScreenOffVolume(
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_UP,
                baselineVol = 8,
                currentVol = 9,
                maxVol = 15,
            ),
        )
        assertTrue(
            EvdevVolumeParser.shouldRestoreScreenOffVolume(
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_DOWN,
                baselineVol = 8,
                currentVol = 7,
                maxVol = 15,
            ),
        )
        // Wrong direction or unchanged volume must NOT be overwritten
        assertFalse(
            EvdevVolumeParser.shouldRestoreScreenOffVolume(
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_UP,
                baselineVol = 110,
                currentVol = 110,
                maxVol = 150,
            ),
        )
        assertFalse(
            EvdevVolumeParser.shouldRestoreScreenOffVolume(
                keyCode = VolumeKeyGestureTracker.KEYCODE_VOLUME_UP,
                baselineVol = 110,
                currentVol = 100,
                maxVol = 150,
            ),
        )
    }
}
