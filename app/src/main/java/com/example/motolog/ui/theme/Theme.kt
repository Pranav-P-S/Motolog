package com.example.motolog.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val AmoledColorScheme = darkColorScheme(
    primary = NeonGreen,
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF00381E),
    onPrimaryContainer = NeonGreen,
    secondary = Color(0xFF00E5FF),
    onSecondary = Color.Black,
    background = AmoledBackground,
    onBackground = HighContrastWhite,
    surface = AmoledSurface,
    onSurface = HighContrastWhite,
    surfaceVariant = AmoledSurfaceVariant,
    onSurfaceVariant = MutedGray,
    error = UrgencyRed,
    onError = Color.Black
)

private val StandardDarkColorScheme = darkColorScheme(
    primary = NeonGreen,
    onPrimary = Color.Black,
    background = Color(0xFF121212),
    surface = Color(0xFF1E1E1E),
    onBackground = Color.White,
    onSurface = Color.White,
    error = UrgencyRed
)

private val StandardLightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = Color.White,
    background = LightBackground,
    surface = LightSurface,
    onBackground = LightOnSurface,
    onSurface = LightOnSurface,
    error = UrgencyRed
)

@Composable
fun MotoLogTheme(
    themeMode: String = "AMOLED", // "AMOLED", "DARK", "LIGHT", "SYSTEM"
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemInDark = isSystemInDarkTheme()

    val isDark = when (themeMode) {
        "AMOLED", "DARK" -> true
        "LIGHT" -> false
        else -> systemInDark
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (isDark) {
                if (themeMode == "AMOLED") {
                    dynamicDarkColorScheme(context).copy(
                        background = AmoledBackground,
                        surface = AmoledSurface
                    )
                } else {
                    dynamicDarkColorScheme(context)
                }
            } else {
                dynamicLightColorScheme(context)
            }
        }
        themeMode == "AMOLED" -> AmoledColorScheme
        isDark -> StandardDarkColorScheme
        else -> StandardLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
