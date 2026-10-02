package com.waterbuddy.feature.pet

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.waterbuddy.core.designsystem.Sfx
import com.waterbuddy.core.model.Mood
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/*
 * How the buddies move: an idle loop per emotion (breathing, swaying, blinking, glancing
 * around), one-off moves on top (boing, giggle, dance...), and touch reactions. The rules:
 * squash and stretch, anticipation before big moves, overshoot then settle, and never sad
 * (the lowest moods are sleepy and thirsty).
 */

/** What the buddy feels; [Mood] from the day maps onto these (see [toEmotion]). */
enum class Emotion(val label: String) {
    HAPPY("Happy"), EXCITED("Excited"), LOVE("In love"), LAUGHING("Laughing"), SURPRISED("Surprised"), SHY("Shy"),
    SILLY("Silly"), CURIOUS("Curious"), PROUD("Proud"), THIRSTY("Thirsty"), SLEEPY("Sleepy"), DIZZY("Dizzy"),
    TIRED("Tired"), FULL("Full"), PLAYFUL("Playful"),
}

/** One-off moves. */
enum class Move(val label: String) {
    BOING("Boing"), GIGGLE("Giggle"), WAVE("Wave"), DANCE("Dance"), YAWN("Yawn"), LOOK_AROUND("Look around"),
    DRINK("Drink"), CELEBRATE("Celebrate"), DIZZY("Dizzy"), SURPRISE("Surprise"), LAUNCH("Launch"), KISS("Blow a kiss"),
}

fun Mood.toEmotion(): Emotion = when (this) {
    Mood.TIRED -> Emotion.TIRED
    Mood.HAPPY -> Emotion.HAPPY
    Mood.FOOD_COMA -> Emotion.FULL
    Mood.PLAYFUL -> Emotion.PLAYFUL
    Mood.THIRSTY -> Emotion.THIRSTY
    Mood.DUSTY -> Emotion.SHY
    Mood.PROUD -> Emotion.PROUD
    Mood.SLEEPY -> Emotion.SLEEPY
    Mood.CELEBRATING -> Emotion.EXCITED
}

/** Everything that moves, for one frame. Angles in degrees, distances in the 200 x 200 box. */
internal class Pose {
    var t = 0f
    var y = 0f; var sx = 1f; var sy = 1f; var rot = 0f
    var fx = 0f; var fy = 0f; var frot = 0f
    var armL = 0f; var armR = 0f; var tail = 0f; var earL = 0f; var earR = 0f
    var lid = 0f; var eyes = Eyes.OPEN; var eyeL: Eyes? = null; var eyeR: Eyes? = null
    var eyeScale = 1f; var pupilScale = 1f; var pulse = 1f; var spin = 0f
    var mouth = Mouth.W
    var browY = 0f; var browTilt = 0f; var browYL = 0f; var browYR = 0f; var browTiltL = 0f; var browTiltR = 0f
    var blush = 0.55f; var blushScale = 1f
    var orbit = false; var orbitT = 0f
    var glass = 0f; var gx = 0f; var gy = 0f; var gtilt = 0f; var gscale = 1f; var level = 1f
    var lookX = 0f; var lookY = 0f
    var lookTarget: Pair<Float, Float>? = null; var lookLock = false

    fun reset(sp: Species, time: Float) {
        t = time; y = 0f; sx = 1f; sy = 1f; rot = 0f; fx = 0f; fy = 0f; frot = 0f
        armL = sp.armBase; armR = -sp.armBase; tail = 0f; earL = 0f; earR = 0f
        lid = 0f; eyes = Eyes.OPEN; eyeL = null; eyeR = null; eyeScale = 1f; pupilScale = 1f; pulse = 1f; spin = 0f
        mouth = sp.mouthIdle; browY = 0f; browTilt = 0f; browYL = 0f; browYR = 0f; browTiltL = 0f; browTiltR = 0f
        blush = 0.55f; blushScale = 1f; orbit = false; orbitT = 0f
        glass = 0f; gx = 0f; gy = 0f; gtilt = 0f; gscale = 1f; level = 1f; lookTarget = null; lookLock = false
    }

    fun face(e: Eyes, m: Mouth? = null) { eyes = e; eyeL = null; eyeR = null; eyeScale = 1f; if (m != null) mouth = m }
}

// ------------------------------------------------------------------------------- keyframes

internal enum class Ease {
    LINEAR, OUT, IN, IN_OUT, BACK, ELASTIC;

    fun at(t: Float): Float = when (this) {
        LINEAR -> t
        OUT -> 1f - (1f - t).pow(3)
        IN -> t * t * t
        IN_OUT -> if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).pow(3) / 2f
        BACK -> { val c1 = 1.70158f; val c3 = c1 + 1f; 1f + c3 * (t - 1f).pow(3) + c1 * (t - 1f).pow(2) }
        ELASTIC -> if (t <= 0f) 0f else if (t >= 1f) 1f else 2f.pow(-10f * t) * sin((t * 10f - 0.75f) * (2f * PI.toFloat() / 3f)) + 1f
    }
}

