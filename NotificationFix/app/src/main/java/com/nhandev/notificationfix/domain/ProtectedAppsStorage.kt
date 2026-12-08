package com.nhandev.notificationfix.domain

import android.content.Context
import android.content.SharedPreferences

/**
 * Persistent local storage for protected packages.
 * Crucial for Bank Mode (Developer Options OFF): MilletWatcherService reads this list
 * to keep GMS, microG, Zalo, and user-selected apps exempt via WRITE_SETTINGS.
 */
object ProtectedAppsStorage {
    private const val PREFS_NAME = "notification_fix_protected_apps"
    private const val KEY_PROTECTED_PKGS = "protected_packages_set"

    /** All known Google FCM & microG service packages. */
    val PUSH_CORE_PACKAGES = listOf(
        "com.google.android.gms",
        "com.google.android.gsf",
        "app.revanced.android.gms",
        "com.mgoogle.android.gms",
        "org.microg.gms",
        "org.microg.gms.droidguard",
    )

    val DEFAULT_SYSTEM_PACKAGES = setOf(
        "com.google.android.gms",
        "com.google.android.gsf",
        "app.revanced.android.gms",
        "com.mgoogle.android.gms",
        "org.microg.gms",
        "com.zing.zalo",
        "com.nhandev.notificationfix",
    )

    private fun getPrefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getProtectedPackages(context: Context): Set<String> {
        val saved = getPrefs(context).getStringSet(KEY_PROTECTED_PKGS, emptySet()) ?: emptySet()
        return DEFAULT_SYSTEM_PACKAGES + saved
    }

    fun getCustomPackages(context: Context): Set<String> {
        return getPrefs(context).getStringSet(KEY_PROTECTED_PKGS, emptySet())?.toSet() ?: emptySet()
    }

    fun addPackage(context: Context, packageName: String) {
        val current = getPrefs(context).getStringSet(KEY_PROTECTED_PKGS, emptySet())?.toMutableSet()
            ?: mutableSetOf()
        current.add(packageName)
        getPrefs(context).edit().putStringSet(KEY_PROTECTED_PKGS, current).apply()
    }

    fun addPackages(context: Context, packages: Collection<String>) {
        val current = getPrefs(context).getStringSet(KEY_PROTECTED_PKGS, emptySet())?.toMutableSet()
            ?: mutableSetOf()
        current.addAll(packages)
        getPrefs(context).edit().putStringSet(KEY_PROTECTED_PKGS, current).apply()
    }

    fun removePackage(context: Context, packageName: String) {
        val current = getPrefs(context).getStringSet(KEY_PROTECTED_PKGS, emptySet())?.toMutableSet()
            ?: mutableSetOf()
        current.remove(packageName)
        getPrefs(context).edit().putStringSet(KEY_PROTECTED_PKGS, current).apply()
    }

    fun getProtectedCount(context: Context): Int = getProtectedPackages(context).size
}
