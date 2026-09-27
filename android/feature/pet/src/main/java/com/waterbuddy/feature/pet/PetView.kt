package com.waterbuddy.feature.pet

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.waterbuddy.core.model.Mood

private val Fur = Color(0xFFB07A52)
private val Belly = Color(0xFFF3DCC2)
private val Ink = Color(0xFF3B2A20)
private val Blush = Color(0xFFF4A3A3)

/**
 * Placeholder for the Rive pet: Olli the otter, drawn in code. Breathes, blinks and changes
 * expression with [mood]. Swap the body for a RiveAnimationView once the .riv files exist;
 * the signature stays the same so callers don't change.
 *
 * [animated] = false draws a still pose with no running animation, for surfaces that stay
 * on screen for hours (the edge overlay) where a constant 60 fps loop would cost battery.
 */
@Composable
fun PetView(mood: Mood, modifier: Modifier = Modifier, size: Dp = 140.dp, animated: Boolean = true) {
    val rive = LocalPetRive.current
    var riveFailed by remember(rive) { mutableStateOf(false) }
    if (rive != null && !riveFailed) {
        RivePet(rive, mood, modifier, size, animated, onFailed = { riveFailed = true })
    } else if (animated) {
        AnimatedPet(mood, modifier, size)
    } else {
        Canvas(modifier.size(size)) { drawOtter(mood, blink = 1f) }
    }
}

@Composable
private fun AnimatedPet(mood: Mood, modifier: Modifier, size: Dp) {
    val motion = rememberInfiniteTransition(label = "pet")
    val breathe by motion.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(if (mood == Mood.SLEEPY) 2600 else 1600), RepeatMode.Reverse),
        label = "breathe",
    )
    // Eyes stay open most of the time and close briefly every ~4 s.
    val blink by motion.animateFloat(
        initialValue = 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 4200
                1f at 0
                1f at 3900
                0.1f at 4000
                1f at 4150
            },
        ),
        label = "blink",
    )
    val bounce by motion.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(500, easing = LinearEasing), RepeatMode.Reverse),
        label = "bounce",
    )

    Canvas(modifier.size(size)) {
        val hop = if (mood == Mood.CELEBRATING) -bounce * this.size.height * 0.06f else 0f
        val stretch = 1f + breathe * 0.03f
        withTransform({
            translate(top = hop)
            scale(1f / stretch, stretch, pivot = Offset(center.x, this@Canvas.size.height))
        }) {
            drawOtter(mood, blink)
        }
    }
}

internal fun DrawScope.drawOtter(mood: Mood, blink: Float) {
    val w = size.width
    val h = size.height
    // Ears, body, belly.
    drawCircle(Fur, radius = w * 0.09f, center = Offset(w * 0.28f, h * 0.2f))
    drawCircle(Fur, radius = w * 0.09f, center = Offset(w * 0.72f, h * 0.2f))
    drawOval(Fur, topLeft = Offset(w * 0.14f, h * 0.12f), size = Size(w * 0.72f, h * 0.86f))
    drawOval(Belly, topLeft = Offset(w * 0.28f, h * 0.42f), size = Size(w * 0.44f, h * 0.5f))
    // Muzzle.
    drawOval(Belly, topLeft = Offset(w * 0.34f, h * 0.36f), size = Size(w * 0.32f, h * 0.18f))
    drawCircle(Ink, radius = w * 0.035f, center = Offset(w * 0.5f, h * 0.39f))

    val eyeY = h * 0.3f
    val eyes = listOf(Offset(w * 0.37f, eyeY), Offset(w * 0.63f, eyeY))
    val stroke = Stroke(width = w * 0.025f, cap = StrokeCap.Round)
    when (mood) {
        Mood.SLEEPY -> eyes.forEach { e ->
            drawArc(Ink, 0f, 180f, false, topLeft = e - Offset(w * 0.05f, w * 0.03f), size = Size(w * 0.1f, w * 0.06f), style = stroke)
        }
        Mood.CELEBRATING, Mood.PROUD -> eyes.forEach { e ->
            drawArc(Ink, 180f, 180f, false, topLeft = e - Offset(w * 0.05f, w * 0.02f), size = Size(w * 0.1f, w * 0.08f), style = stroke)
        }
        Mood.TIRED, Mood.FOOD_COMA -> eyes.forEach { e ->
            drawOval(Ink, topLeft = e - Offset(w * 0.045f, w * 0.015f), size = Size(w * 0.09f, w * 0.03f * blink))
        }
        else -> eyes.forEach { e ->
            drawOval(Ink, topLeft = e - Offset(w * 0.04f, w * 0.045f * blink), size = Size(w * 0.08f, w * 0.09f * blink))
            drawCircle(Color.White, radius = w * 0.013f, center = e - Offset(w * 0.012f, w * 0.018f))
        }
    }

    // Mouth.
    val mouthTop = h * 0.44f
    when (mood) {
        Mood.THIRSTY, Mood.DUSTY -> drawArc(Ink, 200f, 140f, false, Offset(w * 0.44f, mouthTop + h * 0.02f), Size(w * 0.12f, h * 0.06f), style = stroke)
        Mood.SLEEPY, Mood.TIRED -> drawCircle(Ink, radius = w * 0.02f, center = Offset(w * 0.5f, mouthTop + h * 0.03f), style = Stroke(w * 0.015f))
        Mood.CELEBRATING -> {
            val path = Path().apply {
                addArcRect(Rect(Offset(w * 0.42f, mouthTop - h * 0.02f), Size(w * 0.16f, h * 0.1f)), 0f, 180f)
                close()
            }
            drawPath(path, Ink)
        }
        else -> drawArc(Ink, 20f, 140f, false, Offset(w * 0.43f, mouthTop - h * 0.02f), Size(w * 0.14f, h * 0.06f), style = stroke)
    }

    if (mood == Mood.CELEBRATING || mood == Mood.PROUD || mood == Mood.HAPPY || mood == Mood.PLAYFUL) {
        drawCircle(Blush.copy(alpha = 0.6f), radius = w * 0.04f, center = Offset(w * 0.28f, h * 0.4f))
        drawCircle(Blush.copy(alpha = 0.6f), radius = w * 0.04f, center = Offset(w * 0.72f, h * 0.4f))
    }
    // Paws.
    drawOval(Fur, topLeft = Offset(w * 0.3f, h * 0.58f), size = Size(w * 0.14f, h * 0.1f))
    drawOval(Fur, topLeft = Offset(w * 0.56f, h * 0.58f), size = Size(w * 0.14f, h * 0.1f))
}

private fun Path.addArcRect(rect: Rect, startAngle: Float, sweep: Float) = arcTo(rect, startAngle, sweep, forceMoveTo = true)

@Preview
@Composable
private fun PetPreview() = PetView(Mood.HAPPY)
