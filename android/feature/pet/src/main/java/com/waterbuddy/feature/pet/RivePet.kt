package com.waterbuddy.feature.pet

import android.content.Context
import android.util.Log
import app.rive.runtime.kotlin.core.Rive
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
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.core.model.Mood
import java.io.File
import kotlinx.coroutines.delay

/**
 * The Rive file published from the admin panel for a buddy (by slug), or null to use the
 * drawing built into the app.
 */
val LocalBuddyRive = staticCompositionLocalOf<(String) -> File?> { { null } }

@Volatile
private var riveReady = false

/**
 * Loads Rive's native library. Call once at app start (the overlay service runs in the same
 * process). If it can't load on this device, Olli is drawn in code everywhere instead.
 */
fun initRive(context: Context) {
    riveReady = try {
        Rive.init(context)
        true
    } catch (e: Throwable) {
        Log.w(TAG, "Rive isn't available on this device; using the built-in Olli", e)
        false
    }
}

/** False when Rive couldn't start, so callers use the built-in drawing. */
internal val isRiveReady: Boolean get() = riveReady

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
private const val STILL_AFTER_MS = 600L

/**
 * Plays the artist's Rive file. Tries the "Olli" artboard and state machine first, then the
 * file's default artboard; if the file can't be loaded at all, [onFailed] switches back to
 * the built-in drawing so a bad upload never leaves an empty space.
 */
@Composable
internal fun RivePet(
    file: File,
    mood: Mood,
    buddy: Buddy,
    modifier: Modifier,
    size: Dp,
    animated: Boolean,
    reaction: PetReaction?,
    onFailed: () -> Unit,
) {
    val bytes = remember(file) { runCatching { file.readBytes() }.getOrNull() }
    var hasStateMachine by remember(file) { mutableStateOf(true) }
    var view by remember(file) { mutableStateOf<RiveAnimationView?>(null) }
    if (bytes == null || !isRiveReady) {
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
    // A still pose (long-lived surfaces like the screen-edge overlay) still needs a few frames
    // to draw itself before it's paused; pausing straight away leaves the view empty.
    LaunchedEffect(animated, view) {
        val v = view ?: return@LaunchedEffect
        if (animated) {
            v.play()
        } else {
            delay(STILL_AFTER_MS)
            v.pause()
        }
    }
    AndroidView(
        modifier = modifier.size(size),
        factory = { context ->
            RiveAnimationView(context).apply {
                // Throwable: a broken file or native library must never crash the app.
                try {
                    setRiveBytes(bytes, artboardName = ARTBOARD, stateMachineName = STATE_MACHINE, autoplay = true, fit = Fit.CONTAIN)
                } catch (e: Throwable) {
                    Log.w(TAG, "No \"$ARTBOARD\" artboard with \"$STATE_MACHINE\" state machine, using the default artboard", e)
                    hasStateMachine = false
                    try {
                        setRiveBytes(bytes, autoplay = true, fit = Fit.CONTAIN)
                    } catch (e2: Throwable) {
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
                // Only evolving buddies (tadpole to frog) have this input.
                runCatching { v.setBooleanState(STATE_MACHINE, "grownUp", buddy.grownUp) }
            }
        },
    )
}
