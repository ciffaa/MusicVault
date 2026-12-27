package com.local.musicvault.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.local.musicvault.model.AppThemeMode

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFD0BCFF),
    background = Color(0xFF0E0E10),
    surface = Color(0xFF16161A)
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF3F51B5),
    background = Color(0xFFF6F6F8),
    surface = Color(0xFFFFFFFF)
)

private val GreenScheme = darkColorScheme(
    primary = Color(0xFF4ADE80),
    secondary = Color(0xFF22C55E),
    background = Color(0xFF08140E),
    surface = Color(0xFF102419)
)

private val NothingScheme = darkColorScheme(
    primary = Color(0xFFD71921),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF2A090B),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFFFFFFFF),
    onSecondary = Color(0xFF000000),
    secondaryContainer = Color(0xFF1F1F1F),
    onSecondaryContainer = Color(0xFFFFFFFF),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF5F5F5),
    surface = Color(0xFF0C0C0C),
    onSurface = Color(0xFFF5F5F5),
    surfaceVariant = Color(0xFF161616),
    onSurfaceVariant = Color(0xFFA0A0A0),
    outline = Color(0xFF2E2E2E),
    error = Color(0xFFD71921)
)

private fun nothingTypography(): Typography {
    val base = Typography()
    val mono = FontFamily.Monospace
    return Typography(
        displayLarge = base.displayLarge.copy(fontFamily = mono, letterSpacing = 1.5.sp),
        displayMedium = base.displayMedium.copy(fontFamily = mono, letterSpacing = 1.2.sp),
        displaySmall = base.displaySmall.copy(fontFamily = mono, letterSpacing = 1.sp),
        headlineLarge = base.headlineLarge.copy(fontFamily = mono, letterSpacing = 1.2.sp),
        headlineMedium = base.headlineMedium.copy(fontFamily = mono, letterSpacing = 1.sp),
        headlineSmall = base.headlineSmall.copy(fontFamily = mono, letterSpacing = 0.8.sp),
        titleLarge = base.titleLarge.copy(fontFamily = mono, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontFamily = mono, letterSpacing = 1.sp),
        titleSmall = base.titleSmall.copy(fontFamily = mono, letterSpacing = 0.8.sp),
        bodyLarge = base.bodyLarge.copy(fontFamily = mono, letterSpacing = 0.4.sp),
        bodyMedium = base.bodyMedium.copy(fontFamily = mono, letterSpacing = 0.3.sp),
        bodySmall = base.bodySmall.copy(fontFamily = mono, letterSpacing = 0.4.sp),
        labelLarge = base.labelLarge.copy(fontFamily = mono, letterSpacing = 1.sp),
        labelMedium = base.labelMedium.copy(fontFamily = mono, letterSpacing = 0.8.sp),
        labelSmall = base.labelSmall.copy(fontFamily = mono, letterSpacing = 0.8.sp)
    )
}

@Composable
fun MusicVaultTheme(
    mode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val scheme = when (mode) {
        AppThemeMode.DARK -> DarkScheme
        AppThemeMode.LIGHT -> LightScheme
        AppThemeMode.GREEN -> GreenScheme
        AppThemeMode.NOTHING_OS -> NothingScheme
    }

    val typography = if (mode == AppThemeMode.NOTHING_OS) {
        nothingTypography()
    } else {
        Typography()
    }

    MaterialTheme(
        colorScheme = scheme,
        typography = typography,
        content = content
    )
}
