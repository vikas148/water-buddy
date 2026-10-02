package com.waterbuddy.feature.pet

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.waterbuddy.core.designsystem.Sfx
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.core.model.Mood
import kotlin.math.hypot
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlin.math.min

/**
 * A one-off reaction on top of the mood; a new [id] plays it again. The kinds match the
 * Rive triggers in docs/design/artist-brief.md.
 */
data class PetReaction(val kind: Kind, val id: Long = System.nanoTime()) {
    enum class Kind(val trigger: String) { TAP("tap"), PET("pet"), DRINK("drink"), PLAY("play"), HELLO("hello") }
}

/** The buddy living in the pond; screens and the overlay provide it from the collection. */
val LocalBuddy = staticCompositionLocalOf { Buddy.KOI }

private fun nowMs() = System.nanoTime() / 1_000_000

/**
 * The buddy (Koi unless another one was chosen in the collection). Plays the artist's Rive
 * file when one has been published (see [LocalBuddyRive]), otherwise the buddy drawn in code,
 * which breathes, blinks, glances around and acts out [mood].
 *
 * [interactive] lets people play with it: tap the head to bounce, the belly to tickle, hold
 * then let go to launch, stroke to pet, tap fast to make it dizzy. [onPoke] tells the screen
 * which move that started. [state] lets a screen override the emotion or play moves.
 *
 * [animated] = false draws a still pose (for surfaces that stay on screen for hours, like the
 * edge overlay); reactions and moves still play there, and stop when they're done.
 *
 * With [fidget] the buddy does something on its own every few seconds (looks around, waves,
 * bounces, dances, blows a kiss), quietly, so it never just stands there. On a still buddy, frames
 * are only drawn during the move.
 */
