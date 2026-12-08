package com.nhandev.notificationfix

import com.nhandev.notificationfix.domain.FixEngine
import com.nhandev.notificationfix.domain.ProtectedAppsStorage
import com.nhandev.notificationfix.domain.model.AppStatus
import com.nhandev.notificationfix.domain.model.WatchdogProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
