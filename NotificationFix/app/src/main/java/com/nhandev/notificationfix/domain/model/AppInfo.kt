package com.nhandev.notificationfix.domain.model

import android.graphics.drawable.Drawable

/**
 * Represents an installed Android app with basic metadata.
 */
data class AppInfo(
    val packageName: String,
    val label: String,
    val icon: Drawable?,
    val isSystemApp: Boolean = false,
    val isSelected: Boolean = false,
)

/**
 * Preset groups of apps that benefit most from persistent notifications & calls.
 */
data class AppPreset(
    val id: String,
    val label: String,
    val subtitle: String,
    val packages: List<String>,
)

val PRESET_PUSH_CORE = AppPreset(
    id       = "push_core",
    label    = "Google & microG",
    subtitle = "Dịch vụ lõi FCM / MCS",
    packages = listOf(
        "com.google.android.gms",
        "com.google.android.gsf",
        "app.revanced.android.gms",
        "com.mgoogle.android.gms",
        "org.microg.gms",
        "org.microg.gms.droidguard",
        "app.revanced.android.youtube",
        "app.revanced.android.apps.youtube.music",
        "app.rvx.android.youtube",
        "app.rvx.android.apps.youtube.music",
        "com.google.android.youtube",
        "com.google.android.apps.youtube.music",
    )
)

val PRESET_MESSAGING = AppPreset(
    id       = "messaging",
    label    = "Nhắn tin & Gọi",
    subtitle = "Zalo, Messenger, Telegram...",
    packages = listOf(
        "com.zing.zalo",
        "com.facebook.orca",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "com.whatsapp",
        "com.microsoft.teams",
        "com.discord",
        "com.viber.voip",
        "jp.naver.line.android",
        "com.google.android.gm",
        "com.microsoft.office.outlook",
    )
)

val PRESET_BANKING_VN = AppPreset(
    id       = "banking_vn",
    label    = "Ngân hàng & Ví",
    subtitle = "Nhận biến động số dư tức thì",
    packages = listOf(
        "com.VCB",
        "com.vietinbank.ipay",
        "com.vnpay.bidv",
        "com.mbmobile",
        "com.mb.MBBank",
        "vn.com.techcombank.bb.app",
        "com.techcombank.mb.app",
        "vn.tpb.mobile",
        "mobile.acb.com.vn",
        "com.acb.bank",
        "com.vib.myvib2",
        "com.vnpay.vpbankonline",
        "com.mservice.momotransfer",
        "vn.momo.client",
        "vn.com.vng.zalopay",
        "vn.zalopay.app",
        "vn.vneid.app",
        "com.shopee.vn",
    )
)

val PRESET_SOCIAL = AppPreset(
    id       = "social",
    label    = "Mạng xã hội",
    subtitle = "Facebook, Instagram, TikTok...",
    packages = listOf(
        "com.facebook.katana",
        "com.instagram.android",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.twitter.android",
        "com.instagram.barcelona",
        "com.snapchat.android",
        "com.linkedin.android",
        "com.reddit.frontpage",
    )
)

val ALL_PRESETS = listOf(
    PRESET_MESSAGING,
    PRESET_PUSH_CORE,
    PRESET_BANKING_VN,
    PRESET_SOCIAL,
)
