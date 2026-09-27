package com.waterbuddy.feature.pet

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.core.model.Mood

/*
 * The buddies drawn in code: placeholders until the artist's Rive files are published
 * (docs/design/artist-brief.md). Every buddy shares the same face, so moods read the same
 * whoever lives in the pond. Sizes are fractions of the canvas, so they draw at any size.
 */

internal val Ink = Color(0xFF3B2A20)
internal val Blush = Color(0xFFF4A3A3)
private val Pink = Color(0xFFF6B8C4)

/** Draws [buddy] with [mood]; unknown buddies fall back to Olli. */
internal fun DrawScope.drawBuddy(buddy: Buddy, mood: Mood, blink: Float) {
    when (buddy.slug) {
        "froggy" -> if (buddy.grownUp) drawFrog(mood, blink) else drawTadpole(mood, blink)
        "bunny" -> drawBunny(mood, blink)
        "kitten" -> drawKitten(mood, blink)
        "duckling" -> drawDuck(mood, blink, grownUp = buddy.grownUp)
        "axolotl" -> drawAxolotl(mood, blink)
        "koi" -> drawKoi(mood, blink)
        else -> drawOtter(mood, blink)
    }
}

/**
 * Eyes, mouth and blush for [mood]. Positions are fractions of the canvas: eyes at [eyeY],
 * [eyeDx] either side of the middle; the mouth at [mouthY] (skipped when [mouth] is false,
 * e.g. under a duck's beak).
 */
internal fun DrawScope.drawFace(
    mood: Mood,
    blink: Float,
    eyeY: Float = 0.3f,
    eyeDx: Float = 0.13f,
    mouthY: Float = 0.44f,
    blushY: Float = 0.4f,
    blushDx: Float = 0.22f,
    scale: Float = 1f,
    mouth: Boolean = true,
) {
    val w = size.width
    val h = size.height
    val k = w * scale
    val eyes = listOf(Offset(w * (0.5f - eyeDx), h * eyeY), Offset(w * (0.5f + eyeDx), h * eyeY))
    val stroke = Stroke(width = k * 0.025f, cap = StrokeCap.Round)
    when (mood) {
        Mood.SLEEPY -> eyes.forEach { e ->
            drawArc(Ink, 0f, 180f, false, topLeft = e - Offset(k * 0.05f, k * 0.03f), size = Size(k * 0.1f, k * 0.06f), style = stroke)
        }
        Mood.CELEBRATING, Mood.PROUD -> eyes.forEach { e ->
            drawArc(Ink, 180f, 180f, false, topLeft = e - Offset(k * 0.05f, k * 0.02f), size = Size(k * 0.1f, k * 0.08f), style = stroke)
        }
        Mood.TIRED, Mood.FOOD_COMA -> eyes.forEach { e ->
            drawOval(Ink, topLeft = e - Offset(k * 0.045f, k * 0.015f), size = Size(k * 0.09f, k * 0.03f * blink))
        }
        else -> eyes.forEach { e ->
            drawOval(Ink, topLeft = e - Offset(k * 0.04f, k * 0.045f * blink), size = Size(k * 0.08f, k * 0.09f * blink))
            drawCircle(Color.White, radius = k * 0.013f, center = e - Offset(k * 0.012f, k * 0.018f))
        }
    }
    if (mouth) {
        val cx = w * 0.5f
        val top = h * mouthY
        when (mood) {
            Mood.THIRSTY, Mood.DUSTY -> drawArc(Ink, 200f, 140f, false, Offset(cx - k * 0.06f, top + k * 0.02f), Size(k * 0.12f, k * 0.06f), style = stroke)
            Mood.SLEEPY, Mood.TIRED -> drawCircle(Ink, radius = k * 0.02f, center = Offset(cx, top + k * 0.03f), style = Stroke(k * 0.015f))
            Mood.CELEBRATING -> drawPath(
                Path().apply {
                    arcTo(Rect(Offset(cx - k * 0.08f, top - k * 0.02f), Size(k * 0.16f, k * 0.1f)), 0f, 180f, forceMoveTo = true)
                    close()
                },
                Ink,
            )
            else -> drawArc(Ink, 20f, 140f, false, Offset(cx - k * 0.07f, top - k * 0.02f), Size(k * 0.14f, k * 0.06f), style = stroke)
        }
    }
    if (mood == Mood.CELEBRATING || mood == Mood.PROUD || mood == Mood.HAPPY || mood == Mood.PLAYFUL) {
        drawCircle(Blush.copy(alpha = 0.6f), radius = k * 0.04f, center = Offset(w * (0.5f - blushDx), h * blushY))
        drawCircle(Blush.copy(alpha = 0.6f), radius = k * 0.04f, center = Offset(w * (0.5f + blushDx), h * blushY))
    }
}

