package com.waterbuddy.feature.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.waterbuddy.core.model.Mood
import com.waterbuddy.feature.pet.PetView

enum class PeekState { PEEK, ALERT, CELEBRATE }

internal val PET_SIZE = 56.dp
internal val WINDOW_HEIGHT = 64.dp
private val PEEK_VISIBLE = 40.dp
private val OUT_WIDTH = 84.dp

/** Window width for each state; the window is always exactly as big as what's drawn. */
internal fun windowWidth(state: PeekState): Dp = if (state == PeekState.PEEK) PEEK_VISIBLE else OUT_WIDTH

/**
 * The pet inside the overlay window. When peeking, part of the pet is clipped by the
 * window so it looks tucked behind the screen edge; out, it holds a glass.
 * Still pose while peeking (no animation running), animated only while out.
 */
@Composable
internal fun PeekContent(
    state: PeekState,
    mood: Mood,
    onRightEdge: Boolean,
    glassMl: Int,
    onTap: () -> Unit,
) {
    val description = when (state) {
        PeekState.PEEK -> "Olli is peeking. Tap to bring Olli out."
        PeekState.ALERT -> "Olli is holding a glass. Tap to log $glassMl ml."
        PeekState.CELEBRATE -> "Logged $glassMl ml."
    }
    Box(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .semantics {
                contentDescription = description
                onClick { onTap(); true }
            },
    ) {
        val shownMood = if (state == PeekState.CELEBRATE) Mood.CELEBRATING else mood
        // A pet wider than the window is centred in it, so shifting by half the hidden width
        // leaves the side facing the screen visible and tucks the rest behind the edge.
        val halfHidden = (PET_SIZE - PEEK_VISIBLE) / 2
        val tuck = when {
            state != PeekState.PEEK -> 0.dp
            onRightEdge -> halfHidden
            else -> -halfHidden
        }
        PetView(
            mood = shownMood,
            modifier = Modifier
                .align(if (onRightEdge) Alignment.CenterEnd else Alignment.CenterStart)
                .offset(x = tuck)
                .requiredSize(PET_SIZE),
            size = PET_SIZE,
            animated = state != PeekState.PEEK,
        )
        if (state == PeekState.ALERT) {
            Glass(Modifier.align(if (onRightEdge) Alignment.BottomStart else Alignment.BottomEnd).padding(2.dp).size(20.dp, 26.dp))
        }
    }
}

private val GlassEdge = Color(0xFF5B8FB0)
private val Water = Color(0xFF4FB3E8)

@Composable
private fun Glass(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val outline = Path().apply {
            moveTo(0f, 0f); lineTo(w, 0f); lineTo(w * 0.82f, h); lineTo(w * 0.18f, h); close()
        }
        val water = Path().apply {
            moveTo(w * 0.07f, h * 0.35f); lineTo(w * 0.93f, h * 0.35f); lineTo(w * 0.82f, h); lineTo(w * 0.18f, h); close()
        }
        drawPath(outline, Color.White.copy(alpha = 0.85f))
        drawPath(water, Water)
        drawPath(outline, GlassEdge, style = Stroke(width = w * 0.08f))
        drawCircle(Color.White.copy(alpha = 0.7f), radius = w * 0.07f, center = Offset(w * 0.35f, h * 0.55f))
    }
}
