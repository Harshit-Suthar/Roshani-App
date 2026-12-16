package com.example.learnhub.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = ForestSoft,
    onPrimary = ForestDeep,
    primaryContainer = ForestGreen,
    onPrimaryContainer = ForestSoft,
    secondary = TerracottaSoft,
    onSecondary = ForestDeep,
    secondaryContainer = Color(0xFF2E3C33),
    onSecondaryContainer = WarmCream,
    tertiary = Terracotta,
    onTertiary = WarmIvory,
    background = Color(0xFF10251C),
    onBackground = WarmCream,
    surface = Color(0xFF152E23),
    onSurface = WarmCream,
    surfaceVariant = Color(0xFF1E3B2E),
    onSurfaceVariant = Color(0xFFC9C1B2),
    outline = Color(0xFF395948),
    error = DangerRed,
    onError = WarmIvory
)

private val LightColorScheme = lightColorScheme(
    primary = ForestGreen,
    onPrimary = WarmIvory,
    primaryContainer = ForestSoft,
    onPrimaryContainer = ForestDeep,
    secondary = TerracottaDeep,
    onSecondary = WarmIvory,
    secondaryContainer = SurfaceTint,
    onSecondaryContainer = EspressoInk,
    tertiary = Terracotta,
    onTertiary = WarmIvory,
    background = WarmCream,
    onBackground = EspressoInk,
    surface = WarmIvory,
    onSurface = EspressoInk,
    surfaceVariant = WarmSand,
    onSurfaceVariant = WarmTaupe,
    outline = WarmBorder,
    error = DangerRed,
    onError = WarmIvory
)

@Composable
fun LearnHubTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
