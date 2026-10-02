package com.waterbuddy.feature.pet

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.PathParser
import com.waterbuddy.core.model.Buddy
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * The buddies, drawn in code in a bold, flat style: one egg-shaped body, big shiny eyes, and
 * parts (ears, tail, arms, brows, mouth) that the motion code moves. Everything is laid out
 * in a 200 x 200 box, feet on y = 190. The artist's Rive files replace these once published.
 */

internal val EyeInk = Color(0xFF1E1A33)

internal fun svg(d: String): Path = PathParser().parsePathString(d).toPath()

/** An egg-shaped body, narrower at the top, centred on x = 100. */
private fun blob(top: Float, bottom: Float, wTop: Float, wBot: Float): String {
    val mid = top + (bottom - top) * 0.55f
    return "M100 $top C${100 + wTop} $top ${100 + wBot} ${mid - 30} ${100 + wBot} $mid C${100 + wBot} ${bottom - 14} ${100 + wBot * 0.62f} $bottom 100 $bottom " +
        "C${100 - wBot * 0.62f} $bottom ${100 - wBot} ${bottom - 14} ${100 - wBot} $mid C${100 - wBot} ${mid - 30} ${100 - wTop} $top 100 ${top}Z"
}

/** Mirrors an absolute M/L/C/Q path across x = 100. */
private fun mirror(d: String): String {
    var i = 0
    return Regex("-?\\d*\\.?\\d+").replace(d) { m -> if (i++ % 2 == 0) (200f - m.value.toFloat()).toString() else m.value }
}

internal class Palette(
    val fur: Color, val shade: Color, val light: Color, val belly: Color, val dark: Color, val brow: Color, val cheek: Color,
    val limb: Color, val feet: Color, val mouthIn: Color = Color(0xFF7C2531), val tongue: Color = Color(0xFFFF7088),
)

/** A part that swings around [pivot] (ears, tail). */
internal class Part(val pivot: Offset, val draw: DrawScope.() -> Unit)

internal enum class Mouth { W, SMILE, SMALL, FLAT, OPEN, LAUGH, O, BIG_O, WOBBLE, GRIN, TONGUE }
internal enum class Eyes { OPEN, HAPPY, CLOSED, SQUEEZE, HEART, STAR, SPIRAL }

internal class Species(
    val slug: String,
    val top: Float,
    bodyPath: String,
    val c: Palette,
    val belly: FloatArray? = null,
    val eyeY: Float, val eyeDx: Float, val eyeRx: Float, val eyeRy: Float,
    val browY: Float,
    val cheekY: Float, val cheekDx: Float,
    val armX: Float, val armY: Float, val armW: Float, val armLen: Float, val armBase: Float,
    val feet: FloatArray? = null,
    val mouthX: Float, val mouthY: Float, val mouthIdle: Mouth, val mouthScale: Float = 1f, val philtrum: Boolean = false,
    val floats: Boolean = false,
    val highlight: Boolean = true,
    val tail: Part? = null, val earL: Part? = null, val earR: Part? = null,
    val behind: (DrawScope.() -> Unit)? = null,
    val front: (DrawScope.() -> Unit)? = null,
    val bodyArt: (DrawScope.() -> Unit)? = null,
    val face: (DrawScope.() -> Unit)? = null,
    val nose: (DrawScope.() -> Unit)? = null,
    val faceTop: (DrawScope.() -> Unit)? = null,
    val beak: Map<Mouth, DrawScope.() -> Unit>? = null,
    /** Pitch of this buddy's sounds. */
    val pitch: Float = 1f,
) {
    val body = svg(bodyPath)
    val shifted = svg(bodyPath).apply { translate(Offset(-7f, -6f)) }
    val arm: Path = run {
        val r = armW / 2
        svg("M${-r} 0 A$r $r 0 0 1 $r 0 L$r $armLen A$r $r 0 0 1 ${-r} $armLen Z")
    }
    val eyes = listOf(EyeArt(100 - eyeDx, eyeY, eyeRx, eyeRy, left = true), EyeArt(100 + eyeDx, eyeY, eyeRx, eyeRy, left = false))
    val mouths: Map<Mouth, MouthArt> = Mouth.entries.associateWith { MouthArt.of(it, mouthX, mouthY, philtrum) }
    val brows: List<Path> = eyes.map { e -> Path().apply { moveTo(e.cx - 8f, browY + 1.5f); quadraticTo(e.cx, browY - 3f, e.cx + 8f, browY + 1.5f) } }
}

