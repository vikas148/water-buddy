package com.waterbuddy.core.designsystem

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.sin

/**
 * Placeholder pond landscape drawn in code: sky, hills, a waterfall, foliage, water with
 * waves, lily pads and sparkles. The hired artist's layered pond art replaces this later
 * (docs/design/artist-brief.md, section 4); callers only pass the water level.
 *
 * [waterTop] is where the water surface sits, as a fraction of the height from the top.
 */
@Composable
fun PondScene(
    modifier: Modifier = Modifier,
    waterTop: Float = 0.62f,
    night: Boolean = false,
    animate: Boolean = true,
    decor: Set<String> = LocalPondDecor.current,
    theme: PondTheme = LocalPondTheme.current,
) {
    val palette = theme.palette()
    val level by animateFloatAsState(waterTop, tween(900), label = "water")
    val phase = if (animate) {
        val t = rememberInfiniteTransition(label = "pond")
        val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(5200, easing = LinearEasing)), label = "waves")
        val tw by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2400), RepeatMode.Reverse), label = "twinkle")
        p to tw
    } else {
        0f to 0.5f
    }
    val art = LocalPondLayers.current
    Canvas(modifier) {
        // Each layer uses the artist's image when one is published, otherwise the drawing.
        art?.sky?.let { drawCover(it) } ?: drawSky(night, palette)
        drawDecorBack(decor)
        art?.far?.let { drawCover(it) } ?: run {
            drawHills(night, palette)
            drawWaterfall(level, phase.first, night)
            drawFoliage(night, palette)
        }
        drawSeasonParticles(theme, phase.first, level)
        art?.water?.let { drawWaterLayer(it, level) } ?: drawWater(level, phase.first, night)
        art?.front?.let { drawBottom(it) } ?: drawLilyPads(level, phase.first)
        drawDecorFront(decor, level, phase.first, phase.second, night)
        drawSparkles(level, phase.second, night)
    }
}

/**
 * Pond art published from the admin panel (docs/design/artist-brief.md, section 4).
 * Any layer may be missing; missing layers are drawn in code.
 */
class PondLayers(val sky: ImageBitmap?, val far: ImageBitmap?, val water: ImageBitmap?, val front: ImageBitmap?)

val LocalPondLayers = staticCompositionLocalOf<PondLayers?> { null }

/** Scales to fill the whole area, cropping the overflow (like CSS background-size: cover). */
private fun DrawScope.drawCover(image: ImageBitmap) {
    val scale = maxOf(size.width / image.width, size.height / image.height)
    val srcW = (size.width / scale).toInt().coerceAtMost(image.width)
    val srcH = (size.height / scale).toInt().coerceAtMost(image.height)
    drawImage(
        image,
        srcOffset = IntOffset((image.width - srcW) / 2, (image.height - srcH) / 2),
        srcSize = IntSize(srcW, srcH),
        dstSize = IntSize(size.width.toInt(), size.height.toInt()),
    )
}

/** The artist draws the surface halfway down the water image; the app slides it to the level. */
private fun DrawScope.drawWaterLayer(image: ImageBitmap, waterTop: Float) {
    val scale = size.width / image.width
    val h = image.height * scale
    val top = size.height * waterTop - h / 2
    drawImage(image, dstOffset = IntOffset(0, top.toInt()), dstSize = IntSize(size.width.toInt(), h.toInt()))
}

/** Scaled to the full width and anchored to the bottom (plants in front). */
private fun DrawScope.drawBottom(image: ImageBitmap) {
    val scale = size.width / image.width
    val h = image.height * scale
    drawImage(image, dstOffset = IntOffset(0, (size.height - h).toInt()), dstSize = IntSize(size.width.toInt(), h.toInt()))
}

