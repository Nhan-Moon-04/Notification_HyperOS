package com.nhandev.notificationfix.domain

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.nhandev.notificationfix.NotificationFixApp

/**
 * Battery-aware backup watchdog alarm receiver.
 * Adapts interval & exactness directly from user's chosen WatchdogProfile:
 * - ULTRA_SAVER: 30 min inexact (Doze-friendly)
 * - BALANCED: 15 min inexact (Doze-friendly, zero excess wakeups)
 * - BOOST: 5 min exact
 */
class WatchdogAlarmReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "WatchdogAlarm"
        const val ACTION_RESTART_SERVICE = "com.nhandev.notificationfix.ACTION_RESTART_SERVICE"
        const val ACTION_PERIODIC_CHECK = "com.nhandev.notificationfix.ACTION_PERIODIC_CHECK"
        private const val REQ_PERIODIC = 1003

        fun schedulePeriodicCheck(context: Context) {
            val prefs = NotificationFixApp.from(context).container.prefs
            if (!prefs.isWatcherEnabled) return

            val profile = prefs.getWatchdogProfile()
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = buildPeriodicPendingIntent(context)
            val triggerAt = SystemClock.elapsedRealtime() + profile.intervalMinutes * 60_000L

            try {
                val canExact = profile.useExactAlarm &&
                    (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms())
                if (canExact) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
                }
                Log.d(TAG, "Scheduled next check in ${profile.intervalMinutes}m (exact=$canExact)")
            } catch (e: Exception) {
                Log.w(TAG, "Schedule periodic check failed: ${e.message}")
            }
        }

        fun cancelPeriodicCheck(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            alarmManager.cancel(buildPeriodicPendingIntent(context))
        }

        private fun buildPeriodicPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, WatchdogAlarmReceiver::class.java).apply {
                action = ACTION_PERIODIC_CHECK
            }
            return PendingIntent.getBroadcast(
                context,
                REQ_PERIODIC,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val prefs = NotificationFixApp.from(context).container.prefs
        if (!prefs.isWatcherEnabled) return

        val isPeriodic = intent.action == ACTION_PERIODIC_CHECK
        MilletWatcherService.start(context, maintenancePing = isPeriodic)
        schedulePeriodicCheck(context)
    }
}
