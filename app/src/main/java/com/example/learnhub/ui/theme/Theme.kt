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
    primary = IceSky,
    onPrimary = NavyAbyss,
    primaryContainer = RoyalNavy,
    onPrimaryContainer = IceSky,
    secondary = MistBlue,
    onSecondary = NavyAbyss,
    secondaryContainer = Color(0xFF0E2C59),
    onSecondaryContainer = IceSky,
    tertiary = SteelBlue,
    onTertiary = PureWhite,
    background = NavyAbyss,
    onBackground = Color(0xFFEAF4FF),
    surface = Color(0xFF071B38),
    onSurface = Color(0xFFEAF4FF),
    surfaceVariant = Color(0xFF0D284E),
    onSurfaceVariant = MistBlue,
    outline = Color(0xFF284D7A),
    error = DangerRed,
    onError = PureWhite
)

private val LightColorScheme = lightColorScheme(
    primary = RoyalNavy,
    onPrimary = PureWhite,
    primaryContainer = IceSky,
    onPrimaryContainer = NavyAbyss,
    secondary = SteelBlue,
    onSecondary = PureWhite,
    secondaryContainer = SurfaceTint,
    onSecondaryContainer = NavyAbyss,
    tertiary = MistBlue,
    onTertiary = NavyAbyss,
    background = AppBackground,
    onBackground = TextPrimary,
    surface = PureWhite,
    onSurface = TextPrimary,
    surfaceVariant = CardSlateLight,
    onSurfaceVariant = TextSecondary,
    outline = OutlineBorder,
    error = DangerRed,
    onError = PureWhite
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
