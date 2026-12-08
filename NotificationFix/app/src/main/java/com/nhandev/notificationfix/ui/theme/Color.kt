package com.nhandev.notificationfix.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class AppExtendedColors(
    val isDark: Boolean,
    val canvas: Color,
    val card: Color,
    val cardSubtle: Color,
    val border: Color,
    val primary: Color,
    val primarySoft: Color,
    val primaryDeep: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val ok: Color,
    val okSoft: Color,
    val warn: Color,
    val warnSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val info: Color,
    val infoSoft: Color,
)

val LightExtendedColors = AppExtendedColors(
    isDark = false,
    canvas = Color(0xFFF4F6FA),
    card = Color(0xFFFFFFFF),
    cardSubtle = Color(0xFFEEF2F7),
    border = Color(0xFFE2E8F0),
    primary = Color(0xFF1A6BFF),
    primarySoft = Color(0xFFE8F1FF),
    primaryDeep = Color(0xFF0E49B5),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF475569),
    textMuted = Color(0xFF94A3B8),
    ok = Color(0xFF0F9D58),
    okSoft = Color(0xFFE6F7EE),
    warn = Color(0xFFD97706),
    warnSoft = Color(0xFFFEF3C7),
    danger = Color(0xFFDC2626),
    dangerSoft = Color(0xFFFEE2E2),
    info = Color(0xFF0284C7),
    infoSoft = Color(0xFFE0F2FE),
)

val DarkExtendedColors = AppExtendedColors(
    isDark = true,
    canvas = Color(0xFF0B1120),
    card = Color(0xFF131C2E),
    cardSubtle = Color(0xFF1A253A),
    border = Color(0xFF1F2D45),
    primary = Color(0xFF4C8DFF),
    primarySoft = Color(0xFF13264A),
    primaryDeep = Color(0xFF2563EB),
    textPrimary = Color(0xFFF1F5F9),
    textSecondary = Color(0xFF94A3B8),
    textMuted = Color(0xFF64748B),
    ok = Color(0xFF22C55E),
    okSoft = Color(0xFF0D2B1D),
    warn = Color(0xFFFBBF24),
    warnSoft = Color(0xFF2E220A),
    danger = Color(0xFFF87171),
    dangerSoft = Color(0xFF331418),
    info = Color(0xFF38BDF8),
    infoSoft = Color(0xFF0C2A3E),
)

val LocalAppColors = staticCompositionLocalOf { LightExtendedColors }