internal class Key(val t: Float, val v: Float, val e: Ease)

private fun k(t: Number, v: Number, e: Ease = Ease.IN_OUT) = Key(t.toFloat(), v.toFloat(), e)

/** A value over time, easing into each key. */
internal class Track(private vararg val keys: Key) {
    fun at(ms: Float): Float {
        if (ms <= keys[0].t) return keys[0].v
        for (i in 1 until keys.size) {
            val b = keys[i]
            if (ms <= b.t) {
                val a = keys[i - 1]
                val p = if (b.t == a.t) 1f else (ms - a.t) / (b.t - a.t)
                return a.v + (b.v - a.v) * b.e.at(p)
            }
        }
        return keys.last().v
    }
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun bump(ms: Float, at: Float, w: Float): Float { val d = (ms - at) / w; return if (d < 0f || d > 1f) 0f else sin(d * PI.toFloat()) }

// ------------------------------------------------------------------------------- particles

internal enum class FxKind { HEART, SPARKLE, DROP, Z, HA, QUESTION, EXCLAIM, NOTE, KISS }

internal class FxParticle(val kind: FxKind) {
    var x = 0f; var y = 0f; var vx = 0f; var vy = 0f; var g = 0f; var life = 1f; var age = 0f
    var s0 = 1f; var s1 = 1f; var rot = 0f; var vr = 0f
}

// ------------------------------------------------------------------------------- emotions

private fun idle(e: Emotion, p: Pose, t: Float, a: Float, m: Motion, now: Long) {
    when (e) {
        Emotion.HAPPY -> {
            val b = sin(t * 2.4f)
            p.sy = 1 + 0.024f * b * a; p.sx = 1 - 0.018f * b * a
            p.rot = 2.4f * sin(t * 1.3f) * a; p.fx = 2.2f * sin(t * 1.3f) * a; p.fy = 0.8f * b * a
            p.tail = 14 * sin(t * 4.2f) * a
            p.armL += 6 * sin(t * 2.4f) * a; p.armR -= 6 * sin(t * 2.4f + 0.6f) * a
        }
        Emotion.EXCITED, Emotion.PLAYFUL -> {
            val excited = e == Emotion.EXCITED
            val hop = abs(sin(t * (if (excited) 6.6f else 5f)))
            val contact = max(0f, 1f - hop / 0.25f)
            p.y = (if (excited) -16f else -10f) * hop * a
            p.sy = 1 + (0.06f * hop - 0.11f * contact) * a; p.sx = 1 + (-0.04f * hop + 0.1f * contact) * a
            p.face(if (excited) Eyes.STAR else Eyes.OPEN, Mouth.OPEN)
            p.browY = -4f
            val up = if (excited) 110f else 60f
            p.armL += up + 18 * sin(t * 14); p.armR -= up + 18 * sin(t * 14 + 1)
            p.earL = -12 * hop; p.earR = 12 * hop; p.tail = 22 * sin(t * 9)
            if (now > m.nextSpark) { m.nextSpark = now + if (excited) 520 else 1400; m.spawn(if (excited) FxKind.SPARKLE else FxKind.NOTE) }
        }
        Emotion.LOVE -> {
            p.face(Eyes.HEART, Mouth.W); p.pulse = 1 + 0.12f * sin(t * 8) * max(a, 0.3f)
            p.blush = 1f; p.blushScale = 1.25f
            p.rot = 4 * sin(t * 1.6f) * a; p.fx = 2 * sin(t * 1.6f) * a; p.sy = 1 + 0.02f * sin(t * 3.2f) * a
            p.armL = -38f; p.armR = 38f; p.tail = 16 * sin(t * 5) * a
            if (now > m.nextSpark) { m.nextSpark = now + 650; m.spawn(FxKind.HEART) }
        }
        Emotion.LAUGHING -> {
            val sh = sin(t * 24)
            p.face(Eyes.HAPPY, Mouth.LAUGH); p.rot = 3.2f * sh * a; p.sy = 1 + 0.035f * abs(sh) * a; p.sx = 1 - 0.02f * abs(sh) * a
            p.armL = -52f; p.armR = 52f; p.browY = -3f; p.blush = 0.9f; p.fy = 1f
            if (now > m.nextSpark) { m.nextSpark = now + 480; m.spawn(FxKind.HA) }
        }
        Emotion.SURPRISED -> {
            p.eyeScale = 1.16f; p.pupilScale = 0.62f; p.browY = -7f; p.mouth = Mouth.BIG_O; p.sy = 1.05f + 0.01f * sin(t * 3); p.sx = 0.965f
            p.armL += 55; p.armR -= 55; p.earL = -14f; p.earR = 14f; p.fy = -1f
        }
        Emotion.SHY -> {
            p.lookTarget = if (t % 3.4f > 2.7f) 0.1f to 0.05f else -0.75f to 0.75f; p.lookLock = true
            p.blush = 1f; p.blushScale = 1.35f; p.mouth = Mouth.SMALL; p.armL = -58f; p.armR = 58f
            p.rot = -3 + 2 * sin(t * 1.4f) * a; p.fx = -3f; p.frot = -4f; p.earL = 12f; p.earR = -12f; p.sy = 0.985f
        }
        Emotion.SILLY -> {
            p.eyeR = Eyes.HAPPY; p.mouth = Mouth.TONGUE; p.rot = -6 + 5 * sin(t * 3) * a; p.frot = -6f
            p.earL = 18 * sin(t * 6); p.earR = 18 * sin(t * 6 + 2)
            p.armL += 30 + 20 * sin(t * 6); p.armR -= 10; p.browYL = -4f; p.browTiltR = -6f
            p.sy = 1 + 0.03f * sin(t * 6) * a; p.tail = 20 * sin(t * 6)
        }
        Emotion.CURIOUS -> {
            p.rot = 9f; p.frot = 6f; p.fy = -2f; p.browYR = -6f; p.browTiltR = -6f; p.mouth = Mouth.FLAT; p.sy = 1 + 0.015f * sin(t * 2) * a
            p.armL += 20; p.tail = 8 * sin(t * 2.5f)
            if (now > m.nextSpark) { m.nextSpark = now + 2600; m.spawn(FxKind.QUESTION) }
        }
        Emotion.PROUD -> {
            p.sy = 1.035f + 0.015f * sin(t * 2) * a; p.sx = 0.985f; p.rot = 1.6f * sin(t) * a
            p.lid = 0.32f; p.mouth = Mouth.GRIN; p.browTilt = -7f; p.browY = -3f; p.armL = -26f; p.armR = 26f; p.fy = -1f
            p.tail = 10 * sin(t * 3) * a
            if (now > m.nextSpark) { m.nextSpark = now + 900; m.spawn(FxKind.SPARKLE) }
        }
        Emotion.THIRSTY -> {
            p.rot = 3 * sin(t * 1.1f) * a; p.sy = 1 + 0.014f * sin(t * 2.2f) * a
            p.browTilt = 18f; p.browY = -2f; p.pupilScale = 1.22f; p.mouth = Mouth.WOBBLE
            p.glass = 1f; p.level = 0f; p.gy = -4 + 1.6f * sin(t * 9) * a; p.gx = 1.5f * sin(t * 4.5f) * a
            p.armL = -66 + 4 * sin(t * 9) * a; p.armR = 66 - 4 * sin(t * 9) * a
            p.earL = 14f; p.earR = -14f; p.lookTarget = 0f to -0.35f; p.fy = 1f
        }
        Emotion.SLEEPY -> {
            val br = sin(t * 1.5f)
            p.sy = 1 + 0.045f * br * a; p.sx = 1 - 0.03f * br * a; p.rot = 5f; p.frot = 4f; p.fy = 3f
            p.face(Eyes.CLOSED, Mouth.O); p.browY = 3f; p.browTilt = -3f; p.earL = 16f; p.earR = -16f
            if (now > m.nextZ) { m.nextZ = now + 1400; m.spawn(FxKind.Z) }
        }
        Emotion.DIZZY -> {
            val w = t * 5
            p.face(Eyes.SPIRAL, Mouth.WOBBLE); p.spin = t * 400; p.orbit = true; p.orbitT = t
            p.rot = 7 * sin(w) * a; p.fx = 4 * cos(w) * a; p.fy = 2 * sin(w) * a
            p.armL += 25 * sin(w + 1); p.armR -= 25 * sin(w); p.earL = 15f; p.earR = -15f; p.browTilt = 10f
        }
        Emotion.TIRED -> {
            val br = sin(t * 1.4f)
            p.sy = 1 + 0.03f * br * a; p.sx = 1 - 0.02f * br * a; p.rot = 2.5f * sin(t * 0.7f) * a
            p.lid = 0.5f; p.mouth = Mouth.SMALL; p.browY = 2f; p.browTilt = -2f; p.earL = 10f; p.earR = -10f; p.lookTarget = 0f to 0.35f
            if (now > m.nextAuto) { m.nextAuto = now + 7000 + Random.nextLong(4000); if (m.action == null && m.t0 + 2000 < now) m.play(Move.YAWN) }
        }
        Emotion.FULL -> {
            val br = sin(t * 1.6f)
            p.sy = 1 + 0.03f * br * a; p.sx = 1 + 0.02f * br * a; p.rot = 1.5f * sin(t * 0.8f) * a
            p.lid = 0.38f; p.mouth = Mouth.W; p.blush = 0.75f; p.armL = -52f; p.armR = 52f; p.tail = 6 * sin(t * 2) * a
        }
    }
}

// ------------------------------------------------------------------------------- moves

private class MoveDef(val dur: Float, val events: List<Pair<Float, (Motion) -> Unit>> = emptyList(), val run: (Pose, Float, Motion) -> Unit)

/** How long [this] move takes, for screens that play moves one after another. */
val Move.durationMs: Long get() = MOVES.getValue(this).dur.toLong()

private val boingSy = Track(k(0, 1), k(110, 0.8, Ease.OUT), k(290, 1.14, Ease.OUT), k(460, 1, Ease.IN), k(530, 0.86, Ease.OUT), k(950, 1, Ease.ELASTIC))
private val boingSx = Track(k(0, 1), k(110, 1.16, Ease.OUT), k(290, 0.9, Ease.OUT), k(460, 1, Ease.IN), k(530, 1.12, Ease.OUT), k(950, 1, Ease.ELASTIC))
private val boingY = Track(k(0, 0), k(110, 0), k(300, -36, Ease.OUT), k(520, 0, Ease.IN))
private val boingArms = Track(k(0, 0), k(110, -12, Ease.OUT), k(300, 120, Ease.OUT), k(520, 40, Ease.IN), k(950, 0, Ease.ELASTIC))
private val boingEars = Track(k(0, 0), k(300, -26, Ease.OUT), k(530, 22, Ease.OUT), k(950, 0, Ease.ELASTIC))
private val giggleHold = Track(k(0, 0), k(150, 1, Ease.OUT), k(1100, 1), k(1300, 0))
private val waveRaise = Track(k(0, 0), k(240, 1, Ease.BACK), k(1200, 1), k(1500, 0))
private val danceFade = Track(k(0, 0), k(150, 1), k(2450, 1), k(2600, 0))
private val yawnR = Track(k(0, 0), k(520, 1), k(1600, 1), k(2400, 0))
private val lookX = Track(k(0, 0), k(280, -1, Ease.OUT), k(900, -1), k(1180, 1), k(1800, 1), k(2100, 0))
private val drinkScale = Track(k(0, 0.2), k(220, 1, Ease.BACK), k(2120, 1), k(2300, 0.2, Ease.IN))
private val drinkLevel = Track(k(0, 1), k(1100, 1), k(1850, 0, Ease.LINEAR))
private val drinkGy = Track(k(0, 10), k(220, 0, Ease.OUT), k(600, 0), k(880, -30), k(1880, -30), k(2120, 0))
private val drinkTilt = Track(k(0, 0), k(880, 0), k(1100, -38), k(1850, -50), k(2080, 0))
private val drinkHold = Track(k(0, 0), k(220, 1, Ease.BACK), k(2120, 1), k(2350, 0))
private val drinkLift = Track(k(0, 0), k(600, 0), k(880, 1), k(1880, 1), k(2120, 0))
private val drinkWiggle = Track(k(2080, 0), k(2220, 9, Ease.OUT), k(2380, -8), k(2540, 5), k(2700, 0, Ease.OUT))
private val celSy = Track(k(0, 1), k(220, 0.78, Ease.OUT), k(470, 1.2, Ease.OUT), k(760, 1.04), k(880, 0.82, Ease.OUT), k(1250, 1, Ease.ELASTIC), k(1450, 0.92, Ease.OUT), k(1650, 1.08, Ease.OUT), k(1860, 1, Ease.IN), k(1930, 0.9, Ease.OUT), k(2300, 1, Ease.ELASTIC))
private val celSx = Track(k(0, 1), k(220, 1.18, Ease.OUT), k(470, 0.86, Ease.OUT), k(760, 0.97), k(880, 1.14, Ease.OUT), k(1250, 1, Ease.ELASTIC), k(1450, 1.06, Ease.OUT), k(1650, 0.95, Ease.OUT), k(1860, 1, Ease.IN), k(1930, 1.08, Ease.OUT), k(2300, 1, Ease.ELASTIC))
private val celY = Track(k(0, 0), k(230, 0), k(560, -92, Ease.OUT), k(880, 0, Ease.IN), k(1450, 0), k(1680, -26, Ease.OUT), k(1880, 0, Ease.IN))
private val celSpin = Track(k(0, 0), k(260, 0), k(830, 360))
private val celArms = Track(k(0, 0), k(220, -14, Ease.OUT), k(470, 140, Ease.OUT), k(2000, 140), k(2300, 0))
private val celEars = Track(k(0, 0), k(470, -24, Ease.OUT), k(880, 24, Ease.OUT), k(1300, 0, Ease.ELASTIC))
private val surpR = Track(k(0, 0), k(90, 1, Ease.OUT), k(650, 1), k(900, 0))
private val surpY = Track(k(0, 0), k(120, -14, Ease.OUT), k(300, 0, Ease.IN))
private val surpSy = Track(k(0, 1), k(120, 1.12, Ease.OUT), k(300, 0.9, Ease.IN), k(600, 1, Ease.ELASTIC))
// Blow a kiss: fin to the lips (eyes shut, puckered), then thrown out with a wink as a big heart flies off.
private val kissHand = Track(k(0, 0), k(240, 1, Ease.OUT), k(560, 1), k(760, 0, Ease.OUT))
private val kissThrow = Track(k(0, 0), k(560, 0), k(760, 1, Ease.OUT), k(1050, 1), k(1450, 0, Ease.ELASTIC))
private val kissLean = Track(k(0, 0), k(240, -5, Ease.OUT), k(560, -5), k(720, 7, Ease.OUT), k(1450, 0, Ease.ELASTIC))
private val kissSquash = Track(k(0, 1), k(240, 1.04, Ease.OUT), k(560, 1.04), k(680, 0.94, Ease.OUT), k(1000, 1, Ease.ELASTIC))
private val launchArms = Track(k(0, 0), k(130, 130, Ease.OUT), k(740, 60, Ease.IN), k(1250, 0, Ease.ELASTIC))
private val launchSpin = Track(k(0, 0), k(90, 0), k(660, 360))

private val MOVES: Map<Move, MoveDef> = mapOf(
    Move.BOING to MoveDef(950f, listOf(0f to { m -> Sfx.play("boing", m.pitch) }, 260f to { m -> m.spawn(FxKind.HEART, 3) })) { p, ms, _ ->
        p.sy *= boingSy.at(ms); p.sx *= boingSx.at(ms); p.y += boingY.at(ms)
        if (p.glass == 0f) { val up = boingArms.at(ms); p.armL += up; p.armR -= up }
        val ear = boingEars.at(ms); p.earL += ear; p.earR -= ear
        if (ms > 90 && ms < 860) { p.face(Eyes.HAPPY, Mouth.OPEN); p.browY -= 3f }
    },
    Move.GIGGLE to MoveDef(1300f, listOf(0f to { m -> Sfx.play("giggle", m.pitch); m.spawn(FxKind.HA) }, 430f to { m -> m.spawn(FxKind.HA) }, 860f to { m -> m.spawn(FxKind.HA) })) { p, ms, _ ->
        val d = 1f - ms / 1300f
        val w = ms / 1000f * 2f * PI.toFloat()
        p.face(Eyes.HAPPY, Mouth.LAUGH); p.blush = 0.95f; p.glass = 0f
        p.rot += 5 * d * sin(w * 9); p.sy *= 1 + 0.05f * d * abs(sin(w * 4.5f))
        val h = giggleHold.at(ms); p.armL = lerp(p.armL, -52f, h); p.armR = lerp(p.armR, 52f, h)
    },
    Move.WAVE to MoveDef(1500f, listOf(120f to { m -> Sfx.play("pop", m.pitch) }, 620f to { m -> Sfx.play("pop", m.pitch * 1.25f) })) { p, ms, _ ->
        val r = waveRaise.at(ms)
        val wig = if (ms > 240 && ms < 1200) sin((ms - 240) / 960f * 2f * PI.toFloat() * 3) * 26 else 0f
        p.glass = 0f
        p.armR = lerp(p.armR, -150f + wig, r)
        p.frot -= 5 * r; p.fx += 3 * r; p.rot -= 3 * r; p.browY -= 3 * r; p.earR -= 10 * r
        if (r > 0.5f) { if (p.eyes == Eyes.CLOSED || p.eyes == Eyes.SPIRAL) p.face(Eyes.OPEN); p.mouth = Mouth.OPEN }
    },
    Move.DANCE to MoveDef(2600f, (0 until 8).map { i -> i * 325f to { m: Motion -> Sfx.play("bop", if (i % 2 == 1) 1.26f else 1f); if (i % 2 == 0) m.spawn(FxKind.NOTE) } }) { p, ms, _ ->
        val beat = ms / 325f
        val s = sin(beat * PI.toFloat())
        val f = danceFade.at(ms)
        p.y += -13 * abs(s) * f; p.rot += 8 * s * f; p.fx += 4 * s * f
        p.armL += 125 * max(0f, s) * f; p.armR -= 125 * max(0f, -s) * f
        p.sy *= 1 - 0.06f * (1 - abs(s)) * f; p.tail = 25 * s
        p.face(Eyes.HAPPY, Mouth.OPEN); p.glass = 0f
    },
    Move.YAWN to MoveDef(2400f, listOf(380f to { _ -> Sfx.play("yawn") })) { p, ms, _ ->
        val r = yawnR.at(ms)
        p.armL = lerp(p.armL, 150f, r); p.armR = lerp(p.armR, -150f, r)
        p.sy *= 1 + 0.1f * r; p.sx *= 1 - 0.06f * r; p.frot += 4 * r; p.glass = 0f
        if (r > 0.35f) p.face(Eyes.CLOSED, Mouth.BIG_O)
    },
    Move.LOOK_AROUND to MoveDef(2100f, listOf(1850f to { m -> m.spawn(FxKind.QUESTION) })) { p, ms, _ ->
        val x = lookX.at(ms)
        p.lookTarget = x to -0.15f; p.lookLock = true; p.rot += 4 * x; p.fx += 5 * x; p.frot += 3 * x
        if (p.eyes == Eyes.CLOSED) p.face(Eyes.OPEN)
        p.mouth = Mouth.FLAT; p.browTiltR -= 5f; p.browYR -= 4f
    },
    Move.DRINK to MoveDef(2700f, listOf(
        0f to { m -> Sfx.play("pop", m.pitch) }, 1250f to { _ -> Sfx.play("gulp") }, 1500f to { _ -> Sfx.play("gulp") }, 1750f to { _ -> Sfx.play("gulp") },
        2080f to { m -> Sfx.play("ding"); m.spawn(FxKind.DROP, 6); m.spawn(FxKind.SPARKLE, 3) },
    )) { p, ms, _ ->
        p.glass = if (ms < 2300) 1f else 0f
        p.gscale = drinkScale.at(ms); p.level = drinkLevel.at(ms); p.gx = 0f; p.gy = drinkGy.at(ms); p.gtilt = drinkTilt.at(ms)
        val hold = drinkHold.at(ms)
        val lift = drinkLift.at(ms)
        p.armL = lerp(p.armL, lerp(-66f, -100f, lift), hold); p.armR = lerp(p.armR, lerp(66f, 100f, lift), hold)
        p.fy -= 5 * lift; p.frot -= 2 * lift
        if (ms < 950) p.face(Eyes.OPEN, if (p.mouth == Mouth.WOBBLE) Mouth.SMILE else p.mouth)
        if (ms > 950 && ms < 1880) p.face(Eyes.HAPPY, Mouth.O)
        p.sy *= 1 - 0.045f * (bump(ms, 1250f, 160f) + bump(ms, 1500f, 160f) + bump(ms, 1750f, 160f))
        if (ms >= 2080) { p.face(Eyes.HAPPY, Mouth.OPEN); p.rot += drinkWiggle.at(ms) }
    },
    Move.CELEBRATE to MoveDef(2300f, listOf(0f to { m -> Sfx.play("whoosh", m.pitch) }, 470f to { m -> Sfx.play("fanfare"); m.spawn(FxKind.SPARKLE, 6) }, 880f to { m -> Sfx.play("thud", m.pitch) })) { p, ms, _ ->
        p.sy *= celSy.at(ms); p.sx *= celSx.at(ms); p.y += celY.at(ms); p.rot += celSpin.at(ms)
        val up = celArms.at(ms); p.armL += up; p.armR -= up
        val ear = celEars.at(ms); p.earL += ear; p.earR -= ear
        p.glass = 0f
        if (ms > 200) { p.face(if (ms > 600 && ms < 1500) Eyes.STAR else Eyes.HAPPY, Mouth.OPEN); p.browY -= 3f }
    },
    Move.KISS to MoveDef(1450f, listOf(520f to { m -> Sfx.play("kiss", m.pitch) }, 600f to { m -> m.spawn(FxKind.KISS); m.spawn(FxKind.HEART, 2) })) { p, ms, _ ->
        p.glass = 0f
        p.armR = lerp(p.armR, 100f, kissHand.at(ms))
        p.armR = lerp(p.armR, -125f, kissThrow.at(ms))
        p.rot += kissLean.at(ms); p.sy *= kissSquash.at(ms)
        p.blush = 1f; p.blushScale = 1.15f
        if (ms < 580) {
            p.face(Eyes.CLOSED, Mouth.O)
        } else {
            // A wink: one eye stays shut.
            p.face(Eyes.OPEN, Mouth.SMILE); p.eyeR = Eyes.HAPPY; p.browY -= 2f
        }
    },
    Move.DIZZY to MoveDef(2800f, listOf(0f to { _ -> Sfx.play("dizzy") })) { p, ms, m ->
        idle(Emotion.DIZZY, p, ms / 1000f, m.amp, m, 0L); p.glass = 0f
    },
    Move.SURPRISE to MoveDef(900f, listOf(0f to { m -> Sfx.play("wow", m.pitch); m.spawn(FxKind.EXCLAIM) })) { p, ms, _ ->
        val r = surpR.at(ms)
        p.face(Eyes.OPEN, Mouth.BIG_O); p.eyeScale = 1 + 0.2f * r; p.pupilScale = 1 - 0.4f * r; p.browY -= 7 * r
        p.y += surpY.at(ms); p.sy *= surpSy.at(ms); p.earL -= 16 * r; p.earR += 16 * r
    },
    Move.LAUNCH to MoveDef(1250f, listOf(0f to { m -> Sfx.play("boing", m.pitch * 1.3f) }, 740f to { m -> Sfx.play("thud", m.pitch); m.spawn(FxKind.SPARKLE, 3) })) { p, ms, m ->
        val pw = m.launchPower
        p.sy *= Track(k(0, 1 - 0.28f * pw), k(130, 1.24, Ease.OUT), k(460, 1.04), k(700, 1, Ease.IN), k(770, 0.8, Ease.OUT), k(1250, 1, Ease.ELASTIC)).at(ms)
        p.sx *= Track(k(0, 1 + 0.2f * pw), k(130, 0.84, Ease.OUT), k(460, 0.98), k(700, 1, Ease.IN), k(770, 1.15, Ease.OUT), k(1250, 1, Ease.ELASTIC)).at(ms)
        p.y += Track(k(0, 0), k(470, -(45 + pw * 95), Ease.OUT), k(740, 0, Ease.IN)).at(ms)
        if (pw > 0.55f) p.rot += launchSpin.at(ms)
        val up = launchArms.at(ms); p.armL += up; p.armR -= up
        p.face(Eyes.HAPPY, Mouth.OPEN); p.glass = 0f
    },
)

// ------------------------------------------------------------------------------- state

/** One buddy's moving parts between frames. */
internal class Motion {
    var t0 = 0L
    var pitch = 1f
    var amp = 1f
    var action: Move? = null
    private var actionStart = 0L
    private var fired = 0
    private var pending: Move? = null
    private var pendingQuiet = false
    private var actionQuiet = false
    var launchPower = 0.5f
    var nextSpark = 0L
    var nextZ = 0L
    var nextAuto = 0L
    private var nextBlink = 0L
    private var blinkAt = -1_000_000L
    private var lookX = 0f
    private var lookY = 0f
    private var lookTx = 0f
    private var lookTy = 0f
    private var nextLook = 0L
    private var twitchAt = -1_000_000L
    private var twitchSide = 1
    private var nextTwitch = 0L
    var lastY = 0f
    var petUntil = 0L
    var lean = 0f
    var holding = false
    var holdStart = 0L
    var touch: Pair<Float, Float>? = null
    var touchUntil = 0L
    val particles = mutableListOf<FxParticle>()
    private val pose = Pose()
    private var lastFrame = -1L
    private var started = false

