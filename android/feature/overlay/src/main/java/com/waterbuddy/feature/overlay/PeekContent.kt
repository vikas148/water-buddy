package com.waterbuddy.feature.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.model.DrinkLog
import com.waterbuddy.core.model.Mood
import com.waterbuddy.core.model.PeekEdge
import com.waterbuddy.feature.pet.LocalBuddy
import com.waterbuddy.feature.pet.PetReaction
import com.waterbuddy.feature.pet.PetView

/** What the peeking pet is doing. Everything except [Peek] shows the pet fully out. */
internal sealed interface PeekState {
    /** Tucked behind the screen edge: a still pose with a small move now and then. */
    data object Peek : PeekState

    /** A reminder is due: holding a glass and saying [line]. */
    data class Alert(val line: String) : PeekState

    /** Quick actions, opened by a tap. */
    data class Menu(val reminderDue: Boolean) : PeekState

    /** Water was just logged. [log] is set when it was logged here, so it can be undone. */
    data class Celebrate(val ml: Int, val log: DrinkLog?) : PeekState

    /** Out for a moment to say [line] (after petting, snoozing and so on). */
    data class Say(val line: String) : PeekState
}

private val BUBBLE = DpSize(168.dp, 84.dp)
private val UNDO_BUBBLE = DpSize(168.dp, 112.dp)
private val MENU = DpSize(212.dp, 236.dp)
internal val CONTENT_GAP = 4.dp

/** Size of what's shown next to the pet, or null when there's nothing. */
internal fun contentSize(state: PeekState): DpSize? = when (state) {
    PeekState.Peek -> null
    is PeekState.Menu -> MENU
    is PeekState.Celebrate -> if (state.log != null) UNDO_BUBBLE else BUBBLE
    is PeekState.Alert, is PeekState.Say -> BUBBLE
}

internal interface PeekActions {
    fun tap()
    fun log()
    fun snooze()
    fun skip()
    fun pet()
    fun hide()
    fun openApp()
    fun close()
    fun undo()
}

/** Places a child at [r] (pixels, relative to the window), whatever the window's size. */
private fun Modifier.place(r: PxRect) = layout { measurable, _ ->
    val placeable = measurable.measure(Constraints.fixed(r.w, r.h))
    layout(0, 0) { placeable.place(r.x, r.y) }
}

/**
 * Everything drawn in the overlay window. The window is exactly [layout]'s size so it never
 * blocks touches elsewhere; the pet is clipped by it while tucked away.
 * Drags and taps on the pet are handled by the service's touch listener; the menu and Undo
 * buttons take their own touches.
 */
@Composable
internal fun PeekContent(
    state: PeekState,
    layout: PeekLayout,
    edge: PeekEdge,
    mood: Mood,
    glassMl: Int,
    snoozeMinutes: Int,
    petSize: Dp,
    reaction: PetReaction?,
    actions: PeekActions,
) {
    val name = LocalBuddy.current.name
    val description = when (state) {
        PeekState.Peek -> "$name is peeking. Tap for quick actions."
        is PeekState.Alert -> "$name says: ${state.line} Tap for quick actions."
        is PeekState.Menu -> "$name's quick actions. Tap $name to close."
        is PeekState.Celebrate -> "Logged ${state.ml} ml."
        is PeekState.Say -> "$name says: ${state.line}"
    }
    Box(Modifier.fillMaxSize().clipToBounds()) {
        Box(
            Modifier
                .place(layout.pet)
                .semantics {
                    contentDescription = description
                    onClick { actions.tap(); true }
                },
        ) {
            PetView(
                mood = if (state is PeekState.Celebrate) Mood.CELEBRATING else mood,
                size = petSize,
                // Fully animated only for the short moments (menu, bubbles); otherwise still with
                // the odd fidget, so a pet that's out for hours costs next to no battery.
                animated = state is PeekState.Menu || state is PeekState.Celebrate || state is PeekState.Say,
                reaction = reaction,
                fidget = true,
            )
            if (state is PeekState.Alert) {
                val towardMiddle = if (edge == PeekEdge.LEFT) Alignment.BottomEnd else Alignment.BottomStart
                Glass(Modifier.align(towardMiddle).size(petSize * 0.34f, petSize * 0.44f))
            }
        }
        val content = layout.content ?: return@Box
        // The bubble or menu hugs the pet: level with its top, or its bottom when it grew upward.
        val grewUp = content.y < layout.pet.y
        val align = when (edge) {
            PeekEdge.RIGHT -> if (grewUp) Alignment.BottomEnd else Alignment.TopEnd
            PeekEdge.LEFT -> if (grewUp) Alignment.BottomStart else Alignment.TopStart
            PeekEdge.BOTTOM -> Alignment.BottomCenter
        }
        Box(Modifier.place(content), contentAlignment = align) {
            when (state) {
                PeekState.Peek -> Unit
                is PeekState.Alert -> Bubble(state.line, edge, grewUp)
                is PeekState.Say -> Bubble(state.line, edge, grewUp)
                is PeekState.Celebrate -> Bubble("Yay! +${state.ml} ml 🎉", edge, grewUp, onUndo = if (state.log != null) actions::undo else null)
                is PeekState.Menu -> QuickMenu(state.reminderDue, glassMl, snoozeMinutes, actions)
            }
        }
    }
}

