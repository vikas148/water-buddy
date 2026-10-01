package com.waterbuddy.feature.today

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.waterbuddy.core.designsystem.PrimaryButton
import com.waterbuddy.core.designsystem.Sfx
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.model.Mood
import com.waterbuddy.feature.pet.PetView
import kotlin.math.cos
import kotlin.math.min
import kotlin.random.Random

private class Confetto(var x: Float, var y: Float, var vx: Float, var vy: Float, val w: Float, val h: Float, var rot: Float, val vr: Float, val color: Color, var wobble: Float)

private val CONFETTI_COLORS = listOf(Color(0xFF2F7BF5), Color(0xFFFFC83D), Color(0xFFFF6F91), Color(0xFF4CB782), Color(0xFF8E6BD8), Color(0xFF3AAEF2))

/** The daily goal was just reached: confetti, a bouncing card and a celebrating buddy. */
@Composable
fun GoalCelebration(totalMl: Int, buddyName: String, onDismiss: () -> Unit) {
    val card = remember { Animatable(0f) }
    val shade = remember { Animatable(0f) }
    var frame by remember { mutableLongStateOf(0L) }
    val confetti = remember {
        val r = Random(System.nanoTime())
        List(150) { i ->
            Confetto(0.5f + (r.nextFloat() - 0.5f) * 0.08f, 0.45f, (r.nextFloat() - 0.5f) * 1.1f, -0.7f - r.nextFloat() * 0.9f, 6f + r.nextFloat() * 6f, 9f + r.nextFloat() * 8f,
                r.nextFloat() * 6.28f, (r.nextFloat() - 0.5f) * 16f, CONFETTI_COLORS[i % CONFETTI_COLORS.size], r.nextFloat() * 6.28f)
        }
    }
    LaunchedEffect(Unit) {
        Sfx.play("fanfare")
        shade.animateTo(1f, tween(250))
        card.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow))
    }
    LaunchedEffect(Unit) {
        var last = 0L
        val start = withFrameMillis { it }
        while (true) {
            withFrameMillis { ms ->
                val dt = if (last == 0L) 0f else min(0.05f, (ms - last) / 1000f)
                last = ms
                for (c in confetti) {
                    c.vy = min(c.vy + 1.6f * dt, 0.42f); c.vx *= 1f - 0.8f * dt
                    c.x += c.vx * dt; c.y += c.vy * dt; c.rot += c.vr * dt; c.wobble += dt * 9f
                }
                frame = ms
            }
            if (frame - start > 4500) break
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF0A1428).copy(alpha = 0.35f * shade.value))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            frame // redraw every frame
            for (c in confetti) {
                if (c.y > 1.1f) continue
                val center = Offset(c.x * size.width, c.y * size.height)
                rotate(Math.toDegrees(c.rot.toDouble()).toFloat(), center) {
                    val h = c.h * kotlin.math.abs(cos(c.wobble))
                    drawRect(c.color, topLeft = Offset(center.x - c.w / 2, center.y - h / 2), size = Size(c.w, h))
                }
            }
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .offset(y = (420 * (1f - card.value)).dp)
                .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .background(Color.White)
                .navigationBarsPadding()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("DAILY GOAL", style = MaterialTheme.typography.labelMedium, color = Color(0xFF3E9F6E))
            Text("Goal reached!", style = MaterialTheme.typography.headlineLarge, color = WaterColors.Blue, modifier = Modifier.scale(0.8f + 0.2f * card.value))
            Text(
                "You drank ${liters(totalMl)} today. $buddyName is over the moon.",
                style = MaterialTheme.typography.bodyLarge,
                color = WaterColors.Navy.copy(alpha = 0.8f),
                textAlign = TextAlign.Center,
            )
            PetView(Mood.CELEBRATING, size = 170.dp)
            PrimaryButton("Keep going", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
        }
    }
}