    /** [quiet]: without its sounds. */
    fun play(move: Move, quiet: Boolean = false) {
        if (action == Move.CELEBRATE && move != Move.CELEBRATE) return
        pending = move
        pendingQuiet = quiet
    }

    fun busy(now: Long): Boolean = action != null || pending != null || particles.isNotEmpty() || now < petUntil || holding

    /** A move is waiting to start or still running. */
    fun moving(): Boolean = action != null || pending != null

    fun spawn(kind: FxKind, n: Int = 1) {
        repeat(n) {
            val q = FxParticle(kind)
            val r = Random
            when (kind) {
                FxKind.HEART -> { q.x = 100f + r.nextFloat() * 80f - 40f; q.y = 60f + lastY; q.vx = r.nextFloat() * 60f - 30f; q.vy = -70f - r.nextFloat() * 40f; q.life = 1.1f; q.s0 = 0.6f; q.s1 = 1.3f; q.g = 20f }
                FxKind.SPARKLE -> {
                    val a = r.nextFloat() * 2f * PI.toFloat()
                    val d = 55f + r.nextFloat() * 25f
                    q.x = 100f + cos(a) * d; q.y = 105f + lastY + sin(a) * d * 0.9f; q.vx = cos(a) * 30f; q.vy = sin(a) * 30f; q.life = 0.8f; q.s0 = 0.2f; q.s1 = 1.2f; q.vr = 180f
                }
                FxKind.DROP -> { q.x = 100f + r.nextFloat() * 12f - 6f; q.y = 100f + lastY; q.vx = r.nextFloat() * 220f - 110f; q.vy = -140f - r.nextFloat() * 60f; q.life = 1f; q.s1 = 0.6f; q.g = 520f }
                FxKind.Z -> { q.x = 132f; q.y = 50f + lastY; q.vx = 18f; q.vy = -26f; q.life = 2.2f; q.s0 = 0.7f; q.s1 = 1.6f; q.g = -3f }
                FxKind.HA -> { q.x = 100f + r.nextFloat() * 110f - 55f; q.y = 60f + lastY; q.vx = r.nextFloat() * 40f - 20f; q.vy = -50f - r.nextFloat() * 20f; q.life = 1f; q.s0 = 0.6f; q.s1 = 1.3f; q.vr = r.nextFloat() * 80f - 40f }
                // Flies off toward the person, growing as it comes closer.
                FxKind.KISS -> { q.x = 112f; q.y = 96f + lastY; q.vx = 34f; q.vy = -42f; q.life = 1.35f; q.s0 = 0.5f; q.s1 = 3.6f; q.vr = -25f }
                FxKind.NOTE -> { q.x = 100f + (if (r.nextBoolean()) 1 else -1) * (50f + r.nextFloat() * 20f); q.y = 70f + lastY; q.vx = r.nextFloat() * 30f - 15f; q.vy = -45f; q.life = 1.3f; q.s0 = 0.7f; q.s1 = 1.2f; q.vr = r.nextFloat() * 60f - 30f }
                else -> { q.x = 146f; q.y = 36f + lastY; q.vx = 8f; q.vy = -26f; q.life = 1.4f; q.s0 = 0.4f; q.s1 = 1.4f }
            }
            particles += q
        }
    }

