package com.example.learnhub.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Roshani Technologies Brand Palette (from roshani-vert.vercel.app)
val ForestDeep = Color(0xFF18382B)       // --dk
val ForestGreen = Color(0xFF244C3A)      // --te
val ForestSoft = Color(0xFFE3ECE6)       // Soft sage surface / pill / track
val Terracotta = Color(0xFFC96B50)       // --or
val TerracottaDeep = Color(0xFFA84F35)   // Accessible warm terracotta for text & icons
val TerracottaSoft = Color(0xFFDF9278)   // --hi
val WarmCream = Color(0xFFF6F0E4)        // --bg
val WarmSand = Color(0xFFEBE1CE)         // --bg2
val WarmIvory = Color(0xFFFFFDF7)        // --card
val EspressoInk = Color(0xFF292722)      // --tx
val WarmTaupe = Color(0xFF716C62)        // --mu
val WarmBorder = Color(0xFFDAD0BE)       // --ln

// Legacy / Shared Token Aliases (mapped to Roshani Technologies palette)
val NavyAbyss = ForestDeep
val RoyalNavy = ForestGreen
val SteelBlue = TerracottaDeep
val MistBlue = TerracottaSoft
val IceSky = ForestSoft

// Derived Surface, Border & Text Tokens
val SurfaceTint = Color(0xFFF2ECE0)
val CardSlateLight = WarmSand
val CardSlate = TerracottaSoft
val TextPrimary = EspressoInk
val TextSecondary = WarmTaupe
val PureWhite = WarmIvory
val AppBackground = WarmCream
val OutlineBorder = WarmBorder
val SuccessGreen = Color(0xFF236B4B)
val DangerRed = Color(0xFFC0483B)

// Semantic Aliases
val BrandPrimary = ForestGreen
val BrandPrimaryDark = ForestDeep
val BrandSecondary = Terracotta
val SoftIceSurface = ForestSoft

// Gradients
val HeroNavyGradient = Brush.linearGradient(
    colors = listOf(ForestDeep, ForestGreen, Color(0xFFB3583D))
)

val DeepNavyGradient = Brush.verticalGradient(
    colors = listOf(ForestDeep, ForestGreen)
)

val SoftSkyGradient = Brush.verticalGradient(
    colors = listOf(WarmSand, WarmCream)
)
