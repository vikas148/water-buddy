package com.waterbuddy.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colors sampled from the design mockups (docs/design). */
object WaterColors {
    val Blue = Color(0xFF2F7BF5)
    val BlueLight = Color(0xFF55A2FF)
    val BlueDeep = Color(0xFF1F5FD6)
    val Navy = Color(0xFF1D2B4F)
    val Cream = Color(0xFFF7F4EE)
    val Heart = Color(0xFFFF6F91)
    val Sun = Color(0xFFFFA83D)
    val Leaf = Color(0xFF4CB782)
    val Water = Color(0xFF3BA7E0)
}

private val Light = lightColorScheme(
    primary = WaterColors.Blue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDEAFF),
    onPrimaryContainer = Color(0xFF0B2A66),
    // Material uses "secondary" for selected tabs, chips and segments; the mockups make those blue.
    // Pink stays available as WaterColors.Heart for hearts and love.
    secondary = Color(0xFF3F7FE0),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDEAFF),
    onSecondaryContainer = Color(0xFF0B2A66),
    tertiary = WaterColors.Sun,
    tertiaryContainer = Color(0xFFFFEBD1),
    onTertiaryContainer = Color(0xFF5A3200),
    background = WaterColors.Cream,
    onBackground = WaterColors.Navy,
    surface = Color(0xFFFFFFFF),
    onSurface = WaterColors.Navy,
    surfaceVariant = Color(0xFFEAF2FB),
    onSurfaceVariant = Color(0xFF5B6784),
    surfaceContainerHighest = Color(0xFFE6EEF8),
    outline = Color(0xFFCCD6E6),
    outlineVariant = Color(0xFFE2E8F2),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8DB9FF),
    onPrimary = Color(0xFF00306F),
    primaryContainer = Color(0xFF1B4A9B),
    onPrimaryContainer = Color(0xFFDDEAFF),
    secondary = Color(0xFF9EC3FF),
    secondaryContainer = Color(0xFF1B4A9B),
    onSecondaryContainer = Color(0xFFDDEAFF),
    tertiary = Color(0xFFFFC27A),
    tertiaryContainer = Color(0xFF5E3A06),
    background = Color(0xFF0E1728),
    onBackground = Color(0xFFE4EAF6),
    surface = Color(0xFF172238),
    onSurface = Color(0xFFE4EAF6),
    surfaceVariant = Color(0xFF223050),
    onSurfaceVariant = Color(0xFFB4C0D8),
    outline = Color(0xFF45557A),
    outlineVariant = Color(0xFF2C3A5C),
)

@OptIn(ExperimentalTextApi::class)
private fun nunito(weight: Int) = Font(
    R.font.nunito,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Rounded, friendly type from the mockups (Nunito, SIL Open Font License). */
val Nunito = FontFamily(nunito(400), nunito(600), nunito(700), nunito(800), nunito(900))

private fun style(size: Int, weight: Int, line: Int, spacing: Double = 0.0) = TextStyle(
    fontFamily = Nunito,
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = spacing.sp,
)

private val WaterTypography = Typography(
    displayLarge = style(52, 900, 58, -0.5),
    displayMedium = style(42, 900, 48, -0.25),
    displaySmall = style(34, 800, 40),
    headlineLarge = style(30, 800, 36),
    headlineMedium = style(26, 800, 32),
    headlineSmall = style(22, 800, 28),
    titleLarge = style(20, 800, 26),
    titleMedium = style(17, 700, 22),
    titleSmall = style(15, 700, 20),
    bodyLarge = style(16, 600, 23),
    bodyMedium = style(14, 600, 20),
    bodySmall = style(12, 600, 16),
    labelLarge = style(15, 800, 20),
    labelMedium = style(13, 700, 16),
    labelSmall = style(11, 700, 14),
)

private val WaterShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Composable
fun WaterBuddyTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        typography = WaterTypography,
        shapes = WaterShapes,
        content = content,
    )
}