private fun DrawScope.oval(color: Color, x: Float, y: Float, width: Float, height: Float) =
    drawOval(color, topLeft = Offset(size.width * x, size.height * y), size = Size(size.width * width, size.height * height))

private fun DrawScope.circle(color: Color, x: Float, y: Float, r: Float) =
    drawCircle(color, radius = size.width * r, center = Offset(size.width * x, size.height * y))

// --- Olli the otter ----------------------------------------------------------------------

private val Fur = Color(0xFFB07A52)
private val Belly = Color(0xFFF3DCC2)

internal fun DrawScope.drawOtter(mood: Mood, blink: Float) {
    circle(Fur, 0.28f, 0.2f, 0.09f)
    circle(Fur, 0.72f, 0.2f, 0.09f)
    oval(Fur, 0.14f, 0.12f, 0.72f, 0.86f)
    oval(Belly, 0.28f, 0.42f, 0.44f, 0.5f)
    oval(Belly, 0.34f, 0.36f, 0.32f, 0.18f) // muzzle
    circle(Ink, 0.5f, 0.39f, 0.035f) // nose
    drawFace(mood, blink)
    oval(Fur, 0.3f, 0.58f, 0.14f, 0.1f) // paws
    oval(Fur, 0.56f, 0.58f, 0.14f, 0.1f)
}

// --- Froggy: a tadpole until the streak, then a frog --------------------------------------

private val FrogGreen = Color(0xFF6CC56B)
private val FrogBelly = Color(0xFFDDF3BF)

private fun DrawScope.drawFrog(mood: Mood, blink: Float) {
    oval(FrogGreen, 0.1f, 0.32f, 0.8f, 0.66f)
    oval(FrogBelly, 0.26f, 0.56f, 0.48f, 0.4f)
    // Eyes sit on bumps on top of the head.
    circle(FrogGreen, 0.32f, 0.3f, 0.14f)
    circle(FrogGreen, 0.68f, 0.3f, 0.14f)
    circle(Color.White, 0.32f, 0.29f, 0.095f)
    circle(Color.White, 0.68f, 0.29f, 0.095f)
    drawFace(mood, blink, eyeY = 0.29f, eyeDx = 0.18f, mouthY = 0.5f, blushY = 0.52f, blushDx = 0.26f, scale = 1.1f)
    oval(FrogGreen, 0.2f, 0.84f, 0.22f, 0.12f) // feet
    oval(FrogGreen, 0.58f, 0.84f, 0.22f, 0.12f)
}

private val TadpoleBlue = Color(0xFF8DA2C8)

private fun DrawScope.drawTadpole(mood: Mood, blink: Float) {
    val w = size.width
    val h = size.height
    val tail = Path().apply {
        moveTo(w * 0.62f, h * 0.6f)
        cubicTo(w * 0.9f, h * 0.55f, w * 0.75f, h * 0.88f, w * 0.95f, h * 0.9f)
        cubicTo(w * 0.72f, h * 0.95f, w * 0.72f, h * 0.72f, w * 0.52f, h * 0.74f)
        close()
    }
    drawPath(tail, TadpoleBlue.copy(alpha = 0.85f))
    circle(TadpoleBlue, 0.46f, 0.56f, 0.27f)
    oval(Color(0xFFC9D5EC), 0.3f, 0.58f, 0.32f, 0.2f)
    drawFace(mood, blink, eyeY = 0.5f, eyeDx = 0.1f, mouthY = 0.6f, blushY = 0.6f, blushDx = 0.16f, scale = 0.85f)
}

// --- Bunny ------------------------------------------------------------------------------

private val BunnyFur = Color(0xFFF1ECE6)

