package com.nhandev.notificationfix.domain

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.nhandev.notificationfix.NotificationFixApp
import com.nhandev.notificationfix.ui.SleepTimerPopupActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Quick Settings Tile ("Hẹn giờ ngủ") for Control Center on Xiaomi HyperOS & Lenovo ZUI.
 *
 * Behavior:
 * - On pull-down (`onStartListening`), if no timer is running, asynchronously snapshots the
 *   exact foreground app behind Control Center (e.g. Spotify Mod / TikTok) so opening the
 *   popup has zero latency and 100% accuracy.
 * - If a timer IS already running (locked to Spotify), displays Spotify's remaining time and
 *   tapping opens the popup strictly for Spotify (+5m / +10m / Cancel) even if user is on TikTok.
 */
class SleepTimerTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        val manager = NotificationFixApp.from(this).container.sleepTimerManager
        val state = manager.state.value
        updateTileAppearance(state)

        // Pre-capture the foreground app right behind Control Center when idle
        if (!state.isActive) {
            scope.launch {
                manager.prefetchForegroundApp()
            }
        }
    }

    override fun onClick() {
        super.onClick()
        val manager = NotificationFixApp.from(this).container.sleepTimerManager
        val state = manager.state.value
        updateTileAppearance(state)

        val intent = Intent(this, SleepTimerPopupActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(SleepTimerPopupActivity.EXTRA_FROM_TILE, true)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                3201,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun updateTileAppearance(state: SleepTimerState) {
        val tile = qsTile ?: return
        val rem = state.remainingMillis()
        if (state.isActive && rem > 0L) {
            tile.state = Tile.STATE_ACTIVE
            tile.label = state.targetLabel.ifBlank { "Hẹn giờ ngủ" }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = "Còn ${SleepTimerManager.formatCountdown(rem)}"
            }
        } else {
            tile.state = Tile.STATE_INACTIVE
            tile.label = "Hẹn giờ ngủ"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = "Tắt app tự động"
            }
        }
        tile.updateTile()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
