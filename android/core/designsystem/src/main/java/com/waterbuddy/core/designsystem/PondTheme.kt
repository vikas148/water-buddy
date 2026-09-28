package com.waterbuddy.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.PI
import kotlin.math.sin

/** Seasonal looks for the pond (Premium). The artist's themed layers replace these later. */
enum class PondTheme(val label: String) {
    DEFAULT("Spring"),
    BLOSSOM("Blossom"),
    AUTUMN("Autumn"),
    WINTER("Winter"),
}

/** The theme chosen in Settings; screens provide it, [PondScene] draws it. */
val LocalPondTheme = staticCompositionLocalOf { PondTheme.DEFAULT }

/** A still, drawn preview of [theme] for pickers (ignores published pond art, which isn't themed yet). */
@Composable
fun PondThemeSwatch(theme: PondTheme, modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalPondLayers provides null) {
        PondScene(modifier, waterTop = 0.66f, animate = false, decor = emptySet(), theme = theme)
    }
}

internal class PondPalette(
    val sky: List<Color>,
    val farHill: Color,
    val nearHill: Color,
    val treeDark: Color,
    val treeMid: Color,
    val treeLight: Color,
)

internal fun PondTheme.palette(): PondPalette = when (this) {
    PondTheme.DEFAULT -> PondPalette(
        sky = listOf(Color(0xFFB9E3FF), Color(0xFFDDF3F4), Color(0xFFFFF4DC)),
        farHill = Color(0xFFA8D7C0),
        nearHill = Color(0xFF7CC39C),
        treeDark = Color(0xFF3E9467),
        treeMid = Color(0xFF58AE7C),
        treeLight = Color(0xFF7FCB95),
    )
    PondTheme.BLOSSOM -> PondPalette(
        sky = listOf(Color(0xFFFFDDEA), Color(0xFFFFEEF4), Color(0xFFFFF6E6)),
        farHill = Color(0xFFD9E8C8),
        nearHill = Color(0xFFB2D7A4),
        treeDark = Color(0xFFE58AB2),
        treeMid = Color(0xFFF3A6C6),
        treeLight = Color(0xFFFFC8DD),
    )
    PondTheme.AUTUMN -> PondPalette(
        sky = listOf(Color(0xFFFFD9AE), Color(0xFFFFEBD1), Color(0xFFFFF5E4)),
        farHill = Color(0xFFE6C38B),
        nearHill = Color(0xFFCF9A5C),
        treeDark = Color(0xFFB4502C),
        treeMid = Color(0xFFD9752F),
        treeLight = Color(0xFFF1A33C),
    )
    PondTheme.WINTER -> PondPalette(
        sky = listOf(Color(0xFFCFE3F5), Color(0xFFE6F0F9), Color(0xFFF6FAFE)),
        farHill = Color(0xFFF1F6FB),
        nearHill = Color(0xFFDDE8F2),
        treeDark = Color(0xFF2E6A5D),
        treeMid = Color(0xFF4C8A7B),
        treeLight = Color(0xFFF4F8FC), // snow on the tree tops
    )
}

/** Petals, leaves or snow drifting down, looping with [phase] (0..1). */
internal fun DrawScope.drawSeasonParticles(theme: PondTheme, phase: Float, waterTop: Float) {
    if (theme == PondTheme.DEFAULT) return
    val w = size.width
    val bottom = size.height * waterTop
    val count = if (theme == PondTheme.WINTER) 18 else 10
    for (i in 0 until count) {
        // Each particle has its own column, speed and starting point.
        val seed = (i * 0.618034f) % 1f
        val t = (phase * (0.6f + seed * 0.8f) + seed) % 1f
        val x = w * ((seed * 1.3f + 0.15f * sin((t * 2 + seed) * 2 * PI.toFloat())) % 1f)
        val y = bottom * t
        when (theme) {
            PondTheme.WINTER -> drawCircle(Color.White.copy(alpha = 0.9f), radius = w * (0.006f + 0.006f * seed), center = Offset(x, y))
            PondTheme.BLOSSOM -> rotate(t * 360f + i * 40f, Offset(x, y)) {
                drawOval(Color(0xFFFFB3CF), topLeft = Offset(x - w * 0.009f, y - w * 0.005f), size = Size(w * 0.018f, w * 0.01f))
            }
            PondTheme.AUTUMN -> rotate(t * 300f + i * 55f, Offset(x, y)) {
                val c = if (i % 2 == 0) Color(0xFFE0782E) else Color(0xFFC9492A)
                drawOval(c, topLeft = Offset(x - w * 0.012f, y - w * 0.006f), size = Size(w * 0.024f, w * 0.012f))
            }
            PondTheme.DEFAULT -> Unit
        }
    }
}