private fun DrawScope.drawBunny(mood: Mood, blink: Float) {
    rotate(-8f, Offset(size.width * 0.34f, size.height * 0.3f)) {
        oval(BunnyFur, 0.26f, 0.0f, 0.15f, 0.38f)
        oval(Pink, 0.295f, 0.05f, 0.08f, 0.26f)
    }
    rotate(8f, Offset(size.width * 0.66f, size.height * 0.3f)) {
        oval(BunnyFur, 0.59f, 0.0f, 0.15f, 0.38f)
        oval(Pink, 0.625f, 0.05f, 0.08f, 0.26f)
    }
    oval(BunnyFur, 0.16f, 0.22f, 0.68f, 0.76f)
    oval(Color.White, 0.3f, 0.5f, 0.4f, 0.44f)
    circle(Pink, 0.5f, 0.45f, 0.03f) // nose
    drawFace(mood, blink, eyeY = 0.38f, eyeDx = 0.13f, mouthY = 0.5f, blushY = 0.47f, blushDx = 0.21f)
    oval(BunnyFur, 0.3f, 0.66f, 0.14f, 0.1f)
    oval(BunnyFur, 0.56f, 0.66f, 0.14f, 0.1f)
}

// --- Kitten -----------------------------------------------------------------------------

private val KittenOrange = Color(0xFFF2A65A)
private val KittenCream = Color(0xFFFCE6CB)
private val KittenStripe = Color(0xFFD9853A)

private fun DrawScope.drawKitten(mood: Mood, blink: Float) {
    val w = size.width
    val h = size.height
    fun ear(x1: Float, tip: Float, x2: Float) = Path().apply {
        moveTo(w * x1, h * 0.3f); lineTo(w * tip, h * 0.05f); lineTo(w * x2, h * 0.22f); close()
    }
    drawPath(ear(0.18f, 0.24f, 0.44f), KittenOrange)
    drawPath(ear(0.82f, 0.76f, 0.56f), KittenOrange)
    drawPath(Path().apply { moveTo(w * 0.24f, h * 0.26f); lineTo(w * 0.26f, h * 0.12f); lineTo(w * 0.36f, h * 0.21f); close() }, Pink)
    drawPath(Path().apply { moveTo(w * 0.76f, h * 0.26f); lineTo(w * 0.74f, h * 0.12f); lineTo(w * 0.64f, h * 0.21f); close() }, Pink)
    oval(KittenOrange, 0.14f, 0.14f, 0.72f, 0.84f)
    oval(KittenCream, 0.28f, 0.44f, 0.44f, 0.5f)
    oval(KittenCream, 0.35f, 0.36f, 0.3f, 0.16f) // muzzle
    for (dx in listOf(-0.07f, 0f, 0.07f)) {
        drawLine(KittenStripe, Offset(w * (0.5f + dx), h * 0.17f), Offset(w * (0.5f + dx), h * 0.23f), w * 0.025f, StrokeCap.Round)
    }
    circle(Pink, 0.5f, 0.39f, 0.028f)
    drawFace(mood, blink)
    val whisker = Color(0xFF8A6A50)
    for ((y, dy) in listOf(0.41f to -0.03f, 0.44f to 0.01f)) {
        drawLine(whisker, Offset(w * 0.33f, h * y), Offset(w * 0.12f, h * (y + dy)), w * 0.008f)
        drawLine(whisker, Offset(w * 0.67f, h * y), Offset(w * 0.88f, h * (y + dy)), w * 0.008f)
    }
    oval(KittenOrange, 0.3f, 0.6f, 0.14f, 0.1f)
    oval(KittenOrange, 0.56f, 0.6f, 0.14f, 0.1f)
}

// --- Ducky: a duckling until the streak, then a duck ---------------------------------------

private val DucklingYellow = Color(0xFFFFD84D)
private val DuckWhite = Color(0xFFF8F7F1)
private val Beak = Color(0xFFFF9F2E)

