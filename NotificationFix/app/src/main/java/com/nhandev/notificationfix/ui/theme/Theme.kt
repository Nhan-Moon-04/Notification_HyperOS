package com.nhandev.notificationfix.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.nhandev.notificationfix.domain.model.ThemePreference

private val LightColorScheme = lightColorScheme(
    primary = LightExtendedColors.primary,
    onPrimary = Color.White,
    primaryContainer = LightExtendedColors.primarySoft,
    onPrimaryContainer = LightExtendedColors.primaryDeep,
    secondary = LightExtendedColors.info,
    onSecondary = Color.White,
    background = LightExtendedColors.canvas,
    onBackground = LightExtendedColors.textPrimary,
    surface = LightExtendedColors.card,
    onSurface = LightExtendedColors.textPrimary,
    surfaceVariant = LightExtendedColors.cardSubtle,
    onSurfaceVariant = LightExtendedColors.textSecondary,
    outline = LightExtendedColors.border,
    error = LightExtendedColors.danger,
    onError = Color.White,
)

private val DarkColorScheme = darkColorScheme(
    primary = DarkExtendedColors.primary,
    onPrimary = Color.White,
    primaryContainer = DarkExtendedColors.primarySoft,
    onPrimaryContainer = DarkExtendedColors.primary,
    secondary = DarkExtendedColors.info,
    onSecondary = DarkExtendedColors.canvas,
    background = DarkExtendedColors.canvas,
    onBackground = DarkExtendedColors.textPrimary,
    surface = DarkExtendedColors.card,
    onSurface = DarkExtendedColors.textPrimary,
    surfaceVariant = DarkExtendedColors.cardSubtle,
    onSurfaceVariant = DarkExtendedColors.textSecondary,
    outline = DarkExtendedColors.border,
    error = DarkExtendedColors.danger,
    onError = Color.White,
)

@Composable
fun NotificationFixTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    content: @Composable () -> Unit,
) {
    val useDark = when (themePreference) {
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
    }

    val extended = if (useDark) DarkExtendedColors else LightExtendedColors
    val scheme = if (useDark) DarkColorScheme else LightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !useDark
            insetsController.isAppearanceLightNavigationBars = !useDark
        }
    }

    CompositionLocalProvider(LocalAppColors provides extended) {
        MaterialTheme(
            colorScheme = scheme,
            typography = AppTypography,
            content = content,
        )
    }
}