private fun DrawScope.drawSky(night: Boolean, palette: PondPalette) {
    val colors = if (night) {
        listOf(Color(0xFF0E1A3A), Color(0xFF233B6E), Color(0xFF3E5C8F))
    } else {
        palette.sky
    }
    drawRect(Brush.verticalGradient(colors))
    if (night) {
        drawCircle(Color(0xFFFFF4C9), radius = size.width * 0.06f, center = Offset(size.width * 0.8f, size.height * 0.1f))
        drawCircle(Color(0xFF233B6E), radius = size.width * 0.05f, center = Offset(size.width * 0.83f, size.height * 0.09f))
    } else {
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0xCCFFF6D8), Color(0x00FFF6D8)),
                center = Offset(size.width * 0.82f, size.height * 0.06f),
                radius = size.width * 0.6f,
            ),
            radius = size.width * 0.6f,
            center = Offset(size.width * 0.82f, size.height * 0.06f),
        )
    }
}

private fun DrawScope.hill(baseY: Float, amp: Float, waves: Float, shift: Float, color: Color) {
    val path = Path().apply {
        moveTo(0f, size.height)
        lineTo(0f, baseY)
        val steps = 24
        for (i in 0..steps) {
            val x = size.width * i / steps
            val y = baseY - amp * (0.6f + 0.4f * sin((i / steps.toFloat() * waves + shift) * PI.toFloat()))
            lineTo(x, y)
        }
        lineTo(size.width, size.height)
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.drawHills(night: Boolean, palette: PondPalette) {
    val h = size.height
    hill(h * 0.40f, h * 0.10f, 1.6f, 0.2f, if (night) Color(0xFF2C4B6B) else palette.farHill)
    hill(h * 0.50f, h * 0.08f, 2.3f, 1.1f, if (night) Color(0xFF24445A) else palette.nearHill)
}

private fun DrawScope.drawWaterfall(waterTop: Float, phase: Float, night: Boolean) {
    val w = size.width
    val h = size.height
    val left = w * 0.17f
    val right = w * 0.25f
    val top = h * 0.40f
    val bottom = h * waterTop
    if (bottom <= top) return
    drawRect(
        Brush.verticalGradient(
            if (night) listOf(Color(0x008FB3D9), Color(0xCCBFD8F0)) else listOf(Color(0x00E6F7FF), Color(0xE6D3EFFC)),
            startY = top,
            endY = bottom,
        ),
        topLeft = Offset(left, top),
        size = Size(right - left, bottom - top),
    )
    // Falling streaks.
    for (i in 0 until 5) {
        val x = left + (right - left) * (0.15f + i * 0.17f)
        val offset = ((phase * 3 + i * 0.37f) % 1f) * (bottom - top)
        drawLine(Color.White.copy(alpha = 0.8f), Offset(x, top + offset * 0.5f), Offset(x, top + offset), strokeWidth = w * 0.006f)
    }
    // Mist where it meets the pond.
    drawOval(Color.White.copy(alpha = 0.75f), topLeft = Offset(left - w * 0.05f, bottom - h * 0.02f), size = Size((right - left) + w * 0.1f, h * 0.045f))
}

private fun DrawScope.drawFoliage(night: Boolean, palette: PondPalette) {
    val w = size.width
    val h = size.height
    val dark = if (night) Color(0xFF1C3B3A) else palette.treeDark
    val mid = if (night) Color(0xFF24504A) else palette.treeMid
    val light = if (night) Color(0xFF2E6157) else palette.treeLight
    // Kept low and at the edges so text on the sky stays readable.
    // Left cluster.
    drawCircle(dark, w * 0.17f, Offset(-w * 0.02f, h * 0.50f))
    drawCircle(mid, w * 0.12f, Offset(w * 0.07f, h * 0.43f))
    drawCircle(light, w * 0.065f, Offset(w * 0.12f, h * 0.39f))
    // Right cluster.
    drawCircle(dark, w * 0.18f, Offset(w * 1.03f, h * 0.53f))
    drawCircle(mid, w * 0.12f, Offset(w * 0.93f, h * 0.47f))
    drawCircle(light, w * 0.06f, Offset(w * 0.88f, h * 0.43f))
}

private fun DrawScope.drawWater(waterTop: Float, phase: Float, night: Boolean) {
    val w = size.width
    val h = size.height
    val top = h * waterTop
    val colors = if (night) {
        listOf(Color(0xFF3F79A8), Color(0xFF285A8A), Color(0xFF173E68))
    } else {
        listOf(Color(0xFF8FDAF2), Color(0xFF45AEDF), Color(0xFF2386C4))
    }
    fun wave(amp: Float, speed: Float, offsetY: Float): Path = Path().apply {
        moveTo(0f, h)
        lineTo(0f, top + offsetY)
        val steps = 32
        for (i in 0..steps) {
            val x = w * i / steps
            val y = top + offsetY + amp * sin(((i / steps.toFloat()) * 2f + phase * speed) * 2 * PI.toFloat())
            lineTo(x, y)
        }
        lineTo(w, h)
        close()
    }
    drawPath(wave(h * 0.010f, 1f, 0f), colors[0].copy(alpha = 0.7f))
    drawPath(wave(h * 0.012f, -1f, h * 0.012f), Brush.verticalGradient(colors, startY = top, endY = h))
    // Light ripples.
    for (i in 0 until 4) {
        val y = top + h * (0.06f + i * 0.07f)
        if (y > h) break
        val x = w * ((0.2f + i * 0.23f + phase * 0.1f) % 1f)
        drawLine(Color.White.copy(alpha = 0.35f), Offset(x, y), Offset(x + w * 0.12f, y), strokeWidth = h * 0.004f)
    }
}

private fun DrawScope.drawLilyPads(waterTop: Float, phase: Float) {
    val w = size.width
    val h = size.height
    val top = h * waterTop
    val bob = sin(phase * 2 * PI.toFloat()) * h * 0.004f
    fun pad(cx: Float, cy: Float, r: Float) {
        drawArc(Color(0xFF4CAF6E), startAngle = 20f, sweepAngle = 320f, useCenter = true, topLeft = Offset(cx - r, cy - r * 0.45f), size = Size(r * 2, r * 0.9f))
        drawArc(Color(0xFF6CC98A), startAngle = 20f, sweepAngle = 320f, useCenter = true, topLeft = Offset(cx - r * 0.7f, cy - r * 0.3f), size = Size(r * 1.4f, r * 0.6f))
    }
    pad(w * 0.12f, top + h * 0.05f + bob, w * 0.09f)
    pad(w * 0.86f, top + h * 0.09f - bob, w * 0.11f)
    pad(w * 0.70f, top + h * 0.20f + bob, w * 0.07f)
    // A pink lotus on the right pad.
    val fx = w * 0.86f
    val fy = top + h * 0.075f - bob
    val petal = w * 0.03f
    for (i in -2..2) {
        drawOval(Color(0xFFFF9EC0), topLeft = Offset(fx + i * petal * 0.55f - petal / 2, fy - petal * 1.2f + kotlin.math.abs(i) * petal * 0.2f), size = Size(petal, petal * 1.4f))
    }
    drawCircle(Color(0xFFFFD66B), petal * 0.35f, Offset(fx, fy - petal * 0.3f))
}

private fun DrawScope.drawSparkles(waterTop: Float, twinkle: Float, night: Boolean) {
    val w = size.width
    val h = size.height
    val spots = listOf(0.30f to 0.18f, 0.62f to 0.12f, 0.48f to 0.34f, 0.78f to 0.44f, 0.22f to 0.52f)
    spots.forEachIndexed { i, (x, y) ->
        val a = if (i % 2 == 0) twinkle else 1f - twinkle
        drawCircle(Color.White.copy(alpha = 0.25f + 0.55f * a), radius = w * (if (night) 0.006f else 0.008f), center = Offset(w * x, h * y))
    }
    // Bubbles under the surface.
    val top = h * waterTop
    for (i in 0 until 3) {
        val y = top + h * (0.08f + 0.05f * i)
        if (y < h) drawCircle(Color.White.copy(alpha = 0.35f), radius = w * 0.012f, center = Offset(w * (0.4f + 0.1f * i), y))
    }
}