/** Precomputed paths for one eye. */
internal class EyeArt(val cx: Float, val cy: Float, val rx: Float, val ry: Float, left: Boolean) {
    val oval = Path().apply { addOval(androidx.compose.ui.geometry.Rect(cx - rx, cy - ry, cx + rx, cy + ry)) }
    val happy = svg("M${cx - rx * 0.78f} ${cy + ry * 0.28f} Q$cx ${cy - ry * 0.8f} ${cx + rx * 0.78f} ${cy + ry * 0.28f}")
    val closed = svg("M${cx - rx * 0.78f} ${cy - ry * 0.05f} Q$cx ${cy + ry * 0.62f} ${cx + rx * 0.78f} ${cy - ry * 0.05f}")
    val squeeze: Path = run {
        val d = if (left) 1f else -1f
        svg("M${cx - d * rx * 0.55f} ${cy - ry * 0.5f} L${cx + d * rx * 0.45f} $cy L${cx - d * rx * 0.55f} ${cy + ry * 0.5f}")
    }
    val star = starPath(cx, cy + 1, rx * 1.05f, rx * 0.48f)
    val spiral: Path = Path().apply {
        for (i in 0..64) {
            val th = i / 64f * 2.3f * 2 * PI.toFloat()
            val r = rx * 0.82f * i / 64f
            val x = cx + cos(th) * r
            val y = cy + sin(th) * r
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
    }
}

internal const val HEART = "M0 -2 C0 -7 -7 -8 -7 -3 C-7 2 0 5 0 8 C0 5 7 2 7 -3 C7 -8 0 -7 0 -2 Z"

internal fun starPath(cx: Float, cy: Float, outer: Float, inner: Float): Path = Path().apply {
    for (i in 0 until 10) {
        val a = -PI.toFloat() / 2 + i * PI.toFloat() / 5
        val r = if (i % 2 == 0) outer else inner
        if (i == 0) moveTo(cx + cos(a) * r, cy + sin(a) * r) else lineTo(cx + cos(a) * r, cy + sin(a) * r)
    }
    close()
}

/** One mouth shape: a stroke, a fill, or both (open mouths show the tongue). */
internal class MouthArt(val stroke: Path? = null, val fill: Path? = null, val tongue: Path? = null) {
    companion object {
        fun of(m: Mouth, x: Float, y: Float, philtrum: Boolean): MouthArt = when (m) {
            Mouth.W -> MouthArt(svg((if (philtrum) "M$x ${y - 9} L$x ${y - 2} " else "") + "M${x - 10} ${y - 3} Q${x - 5} ${y + 4} $x ${y - 2} Q${x + 5} ${y + 4} ${x + 10} ${y - 3}"))
            Mouth.SMILE -> MouthArt(svg("M${x - 9} ${y - 3} Q$x ${y + 6} ${x + 9} ${y - 3}"))
            Mouth.SMALL -> MouthArt(svg("M${x - 5} ${y - 1} Q$x ${y + 3} ${x + 5} ${y - 1}"))
            Mouth.FLAT -> MouthArt(svg("M${x - 6} ${y + 1} Q$x ${y + 2} ${x + 7} ${y - 2}"))
            Mouth.WOBBLE -> MouthArt(svg("M${x - 8} ${y + 2} Q${x - 4} ${y - 2} $x ${y + 2} Q${x + 4} ${y + 6} ${x + 8} ${y + 2}"))
            Mouth.OPEN -> MouthArt(fill = svg("M${x - 11} ${y - 4} Q$x ${y - 6} ${x + 11} ${y - 4} Q${x + 9} ${y + 12} $x ${y + 13} Q${x - 9} ${y + 12} ${x - 11} ${y - 4} Z"), tongue = oval(x, y + 8.5f, 6f, 4f))
            Mouth.LAUGH -> MouthArt(fill = svg("M${x - 14} ${y - 5} Q$x ${y - 7} ${x + 14} ${y - 5} Q${x + 12} ${y + 16} $x ${y + 17} Q${x - 12} ${y + 16} ${x - 14} ${y - 5} Z"), tongue = oval(x, y + 11f, 8f, 5f))
            Mouth.O -> MouthArt(fill = oval(x, y + 2f, 4.5f, 5.5f))
            Mouth.BIG_O -> MouthArt(fill = oval(x, y + 4f, 7.5f, 9.5f), tongue = oval(x, y + 10f, 4.5f, 2.6f))
            Mouth.GRIN -> MouthArt(fill = svg("M${x - 12} ${y - 4} Q$x ${y - 1} ${x + 12} ${y - 4} Q$x ${y + 15} ${x - 12} ${y - 4} Z"), tongue = svg("M${x - 6} ${y + 5} Q$x ${y + 3} ${x + 6} ${y + 5} Q$x ${y + 10} ${x - 6} ${y + 5} Z"))
            Mouth.TONGUE -> MouthArt(stroke = svg("M${x - 10} ${y - 3} Q$x ${y + 5} ${x + 10} ${y - 3}"), tongue = svg("M${x - 4.5f} ${y + 1} Q${x - 4.5f} ${y + 12} ${x + 0.5f} ${y + 12} Q${x + 5.5f} ${y + 12} ${x + 5.5f} ${y + 1} Z"))
        }

        private fun oval(cx: Float, cy: Float, rx: Float, ry: Float) = Path().apply { addOval(androidx.compose.ui.geometry.Rect(cx - rx, cy - ry, cx + rx, cy + ry)) }
    }
}

private fun DrawScope.oval(color: Color, cx: Float, cy: Float, rx: Float, ry: Float, alpha: Float = 1f) =
    drawOval(color, topLeft = Offset(cx - rx, cy - ry), size = Size(rx * 2, ry * 2), alpha = alpha)

private fun DrawScope.circle(color: Color, cx: Float, cy: Float, r: Float) = drawCircle(color, radius = r, center = Offset(cx, cy))

/** Paths parsed once, for parts drawn every frame. */
private fun cachedPart(pivot: Offset, vararg layers: Pair<String, Color>): Part {
    val paths = layers.map { svg(it.first) to it.second }
    return Part(pivot) { paths.forEach { (p, col) -> drawPath(p, col) } }
}

private val SPECIES: Map<String, Species> by lazy {
    val olliC = Palette(Color(0xFFD9874A), Color(0xFFB3642C), Color(0xFFF2B07A), Color(0xFFFFE7CB), Color(0xFF3B2214), Color(0xFF6B3819), Color(0xFFFF8B9B), Color(0xFFBC6B31), Color(0xFFA0561F))
    val olliNose = svg("M91 90 Q100 85 109 90 Q107 97.5 100 98.5 Q93 97.5 91 90 Z")
    val olli = Species(
        "olli", 38f, blob(38f, 184f, 58f, 62f), olliC, belly = floatArrayOf(100f, 150f, 38f, 30f),
        eyeY = 70f, eyeDx = 20f, eyeRx = 17f, eyeRy = 19f, browY = 47f, cheekY = 96f, cheekDx = 39f,
        armX = 46f, armY = 120f, armW = 20f, armLen = 28f, armBase = 16f, feet = floatArrayOf(185f, 22f, 16f, 9f),
        mouthX = 100f, mouthY = 107f, mouthIdle = Mouth.W, philtrum = true,
        tail = cachedPart(Offset(146f, 172f), "M144 160 C174 162 190 148 193 130 C202 150 192 184 146 182 Z" to olliC.shade),
        earL = Part(Offset(60f, 58f)) { circle(olliC.fur, 56f, 50f, 13f); circle(olliC.shade, 56f, 50f, 7f) },
        earR = Part(Offset(140f, 58f)) { circle(olliC.fur, 144f, 50f, 13f); circle(olliC.shade, 144f, 50f, 7f) },
        face = {
            oval(olliC.belly, 89f, 101f, 15f, 12f); oval(olliC.belly, 111f, 101f, 15f, 12f)
            val w = Color(0xFFC9946B)
            circle(w, 83f, 101f, 1.5f); circle(w, 80f, 106f, 1.5f); circle(w, 117f, 101f, 1.5f); circle(w, 120f, 106f, 1.5f)
        },
        nose = { drawPath(olliNose, olliC.dark); oval(Color.White, 97f, 89.6f, 3f, 1.5f, alpha = 0.55f) },
    )

    val frogC = Palette(Color(0xFF6CCB3F), Color(0xFF4FA42B), Color(0xFFA6E681), Color(0xFFE4F8BD), Color(0xFF1F4A10), Color(0xFF2F6E19), Color(0xFFFF8B9B), Color(0xFF58B232), Color(0xFF4A9A26))
    val frog = Species(
        "froggy", 56f, blob(56f, 184f, 66f, 70f), frogC, belly = floatArrayOf(100f, 154f, 44f, 28f),
        eyeY = 54f, eyeDx = 23f, eyeRx = 16f, eyeRy = 17f, browY = 36f, cheekY = 98f, cheekDx = 44f,
        armX = 40f, armY = 128f, armW = 18f, armLen = 24f, armBase = 20f, feet = floatArrayOf(186f, 26f, 20f, 8f),
        mouthX = 100f, mouthY = 99f, mouthIdle = Mouth.SMILE, mouthScale = 1.7f, highlight = false, pitch = 0.85f,
        front = {
            circle(frogC.fur, 77f, 58f, 24f); circle(frogC.fur, 123f, 58f, 24f)
            rotate(-38f, Offset(63f, 45f)) { oval(frogC.light, 63f, 45f, 7f, 4f) }
        },
        nose = { circle(frogC.dark, 95f, 86f, 2f); circle(frogC.dark, 105f, 86f, 2f) },
    )

    val tadC = Palette(Color(0xFF4F8A3C), Color(0xFF3B6E2E), Color(0xFF86B862), Color(0xFFCFE8A8), Color(0xFF1C3A12), Color(0xFF2A5420), Color(0xFFFF8B9B), Color(0xFF4F8A3C), Color(0xFF4F8A3C))
    val tadpole = Species(
        "tadpole", 64f, blob(64f, 176f, 56f, 58f), tadC, belly = floatArrayOf(100f, 148f, 34f, 24f),
        eyeY = 96f, eyeDx = 20f, eyeRx = 15f, eyeRy = 16f, browY = 76f, cheekY = 118f, cheekDx = 40f,
        armX = 46f, armY = 132f, armW = 0f, armLen = 0f, armBase = 30f, mouthX = 100f, mouthY = 124f, mouthIdle = Mouth.SMILE, floats = true, pitch = 1.15f,
        tail = cachedPart(Offset(140f, 150f), "M136 136 C168 120 196 140 198 168 C184 156 170 160 150 170 C164 172 172 182 164 190 C150 176 140 168 136 160 Z" to tadC.shade),
    )

    val bunC = Palette(Color(0xFFF4F0FA), Color(0xFFD6CCE8), Color(0xFFFFFFFF), Color(0xFFFFFFFF), Color(0xFF4B3A60), Color(0xFFA898C2), Color(0xFFFF9DB8), Color(0xFFE3DAF0), Color(0xFFD2C6E4), Color(0xFF7C2541), Color(0xFFFF7AA0))
    val bunEar = "M70 52 C58 22 62 -6 74 -8 C88 -10 92 22 86 52 Z"
    val bunInner = "M72 46 C66 22 68 4 75 3 C82 2 84 24 81 46 Z"
    val bunny = Species(
        "bunny", 42f, blob(42f, 184f, 56f, 60f), bunC, belly = floatArrayOf(100f, 152f, 34f, 28f),
        eyeY = 76f, eyeDx = 19f, eyeRx = 16f, eyeRy = 18f, browY = 54f, cheekY = 100f, cheekDx = 37f,
        armX = 48f, armY = 124f, armW = 18f, armLen = 26f, armBase = 16f, feet = floatArrayOf(186f, 22f, 17f, 8f),
        mouthX = 100f, mouthY = 109f, mouthIdle = Mouth.W, mouthScale = 0.9f, philtrum = true, pitch = 1.3f,
        tail = Part(Offset(150f, 170f)) { circle(Color.White, 157f, 168f, 13f) },
        earL = cachedPart(Offset(80f, 50f), bunEar to bunC.fur, bunInner to Color(0xFFFFB7CC)),
        earR = cachedPart(Offset(120f, 50f), mirror(bunEar) to bunC.fur, mirror(bunInner) to Color(0xFFFFB7CC)),
        face = { oval(Color.White, 92f, 104f, 11f, 9f); oval(Color.White, 108f, 104f, 11f, 9f) },
        nose = { drawPath(svg("M95 96 Q100 93 105 96 Q102 101 100 101.5 Q98 101 95 96 Z"), Color(0xFFFF8FB1)) },
    )

    val kitC = Palette(Color(0xFFFFA94D), Color(0xFFE8862C), Color(0xFFFFCB8E), Color(0xFFFFF1DE), Color(0xFF4A2810), Color(0xFFB45E1C), Color(0xFFFF8B9B), Color(0xFFF0923A), Color(0xFFE07F27))
    val kitEar = "M50 66 L58 22 L90 44 Z"
    val kitInner = "M60 55 L63 34 L80 45 Z"
    val kitEarL = svg(kitEar); val kitEarR = svg(mirror(kitEar)); val kitInL = svg(kitInner); val kitInR = svg(mirror(kitInner))
    val earStroke = Stroke(7f, join = StrokeJoin.Round)
    val kitten = Species(
        "kitten", 40f, blob(40f, 184f, 58f, 61f), kitC, belly = floatArrayOf(100f, 152f, 36f, 28f),
        eyeY = 74f, eyeDx = 20f, eyeRx = 16f, eyeRy = 18f, browY = 52f, cheekY = 99f, cheekDx = 39f,
        armX = 47f, armY = 122f, armW = 19f, armLen = 27f, armBase = 16f, feet = floatArrayOf(186f, 22f, 16f, 8.5f),
        mouthX = 100f, mouthY = 107f, mouthIdle = Mouth.W, mouthScale = 0.9f, philtrum = true, pitch = 1.2f,
        tail = cachedPart(Offset(146f, 172f), "M144 166 C172 168 184 146 176 122 C174 114 182 110 186 118 C198 146 182 184 144 182 Z" to kitC.shade),
        earL = Part(Offset(70f, 56f)) { drawPath(kitEarL, kitC.fur); drawPath(kitEarL, kitC.fur, style = earStroke); drawPath(kitInL, Color(0xFFFFB3C1)) },
        earR = Part(Offset(130f, 56f)) { drawPath(kitEarR, kitC.fur); drawPath(kitEarR, kitC.fur, style = earStroke); drawPath(kitInR, Color(0xFFFFB3C1)) },
        bodyArt = {
            drawRoundRect(kitC.shade, topLeft = Offset(96f, 38f), size = Size(8f, 15f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f))
            rotate(-18f, Offset(87f, 48f)) { drawRoundRect(kitC.shade, topLeft = Offset(83.5f, 43f), size = Size(7f, 11f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.5f)) }
            rotate(18f, Offset(113f, 48f)) { drawRoundRect(kitC.shade, topLeft = Offset(109.5f, 43f), size = Size(7f, 11f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.5f)) }
        },
        face = {
            oval(kitC.belly, 91f, 102f, 12f, 9.5f); oval(kitC.belly, 109f, 102f, 12f, 9.5f)
            val wc = kitC.dark.copy(alpha = 0.5f)
            drawLine(wc, Offset(78f, 100f), Offset(58f, 95f), 1.7f, StrokeCap.Round); drawLine(wc, Offset(78f, 105f), Offset(58f, 107f), 1.7f, StrokeCap.Round)
            drawLine(wc, Offset(122f, 100f), Offset(142f, 95f), 1.7f, StrokeCap.Round); drawLine(wc, Offset(122f, 105f), Offset(142f, 107f), 1.7f, StrokeCap.Round)
        },
        nose = { drawPath(svg("M95.5 95 Q100 92.5 104.5 95 Q102 99.5 100 100 Q98 99.5 95.5 95 Z"), Color(0xFFFF7F98)) },
    )

    fun duckLike(slug: String, c: Palette, beakCol: Color, beakShade: Color, tuft: Boolean, pitch: Float): Species {
        val upper = svg("M82 92 Q100 79 118 92 Q100 100 82 92 Z")
        fun lower(d: String): Path = svg(d)
        val shut = lower("M86 94 Q100 105 114 94 Q100 98 86 94 Z")
        val openL = lower("M86 94 Q100 121 114 94 Q100 98 86 94 Z")
        val openIn = svg("M91 96 Q100 113 109 96 Q100 99 91 96 Z")
        val grinL = lower("M85 94 Q100 116 115 94 Q100 98 85 94 Z")
        val grinIn = svg("M91 96 Q100 108 109 96 Q100 99 91 96 Z")
        val flat = lower("M88 94 Q100 101 112 94 Q100 97 88 94 Z")
        val wob = lower("M88 94 Q100 103 112 94 Q100 97 88 94 Z")
        val o = lower("M88 94 Q100 110 112 94 Q100 98 88 94 Z")
        val tongue = svg("M96 100 Q96 110 100 110 Q104 110 104 100 Z")
        val shutD: DrawScope.() -> Unit = { drawPath(shut, beakShade) }
        val openD: DrawScope.() -> Unit = { drawPath(openL, beakShade); drawPath(openIn, c.mouthIn) }
        val flatD: DrawScope.() -> Unit = { drawPath(flat, beakShade) }
        val wobD: DrawScope.() -> Unit = { drawPath(wob, beakShade) }
        val oD: DrawScope.() -> Unit = { drawPath(o, beakShade) }
        val grinD: DrawScope.() -> Unit = { drawPath(grinL, beakShade); drawPath(grinIn, c.mouthIn) }
        val tongueD: DrawScope.() -> Unit = { drawPath(shut, beakShade); drawPath(tongue, c.tongue) }
        val tuftPath = svg("M92 44 Q91 27 99 35 Q103 21 108 37 Q115 29 112 45 Z")
        val crestPath = svg("M100 42 Q96 30 104 28 Q100 34 104 40 Z")
        val topD: DrawScope.() -> Unit = if (tuft) {
            { drawPath(tuftPath, c.fur) }
        } else {
            { drawPath(crestPath, c.shade) }
        }
        return Species(
            slug, 40f, blob(40f, 184f, 58f, 62f), c, belly = floatArrayOf(100f, 152f, 38f, 28f),
            eyeY = 70f, eyeDx = 20f, eyeRx = 16f, eyeRy = 18f, browY = 48f, cheekY = 95f, cheekDx = 40f,
            armX = 45f, armY = 122f, armW = 22f, armLen = 26f, armBase = 24f, feet = floatArrayOf(186f, 22f, 18f, 8f),
            mouthX = 100f, mouthY = 97f, mouthIdle = Mouth.W, pitch = pitch,
            faceTop = topD,
            nose = { drawPath(upper, beakCol); oval(Color.White, 94f, 87.5f, 4f, 1.6f, alpha = 0.45f) },
            beak = mapOf(
                Mouth.W to shutD, Mouth.SMILE to shutD, Mouth.SMALL to shutD, Mouth.FLAT to flatD, Mouth.WOBBLE to wobD,
                Mouth.O to oD, Mouth.BIG_O to openD, Mouth.OPEN to openD, Mouth.LAUGH to openD, Mouth.GRIN to grinD, Mouth.TONGUE to tongueD,
            ),
        )
    }
    val duckling = duckLike(
        "duckling", Palette(Color(0xFFFFD43B), Color(0xFFF0B10C), Color(0xFFFFEC8F), Color(0xFFFFF0A3), Color(0xFF3B2C0E), Color(0xFFC98B00), Color(0xFFFF9C8E), Color(0xFFF5BE1A), Color(0xFFFF8A1F)),
        Color(0xFFFF8A1F), Color(0xFFE06A0A), tuft = true, pitch = 1.45f,
    )
    val duck = duckLike(
        "duck", Palette(Color(0xFFF7F4EC), Color(0xFFDCD5C6), Color(0xFFFFFFFF), Color(0xFFFFFFFF), Color(0xFF2E2A22), Color(0xFFB8AE9A), Color(0xFFFF9C8E), Color(0xFFE6DFD0), Color(0xFFFF8A1F)),
        Color(0xFFFF9A2E), Color(0xFFE0700F), tuft = false, pitch = 1.25f,
    )

    val axoC = Palette(Color(0xFFFFA8CA), Color(0xFFF07FAA), Color(0xFFFFD0E2), Color(0xFFFFD7E7), Color(0xFF5A2140), Color(0xFFD25D8B), Color(0xFFFF6F98), Color(0xFFF58DB5), Color(0xFFEE7AA6), Color(0xFF7C2541), Color(0xFFFF7AA0))
    val gills = "M58 62 C38 52 28 40 32 34 C38 28 52 44 62 56 Z M56 72 C32 70 20 62 22 55 C26 49 44 60 58 66 Z M58 82 C36 88 24 86 24 79 C25 72 44 74 60 76 Z"
    val axolotl = Species(
        "axolotl", 44f, blob(44f, 184f, 60f, 62f), axoC, belly = floatArrayOf(100f, 152f, 36f, 28f),
        eyeY = 76f, eyeDx = 22f, eyeRx = 15f, eyeRy = 16f, browY = 56f, cheekY = 100f, cheekDx = 42f,
        armX = 45f, armY = 124f, armW = 18f, armLen = 25f, armBase = 18f, feet = floatArrayOf(186f, 22f, 16f, 8f),
        mouthX = 100f, mouthY = 102f, mouthIdle = Mouth.SMILE, mouthScale = 1.35f, pitch = 1.1f,
        tail = cachedPart(Offset(144f, 174f), "M142 164 C174 160 196 170 197 188 C186 190 170 186 142 184 Z" to axoC.shade),
        earL = cachedPart(Offset(62f, 70f), gills to Color(0xFFFF5E95)),
        earR = cachedPart(Offset(138f, 70f), mirror(gills) to Color(0xFFFF5E95)),
    )

    val koiC = Palette(Color(0xFFFFF9F2), Color(0xFFEADBCD), Color(0xFFFFFFFF), Color(0xFFFFF9F2), Color(0xFF3A2A20), Color(0xFFD2AE93), Color(0xFFFF9E9C), Color(0xFFFF8B4A), Color(0xFFFF8B4A))
    val dorsal = svg("M84 52 Q98 20 118 48 Z")
    val koi = Species(
        "koi", 44f, blob(44f, 176f, 58f, 60f), koiC,
        eyeY = 78f, eyeDx = 21f, eyeRx = 15f, eyeRy = 16f, browY = 58f, cheekY = 100f, cheekDx = 41f,
        armX = 44f, armY = 118f, armW = 16f, armLen = 20f, armBase = 42f, mouthX = 100f, mouthY = 104f, mouthIdle = Mouth.SMILE, floats = true, pitch = 0.95f,
        behind = { drawPath(dorsal, koiC.limb) },
        tail = cachedPart(Offset(100f, 170f), "M100 164 C84 182 72 198 82 200 C90 201 96 192 100 186 C104 192 110 201 118 200 C128 198 116 182 100 164 Z" to koiC.limb),
        bodyArt = {
            val spot = Color(0xFFFF7A2F)
            oval(spot, 80f, 50f, 24f, 14f); oval(spot, 142f, 132f, 18f, 24f); oval(spot, 70f, 150f, 12f, 9f)
        },
        face = {
            val st = Stroke(2.6f, cap = StrokeCap.Round)
            drawPath(svg("M90 110 Q80 118 75 113"), koiC.limb, style = st); drawPath(svg("M110 110 Q120 118 125 113"), koiC.limb, style = st)
        },
    )
    listOf(olli, frog, tadpole, bunny, kitten, duckling, duck, axolotl, koi).associateBy { it.slug }
}

/** The drawing for [buddy]: young evolving buddies (tadpole, duckling) look different once grown. */
internal fun speciesFor(buddy: Buddy): Species = when (buddy.slug) {
    "froggy" -> SPECIES.getValue(if (buddy.grownUp) "froggy" else "tadpole")
    "duckling" -> SPECIES.getValue(if (buddy.grownUp) "duck" else "duckling")
    else -> SPECIES[buddy.slug] ?: SPECIES.getValue("koi")
}

// ------------------------------------------------------------------------------------ drawing

private val glassPath = svg("M85 125 L115 125 L112 159 L88 159 Z")
private val heartPath = svg(HEART)
private val sparklePath = svg("M0 -9 Q2 -2 9 0 Q2 2 0 9 Q-2 2 -9 0 Q-2 -2 0 -9 Z")
private val dropPath = svg("M0 -7 C4 -2 6 1 6 4 A6 6 0 0 1 -6 4 C-6 1 -4 -2 0 -7 Z")
private val orbitStar = starPath(0f, 0f, 7f, 3.2f)
private val shadowColor = Color(0xFF0B2545)

/** Draws [sp] in [pose] into a 200 x 200 box (the caller scales the canvas). */
internal fun DrawScope.drawBuddy(sp: Species, p: Pose) {
    val c = sp.c
    // Ground shadow, smaller while airborne.
    val lift = (-p.y / 90f).coerceIn(0f, 1f)
    val sw = 44f * (1f - lift * 0.55f) * (if (sp.floats) 0.75f else 1f)
    oval(shadowColor, 100f, 191f, sw, 7f, alpha = 0.16f * (1f - lift * 0.6f))

    withTransform({
        translate(0f, p.y)
        rotate(p.rot, Offset(100f, 118f))
    }) {
        withTransform({ scale(p.sx, p.sy, Offset(100f, 190f)) }) {
            sp.behind?.invoke(this)
            sp.tail?.let { t -> rotate(p.tail, t.pivot) { t.draw(this) } }
            sp.earL?.let { e -> rotate(p.earL, e.pivot) { e.draw(this) } }
            sp.earR?.let { e -> rotate(p.earR, e.pivot) { e.draw(this) } }
            clipPath(sp.body) {
                drawRect(c.shade, topLeft = Offset.Zero, size = Size(200f, 200f))
                drawPath(sp.shifted, c.fur)
                sp.belly?.let { b -> oval(c.belly, b[0], b[1], b[2], b[3]) }
                sp.bodyArt?.invoke(this)
                if (sp.highlight) rotate(-38f, Offset(74f, sp.top + 20f)) { oval(c.light, 74f, sp.top + 20f, 10f, 6f, alpha = 0.85f) }
            }
            sp.front?.invoke(this)
            sp.feet?.let { f -> oval(c.feet, 100f - f[1], f[0], f[2], f[3]); oval(c.feet, 100f + f[1], f[0], f[2], f[3]) }
            if (sp.armW > 0f) {
                withTransform({ translate(sp.armX, sp.armY); rotate(p.armL, Offset.Zero) }) { drawPath(sp.arm, c.limb) }
                withTransform({ translate(200f - sp.armX, sp.armY); rotate(p.armR, Offset.Zero) }) { drawPath(sp.arm, c.limb) }
            }
            withTransform({ translate(p.fx, p.fy); rotate(p.frot, Offset(100f, 90f)) }) { drawFace(sp, p) }
            if (p.glass > 0f) drawGlass(sp, p)
        }
        if (p.orbit) for (i in 0 until 3) {
            val th = p.orbitT * 4f + i * 2f * PI.toFloat() / 3f
            withTransform({ translate(100f + 46f * cos(th), 32f + 9f * sin(th)); scale(0.8f + 0.25f * sin(th), 0.8f + 0.25f * sin(th), Offset.Zero) }) {
                drawPath(orbitStar, Color(0xFFFFC83D))
                drawPath(orbitStar, Color(0xFFF2A900), style = Stroke(1.5f, join = StrokeJoin.Round))
            }
        }
    }
}

private fun DrawScope.drawFace(sp: Species, p: Pose) {
    val c = sp.c
    sp.face?.invoke(this)
    // Cheeks: they glow when the buddy is shy or in love.
    val cr = 9f * p.blushScale
    oval(c.cheek, 100f - sp.cheekDx, sp.cheekY, cr, 5.5f * p.blushScale, alpha = p.blush)
    oval(c.cheek, 100f + sp.cheekDx, sp.cheekY, cr, 5.5f * p.blushScale, alpha = p.blush)
    sp.eyes.forEachIndexed { i, e -> drawEye(sp, e, (if (i == 0) p.eyeL else p.eyeR) ?: p.eyes, p, i) }
    // Brows.
    val bs = Stroke(4.6f, cap = StrokeCap.Round)
    for ((i, e) in sp.eyes.withIndex()) {
        val tilt = if (i == 0) -(p.browTilt + p.browTiltL) else p.browTilt + p.browTiltR
        val dy = p.browY + if (i == 0) p.browYL else p.browYR
        withTransform({ translate(0f, dy); rotate(tilt, Offset(e.cx, sp.browY)) }) {
            drawPath(sp.brows[i], c.brow, style = bs)
        }
    }
    if (sp.beak != null) {
        (sp.beak[p.mouth] ?: sp.beak.getValue(sp.mouthIdle)).invoke(this)
        sp.nose?.invoke(this)
    } else {
        sp.nose?.invoke(this)
        val m = sp.mouths.getValue(p.mouth)
        withTransform({ scale(sp.mouthScale, sp.mouthScale, Offset(sp.mouthX, sp.mouthY)) }) {
            m.fill?.let { drawPath(it, c.mouthIn) }
            m.tongue?.let { drawPath(it, c.tongue) }
            m.stroke?.let { drawPath(it, c.dark, style = Stroke(3.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        }
    }
    sp.faceTop?.invoke(this)
}

private fun DrawScope.drawEye(sp: Species, e: EyeArt, kind: Eyes, p: Pose, index: Int) {
    withTransform({ scale(p.eyeScale, p.eyeScale, Offset(e.cx, e.cy)) }) {
        when (kind) {
            Eyes.OPEN -> {
                drawPath(e.oval, Color.White)
                clipPath(e.oval) {
                    val pr = e.rx * 0.58f
                    withTransform({
                        translate(p.lookX * e.rx * 0.32f, p.lookY * e.ry * 0.3f)
                        scale(p.pupilScale, p.pupilScale, Offset(e.cx, e.cy))
                    }) {
                        circle(EyeInk, e.cx, e.cy + 1f, pr)
                        circle(Color.White, e.cx + pr * 0.38f, e.cy + 1f - pr * 0.42f, pr * 0.36f)
                        circle(Color.White, e.cx - pr * 0.36f, e.cy + 1f + pr * 0.4f, pr * 0.15f)
                    }
                    val lid = p.lid.coerceIn(0f, 1f) * (2 * e.ry + 2)
                    if (lid > 0f) drawRect(sp.c.fur, topLeft = Offset(e.cx - e.rx - 1, e.cy - e.ry - 1), size = Size(2 * e.rx + 2, lid))
                }
            }
            Eyes.HAPPY -> drawPath(e.happy, EyeInk, style = Stroke(e.rx * 0.34f, cap = StrokeCap.Round))
            Eyes.CLOSED -> drawPath(e.closed, EyeInk, style = Stroke(e.rx * 0.3f, cap = StrokeCap.Round))
            Eyes.SQUEEZE -> drawPath(e.squeeze, EyeInk, style = Stroke(e.rx * 0.32f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            Eyes.HEART -> withTransform({ translate(e.cx, e.cy + 1f); scale(e.rx / 7f * 0.98f * p.pulse, e.rx / 7f * 0.98f * p.pulse, Offset.Zero) }) {
                drawPath(heartPath, Color(0xFFFF3D6E))
                oval(Color.White, -2.7f, -3.2f, 1.3f, 0.9f, alpha = 0.8f)
            }
            Eyes.STAR -> rotate(10f * sin(p.t * 9f + index), Offset(e.cx, e.cy)) {
                drawPath(e.star, Color(0xFFFFC83D))
                drawPath(e.star, Color(0xFFF2A900), style = Stroke(2.4f, join = StrokeJoin.Round))
                circle(Color.White.copy(alpha = 0.85f), e.cx - e.rx * 0.2f, e.cy - e.ry * 0.18f, e.rx * 0.14f)
            }
            Eyes.SPIRAL -> {
                drawPath(e.oval, Color.White)
                rotate(p.spin * if (index == 0) 1f else -1f, Offset(e.cx, e.cy)) { drawPath(e.spiral, EyeInk, style = Stroke(2.8f, cap = StrokeCap.Round)) }
            }
        }
    }
}

private fun DrawScope.drawGlass(sp: Species, p: Pose) {
    withTransform({
        translate(p.gx, p.gy)
        rotate(p.gtilt, Offset(100f, 142f))
        scale(p.gscale, p.gscale, Offset(100f, 142f))
    }) {
        drawPath(glassPath, Color(0xFFE9F7FF), alpha = 0.95f)
        clipPath(glassPath) {
            rotate(-p.gtilt, Offset(100f, 142f)) {
                val wy = 159f - p.level * 30f
                drawRect(Color(0xFF3AAEF2), topLeft = Offset(60f, wy), size = Size(80f, 60f))
                if (p.level > 0.02f) drawRect(Color(0xFF9BDBFF), topLeft = Offset(60f, wy), size = Size(80f, 3f))
            }
        }
        drawPath(glassPath, Color(0xFFA3DAF6), style = Stroke(2.4f, join = StrokeJoin.Round))
        drawRoundRect(Color.White.copy(alpha = 0.75f), topLeft = Offset(89f, 129f), size = Size(3.5f, 22f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.75f))
        circle(sp.c.limb, 86f, 145f, 7f)
        circle(sp.c.limb, 114f, 145f, 7f)
    }
}

/** Hearts, sparkles, drops, z's and words floating around the buddy. */
internal fun DrawScope.drawParticles(list: List<FxParticle>) {
    for (q in list) {
        val k = q.age / q.life
        val alpha = if (k < 0.7f) 1f else (1f - (k - 0.7f) / 0.3f).coerceIn(0f, 1f)
        val sc = q.s0 + (q.s1 - q.s0) * (1f - (1f - (k * 1.4f).coerceAtMost(1f)).let { it * it * it })
        withTransform({ translate(q.x, q.y); rotate(q.rot, Offset.Zero); scale(sc, sc, Offset.Zero) }) {
            when (q.kind) {
                FxKind.HEART -> drawPath(heartPath, Color(0xFFFF5C7A), alpha = alpha)
                FxKind.KISS -> drawPath(heartPath, Color(0xFFFF3D6E), alpha = alpha)
                FxKind.SPARKLE -> drawPath(sparklePath, Color(0xFFFFC83D), alpha = alpha)
                FxKind.DROP -> drawPath(dropPath, Color(0xFF3AAEF2), alpha = alpha)
                else -> drawFxText(q, alpha)
            }
        }
    }
}

private val fxPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
    textAlign = android.graphics.Paint.Align.CENTER
    typeface = android.graphics.Typeface.DEFAULT_BOLD
}

private fun DrawScope.drawFxText(q: FxParticle, alpha: Float) {
    val (txt, fill, stroke) = when (q.kind) {
        FxKind.Z -> Triple("z", 0xFFDCE6FF.toInt(), 0xFF5A6FA8.toInt())
        FxKind.HA -> Triple("ha", 0xFFFF8A3D.toInt(), 0xFFFFFFFF.toInt())
        FxKind.QUESTION -> Triple("?", 0xFF8E6BD8.toInt(), 0xFFFFFFFF.toInt())
        FxKind.EXCLAIM -> Triple("!", 0xFFFF5C7A.toInt(), 0xFFFFFFFF.toInt())
        else -> Triple("♪", 0xFF2F7BF5.toInt(), 0xFFFFFFFF.toInt())
    }
    val canvas = drawContext.canvas.nativeCanvas
    fxPaint.textSize = if (q.kind == FxKind.HA) 16f else 20f
    fxPaint.style = android.graphics.Paint.Style.STROKE
    fxPaint.strokeWidth = if (q.kind == FxKind.Z) 1f else 3f
    fxPaint.color = stroke
    fxPaint.alpha = (alpha * 255).toInt()
    canvas.drawText(txt, 0f, 0f, fxPaint)
    fxPaint.style = android.graphics.Paint.Style.FILL
    fxPaint.color = fill
    fxPaint.alpha = (alpha * 255).toInt()
    canvas.drawText(txt, 0f, 0f, fxPaint)
}
