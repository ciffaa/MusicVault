package com.local.musicvault.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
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
    secondary = Color(0xFFF2F2F2),
    background = Color(0xFF000000),
    surface = Color(0xFF111111),
    onBackground = Color(0xFFF2F2F2),
    onSurface = Color(0xFFF2F2F2)
)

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
        Typography().let { base ->
            Typography(
                displayLarge = base.displayLarge.copy(fontFamily = FontFamily.Monospace),
                headlineMedium = base.headlineMedium.copy(fontFamily = FontFamily.Monospace),
                titleLarge = base.titleLarge.copy(fontFamily = FontFamily.Monospace),
                bodyLarge = base.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                bodyMedium = base.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                labelLarge = base.labelLarge.copy(fontFamily = FontFamily.Monospace)
            )
        }
    } else {
        Typography()
    }

    MaterialTheme(
        colorScheme = scheme,
        typography = typography,
        content = content
    )
}