private fun DrawScope.drawDuck(mood: Mood, blink: Float, grownUp: Boolean) {
    val body = if (grownUp) DuckWhite else DucklingYellow
    val w = size.width
    val h = size.height
    if (!grownUp) {
        // A fluffy tuft on top.
        drawPath(Path().apply { moveTo(w * 0.46f, h * 0.16f); quadraticTo(w * 0.5f, h * 0.02f, w * 0.56f, h * 0.15f); close() }, body)
    }
    oval(body, 0.16f, 0.14f, 0.68f, 0.84f)
    oval(if (grownUp) Color(0xFFE9E6DC) else Color(0xFFFFE9A0), 0.3f, 0.5f, 0.4f, 0.42f)
    drawFace(mood, blink, eyeY = 0.32f, eyeDx = 0.13f, blushY = 0.44f, blushDx = 0.22f, mouth = false)
    // The beak opens wide to celebrate.
    val open = mood == Mood.CELEBRATING
    oval(Beak, 0.38f, 0.38f, 0.24f, if (open) 0.07f else 0.1f)
    if (open) oval(Beak, 0.4f, 0.47f, 0.2f, 0.06f)
    // Wings.
    oval(body, 0.1f, 0.52f, 0.16f, 0.22f)
    oval(body, 0.74f, 0.52f, 0.16f, 0.22f)
}

// --- Axolotl ----------------------------------------------------------------------------

private val AxolotlPink = Color(0xFFF8BDCD)
private val Gills = Color(0xFFE9809F)

private fun DrawScope.drawAxolotl(mood: Mood, blink: Float) {
    for ((y, angle) in listOf(0.2f to -30f, 0.32f to -10f, 0.44f to 12f)) {
        rotate(angle, Offset(size.width * 0.16f, size.height * y)) { oval(Gills, 0.02f, y - 0.035f, 0.2f, 0.07f) }
        rotate(-angle, Offset(size.width * 0.84f, size.height * y)) { oval(Gills, 0.78f, y - 0.035f, 0.2f, 0.07f) }
    }
    oval(AxolotlPink, 0.14f, 0.18f, 0.72f, 0.8f)
    oval(Color(0xFFFCDDE6), 0.28f, 0.5f, 0.44f, 0.44f)
    drawFace(mood, blink, eyeY = 0.34f, eyeDx = 0.17f, mouthY = 0.46f, blushY = 0.43f, blushDx = 0.25f, scale = 0.9f)
    oval(AxolotlPink, 0.28f, 0.66f, 0.14f, 0.1f)
    oval(AxolotlPink, 0.58f, 0.66f, 0.14f, 0.1f)
}

// --- Koi --------------------------------------------------------------------------------

private val KoiWhite = Color(0xFFFFFBF5)
private val KoiOrange = Color(0xFFFF7A3D)

private fun DrawScope.drawKoi(mood: Mood, blink: Float) {
    val w = size.width
    val h = size.height
    // Fins at the sides and on top.
    drawPath(Path().apply { moveTo(w * 0.2f, h * 0.55f); lineTo(w * 0.02f, h * 0.7f); lineTo(w * 0.22f, h * 0.72f); close() }, KoiOrange)
    drawPath(Path().apply { moveTo(w * 0.8f, h * 0.55f); lineTo(w * 0.98f, h * 0.7f); lineTo(w * 0.78f, h * 0.72f); close() }, KoiOrange)
    drawPath(Path().apply { moveTo(w * 0.4f, h * 0.2f); quadraticTo(w * 0.5f, h * 0.02f, w * 0.62f, h * 0.2f); close() }, KoiOrange)
    oval(KoiWhite, 0.18f, 0.16f, 0.64f, 0.82f)
    circle(KoiOrange, 0.36f, 0.26f, 0.1f)
    circle(KoiOrange, 0.66f, 0.62f, 0.12f)
    circle(KoiOrange, 0.32f, 0.78f, 0.07f)
    drawFace(mood, blink, eyeY = 0.36f, eyeDx = 0.12f, mouthY = 0.49f, blushY = 0.47f, blushDx = 0.2f)
    // Whiskers.
    val whisker = Color(0xFFE0A070)
    drawLine(whisker, Offset(w * 0.44f, h * 0.5f), Offset(w * 0.34f, h * 0.6f), w * 0.012f, StrokeCap.Round)
    drawLine(whisker, Offset(w * 0.56f, h * 0.5f), Offset(w * 0.66f, h * 0.6f), w * 0.012f, StrokeCap.Round)
}
