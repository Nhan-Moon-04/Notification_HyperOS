package com.nhandev.notificationfix.domain

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.nhandev.notificationfix.NotificationFixApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Handles zero-battery AlarmManager expiration and inline notification actions (+5m / Cancel).
 */
class SleepTimerReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_EXPIRE = "com.nhandev.notificationfix.SLEEP_TIMER_EXPIRE"
        const val ACTION_ADD_5M = "com.nhandev.notificationfix.SLEEP_TIMER_ADD_5M"
        const val ACTION_ADD_10M = "com.nhandev.notificationfix.SLEEP_TIMER_ADD_10M"
        const val ACTION_CANCEL = "com.nhandev.notificationfix.SLEEP_TIMER_CANCEL"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val manager = NotificationFixApp.from(context).container.sleepTimerManager
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (action) {
                    ACTION_EXPIRE -> manager.expireAndKillTarget(manualNow = false)
                    ACTION_ADD_5M -> manager.addMinutes(5)
                    ACTION_ADD_10M -> manager.addMinutes(10)
                    ACTION_CANCEL -> manager.cancelTimer()
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
