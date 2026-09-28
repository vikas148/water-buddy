package com.waterbuddy.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.PI
import kotlin.math.sin

/**
 * Pond decorations bought in the collection (slugs from the server catalog) that are switched
 * on. Screens provide it; [PondScene] draws them. Unknown slugs are ignored.
 */
val LocalPondDecor = staticCompositionLocalOf<Set<String>> { emptySet() }

/** Behind the hills. */
internal fun DrawScope.drawDecorBack(decor: Set<String>) {
    if ("rainbow" in decor) drawRainbow(Offset(size.width * 0.21f, size.height * 0.46f), size.width * 0.34f)
}

/** In front of the water, placed away from where the pet and its speech bubble sit. */
internal fun DrawScope.drawDecorFront(decor: Set<String>, waterTop: Float, phase: Float, twinkle: Float, night: Boolean) {
    val w = size.width
    val h = size.height
    val surface = h * waterTop
    if ("lanterns" in decor) drawLanterns(Offset(w * 0.04f, h * 0.07f), Offset(w * 0.96f, h * 0.11f), night)
    if ("lotus" in decor) {
        drawLotus(Offset(w * 0.64f, surface + h * 0.025f), w * 0.05f)
        drawLotus(Offset(w * 0.86f, surface + h * 0.05f), w * 0.04f)
    }
    if ("rubber_duck" in decor) {
        val bob = sin(phase * 2 * PI.toFloat()) * h * 0.006f
        drawRubberDuck(Offset(w * 0.52f, surface + bob), w * 0.07f)
    }
    if ("fireflies" in decor && night) drawFireflies(surface, twinkle)
}

private fun DrawScope.drawRainbow(center: Offset, radius: Float) {
    val bands = listOf(Color(0xFFFF8A80), Color(0xFFFFCC80), Color(0xFFFFF59D), Color(0xFFA5D6A7), Color(0xFF90CAF9), Color(0xFFCE93D8))
    val band = radius * 0.08f
    bands.forEachIndexed { i, c ->
        val r = radius - i * band
        drawArc(
            c.copy(alpha = 0.55f),
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = center - Offset(r, r),
            size = Size(r * 2, r * 2),
            style = Stroke(width = band),
        )
    }
}

private fun DrawScope.drawLanterns(from: Offset, to: Offset, night: Boolean) {
    val string = Path().apply {
        moveTo(from.x, from.y)
        quadraticTo((from.x + to.x) / 2, (from.y + to.y) / 2 + size.height * 0.05f, to.x, to.y)
    }
    drawPath(string, Color(0xFF6D5A4B), style = Stroke(width = size.width * 0.004f))
    val colors = listOf(Color(0xFFFF7A6B), Color(0xFFFFB74D), Color(0xFFFFE082))
    val n = 7
    for (i in 1 until n) {
        val t = i / n.toFloat()
        // A point on the same curve as the string.
        val x = (1 - t) * (1 - t) * from.x + 2 * (1 - t) * t * (from.x + to.x) / 2 + t * t * to.x
        val cy = (from.y + to.y) / 2 + size.height * 0.05f
        val y = (1 - t) * (1 - t) * from.y + 2 * (1 - t) * t * cy + t * t * to.y
        val lw = size.width * 0.045f
        val lh = lw * 1.3f
        val c = colors[i % colors.size]
        if (night) drawCircle(c.copy(alpha = 0.25f), radius = lw * 1.2f, center = Offset(x, y + lh * 0.6f))
        drawRoundRect(c, topLeft = Offset(x - lw / 2, y + lh * 0.1f), size = Size(lw, lh), cornerRadius = androidx.compose.ui.geometry.CornerRadius(lw / 2))
        drawRect(Color(0xFF6D5A4B), topLeft = Offset(x - lw * 0.25f, y), size = Size(lw * 0.5f, lh * 0.12f))
    }
}

private fun DrawScope.drawLotus(center: Offset, r: Float) {
    drawOval(Color(0xFF5DBB7E), topLeft = center - Offset(r * 1.4f, r * 0.2f), size = Size(r * 2.8f, r * 0.7f))
    val petal = Color(0xFFF7A1C4)
    for (angle in listOf(-50f, -25f, 0f, 25f, 50f)) {
        rotate(angle, pivot = center) {
            drawOval(petal, topLeft = center - Offset(r * 0.3f, r * 1.1f), size = Size(r * 0.6f, r * 1.2f))
        }
    }
    drawCircle(Color(0xFFFFE082), radius = r * 0.22f, center = center - Offset(0f, r * 0.2f))
}

private fun DrawScope.drawRubberDuck(base: Offset, s: Float) {
    val yellow = Color(0xFFFFD84D)
    drawOval(yellow, topLeft = base - Offset(s * 0.6f, s * 0.45f), size = Size(s * 1.2f, s * 0.6f)) // body
    drawCircle(yellow, radius = s * 0.3f, center = base - Offset(-s * 0.25f, s * 0.6f)) // head
    drawOval(Color(0xFFFF9F2E), topLeft = base - Offset(-s * 0.48f, s * 0.64f), size = Size(s * 0.28f, s * 0.14f)) // beak
    drawCircle(Color(0xFF3B2A20), radius = s * 0.045f, center = base - Offset(-s * 0.32f, s * 0.7f)) // eye
    drawOval(Color(0xFFF5C400), topLeft = base - Offset(s * 0.35f, s * 0.35f), size = Size(s * 0.45f, s * 0.22f)) // wing
}

private fun DrawScope.drawFireflies(surface: Float, twinkle: Float) {
    val spots = listOf(0.55f to 0.55f, 0.68f to 0.42f, 0.8f to 0.6f, 0.9f to 0.38f, 0.6f to 0.3f, 0.75f to 0.25f)
    spots.forEachIndexed { i, (x, y) ->
        val glow = ((twinkle + i * 0.23f) % 1f).let { if (it > 0.5f) 1f - it else it } * 2f
        val c = Offset(size.width * x, surface * y + surface * 0.2f)
        drawCircle(Brush.radialGradient(listOf(Color(0xCCFFF59D), Color(0x00FFF59D)), center = c, radius = size.width * 0.03f), radius = size.width * 0.03f, center = c, alpha = 0.4f + 0.6f * glow)
        drawCircle(Color(0xFFFFF9C4), radius = size.width * 0.006f, center = c)
    }
}

/** One decoration on its own, for the collection. */
@Composable
fun PondDecorPreview(slug: String, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        when (slug) {
            "rainbow" -> drawRainbow(Offset(w / 2, h * 0.8f), w * 0.42f)
            "lanterns" -> drawLanterns(Offset(0f, h * 0.2f), Offset(w, h * 0.25f), night = false)
            "lotus" -> drawLotus(Offset(w / 2, h * 0.6f), w * 0.2f)
            "rubber_duck" -> drawRubberDuck(Offset(w * 0.45f, h * 0.72f), w * 0.4f)
            "fireflies" -> {
                drawRect(Color(0xFF233B6E))
                drawFireflies(h, 0.3f)
            }
        }
    }
}
