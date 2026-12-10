# Shizuku IPC & Binder reflection
-keep class rikka.shizuku.** { *; }
-dontwarn rikka.shizuku.**

# libsu Root shell
-keep class com.topjohnwu.superuser.** { *; }
-dontwarn com.topjohnwu.superuser.**

# Keep Android entrypoints & data models
-keep class com.nhandev.notificationfix.NotificationFixApp { *; }
-keep class com.nhandev.notificationfix.MainActivity { *; }
-keep class com.nhandev.notificationfix.domain.MilletWatcherService { *; }
-keep class com.nhandev.notificationfix.domain.BootReceiver { *; }
-keep class com.nhandev.notificationfix.domain.WatchdogAlarmReceiver { *; }
-keep class com.nhandev.notificationfix.domain.SleepTimerTileService { *; }
-keep class com.nhandev.notificationfix.domain.SleepTimerReceiver { *; }
-keep class com.nhandev.notificationfix.domain.DynamicIslandOverlayService { *; }
-keep class com.nhandev.notificationfix.ui.SleepTimerPopupActivity { *; }
-keep class com.nhandev.notificationfix.domain.model.** { *; }

# Keep hidden Android framework reflection targets safe from warnings
-keep class org.lsposed.hiddenapibypass.** { *; }
-dontwarn org.lsposed.hiddenapibypass.**
-dontwarn sun.misc.Unsafe
-dontwarn android.os.SystemProperties
-dontwarn android.app.NotificationManager
-dontwarn android.media.session.MediaSessionManager$OnVolumeKeyLongPressListener
