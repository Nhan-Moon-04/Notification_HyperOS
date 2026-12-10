package com.nhandev.notificationfix

import android.app.Application
import android.content.Context
import com.nhandev.notificationfix.domain.AppPreferences
import com.nhandev.notificationfix.domain.AppScanner
import com.nhandev.notificationfix.domain.DeviceProfileManager
import com.nhandev.notificationfix.domain.FixEngine
import com.nhandev.notificationfix.domain.MilletWatcherService
import com.nhandev.notificationfix.domain.RootHelper
import com.nhandev.notificationfix.domain.ShellExecutor
import com.nhandev.notificationfix.domain.ShizukuHelper
import com.nhandev.notificationfix.domain.SleepTimerManager
import com.nhandev.notificationfix.domain.StatusChecker
import com.nhandev.notificationfix.domain.VolumeKeySkipController
import com.nhandev.notificationfix.domain.WatchdogAlarmReceiver
import com.topjohnwu.superuser.Shell

/**
 * Clean, zero-overhead manual DI container replacing Hilt + KSP + Firebase.
 * Keeps startup instant and APK size ultra-light.
 */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val prefs: AppPreferences = AppPreferences(appContext)
    val shizuku: ShizukuHelper = ShizukuHelper()
    val root: RootHelper = RootHelper()
    val shell: ShellExecutor = ShellExecutor(shizuku, root)
    val deviceProfileManager: DeviceProfileManager = DeviceProfileManager(appContext, shell)
    val fixEngine: FixEngine = FixEngine(appContext, shell, deviceProfileManager, prefs)
    val statusChecker: StatusChecker = StatusChecker(appContext, shell, fixEngine, prefs)
    val appScanner: AppScanner = AppScanner(appContext)
    val sleepTimerManager: SleepTimerManager = SleepTimerManager(appContext, shell, prefs)
}

class NotificationFixApp : Application() {

    lateinit var container: AppContainer
        private set

    companion object {
        fun from(context: Context): NotificationFixApp =
            context.applicationContext as NotificationFixApp
    }

    override fun onCreate() {
        super.onCreate()

        VolumeKeySkipController.ensureHiddenApiExemption()

        Shell.enableVerboseLogging = false
        Shell.setDefaultBuilder(
            Shell.Builder.create()
                .setFlags(Shell.FLAG_REDIRECT_STDERR)
                .setTimeout(8)
        )

        container = AppContainer(this)
        container.sleepTimerManager.restoreIfActive()

        if (container.prefs.isWatcherEnabled) {
            runCatching {
                MilletWatcherService.start(this)
                WatchdogAlarmReceiver.schedulePeriodicCheck(this)
            }
        }
    }
}
