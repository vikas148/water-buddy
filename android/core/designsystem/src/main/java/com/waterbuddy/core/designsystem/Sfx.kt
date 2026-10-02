package com.waterbuddy.core.designsystem

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Little synthesised sound effects for the buddies (boing, gulp, giggle...), so there are no
 * audio files to ship. Played like game sounds, on the media volume (the volume keys control it
 * while the app is open), so they're heard on phones kept on vibrate. Turned off in More → Sound effects.
 */
object Sfx {
    @Volatile var enabled: Boolean = true

    private const val RATE = 22050
    /** Loud enough for a phone speaker at a normal media volume. */
    private const val GAIN = 4.5f
    private val cache = ConcurrentHashMap<String, ShortArray>()
    private val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "sfx").apply { isDaemon = true } }

    private class Tone(val f0: Float, val f1: Float = f0, val at: Float = 0f, val dur: Float = 0.15f, val vol: Float = 0.12f, val wave: Int = SINE)

    private const val SINE = 0
    private const val TRIANGLE = 1
    private const val SQUARE = 2
    private const val SAW = 3

    private fun tones(name: String, p: Float): List<Tone> = when (name) {
        "boing" -> listOf(Tone(180 * p, 540 * p, 0f, 0.09f, 0.16f), Tone(540 * p, 240 * p, 0.09f, 0.26f, 0.14f))
        "pop" -> listOf(Tone(700 * p, 1150 * p, 0f, 0.07f, 0.12f, TRIANGLE))
        "gulp" -> listOf(Tone(230f, 110f, 0f, 0.11f, 0.18f))
        "ding" -> listOf(Tone(880f, 880f, 0f, 0.35f, 0.11f, TRIANGLE), Tone(1320f, 1320f, 0.06f, 0.4f, 0.08f, TRIANGLE))
        "whoosh" -> listOf(Tone(200f, 640f, 0f, 0.25f, 0.03f, SAW))
        "fanfare" -> listOf(523f, 659f, 784f, 1047f).mapIndexed { i, f -> Tone(f, f, i * 0.09f, 0.3f, 0.1f, TRIANGLE) }
        "thud" -> listOf(Tone(150 * p, 70 * p, 0f, 0.14f, 0.16f))
        "tick" -> listOf(Tone(1400f, 1400f, 0f, 0.03f, 0.03f, SQUARE))
        "giggle" -> listOf(980f, 860f, 940f, 800f).mapIndexed { i, f -> Tone(f * p, f * p * 0.85f, i * 0.1f, 0.07f, 0.09f, TRIANGLE) }
        "bop" -> listOf(Tone(392 * p, 392 * p, 0f, 0.12f, 0.09f, TRIANGLE), Tone(98 * p, 98 * p, 0f, 0.12f, 0.11f))
        "yawn" -> listOf(Tone(420f, 230f, 0f, 1f, 0.07f))
        "purr" -> listOf(Tone(120f, 105f, 0f, 0.22f, 0.06f, TRIANGLE))
        "dizzy" -> (0 until 6).map { Tone(700f - it * 60, 620f - it * 60, it * 0.11f, 0.1f, 0.07f) }
        "wow" -> listOf(Tone(300 * p, 900 * p, 0f, 0.16f, 0.11f))
        "squeak" -> listOf(Tone(900 * p, 1400 * p, 0f, 0.12f, 0.06f, TRIANGLE))
        // "Mwah": a quick pucker, then a bright pop.
        "kiss" -> listOf(Tone(500 * p, 900 * p, 0f, 0.07f, 0.08f, TRIANGLE), Tone(1500 * p, 2300 * p, 0.07f, 0.06f, 0.11f), Tone(2300 * p, 1700 * p, 0.13f, 0.08f, 0.06f))
        "splash" -> listOf(Tone(1200f, 300f, 0f, 0.18f, 0.05f, SAW), Tone(600f, 200f, 0.04f, 0.16f, 0.06f))
        else -> emptyList()
    }

    // Main thread only: moves run their sound cues while drawing.
    private var hushed = 0

    /** Runs [block] with no sounds (a buddy fidgeting on its own shouldn't make noise). */
    fun <T> quietly(block: () -> T): T {
        hushed++
        try {
            return block()
        } finally {
            hushed--
        }
    }

    /** Plays [name] at [pitch] (1 = normal). Silently does nothing if sound can't be played. */
    fun play(name: String, pitch: Float = 1f) {
        if (!enabled || hushed > 0) return
        worker.execute {
            runCatching {
                val pcm = cache.getOrPut("$name@${(pitch * 100).roundToInt()}") { synth(tones(name, pitch)) }
                if (pcm.isEmpty()) return@runCatching
                val track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                worker.schedule({ runCatching { track.stop() }; track.release() }, pcm.size * 1000L / RATE + 80, TimeUnit.MILLISECONDS)
            }
        }
    }

    private fun synth(list: List<Tone>): ShortArray {
        if (list.isEmpty()) return ShortArray(0)
        val total = list.maxOf { it.at + it.dur } + 0.02f
        val out = FloatArray((total * RATE).roundToInt())
        for (t in list) {
            val start = (t.at * RATE).roundToInt()
            val n = (t.dur * RATE).roundToInt()
            var phase = 0.0
            for (i in 0 until n) {
                val k = i.toFloat() / n
                // Exponential pitch glide, a 12 ms attack and an exponential fade.
                val f = t.f0 * exp(ln(max(1f, t.f1) / max(1f, t.f0)) * k)
                phase += 2 * PI * f / RATE
                val x = (phase / (2 * PI)) % 1.0
                val s = when (t.wave) {
                    TRIANGLE -> (4 * abs(x - 0.5) - 1).toFloat()
                    SQUARE -> if (x < 0.5) 1f else -1f
                    SAW -> (2 * x - 1).toFloat()
                    else -> sin(phase).toFloat()
                }
                val env = minOf(1f, i / (0.012f * RATE)) * exp(-4.6f * k)
                val j = start + i
                if (j < out.size) out[j] += s * env * t.vol * GAIN
            }
        }
        // A soft limiter: quiet sounds pass through, loud overlaps round off instead of crackling.
        return ShortArray(out.size) { (tanh(out[it]) * Short.MAX_VALUE).toInt().toShort() }
    }
}