    /** The pose at [now]. [still] keeps the idle loop frozen (moves and particles still play). */
    fun update(now: Long, emotion: Emotion, sp: Species, still: Boolean): Pose {
        if (!started) { started = true; t0 = now; nextBlink = now + 600 + Random.nextLong(2400); nextLook = now + 500 + Random.nextLong(1500); nextTwitch = now + 2000 + Random.nextLong(3000); nextAuto = now + 6000 }
        val dt = if (lastFrame < 0) 0f else ((now - lastFrame) / 1000f).coerceIn(0f, 0.05f)
        lastFrame = now
        pending?.let { action = it; actionStart = now; fired = 0; pending = null; actionQuiet = pendingQuiet }
        val p = pose
        val t = if (still) 0f else (now - t0) / 1000f
        p.reset(sp, t)
        val a = if (still) 0f else amp
        idle(emotion, p, t, a, this, if (still) 0L else now)
        if (sp.floats && !still) {
            p.y += (-8f - 6f * sin(t * 1.8f)) * a
            p.armL += 18 * sin(t * 5); p.armR -= 18 * sin(t * 5); p.tail = 14 * sin(t * 3.2f)
        } else if (sp.floats) p.y -= 8f
        if (!still) {
            if (now >= nextTwitch) { twitchAt = now; twitchSide = if (Random.nextBoolean()) -1 else 1; nextTwitch = now + 2500 + Random.nextLong(4000) }
            val tw = Track(k(0, 0), k(90, 1, Ease.OUT), k(320, 0, Ease.OUT)).at((now - twitchAt).toFloat())
            if (twitchSide < 0) p.earL -= 16 * tw else p.earR += 16 * tw
        }
        action?.let { mv ->
            val def = MOVES.getValue(mv)
            val ms = (now - actionStart).toFloat()
            def.run(p, ms, this)
            while (fired < def.events.size && ms >= def.events[fired].first) {
                val event = def.events[fired].second
                if (actionQuiet) Sfx.quietly { event(this) } else event(this)
                fired++
            }
            if (ms >= def.dur) action = null
        }
        // Stroked: eyes close happily and the body leans into the hand.
        if (now < petUntil) { p.face(Eyes.HAPPY, Mouth.W); p.blush = 1f; p.blushScale = 1.2f; p.rot += lean; p.sy *= 0.985f; p.earL = 12f; p.earR = -12f; p.glass = 0f }
        lean *= exp(-dt * 3)
        // Held down: squished, straining, ready to launch.
        if (holding) {
            val hk = min(1f, (now - holdStart) / 700f)
            p.sy *= 1 - 0.28f * hk; p.sx *= 1 + 0.2f * hk; p.face(Eyes.SQUEEZE, Mouth.WOBBLE); p.blush = 0.55f + 0.45f * hk
            p.rot += sin(now / 1000f * 45f) * 1.6f * hk; p.armL += 30 * hk; p.armR -= 30 * hk; p.glass = 0f
        }
        // Blinks, every 2 to 5 seconds, sometimes twice.
        val anyOpen = (p.eyeL ?: p.eyes) == Eyes.OPEN || (p.eyeR ?: p.eyes) == Eyes.OPEN
        if (anyOpen && !still) {
            if (now >= nextBlink) { blinkAt = now; nextBlink = now + if (Random.nextFloat() < 0.2f) 280 else 2000 + Random.nextLong(3200) }
            val bp = (now - blinkAt) / 150f
            if (bp in 0f..1f) p.lid = max(p.lid, sin(bp * PI.toFloat()))
        }
        // Looking: at a finger on the buddy, where the emotion says, or around now and then.
        val touchNow = touch
        if (p.lookLock && p.lookTarget != null) { lookTx = p.lookTarget!!.first; lookTy = p.lookTarget!!.second }
        else if (touchNow != null && now < touchUntil) { lookTx = ((touchNow.first - 100f) / 90f).coerceIn(-1f, 1f); lookTy = ((touchNow.second - 80f) / 90f).coerceIn(-1f, 1f) }
        else if (p.lookTarget != null) { lookTx = p.lookTarget!!.first; lookTy = p.lookTarget!!.second }
        else if (!still && now >= nextLook) {
            if (Random.nextFloat() < 0.35f) { lookTx = 0f; lookTy = 0.1f } else { lookTx = Random.nextFloat() * 1.8f - 0.9f; lookTy = Random.nextFloat() - 0.5f }
            nextLook = now + 1200 + Random.nextLong(2800)
        }
        val kk = if (still) 1f else 1f - exp(-dt * 14f)
        lookX += (lookTx - lookX) * kk; lookY += (lookTy - lookY) * kk
        p.lookX = lookX; p.lookY = lookY
        lastY = p.y
        // Particles.
        val it = particles.iterator()
        while (it.hasNext()) {
            val q = it.next()
            q.age += dt
            if (q.age >= q.life) { it.remove(); continue }
            q.vy += q.g * dt; q.x += q.vx * dt; q.y += q.vy * dt; q.rot += q.vr * dt
        }
        return p
    }
}

/**
 * Lets a screen drive a [PetView]: override the emotion ([emotion]) or [play] a move.
 * Without one, PetView shows the mood it's given.
 */
@Stable
class PetState {
    /** Shown instead of the mood while set. */
    var emotion: Emotion? by mutableStateOf(null)
    internal var version by mutableIntStateOf(0)
    internal val motion = Motion()

    /** [quiet]: without its sounds. */
    fun play(move: Move, quiet: Boolean = false) {
        motion.play(move, quiet)
        version++
    }

    /** A move is waiting for its first frame or still running (for screens playing moves in a row). */
    val playing: Boolean get() = motion.moving()

    internal fun touched() { version++ }
}