@Composable
fun PetView(
    mood: Mood,
    modifier: Modifier = Modifier,
    size: Dp = 140.dp,
    animated: Boolean = true,
    reaction: PetReaction? = null,
    buddy: Buddy = LocalBuddy.current,
    state: PetState? = null,
    interactive: Boolean = false,
    onPoke: ((Move) -> Unit)? = null,
    fidget: Boolean = false,
) {
    val pet = state ?: remember { PetState() }
    val motion = pet.motion
    val context = LocalContext.current
    val reduced = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val rive = LocalBuddyRive.current(buddy.slug)
    var riveFailed by remember(rive) { mutableStateOf(false) }
    val useRive = rive != null && isRiveReady && !riveFailed
    var riveFidget by remember { mutableStateOf<PetReaction?>(null) }
    val fidgeting = fidget && !reduced
    val currentMood by rememberUpdatedState(mood)
    val rivePlaying by rememberUpdatedState(useRive)
    LaunchedEffect(fidgeting) {
        if (!fidgeting) return@LaunchedEffect
        // The first one soon, so a screen full of buddies comes alive straight away; each its own time.
        delay(FIDGET_FIRST_MS + Random.nextLong(FIDGET_FIRST_SPREAD_MS))
        while (true) {
            val move = fidgetMove(currentMood)
            if (rivePlaying) riveFidget = PetReaction(if (move == Move.DANCE) PetReaction.Kind.PLAY else PetReaction.Kind.TAP)
            else if (!motion.busy(nowMs())) pet.play(move, quiet = true)
            delay(FIDGET_EVERY_MS + Random.nextLong(FIDGET_SPREAD_MS))
        }
    }
    if (rive != null && useRive) {
        // The newest of the screen's reaction and the buddy's own fidget.
        val latest = listOfNotNull(reaction, riveFidget).maxByOrNull { it.id }
        RivePet(rive, mood, buddy, modifier, size, animated, latest, onFailed = { riveFailed = true })
        return
    }
    val species = remember(buddy.slug, buddy.grownUp) { speciesFor(buddy) }
    motion.pitch = species.pitch
    motion.amp = if (reduced) 0.35f else 1f

    LaunchedEffect(reaction) {
        when (reaction?.kind) {
            PetReaction.Kind.TAP -> pet.play(Move.BOING)
            PetReaction.Kind.DRINK -> pet.play(Move.DRINK)
            PetReaction.Kind.PLAY -> pet.play(Move.DANCE)
            // Back on screen (the phone was unlocked): a quiet wave.
            PetReaction.Kind.HELLO -> pet.play(Move.WAVE, quiet = true)
            PetReaction.Kind.PET -> { motion.petUntil = nowMs() + 1500; motion.spawn(FxKind.HEART, 3); Sfx.play("purr"); pet.touched() }
            null -> Unit
        }
    }
    val emotion = pet.emotion ?: mood.toEmotion()
    val currentEmotion by rememberUpdatedState(emotion)
    val poke by rememberUpdatedState(onPoke)
    var frame by remember { mutableLongStateOf(nowMs()) }
    val version = pet.version
    LaunchedEffect(animated, version) {
        while (true) {
            withFrameMillis { frame = nowMs() }
            if (!animated && !motion.busy(frame)) break
        }
    }
    val haptics = LocalHapticFeedback.current

    val play = if (!interactive) Modifier else Modifier
        .semantics { onClick("Play with ${buddy.name}") { pet.play(Move.BOING); poke?.invoke(Move.BOING); true } }
        .pointerInput(species) {
            val taps = ArrayDeque<Long>()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val box = this.size
                val k = min(box.width, box.height) / 200f
                fun scene(o: Offset): Pair<Float, Float> = ((o.x - (box.width - 200f * k) / 2f) / k) to ((o.y - (box.height - 200f * k) / 2f) / k)
                val start = nowMs()
                var last = down.position
                var moved = 0f
                var stroke = 0f
                var holding = false
                val slop = viewConfiguration.touchSlop
                motion.touch = scene(down.position); motion.touchUntil = start + 1500
                pet.touched()
                while (true) {
                    val event = if (!holding && moved < slop) {
                        withTimeoutOrNull(maxOf(1L, 260L - (nowMs() - start))) { awaitPointerEvent() }
                    } else awaitPointerEvent()
                    if (event == null) {
                        // Pressed and held still: squish.
                        holding = true
                        motion.holding = true; motion.holdStart = nowMs()
                        Sfx.play("squeak", motion.pitch)
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        pet.touched()
                        continue
                    }
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val dx = change.position.x - last.x
                    val d = hypot(dx, change.position.y - last.y)
                    moved += d; last = change.position
                    motion.touch = scene(change.position); motion.touchUntil = nowMs() + 1500
                    if (moved > slop && !holding) {
                        // Stroking: lean into the hand, a heart for every finger-width.
                        motion.petUntil = nowMs() + 450
                        motion.lean = (motion.lean + dx / k * 0.12f).coerceIn(-9f, 9f)
                        stroke += d / k
                        if (stroke > 70f) { stroke = 0f; motion.spawn(FxKind.HEART); Sfx.play("purr"); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                        pet.touched()
                    }
                    change.consume()
                }
                val now = nowMs()
                if (holding) {
                    motion.launchPower = min(1f, (now - motion.holdStart) / 700f)
                    motion.holding = false
                    pet.play(Move.LAUNCH)
                    poke?.invoke(Move.LAUNCH)
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                } else if (moved < slop) {
                    taps.addLast(now)
                    while (taps.isNotEmpty() && now - taps.first() > 1600) taps.removeFirst()
                    val (_, y) = scene(down.position)
                    val move = when {
                        taps.size >= 5 -> { taps.clear(); Move.DIZZY }
                        currentEmotion == Emotion.SLEEPY && motion.action == null -> Move.SURPRISE
                        y - motion.lastY >= 100f -> Move.GIGGLE
                        else -> Move.BOING
                    }
                    pet.play(move)
                    poke?.invoke(move)
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
        }

    Canvas(modifier.size(size).then(play).graphicsLayer()) {
        val now = frame
        val pose = motion.update(now, emotion, species, still = !animated)
        val k = min(this.size.width, this.size.height) / 200f
        withTransform({
            translate((this@Canvas.size.width - 200f * k) / 2f, (this@Canvas.size.height - 200f * k) / 2f)
            scale(k, k, Offset.Zero)
        }) {
            drawBuddy(species, pose)
            drawParticles(motion.particles)
        }
    }
}

private const val FIDGET_FIRST_MS = 1_200L
private const val FIDGET_FIRST_SPREAD_MS = 4_000L
private const val FIDGET_EVERY_MS = 6_000L
private const val FIDGET_SPREAD_MS = 8_000L

/** Something small and friendly; mostly yawns when sleepy, a dance or a kiss now and then when happy. */
private fun fidgetMove(mood: Mood): Move {
    if (mood == Mood.SLEEPY || mood == Mood.TIRED) return if (Random.nextFloat() < 0.6f) Move.YAWN else Move.LOOK_AROUND
    val r = Random.nextFloat()
    return when {
        r < 0.24f -> Move.LOOK_AROUND
        r < 0.42f -> Move.WAVE
        r < 0.58f -> Move.BOING
        r < 0.72f -> Move.GIGGLE
        r < 0.86f -> Move.DANCE
        else -> Move.KISS
    }
}

@Preview
@Composable
private fun PetPreview() = PetView(Mood.HAPPY)
