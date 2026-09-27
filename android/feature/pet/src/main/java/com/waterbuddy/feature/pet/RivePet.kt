package com.waterbuddy.feature.pet

import android.util.Log
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import app.rive.runtime.kotlin.RiveAnimationView
import app.rive.runtime.kotlin.core.Fit
import com.waterbuddy.core.model.Mood
import java.io.File
import kotlinx.coroutines.delay

/** The Olli .riv published from the admin panel, or null to use the built-in drawing. */
val LocalPetRive = staticCompositionLocalOf<File?> { null }

/** Values of the "mood" input in docs/design/artist-brief.md. */
internal val Mood.riveValue: Int
    get() = when (this) {
        Mood.HAPPY -> 0
        Mood.THIRSTY -> 1
        Mood.TIRED -> 2
        Mood.FOOD_COMA -> 3
        Mood.PLAYFUL -> 4
        Mood.PROUD -> 5
        Mood.SLEEPY -> 6
        Mood.DUSTY -> 7
        Mood.CELEBRATING -> 8
    }

private const val ARTBOARD = "Olli"
private const val STATE_MACHINE = "Olli"
private const val TAG = "RivePet"
private const val REACTION_MS = 2_000L

/**
 * Plays the artist's Rive file. Tries the "Olli" artboard and state machine first, then the
 * file's default artboard; if the file can't be loaded at all, [onFailed] switches back to
 * the built-in drawing so a bad upload never leaves an empty space.
 */
@Composable
internal fun RivePet(
    file: File,
    mood: Mood,
    modifier: Modifier,
    size: Dp,
    animated: Boolean,
    reaction: PetReaction?,
    onFailed: () -> Unit,
) {
    val bytes = remember(file) { runCatching { file.readBytes() }.getOrNull() }
    var hasStateMachine by remember(file) { mutableStateOf(true) }
    var view by remember(file) { mutableStateOf<RiveAnimationView?>(null) }
    if (bytes == null) {
        onFailed()
        return
    }
    LaunchedEffect(reaction, view) {
        val v = view ?: return@LaunchedEffect
        if (reaction == null || !hasStateMachine) return@LaunchedEffect
        v.play()
        runCatching { v.fireState(STATE_MACHINE, reaction.kind.trigger) }
            .onFailure { Log.w(TAG, "State machine has no \"${reaction.kind.trigger}\" trigger", it) }
        if (!animated) {
            delay(REACTION_MS)
            v.pause()
        }
    }
    AndroidView(
        modifier = modifier.size(size),
        factory = { context ->
            RiveAnimationView(context).apply {
                try {
                    setRiveBytes(bytes, artboardName = ARTBOARD, stateMachineName = STATE_MACHINE, autoplay = true, fit = Fit.CONTAIN)
                } catch (e: Exception) {
                    Log.w(TAG, "No \"$ARTBOARD\" artboard with \"$STATE_MACHINE\" state machine, using the default artboard", e)
                    hasStateMachine = false
                    try {
                        setRiveBytes(bytes, autoplay = true, fit = Fit.CONTAIN)
                    } catch (e2: Exception) {
                        Log.w(TAG, "Rive file can't be loaded, using built-in art", e2)
                        onFailed()
                    }
                }
                view = this
            }
        },
        update = { v ->
            if (hasStateMachine) {
                runCatching { v.setNumberState(STATE_MACHINE, "mood", mood.riveValue.toFloat()) }
                    .onFailure { Log.w(TAG, "State machine has no \"mood\" input", it) }
            }
            // Still pose for long-lived surfaces (the screen-edge overlay).
            if (animated) v.play() else v.pause()
        },
    )
}
