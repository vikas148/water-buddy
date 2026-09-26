package com.waterbuddy.feature.today

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.model.Mood
import com.waterbuddy.feature.pet.PetView
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Full-screen "Yay! +250 ml logged!" moment after logging a glass. Tap or wait to dismiss. */
@Composable
fun DrinkCelebration(amountMl: Int, onDismiss: () -> Unit) {
    val appear = remember { Animatable(0f) }
    val splash = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { appear.animateTo(1f, tween(320, easing = FastOutSlowInEasing)) }
        launch { splash.animateTo(1f, tween(1100)) }
        delay(1700)
        appear.animateTo(0f, tween(250))
        onDismiss()
    }
    Box(
        Modifier
            .fillMaxSize()
            .alpha(appear.value)
            .background(Brush.verticalGradient(listOf(Color(0xFAE3F4FF), Color(0xFCCBEBFF), Color(0xFAFFFFFF))))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
            .semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) { drawSplash(splash.value) }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "Yay!",
                style = MaterialTheme.typography.displayLarge.merge(
                    TextStyle(brush = Brush.verticalGradient(listOf(Color(0xFFFF8FB1), WaterColors.Heart)), shadow = Shadow(Color.White, blurRadius = 16f)),
                ),
                modifier = Modifier.scale(0.6f + 0.4f * appear.value),
            )
            Text(
                "+$amountMl ml\nlogged!",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.headlineLarge.merge(TextStyle(shadow = Shadow(Color.White, blurRadius = 12f))),
                color = WaterColors.BlueDeep,
            )
            PetView(Mood.CELEBRATING, size = 220.dp)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSplash(t: Float) {
    val center = Offset(size.width / 2, size.height * 0.62f)
    val count = 14
    for (i in 0 until count) {
        val angle = (i.toFloat() / count) * 2 * Math.PI.toFloat() + 0.3f
        val distance = size.width * 0.45f * t
        // Drops fly out, then fall a little under gravity.
        val x = center.x + cos(angle) * distance
        val y = center.y - sin(angle).coerceAtLeast(-0.2f) * distance + size.height * 0.25f * t * t
        val r = size.width * (0.018f + (i % 3) * 0.006f) * (1f - t * 0.5f)
        drawOval(
            WaterColors.Water.copy(alpha = (1f - t).coerceIn(0f, 1f)),
            topLeft = Offset(x - r * 0.8f, y - r),
            size = Size(r * 1.6f, r * 2f),
        )
    }
}