/** Speech bubble with a tail pointing at the pet. */
@Composable
private fun Bubble(text: String, edge: PeekEdge, grewUp: Boolean, onUndo: (() -> Unit)? = null) {
    val tail = 9.dp
    val density = LocalDensity.current
    val t = with(density) { tail.toPx() }
    val r = with(density) { 16.dp.toPx() }
    val shape = GenericShape { size, _ ->
        when (edge) {
            PeekEdge.BOTTOM -> {
                addRoundRect(RoundRect(0f, 0f, size.width, size.height - t, r, r))
                moveTo(size.width / 2 - t, size.height - t - 1f); lineTo(size.width / 2, size.height); lineTo(size.width / 2 + t, size.height - t - 1f); close()
            }
            PeekEdge.RIGHT, PeekEdge.LEFT -> {
                val right = edge == PeekEdge.RIGHT
                val left = if (right) 0f else t
                addRoundRect(RoundRect(left, 0f, left + size.width - t, size.height, r, r))
                // Near the pet's head, but never on a rounded corner of a short bubble.
                val y = if (grewUp) maxOf(size.height - r - t, size.height / 2) else minOf(r + t, size.height / 2)
                val body = if (right) size.width - t - 1f else t + 1f
                val tip = if (right) size.width else 0f
                moveTo(body, y - t); lineTo(tip, y); lineTo(body, y + t); close()
            }
        }
    }
    val pad = when (edge) {
        PeekEdge.RIGHT -> Modifier.padding(start = 12.dp, end = 12.dp + tail, top = 8.dp, bottom = 8.dp)
        PeekEdge.LEFT -> Modifier.padding(start = 12.dp + tail, end = 12.dp, top = 8.dp, bottom = 8.dp)
        PeekEdge.BOTTOM -> Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp + tail)
    }
    Column(
        Modifier
            .padding(4.dp)
            .shadow(4.dp, shape, ambientColor = Color(0x331D2B4F), spotColor = Color(0x331D2B4F))
            .background(MaterialTheme.colorScheme.surface, shape)
            .then(pad)
            .widthIn(max = 150.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (onUndo != null) {
            Text(
                "Undo",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClick = onUndo)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun QuickMenu(reminderDue: Boolean, glassMl: Int, snoozeMinutes: Int, actions: PeekActions) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .padding(6.dp)
            .shadow(6.dp, shape, ambientColor = Color(0x331D2B4F), spotColor = Color(0x331D2B4F))
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            // Taps between the buttons shouldn't fall through to the pet and close the menu.
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MenuRow(Icons.Rounded.WaterDrop, "Log $glassMl ml", WaterColors.Blue, actions::log, Modifier.weight(1f), bold = true)
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = "Close menu", onClick = actions::close),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Close", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
        }
        MenuRow(Icons.Rounded.Alarm, if (reminderDue) "Snooze $snoozeMinutes min" else "Remind in $snoozeMinutes min", WaterColors.Sun, actions::snooze)
        MenuRow(Icons.Rounded.SkipNext, if (reminderDue) "Skip this one" else "Skip next reminder", MaterialTheme.colorScheme.onSurfaceVariant, actions::skip)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            SmallAction(Icons.Rounded.Pets, "Pet", WaterColors.Heart, actions::pet, Modifier.weight(1f))
            SmallAction(Icons.Rounded.VisibilityOff, "Hide 1 h", MaterialTheme.colorScheme.onSurfaceVariant, actions::hide, Modifier.weight(1f))
            SmallAction(Icons.Rounded.Home, "Open", WaterColors.Leaf, actions::openApp, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit, modifier: Modifier = Modifier, bold: Boolean = false) {
    Row(
        modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SmallAction(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit, modifier: Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(tint.copy(alpha = 0.10f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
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
