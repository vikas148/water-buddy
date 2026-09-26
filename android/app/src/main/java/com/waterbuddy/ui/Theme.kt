package com.waterbuddy.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF1E7FB8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCBE8F8),
    secondary = Color(0xFF3E9C8F),
    secondaryContainer = Color(0xFFDDF2EE),
    surfaceVariant = Color(0xFFE3F1F8),
    background = Color(0xFFF7FBFD),
    surface = Color(0xFFF7FBFD),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8CCDF2),
    onPrimary = Color(0xFF00344F),
    primaryContainer = Color(0xFF004C70),
    secondary = Color(0xFF8BD3C6),
    secondaryContainer = Color(0xFF1F4D46),
    surfaceVariant = Color(0xFF203440),
)

@Composable
fun WaterBuddyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
