package com.waterbuddy.feature.today

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import com.waterbuddy.core.model.Mood
import com.waterbuddy.feature.pet.PetView
import kotlin.math.PI
import kotlin.math.sin

private val Sky = Color(0xFFE6F4FB)
private val WaterTop = Color(0xFF5EC4EA)
private val WaterDeep = Color(0xFF1E7FB8)
private val WaveBack = Color(0x665EC4EA)

/**
 * The pond fills with today's intake (a little water is always left so the pet can float).
 * The pet rides the waterline.
 */
@Composable
fun Pond(percent: Int, mood: Mood, modifier: Modifier = Modifier) {
    val level by animateFloatAsState(
        targetValue = 0.12f + 0.78f * (percent.coerceIn(0, 100) / 100f),
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessVeryLow),
        label = "level",
    )
    val phase by rememberInfiniteTransition(label = "waves").animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(3000, easing = LinearEasing)),
        label = "phase",
    )

    BoxWithConstraints(modifier.clip(RoundedCornerShape(32.dp))) {
        val petSize = maxWidth * 0.42f
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Sky)
            val waterY = size.height * (1 - level)
            val amp = size.height * 0.015f
            fun wave(shift: Float, color: Brush) {
                val path = Path().apply {
                    moveTo(0f, size.height)
                    lineTo(0f, waterY)
                    var x = 0f
                    while (x <= size.width) {
                        lineTo(x, waterY + amp * sin(x / size.width * 2 * PI.toFloat() * 1.5f + phase + shift))
                        x += 8f
                    }
                    lineTo(size.width, size.height)
                    close()
                }
                drawPath(path, color)
            }
            wave(PI.toFloat(), Brush.verticalGradient(listOf(WaveBack, WaveBack)))
            wave(0f, Brush.verticalGradient(listOf(WaterTop, WaterDeep), startY = waterY, endY = size.height))
        }
        // Pet sits so its belly is at the waterline.
        val petTop = maxHeight * (1 - level) - petSize * 0.62f
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            PetView(mood, Modifier.offset(y = petTop.coerceAtLeast(8.dp)), size = petSize)
        }
    }
}
