package com.example.learnhub.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Core Midnight-to-Ice Blue Palette
val NavyAbyss = Color(0xFF021024)
val RoyalNavy = Color(0xFF052659)
val SteelBlue = Color(0xFF5483B3)
val MistBlue = Color(0xFF7DA0CA)
val IceSky = Color(0xFFC1E8FF)

// Derived Surface, Border & Text Tokens
val SurfaceTint = Color(0xFFEAF5FF)
val CardSlateLight = Color(0xFFE4EFFA)
val CardSlate = MistBlue
val TextPrimary = NavyAbyss
val TextSecondary = Color(0xFF4A627D)
val PureWhite = Color(0xFFFFFFFF)
val AppBackground = Color(0xFFF4F8FD)
val OutlineBorder = Color(0xFFCEE0F2)
val SuccessGreen = Color(0xFF1F9D68)
val DangerRed = Color(0xFFD64550)

// Semantic Aliases
val BrandPrimary = RoyalNavy
val BrandPrimaryDark = NavyAbyss
val BrandSecondary = SteelBlue
val SoftIceSurface = IceSky

// Gradients
val HeroNavyGradient = Brush.linearGradient(
    colors = listOf(NavyAbyss, RoyalNavy, SteelBlue)
)

val DeepNavyGradient = Brush.verticalGradient(
    colors = listOf(NavyAbyss, RoyalNavy)
)

val SoftSkyGradient = Brush.verticalGradient(
    colors = listOf(IceSky.copy(alpha = 0.45f), AppBackground)
)
