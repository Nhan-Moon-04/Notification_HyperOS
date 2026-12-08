package com.nhandev.notificationfix.domain

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.nhandev.notificationfix.NotificationFixApp

/**
 * Restores the event-driven notification guardian immediately after device boot,
 * unlock, or app update (respecting user's enabled toggle).
 */
class BootReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "BootReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        when (action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_USER_PRESENT -> {
                val container = NotificationFixApp.from(context).container
                container.sleepTimerManager.restoreIfActive()
                val prefs = container.prefs
                if (!prefs.isWatcherEnabled) return
                Log.i(TAG, "Boot/unlock trigger ($action) -> starting NotificationGuardian")
                MilletWatcherService.start(context, maintenancePing = true)
                WatchdogAlarmReceiver.schedulePeriodicCheck(context)
            }
        }
    }
}
