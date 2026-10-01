package com.waterbuddy.core.designsystem

import androidx.compose.runtime.staticCompositionLocalOf

/** Seasonal looks for the pond (Premium, except the default). The artist's themed layers can replace the painted ones. */
enum class PondTheme(val label: String) {
    DEFAULT("Spring"),
    BLOSSOM("Blossom"),
    AUTUMN("Autumn"),
    WINTER("Winter"),
}

/** The theme chosen in Settings; screens provide it, [PondScene] paints it. */
val LocalPondTheme = staticCompositionLocalOf { PondTheme.DEFAULT }
