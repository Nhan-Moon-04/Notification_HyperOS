package com.nhandev.notificationfix.domain

import android.content.Context
import android.content.SharedPreferences
import com.nhandev.notificationfix.domain.model.FixAction
import com.nhandev.notificationfix.domain.model.FixLogEntry
import com.nhandev.notificationfix.domain.model.ThemePreference
import com.nhandev.notificationfix.domain.model.WatchdogProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight, zero-dependency local preferences & log storage.
 * Replaces Firebase Firestore + unused DataStore/Room so the app works
 * 100% offline on China ROMs, Lenovo tablets, and microG devices with zero battery drain.
 */
class AppPreferences(context: Context) {

    companion object {
        private const val PREFS_NAME = "notification_fix_prefs_v2"
        private const val KEY_THEME = "theme_preference"
        private const val KEY_WATCHDOG_PROFILE = "watchdog_profile"
        private const val KEY_WATCHER_ENABLED = "watcher_enabled"
        private const val KEY_LOGS_JSON = "fix_logs_json"
        private const val KEY_LAST_CHECK_TS = "last_check_ts"
        private const val KEY_REPAIR_COUNT = "millet_repair_count"
        private const val MAX_STORED_LOGS = 150
    }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _themeFlow = MutableStateFlow(readTheme())
    val themeFlow: StateFlow<ThemePreference> = _themeFlow.asStateFlow()

    private val _watchdogProfileFlow = MutableStateFlow(readWatchdogProfile())
    val watchdogProfileFlow: StateFlow<WatchdogProfile> = _watchdogProfileFlow.asStateFlow()

    private fun readTheme(): ThemePreference {
        val raw = prefs.getString(KEY_THEME, ThemePreference.SYSTEM.name)
        return ThemePreference.entries.firstOrNull { it.name == raw } ?: ThemePreference.SYSTEM
    }

    fun setTheme(pref: ThemePreference) {
        prefs.edit().putString(KEY_THEME, pref.name).apply()
        _themeFlow.value = pref
    }

    private fun readWatchdogProfile(): WatchdogProfile {
        val raw = prefs.getString(KEY_WATCHDOG_PROFILE, WatchdogProfile.BALANCED.name)
        return WatchdogProfile.entries.firstOrNull { it.name == raw } ?: WatchdogProfile.BALANCED
    }

    fun getWatchdogProfile(): WatchdogProfile = readWatchdogProfile()

    fun setWatchdogProfile(profile: WatchdogProfile) {
        prefs.edit().putString(KEY_WATCHDOG_PROFILE, profile.name).apply()
        _watchdogProfileFlow.value = profile
    }

    var isWatcherEnabled: Boolean
        get() = prefs.getBoolean(KEY_WATCHER_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_WATCHER_ENABLED, value).apply()

    var lastCheckTimestamp: Long
        get() = prefs.getLong(KEY_LAST_CHECK_TS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_CHECK_TS, value).apply()

    var repairCount: Int
        get() = prefs.getInt(KEY_REPAIR_COUNT, 0)
        set(value) = prefs.edit().putInt(KEY_REPAIR_COUNT, value).apply()

    fun incrementRepairCount() {
        repairCount = repairCount + 1
    }

    // ── Local Log History (Offline JSON) ─────────────────────────────────────

    fun loadLogs(): List<FixLogEntry> {
        val raw = prefs.getString(KEY_LOGS_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val action = FixAction.entries.firstOrNull { it.name == o.optString("a") }
                        ?: FixAction.FIX_ALL
                    add(
                        FixLogEntry(
                            id = o.optLong("id", i.toLong()),
                            packageName = o.optString("p"),
                            appLabel = o.optString("l"),
                            action = action,
                            success = o.optBoolean("s", true),
                            message = o.optString("m"),
                            timestamp = o.optLong("t", System.currentTimeMillis()),
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveLogs(entries: List<FixLogEntry>) {
        val trimmed = entries.sortedByDescending { it.timestamp }.take(MAX_STORED_LOGS)
        val arr = JSONArray()
        for (e in trimmed) {
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("p", e.packageName)
                    put("l", e.appLabel)
                    put("a", e.action.name)
                    put("s", e.success)
                    put("m", e.message)
                    put("t", e.timestamp)
                }
            )
        }
        prefs.edit().putString(KEY_LOGS_JSON, arr.toString()).apply()
    }

    fun clearLogs() {
        prefs.edit().remove(KEY_LOGS_JSON).apply()
    }
}
