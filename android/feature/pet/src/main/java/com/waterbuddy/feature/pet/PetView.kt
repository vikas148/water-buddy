package com.waterbuddy.feature.pet

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.core.model.Mood
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch

private val DropBlue = Color(0xFF4FB3E8)
private val HeartPink = Color(0xFFFF6F91)

/**
 * A one-off reaction on top of the mood; a new [id] plays it again. The kinds match the
 * Rive triggers in docs/design/artist-brief.md.
 */
data class PetReaction(val kind: Kind, val id: Long = System.nanoTime()) {
    enum class Kind(val trigger: String) { TAP("tap"), PET("pet"), DRINK("drink"), PLAY("play") }
}

/**
 * The buddy in the pond (Olli unless another one was chosen in the collection). Plays the
 * artist's Rive file when one has been published (see [LocalBuddyRive]), otherwise the buddy
 * drawn in code, which breathes, blinks and changes expression with [mood].
 *
 * [animated] = false draws a still pose with no running animation, for surfaces that stay
 * on screen for hours (the edge overlay) where a constant 60 fps loop would cost battery.
 * A [reaction] still plays there, and stops when it's done.
 */
@Composable
fun PetView(
    mood: Mood,
    modifier: Modifier = Modifier,
    size: Dp = 140.dp,
    animated: Boolean = true,
    reaction: PetReaction? = null,
    buddy: Buddy = LocalBuddy.current,
) {
    val rive = LocalBuddyRive.current(buddy.slug)
    var riveFailed by remember(rive) { mutableStateOf(false) }
    if (rive != null && isRiveReady && !riveFailed) {
        RivePet(rive, mood, buddy, modifier, size, animated, reaction, onFailed = { riveFailed = true })
    } else {
        Reacting(reaction, modifier.size(size)) { inner ->
            if (animated) AnimatedPet(mood, buddy, inner, size) else Canvas(inner.size(size)) { drawBuddy(buddy, mood, blink = 1f) }
        }
    }
}

/** The buddy living in the pond; screens and the overlay provide it from the collection. */
val LocalBuddy = staticCompositionLocalOf { Buddy.OLLI }

/** Squish on every reaction; hearts when petted, a splash of drops after a drink. */
@Composable
private fun Reacting(reaction: PetReaction?, modifier: Modifier, pet: @Composable (Modifier) -> Unit) {
    val squish = remember { Animatable(1f) }
    val particles = remember { Animatable(1f) }
    LaunchedEffect(reaction) {
        if (reaction == null) return@LaunchedEffect
        launch {
            squish.animateTo(0.88f, tween(90))
            squish.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
        }
        particles.snapTo(0f)
        particles.animateTo(1f, tween(1100))
    }
    val heart = rememberVectorPainter(Icons.Rounded.Favorite)
    Box(modifier) {
        pet(
            Modifier.graphicsLayer {
                scaleX = 2f - squish.value
                scaleY = squish.value
                transformOrigin = TransformOrigin(0.5f, 1f)
            },
        )
        val kind = reaction?.kind
        if (particles.value < 1f && (kind == PetReaction.Kind.PET || kind == PetReaction.Kind.DRINK)) {
            Canvas(Modifier.matchParentSize()) {
                val t = particles.value
                val alpha = 1f - t
                if (kind == PetReaction.Kind.PET) {
                    val s = this.size.minDimension * (0.16f + 0.08f * t)
                    listOf(-0.28f to 0f, 0.26f to 0.25f, 0f to 0.5f).forEach { (dx, delay) ->
                        val p = ((t - delay * 0.4f) / 0.8f).coerceIn(0f, 1f)
                        if (p <= 0f) return@forEach
                        translate(
                            left = this.size.width * (0.5f + dx) - s / 2,
                            top = this.size.height * (0.45f - 0.45f * p) - s / 2,
                        ) {
                            with(heart) { draw(Size(s, s), alpha = alpha, colorFilter = ColorFilter.tint(HeartPink)) }
                        }
                    }
                } else {
                    val r = this.size.minDimension * 0.035f
                    for (i in 0 until 7) {
                        val angle = Math.toRadians(200.0 + i * 140.0 / 6)
                        val dist = this.size.minDimension * (0.2f + 0.3f * t)
                        val c = Offset(
                            center.x + (cos(angle) * dist).toFloat(),
                            this.size.height * 0.75f + (sin(angle) * dist).toFloat() + this.size.height * 0.4f * t * t,
                        )
                        drawCircle(DropBlue.copy(alpha = alpha), radius = r, center = c)
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimatedPet(mood: Mood, buddy: Buddy, modifier: Modifier, size: Dp) {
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
            drawBuddy(buddy, mood, blink)
        }
    }
}


@Preview
@Composable
private fun PetPreview() = PetView(Mood.HAPPY)
