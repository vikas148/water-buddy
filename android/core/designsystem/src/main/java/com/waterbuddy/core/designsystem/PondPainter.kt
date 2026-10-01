package com.waterbuddy.core.designsystem

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.asAndroidPath
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/*
 * The pond, painted in code: sky, mountains, forest, trees, a pond that mirrors the land,
 * grass in the wind, and drifting petals, leaves, snow or fireflies. Everything is laid out
 * in a 480 x 480 "scene" anchored to the bottom of the view and cropped at the sides or the
 * top, so the bank the buddy stands on is always at the same place (see [pondBankTop]).
 *
 * Parts that never move are painted once per size into bitmaps; the rest is drawn every frame.
 */

private const val TAU = (2 * PI).toFloat()
private val GRASS_WIDTHS = floatArrayOf(0.9f, 1.4f, 2.1f)

internal fun mixColor(a: Int, b: Int, t: Float): Int {
    val k = t.coerceIn(0f, 1f)
    fun ch(shift: Int): Int {
        val x = (a shr shift) and 255
        val y = (b shr shift) and 255
        return (x + (y - x) * k).roundToInt()
    }
    return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
}

internal fun withAlpha(c: Int, a: Float): Int = ((a.coerceIn(0f, 1f) * 255).roundToInt() shl 24) or (c and 0xFFFFFF)

private fun c(hex: Long): Int = hex.toInt()

/** Deterministic random numbers, so the same theme always grows the same trees. */
private class SeededRandom(seed: Int) {
    private var x = seed.toLong()
    fun next(): Float { x = (x * 16807) % 2147483647; return x / 2147483647f }
    fun range(a: Float, b: Float) = a + next() * (b - a)
    fun <T> pick(list: List<T>): T = list[(next() * list.size).toInt().coerceAtMost(list.size - 1)]
}

private class Season(
    val mount: Int, val snowDepth: Float, val forest: List<Int>, val meadow: List<Int>, val trees: List<Int>, val grass: List<Int>,
    val ground: List<Int>, val flowers: List<Int>, val water: Int, val deep: Int, val mud: Int, val pad: Int, val particle: Int,
    val groundBits: List<Int>? = null, val snow: Boolean = false, val ice: Boolean = false,
)

private class Lighting(
    val sky: List<Pair<Float, Int>>, val sunX: Float, val sunY: Float, val sunR: Float, val sunCol: Int, val glow: Int, val glowA: Float,
    val tint: Int?, val tintA: Float, val cloudLit: Int, val cloudShade: Int, val rays: Boolean, val mist: Float,
    val moon: Boolean = false, val stars: Boolean = false,
)

private const val P_BUTTERFLY = 0
private const val P_PETAL = 1
private const val P_LEAF = 2
private const val P_SNOW = 3
private const val P_FIREFLY = 4

private fun seasonOf(theme: PondTheme): Season = when (theme) {
    PondTheme.DEFAULT -> Season(
        c(0xFF7E93AF), 0.3f, listOf(c(0xFF2D573A), c(0xFF386646), c(0xFF477650)), listOf(c(0xFF86B455), c(0xFF5E9440)),
        listOf(c(0xFF3E7A35), c(0xFF558F3E), c(0xFF6FA84B), c(0xFF86B85A)), listOf(c(0xFF4E8A2E), c(0xFF5F9E38), c(0xFF74B244), c(0xFF8CC352), c(0xFF3F7526)),
        listOf(c(0xFF6A9C3E), c(0xFF3D6826)), listOf(c(0xFFFFFFFF), c(0xFFFFD84A), c(0xFFB79CFF), c(0xFFFF9EBB)),
        c(0xFF2F6F95), c(0xFF0F3550), c(0xFF4A5240), c(0xFF4C8C38), P_BUTTERFLY,
    )
    PondTheme.BLOSSOM -> Season(
        c(0xFF8A98B8), 0.3f, listOf(c(0xFF3C6248), c(0xFF4A7354), c(0xFFB9839A)), listOf(c(0xFF93BE60), c(0xFF6EA049)),
        listOf(c(0xFFF3A9C6), c(0xFFF8C7DA), c(0xFFE58BB0), c(0xFFFFE4EE), c(0xFFD8769F)), listOf(c(0xFF5A9636), c(0xFF6BA640), c(0xFF82B94E), c(0xFF98C95E), c(0xFF4A8030)),
        listOf(c(0xFF74A447), c(0xFF466F2C)), listOf(c(0xFFFFFFFF), c(0xFFFFC2D8), c(0xFFFFD84A)),
        c(0xFF3477A0), c(0xFF123B55), c(0xFF4F5643), c(0xFF4E9040), P_PETAL, groundBits = listOf(c(0xFFFFC2D8), c(0xFFFFE4EE), c(0xFFF7A9C9)),
    )
    PondTheme.AUTUMN -> Season(
        c(0xFF8C8A9C), 0.22f, listOf(c(0xFF6E5A2E), c(0xFF8A4F24), c(0xFF4F5A30), c(0xFFA2632A)), listOf(c(0xFFB09A4C), c(0xFF8A7A38)),
        listOf(c(0xFFD35F24), c(0xFFE8932C), c(0xFFB8401F), c(0xFFF2BF45), c(0xFF9C3A1E)), listOf(c(0xFF8E8A3E), c(0xFFA39A48), c(0xFFB9A957), c(0xFF7A7535), c(0xFFC2A65A)),
        listOf(c(0xFF958240), c(0xFF5E5026)), listOf(c(0xFFF2BF45)),
        c(0xFF2E6585), c(0xFF103245), c(0xFF4D4634), c(0xFF8C8E3A), P_LEAF, groundBits = listOf(c(0xFFD35F24), c(0xFFE8932C), c(0xFFB8401F), c(0xFFF2BF45)),
    )
    PondTheme.WINTER -> Season(
        c(0xFFA2B1C6), 0.78f, listOf(c(0xFF2C4A40), c(0xFF35574B), c(0xFF3F6355)), listOf(c(0xFFEEF3F9), c(0xFFD3DEEA)),
        listOf(c(0xFF2C4B40), c(0xFF35594C)), listOf(c(0xFFB5A684), c(0xFF9C8F72)),
        listOf(c(0xFFF3F7FB), c(0xFFCCD9E8)), emptyList(),
        c(0xFF5B86A3), c(0xFF2A4A63), c(0xFF6A7686), c(0xFF79B8A0), P_SNOW, snow = true, ice = true,
    )
}

private fun lightingOf(time: SceneTime): Lighting = when (time) {
    SceneTime.MORNING -> Lighting(
        listOf(0f to c(0xFF6E9FD6), 0.45f to c(0xFFBFD5EA), 0.72f to c(0xFFF6DDBA), 1f to c(0xFFF8E6C8)), 100f, 236f, 15f,
        c(0xFFFFF1C9), c(0xFFFFD79A), 0.6f, c(0xFFFFB870), 0.1f, c(0xFFFFF4E2), c(0xFFB9C3D6), true, 0.42f,
    )
    SceneTime.DAY -> Lighting(
        listOf(0f to c(0xFF2F7FD1), 0.45f to c(0xFF7DB9EA), 0.75f to c(0xFFCFE7F6), 1f to c(0xFFE2F1F9)), 356f, 136f, 13f,
        c(0xFFFFFBEA), c(0xFFFFF6D8), 0.5f, null, 0f, c(0xFFFFFFFF), c(0xFFB8C8DD), false, 0.1f,
    )
    SceneTime.SUNSET -> Lighting(
        listOf(0f to c(0xFF26306A), 0.35f to c(0xFF7E5296), 0.6f to c(0xFFE9815E), 0.78f to c(0xFFFFB664), 1f to c(0xFFFFC979)), 246f, 268f, 22f,
        c(0xFFFFE2A8), c(0xFFFF9A4A), 0.75f, c(0xFFB05A4A), 0.24f, c(0xFFFFC08A), c(0xFF7A4E86), true, 0.18f,
    )
    SceneTime.NIGHT -> Lighting(
        listOf(0f to c(0xFF030817), 0.45f to c(0xFF0F1C3F), 0.75f to c(0xFF22355F), 1f to c(0xFF2A3E6A)), 350f, 132f, 12f,
        c(0xFFF4F1DC), c(0xFF9FB6FF), 0.32f, c(0xFF0A1636), 0.58f, c(0xFF3A4A78), c(0xFF141E3E), false, 0.12f, moon = true, stars = true,
    )
}

/** The pond's outline in scene coordinates. */
private const val POND = "M30 356 C30 322 90 310 160 310 L320 310 C390 310 450 322 450 356 C450 392 400 406 320 406 L160 406 C80 406 30 392 30 356 Z"
private const val ICE = "M110 352 l22 6 l12 -8 l20 10 M300 360 l16 -6 l14 8 l24 -4 M200 382 l14 -4 l10 6 M150 372 l-12 8 M260 350 l8 10 l-6 9"

private fun svgPath(d: String): Path = PathParser().parsePathString(d).toPath().asAndroidPath()

/** Bottom-anchored scene layout for a view of [w] x [h] pixels. */
internal class SceneLayout(w: Float, h: Float) {
    val s = max(w / 480f, h / 480f)
    val ox = (w - 480f * s) / 2f
    val oy = h - 480f * s
}

/** Y, in pixels from the top of a pond view of the given size, where the near bank (the ground the buddy stands on) begins. */
fun pondBankTop(width: Float, height: Float): Float = SceneLayout(width, height).let { it.oy + 394f * it.s }

private class Particle(val kind: Int) {
    var x = 0f; var y = 0f; var vx = 0f; var vy = 0f; var ph = 0f; var rot = 0f; var vr = 0f; var size = 0f; var sway = 0f
    var color = 0; var tx = 0f; var ty = 0f
}

private class Blade(val x: Float, val y: Float, val h: Float, val color: Int, val width: Int, val lean: Float, val ph: Float)
private class Flower(val x: Float, val y: Float, val h: Float, val color: Int, val r: Float, val ph: Float)
private class Reed(val x: Float, val base: Float, val h: Float, val lean: Float, val cat: Boolean)
private class Ripple(val x: Float, val dy: Float, val w: Float, val v: Float, val a: Float, val ph: Float)
private class Cloud(val x: Float, val y: Float, val w: Float, val h: Float, val v: Float)
private class CloudSprite(val bitmap: Bitmap, val w: Float, val h: Float, val pad: Float)
private class Pad(val x: Float, val dy: Float, val r: Float, val flower: Boolean)
private class Puff(val x: Float, val y: Float, val r: Float, val lit: Float, val color: Int)
private class Spark(val x: Float, val y: Float) { var age = 0f }
private class Fish(val x0: Float, val dir: Float, val start: Long)

/** Optional artist layers for the pond (see [PondLayers]), as Android bitmaps. */
internal class ArtLayers(val sky: Bitmap?, val far: Bitmap?, val water: Bitmap?, val front: Bitmap?)

internal class PondPainter(theme: PondTheme, private val time: SceneTime, private val decor: Set<String>, private val reduced: Boolean) {
    private val se = seasonOf(theme)
    private val ti = lightingOf(time)
    private fun tint(c: Int): Int = ti.tint?.let { mixColor(c, it, ti.tintA) } ?: c
    private val horizon = ti.sky.last().second
    private val lightX = if (ti.sunX < 240f) -1f else 1f
    private val amp = if (reduced) 0.25f else 1f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rnd = Random(7)

    private val pond = svgPath(POND)
    private val ice = svgPath(ICE)
    private val far: FloatArray
    private val mid: FloatArray
    private val blades = mutableListOf<Blade>()
    private val flowers = mutableListOf<Flower>()
    private val reeds = mutableListOf<Reed>()
    private val ripples = mutableListOf<Ripple>()
    private val clouds = listOf(Cloud(30f, 180f, 130f, 36f, 2.6f), Cloud(250f, 148f, 96f, 26f, 1.8f), Cloud(380f, 214f, 150f, 40f, 3.2f))
    private val mists = listOf(floatArrayOf(40f, 320f, 170f, 2f), floatArrayOf(330f, 332f, 200f, 1.4f), floatArrayOf(560f, 310f, 150f, 2.6f))
    private val pads = mutableListOf(Pad(120f, 14f, 13f, true), Pad(352f, 18f, 10f, false), Pad(248f, 27f, 8f, true), Pad(182f, 34f, 7f, false))
    private val particles = mutableListOf<Particle>()
    private val sparks = mutableListOf<Spark>()
    private var fish: Fish? = null
    private var nextFish = 0L
    private var nextSpark = 0L
    private var lastMs = -1L

    // Size-dependent state.
    private var w = 0
    private var h = 0
    private var q = 1f
    private lateinit var layout: SceneLayout
    private var sky: Bitmap? = null
    private var land: Bitmap? = null
    private var front: Bitmap? = null
    private var upper: Bitmap? = null
    private var sprites: List<CloudSprite> = emptyList()
    private val pondOnScreen = Path()
    private val src = Rect()
    private val dst = RectF()
    private val grassLines = Array(se.grass.size * 3) { FloatArray(0) }
    private val grassCount = IntArray(se.grass.size * 3)
    private val scratch = Path()
    private val reedLine = FloatArray(12)
    private val padShapes = HashMap<Float, Path>()
    private val rayPaths = mutableListOf<Path>()
    private val bloom: Shader
    private val vignette: Shader

    init {
        val r = SeededRandom(29)
        far = ridge(r, 314f, 120f, 0.55f)
        mid = ridge(r, 316f, 54f, 0.6f)
        val g = SeededRandom(53)
        val nb = if (reduced) 140 else if (se.snow) 90 else 300
        repeat(nb) {
            val y = 392f + g.next().pow(0.85f) * 92f
            val near = (y - 392f) / 92f
            blades += Blade(g.next() * 490f - 5f, y, (7f + g.next() * 11f) * (0.55f + near * 0.9f), (g.next() * se.grass.size).toInt().coerceAtMost(se.grass.size - 1),
                if (near < 0.33f) 0 else if (near < 0.66f) 1 else 2, (g.next() - 0.5f) * 4f, g.next() * TAU)
        }
        if (se.flowers.isNotEmpty()) repeat(if (reduced) 14 else 34) {
            flowers += Flower(g.next() * 480f, 398f + g.next() * 76f, 6f + g.next() * 9f, g.pick(se.flowers), 1.3f + g.next() * 1.3f, g.next() * TAU)
        }
        for ((cx, base) in listOf(58f to 382f, 424f to 378f)) repeat(9) {
            reeds += Reed(cx + (g.next() - 0.5f) * 34f, base + g.next() * 6f, 46f + g.next() * 40f, (g.next() - 0.5f) * 0.35f, g.next() < 0.45f)
        }
        repeat(16) { ripples += Ripple(g.next() * 520f, 2f + g.next().pow(1.3f) * 90f, 6f + g.next() * 22f, 3f + g.next() * 6f, 0.15f + g.next() * 0.3f, g.next() * TAU) }
        if ("lotus" in decor) { pads += Pad(300f, 12f, 11f, true); pads += Pad(412f, 22f, 9f, true) }

        val n = if (reduced) 0.35f else 1f
        fun add(kind: Int, count: Int) = repeat((count * n).roundToInt()) { particles += newParticle(kind, initial = true) }
        when (se.particle) {
            P_PETAL -> add(P_PETAL, 16)
            P_LEAF -> add(P_LEAF, 14)
            P_SNOW -> add(P_SNOW, 70)
            P_BUTTERFLY -> if (time == SceneTime.DAY || time == SceneTime.MORNING) add(P_BUTTERFLY, 2)
        }
        if (time == SceneTime.NIGHT) add(P_FIREFLY, if (se.snow) 4 else 14)
        if ("fireflies" in decor && (time == SceneTime.NIGHT || time == SceneTime.SUNSET)) add(P_FIREFLY, 10)

        bloom = RadialGradient(ti.sunX, ti.sunY, 250f, intArrayOf(withAlpha(ti.glow, ti.glowA * 0.45f), withAlpha(ti.glow, ti.glowA * 0.14f), withAlpha(ti.glow, 0f)), floatArrayOf(0f, 0.3f, 1f), Shader.TileMode.CLAMP)
        vignette = RadialGradient(240f, 300f, 430f, intArrayOf(0x00000000, 0x00000000, withAlpha(if (ti.moon) c(0xFF0A1028) else c(0xFF1A2236), 0.32f)), floatArrayOf(0f, 0.38f, 1f), Shader.TileMode.CLAMP)
        if (ti.rays) {
            val rr = SeededRandom(91)
            val a0 = if (ti.sunX < 200f) 0.04f else 0.14f
            val a1 = if (ti.sunX < 200f) 0.46f else 0.86f
            for (i in 0 until 10) {
                val a = PI.toFloat() * (a0 + (a1 - a0) * i / 9f) + (rr.next() - 0.5f) * 0.05f
                val wd = 0.016f + rr.next() * 0.02f
                rayPaths += Path().apply {
                    moveTo(ti.sunX, ti.sunY)
                    lineTo(ti.sunX + cos(a - wd) * 640f, ti.sunY + sin(a - wd) * 640f)
                    lineTo(ti.sunX + cos(a + wd) * 640f, ti.sunY + sin(a + wd) * 640f)
                    close()
                }
            }
        }
    }

    private fun newParticle(kind: Int, initial: Boolean): Particle = Particle(kind).apply {
        ph = rnd.nextFloat() * TAU
        when (kind) {
            P_BUTTERFLY -> { x = 80f + rnd.nextFloat() * 320f; y = 250f + rnd.nextFloat() * 130f; tx = 60f + rnd.nextFloat() * 360f; ty = 230f + rnd.nextFloat() * 170f; color = listOf(c(0xFFFF8FB1), c(0xFFFFD54A), c(0xFF8FD0FF)).random(rnd) }
            P_FIREFLY -> { x = 20f + rnd.nextFloat() * 440f; y = 250f + rnd.nextFloat() * 210f; vx = rnd.nextFloat() * 16f - 8f; vy = rnd.nextFloat() * 12f - 6f }
            else -> {
                x = rnd.nextFloat() * 520f - 20f
                y = if (initial) rnd.nextFloat() * 510f - 40f else -20f
                vy = if (kind == P_SNOW) 14f + rnd.nextFloat() * 16f else 18f + rnd.nextFloat() * 16f
                sway = 8f + rnd.nextFloat() * 14f
                rot = rnd.nextFloat() * TAU
                vr = rnd.nextFloat() * 3f - 1.5f
                size = if (kind == P_SNOW) 1.4f + rnd.nextFloat() * 2f else 4f + rnd.nextFloat() * 2.5f
                color = if (kind == P_LEAF) listOf(c(0xFFE9772E), c(0xFFF2B13C), c(0xFFC9482A)).random(rnd) else c(0xFFFFB3CD)
            }
        }
    }

    private fun ridge(r: SeededRandom, base: Float, height: Float, rough: Float): FloatArray {
        val n = 129
        val v = FloatArray(n)
        v[0] = r.next(); v[n - 1] = r.next()
        var step = n - 1
        var sc = 1f
        while (step > 1) {
            val half = step / 2
            var i = half
            while (i < n) { v[i] = (v[i - half] + v[i + half]) / 2f + (r.next() * 2f - 1f) * sc; i += step }
            sc *= rough; step = half
        }
        val lo = v.min()
        val hi = v.max()
        return FloatArray(n) { base - (v[it] - lo) / (hi - lo).coerceAtLeast(1e-3f) * height }
    }

    private fun ridgeAt(pts: FloatArray, x: Float): Float {
        val f = ((x + 2f) / 484f * (pts.size - 1)).coerceIn(0f, (pts.size - 1).toFloat())
        val i = f.toInt()
        val k = f - i
        val b = pts[min(i + 1, pts.size - 1)]
        return pts[i] + (b - pts[i]) * k
    }

    private fun ridgeX(i: Int, n: Int) = i / (n - 1f) * 484f - 2f

    // ---------------------------------------------------------------- painting the still parts

    private fun resize(width: Int, height: Int) {
        if (width == w && height == h) return
        w = width; h = height
        layout = SceneLayout(w.toFloat(), h.toFloat())
        // Still layers at up to 720 px wide: plenty for soft painted detail, and a third of the memory on big screens.
        q = min(1f, 720f / max(1, w))
        sky?.recycle(); land?.recycle(); front?.recycle(); upper?.recycle(); sprites.forEach { it.bitmap.recycle() }
        val m = Matrix().apply { setScale(layout.s, layout.s); postTranslate(layout.ox, layout.oy) }
        pondOnScreen.reset(); pond.transform(m, pondOnScreen)
        paintStill()
    }

    private fun newLayer(): Pair<Bitmap, Canvas> {
        val b = Bitmap.createBitmap(max(1, (w * q).roundToInt()), max(1, (h * q).roundToInt()), Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        cv.translate(layout.ox * q, layout.oy * q)
        cv.scale(layout.s * q, layout.s * q)
        return b to cv
    }

    private val noise: BitmapShader by lazy {
        val tile = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val r = Random(5)
        val px = IntArray(96 * 96) { val v = 96 + r.nextInt(160); (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        tile.setPixels(px, 0, 96, 0, 0, 96, 96)
        BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    private fun texture(cv: Canvas, alpha: Float) {
        val p = Paint().apply { shader = noise; this.alpha = (alpha * 255).roundToInt(); xfermode = PorterDuffXfermode(PorterDuff.Mode.OVERLAY) }
        cv.drawRect(-20f, -20f, 520f, 520f, p)
    }

    private fun linear(y0: Float, y1: Float, vararg stops: Pair<Float, Int>): Shader =
        LinearGradient(0f, y0, 0f, y1, stops.map { it.second }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)

    private fun radial(x: Float, y: Float, r: Float, vararg stops: Pair<Float, Int>): Shader =
        RadialGradient(x, y, max(0.01f, r), stops.map { it.second }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)

    private fun paintStill() {
        val r = SeededRandom(71)
        // Sky, stars, sun or moon, and the rainbow decoration.
        val (skyB, k) = newLayer()
        fill.shader = linear(0f, 330f, *ti.sky.toTypedArray()); k.drawRect(-10f, -10f, 500f, 500f, fill); fill.shader = null
        if (ti.stars) repeat(170) {
            fill.color = withAlpha(c(0xFFFFFFFF), 0.2f + r.next() * 0.8f)
            k.drawCircle(r.next() * 480f, r.next() * 275f, 0.3f + r.next() * 0.9f, fill)
        }
        val sx = ti.sunX
        val sy = ti.sunY
        if (ti.moon) {
            fill.shader = radial(sx, sy, 64f, 0f to withAlpha(c(0xFFC9D6FF), 0.35f), 1f to withAlpha(c(0xFFC9D6FF), 0f)); k.drawCircle(sx, sy, 64f, fill)
            fill.shader = radial(sx - 3f, sy - 3f, ti.sunR, 0f to c(0xFFFFFDF0), 1f to c(0xFFD6D2BA)); k.drawCircle(sx, sy, ti.sunR, fill); fill.shader = null
            fill.color = withAlpha(c(0xFFA9A58E), 0.35f)
            for ((dx, dy, rr) in listOf(Triple(-4f, -3f, 3f), Triple(4f, 4f, 2.2f), Triple(2f, -6f, 1.4f), Triple(-5f, 5f, 1.6f))) k.drawCircle(sx + dx, sy + dy, rr, fill)
        } else {
            fill.shader = radial(sx, sy, ti.sunR * 1.7f, 0f to c(0xFFFFFFFF), 0.5f to ti.sunCol, 1f to withAlpha(ti.sunCol, 0f)); k.drawCircle(sx, sy, ti.sunR * 1.7f, fill); fill.shader = null
        }
        if ("rainbow" in decor) {
            val bands = listOf(c(0xFFFF8A80), c(0xFFFFCC80), c(0xFFFFF59D), c(0xFFA5D6A7), c(0xFF90CAF9), c(0xFFCE93D8))
            line.strokeWidth = 8f
            bands.forEachIndexed { i, col -> line.color = withAlpha(col, 0.42f); val rr = 150f - i * 8f; k.drawArc(130f - rr, 330f - rr, 130f + rr, 330f + rr, 180f, 180f, false, line) }
        }
        sky = skyB

        // Clouds: soft puffs, lit on top and shaded underneath.
        sprites = clouds.mapIndexed { ci, cl ->
            val pad = 18f
            val cw = cl.w + pad * 2
            val ch = cl.h + pad * 2
            val sc = layout.s * q
            val b = Bitmap.createBitmap(max(1, ceil(cw * sc).toInt()), max(1, ceil(ch * sc).toInt()), Bitmap.Config.ARGB_8888)
            val cv = Canvas(b).apply { scale(sc, sc) }
            val rc = SeededRandom(100 + ci)
            val bottom = pad + cl.h
            val puffs = (0 until 32).map {
                val u = rc.next() * 2f - 1f
                val px = pad + cl.w / 2f + u * cl.w * 0.45f
                val top = bottom - cl.h * (0.35f + (1f - abs(u)) * 0.6f)
                Triple(px, top + rc.next() * (bottom - top) * 0.7f, cl.h * (0.22f + rc.next() * 0.22f) * (1.1f - abs(u) * 0.5f))
            }.sortedByDescending { it.second }
            for ((px, py, pr) in puffs) {
                val col = mixColor(ti.cloudShade, ti.cloudLit, ((bottom - py) / cl.h).coerceIn(0f, 1f))
                fill.shader = radial(px, py, pr, 0f to withAlpha(col, 0.95f), 0.7f to withAlpha(col, 0.8f), 1f to withAlpha(col, 0f))
                cv.drawCircle(px, py, pr, fill)
            }
            fill.shader = null
            CloudSprite(b, cw, ch, pad)
        }

        // Land: mountains, a forested ridge, the meadow, trees, the pond's bed and stones.
        val (landB, l) = newLayer()
        mountains(l, far, 342f, tint(se.mount), 0.36f, se.snowDepth, r)
        forest(l, mid, 342f, se.forest.map(::tint), 0.18f, r)
        val meadow = svgPath("M-2 322 Q120 304 240 311 Q360 302 482 316 L482 404 L-2 404 Z")
        fill.shader = linear(302f, 404f, 0f to tint(mixColor(se.meadow[0], horizon, 0.18f)), 1f to tint(se.meadow[1])); l.drawPath(meadow, fill); fill.shader = null
        l.save(); l.clipPath(meadow); texture(l, 0.12f); l.restore()
        val trees = buildList {
            repeat(30) { add(floatArrayOf(r.next() * 500f - 10f, 315f + r.next() * 8f, 6f + r.next() * 9f, 0f)) }
            repeat(24) { add(floatArrayOf(r.next() * 500f - 10f, 319f + r.next() * 6f, 3.5f + r.next() * 4.5f, 1f)) }
        }.sortedBy { it[1] }
        for (t in trees) tree(l, r, t[0], t[1], t[2], t[3] > 0f)
        tree(l, r, 14f, 350f, 46f, false)
        tree(l, r, 472f, 342f, 52f, false)
        // The pond's bed: wet sand at the edges, darker toward the middle (it shows when the pond is low).
        fill.shader = linear(310f, 406f, 0f to tint(mixColor(se.mud, c(0xFFC9B48A), 0.45f)), 1f to tint(mixColor(se.mud, c(0xFF000000), 0.2f))); l.drawPath(pond, fill); fill.shader = null
        line.color = withAlpha(tint(if (se.snow) c(0xFFFFFFFF) else c(0xFFCDB98E)), 0.55f); line.strokeWidth = 5f; l.drawPath(pond, line)
        var a = PI.toFloat() * 0.98f
        while (a <= PI.toFloat() * 2.02f) {
            stone(l, 240f + 214f * cos(a) + (r.next() - 0.5f) * 6f, 357f + 48f * sin(a) + (r.next() - 0.5f) * 3f, 3f + r.next() * 5f, r)
            a += 0.045f
        }
        bakeLight(k, atop = false)
        bakeLight(l, atop = true)
        land = landB
        upper = skyB.copy(Bitmap.Config.ARGB_8888, true).also { Canvas(it).drawBitmap(landB, 0f, 0f, null) }

        // The near bank the buddy stands on.
        val (frontB, f) = newLayer()
        val bank = Path().apply {
            moveTo(-2f, 486f); lineTo(-2f, 398f)
            var x = 0f
            while (x <= 484f) { lineTo(x, 394f + sin(x * 0.045f) * 3.2f + sin(x * 0.17f) * 1.2f); x += 8f }
            lineTo(484f, 486f); close()
        }
        fill.shader = linear(392f, 480f, 0f to tint(se.ground[0]), 1f to tint(se.ground[1])); f.drawPath(bank, fill); fill.shader = null
        f.save(); f.clipPath(bank)
        texture(f, if (se.snow) 0.05f else 0.16f)
        if (se.snow) repeat(10) { fill.color = withAlpha(tint(c(0xFFB5C9E2)), 0.45f); val x = r.next() * 480f; val y = 410f + r.next() * 66f; val rx = 30f + r.next() * 40f; val ry = 4f + r.next() * 5f; f.drawOval(x - rx, y - ry, x + rx, y + ry, fill) }
        se.groundBits?.let { bits ->
            repeat(80) {
                fill.color = tint(r.pick(bits))
                val x = r.next() * 480f; val y = 400f + r.next() * 78f; val rx = 1.6f + r.next() * 1.8f; val ry = 1f + r.next()
                f.save(); f.rotate(r.next() * 360f, x, y); f.drawOval(x - rx, y - ry, x + rx, y + ry, fill); f.restore()
            }
        }
        f.restore()
        for ((px, py, rr) in listOf(Triple(34f, 402f, 9f), Triple(92f, 406f, 6f), Triple(400f, 404f, 7f), Triple(452f, 400f, 10f))) stone(f, px, py, rr, r)
        bakeLight(f, atop = true)
        front = frontB
    }

    /** Sun glow, light rays and a soft vignette, painted into a still layer (only where it has paint, for [atop]). */
    private fun bakeLight(cv: Canvas, atop: Boolean) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (atop) p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
        p.shader = bloom; cv.drawRect(-20f, -500f, 500f, 500f, p); p.shader = null
        for (ray in rayPaths) { p.color = withAlpha(ti.glow, 0.07f); cv.drawPath(ray, p) }
        p.shader = vignette; cv.drawRect(-500f, -500f, 980f, 500f, p)
    }

    private fun mountains(cv: Canvas, pts: FloatArray, base: Float, col: Int, haze: Float, snowDepth: Float, r: SeededRandom) {
        val path = Path().apply { moveTo(-2f, base); pts.forEachIndexed { i, y -> lineTo(ridgeX(i, pts.size), y) }; lineTo(482f, base); close() }
        val top = pts.min()
        fill.shader = linear(top, base, 0f to mixColor(col, horizon, haze), 1f to mixColor(col, horizon, min(1f, haze + 0.3f))); cv.drawPath(path, fill); fill.shader = null
        cv.save(); cv.clipPath(path)
        if (snowDepth > 0f) {
            val snowY = top + (base - top) * snowDepth
            val sp = Path().apply {
                moveTo(-2f, top - 20f); lineTo(482f, top - 20f)
                var x = 482f
                while (x >= -2f) { lineTo(x, snowY + sin(x * 0.09f) * 6f + (r.next() - 0.5f) * 10f); x -= 6f }
                close()
            }
            fill.shader = linear(top, snowY + 10f, 0f to tint(c(0xFFFFFFFF)), 1f to mixColor(tint(c(0xFFDCE6F2)), horizon, haze * 0.6f)); cv.drawPath(sp, fill); fill.shader = null
        }
        // The same shape, shifted away from the sun and darker, leaves a lit rim on the sunny slopes.
        cv.save(); cv.translate(-5f * lightX, 9f)
        fill.color = withAlpha(mixColor(col, c(0xFF0A1226), 0.5f), 0.26f); cv.drawPath(path, fill)
        cv.restore()
        fill.shader = linear(base - (base - top) * 0.55f, base, 0f to withAlpha(horizon, 0f), 1f to withAlpha(horizon, 0.85f)); cv.drawRect(-10f, top - 10f, 490f, base + 10f, fill); fill.shader = null
        texture(cv, 0.07f)
        cv.restore()
    }

    private fun forest(cv: Canvas, pts: FloatArray, base: Float, cols: List<Int>, haze: Float, r: SeededRandom) {
        val path = Path().apply { moveTo(-2f, base); pts.forEachIndexed { i, y -> lineTo(ridgeX(i, pts.size), y + 4f) }; lineTo(482f, base); close() }
        fill.color = mixColor(mixColor(cols[0], c(0xFF06120A), 0.3f), horizon, haze); cv.drawPath(path, fill)
        val tri = Path()
        for (row in 0 until 4) {
            var i = -4f
            while (i < 486f) {
                val y = ridgeAt(pts, i) + row * 6f + r.next() * 3f
                val th = (8f + r.next() * 9f) * (1f + row * 0.1f)
                val tw = th * (0.34f + r.next() * 0.12f)
                val col = mixColor(r.pick(cols), horizon, max(0f, haze - row * 0.04f))
                fill.color = col
                tri.reset(); tri.moveTo(i, y - th); tri.lineTo(i - tw / 2f, y); tri.lineTo(i + tw / 2f, y); tri.close(); cv.drawPath(tri, fill)
                fill.color = withAlpha(mixColor(col, c(0xFFFFF3C8), 0.35f), 0.5f)
                tri.reset(); tri.moveTo(i, y - th); tri.lineTo(i, y); tri.lineTo(i + lightX * tw / 2f, y); tri.close(); cv.drawPath(tri, fill)
                if (se.snow) { fill.color = withAlpha(c(0xFFFFFFFF), 0.85f); tri.reset(); tri.moveTo(i, y - th); tri.lineTo(i - tw * 0.24f, y - th * 0.6f); tri.lineTo(i + tw * 0.24f, y - th * 0.6f); tri.close(); cv.drawPath(tri, fill) }
                i += 2.4f + r.next() * 1.6f
            }
        }
        val top = pts.min()
        fill.shader = linear(top + 10f, base, 0f to withAlpha(horizon, 0f), 1f to withAlpha(horizon, 0.55f)); cv.drawRect(-10f, top - 20f, 490f, base + 10f, fill); fill.shader = null
    }

    private fun tree(cv: Canvas, r: SeededRandom, cx: Float, base: Float, rad: Float, bush: Boolean) {
        if (se.snow) { pine(cv, cx, base, rad * if (bush) 1.7f else 2.7f); return }
        if (!bush) {
            val tw = rad * 0.16f
            fill.color = tint(c(0xFF4A3424))
            cv.drawPath(Path().apply {
                moveTo(cx - tw, base); quadTo(cx - tw * 0.4f, base - rad, cx - tw * 0.3f, base - rad * 1.3f)
                lineTo(cx + tw * 0.3f, base - rad * 1.3f); quadTo(cx + tw * 0.4f, base - rad, cx + tw, base); close()
            }, fill)
        }
        val cy = if (bush) base - rad * 0.6f else base - rad * 1.45f
        val n = ((if (bush) 10 else 22) + rad * 1.4f).roundToInt()
        val puffs = (0 until n).map {
            val ang = r.next() * TAU
            val dd = sqrt(r.next()) * rad
            val px = cx + cos(ang) * dd * 1.08f
            val py = cy + sin(ang) * dd * if (bush) 0.7f else 0.88f
            val lit = (0.5f + ((px - cx) * lightX * 0.8f - (py - cy) * 0.9f) / (rad * 1.7f)).coerceIn(0f, 1f)
            Puff(px, py, rad * (0.2f + r.next() * 0.22f), lit, r.pick(se.trees))
        }.sortedBy { it.lit }
        fill.color = tint(mixColor(se.trees[0], c(0xFF0B1A0E), 0.55f))
        cv.drawOval(cx - rad * 0.95f, cy + rad * 0.1f - rad * if (bush) 0.6f else 0.8f, cx + rad * 0.95f, cy + rad * 0.1f + rad * if (bush) 0.6f else 0.8f, fill)
        for (p in puffs) {
            fill.color = tint(mixColor(mixColor(p.color, c(0xFF0B1A0E), 0.45f * (1f - p.lit)), c(0xFFFFF4C8), 0.28f * p.lit * p.lit))
            cv.drawCircle(p.x, p.y, p.r, fill)
        }
    }

    private fun pine(cv: Canvas, cx: Float, base: Float, ht: Float) {
        val wd = ht * 0.42f
        fill.color = tint(c(0xFF3A2A1E)); cv.drawRect(cx - ht * 0.03f, base - ht * 0.12f, cx + ht * 0.03f, base, fill)
        val p = Path()
        for (i in 0 until 5) {
            val ty = base - ht * 0.1f - i * ht * 0.18f
            val tw = wd * (1f - i * 0.17f)
            val th = ht * 0.3f
            fill.color = tint(mixColor(se.trees[i % se.trees.size], c(0xFF000000), 0.1f))
            p.reset(); p.moveTo(cx, ty - th); p.lineTo(cx - tw / 2f, ty); p.lineTo(cx + tw / 2f, ty); p.close(); cv.drawPath(p, fill)
            fill.color = withAlpha(tint(c(0xFFFFFFFF)), 0.92f)
            p.reset(); p.moveTo(cx, ty - th); p.lineTo(cx - tw * 0.36f, ty - th * 0.3f); p.quadTo(cx, ty - th * 0.45f, cx + tw * 0.36f, ty - th * 0.3f); p.close(); cv.drawPath(p, fill)
        }
    }

    private fun stone(cv: Canvas, px: Float, py: Float, rad: Float, r: SeededRandom) {
        val base = tint(r.pick(listOf(c(0xFF7C7F86), c(0xFF8E877C), c(0xFF6E737A), c(0xFF9A958B))))
        fill.shader = radial(px - rad * 0.4f, py - rad * 0.4f, rad * 1.3f, 0f to mixColor(base, c(0xFFFFFFFF), 0.35f), 1f to mixColor(base, c(0xFF000000), 0.35f))
        cv.drawOval(px - rad, py - rad * 0.62f, px + rad, py + rad * 0.62f, fill); fill.shader = null
        if (se.snow) { fill.color = withAlpha(c(0xFFFFFFFF), 0.9f); cv.drawOval(px - rad * 0.8f, py - rad * 0.65f, px + rad * 0.8f, py - rad * 0.05f, fill) }
    }

    // ---------------------------------------------------------------- every frame

    fun draw(canvas: Canvas, width: Int, height: Int, nowMs: Long, level: Float, art: ArtLayers?) {
        if (width <= 0 || height <= 0) return
        resize(width, height)
        val dt = if (lastMs < 0) 0f else ((nowMs - lastMs) / 1000f).coerceIn(0f, 0.05f)
        lastMs = nowMs
        val t = nowMs / 1000f
        val lo = layout
        val full = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val surface = 402f + (318f - 402f) * level.coerceIn(0f, 1f)

        // Sky and clouds.
        if (art?.sky != null) drawCover(canvas, art.sky) else {
            canvas.drawBitmap(sky!!, null, full, bmp)
            canvas.save(); canvas.translate(lo.ox, lo.oy); canvas.scale(lo.s, lo.s)
            if (ti.stars) repeat(18) { i ->
                fill.color = withAlpha(c(0xFFFFFFFF), 0.4f + 0.6f * abs(sin(t * (0.7f + i * 0.13f) + i)))
                canvas.drawCircle((i * 97 % 480).toFloat(), 20f + (i * 53 % 220), 1.1f, fill)
            }
            bmp.alpha = if (ti.moon) 178 else 242
            clouds.forEachIndexed { i, cl ->
                val sp = sprites[i]
                val x = ((cl.x + t * cl.v * amp) % 720f) - 140f
                dst.set(x - sp.pad, cl.y - cl.h - sp.pad, x - sp.pad + sp.w, cl.y - cl.h - sp.pad + sp.h)
                canvas.drawBitmap(sp.bitmap, null, dst, bmp)
            }
            bmp.alpha = 255
            canvas.restore()
        }
        if (art?.far != null) drawCover(canvas, art.far) else canvas.drawBitmap(land!!, null, full, bmp)

        // Water.
        if (art?.water != null) {
            val scale = w.toFloat() / art.water.width
            val ih = art.water.height * scale
            val top = lo.oy + surface * lo.s - ih / 2f
            dst.set(0f, top, w.toFloat(), top + ih)
            canvas.save(); canvas.clipPath(pondOnScreen); canvas.drawBitmap(art.water, null, dst, bmp); canvas.restore()
        } else drawWater(canvas, t, surface)
        canvas.save(); canvas.translate(lo.ox, lo.oy); canvas.scale(lo.s, lo.s)
        if (!se.ice) pads.forEachIndexed { i, pd ->
            val py = surface + pd.dy + sin(t * 1.2f + i) * 0.6f * amp
            if (py < 402f) pad(canvas, pd.x + sin(t * 0.4f + i) * 0.8f * amp, py, pd.r, pd.flower)
        }
        if ("rubber_duck" in decor && !se.ice) rubberDuck(canvas, 214f, surface + 3f + sin(t * 1.6f) * 0.8f * amp)
        fishAndSparkles(canvas, nowMs, dt, surface)
        reeds(canvas, t)
        canvas.restore()

        // Bank, grass and flowers.
        if (art?.front != null) {
            val scale = w.toFloat() / art.front.width
            val ih = art.front.height * scale
            dst.set(0f, h - ih, w.toFloat(), h.toFloat()); canvas.drawBitmap(art.front, null, dst, bmp)
        } else {
            canvas.drawBitmap(front!!, null, full, bmp)
            canvas.save(); canvas.translate(lo.ox, lo.oy); canvas.scale(lo.s, lo.s)
            grass(canvas, t)
            canvas.restore()
        }

        // Petals, leaves, snow, butterflies and fireflies; morning mist; light and a soft vignette.
        canvas.save(); canvas.translate(lo.ox, lo.oy); canvas.scale(lo.s, lo.s)
        ambient(canvas, t, dt, -lo.oy / lo.s)
        if (ti.mist > 0f) for (m in mists) {
            val mx = ((m[0] + t * m[3] * amp) % 760f) - 140f
            canvas.save(); canvas.translate(mx, m[1]); canvas.scale(1f, 0.2f)
            fill.shader = radial(0f, 0f, m[2], 0f to withAlpha(if (ti.moon) c(0xFF9FB0D8) else c(0xFFFFFFFF), ti.mist), 1f to 0x00FFFFFF)
            canvas.drawCircle(0f, 0f, m[2], fill); fill.shader = null
            canvas.restore()
        }
        if ("lanterns" in decor) lanterns(canvas)
        canvas.restore()
    }

    private fun drawCover(canvas: Canvas, image: Bitmap) {
        val scale = max(w.toFloat() / image.width, h.toFloat() / image.height)
        val sw = (w / scale).toInt().coerceAtMost(image.width)
        val sh = (h / scale).toInt().coerceAtMost(image.height)
        src.set((image.width - sw) / 2, (image.height - sh) / 2, (image.width + sw) / 2, (image.height + sh) / 2)
        dst.set(0f, 0f, w.toFloat(), h.toFloat())
        canvas.drawBitmap(image, src, dst, bmp)
    }

    /** A rippling mirror of the land above the water line, tinted darker toward the viewer. */
    private fun drawWater(canvas: Canvas, t: Float, surface: Float) {
        val lo = layout
        val up = upper!!
        canvas.save(); canvas.clipPath(pondOnScreen)
        val slice = 2f
        var y = surface
        while (y < 410f) {
            val dist = y - surface
            val srcY = surface - dist - slice
            val sTop = ((lo.oy + srcY * lo.s) * q).toInt()
            if (srcY < 0f || sTop < 0) break
            val wob = (sin(dist * 0.42f - t * 2.4f) * (0.25f + dist * 0.025f) + sin(dist * 0.11f + t * 1.1f) * 0.45f) * amp * lo.s
            src.set(0, sTop, up.width, min(up.height, ((lo.oy + (srcY + slice) * lo.s) * q).toInt() + 1))
            dst.set(wob, lo.oy + y * lo.s, w + wob, lo.oy + (y + slice) * lo.s + 1f)
            canvas.drawBitmap(up, src, dst, bmp)
            y += slice
        }
        canvas.translate(lo.ox, lo.oy); canvas.scale(lo.s, lo.s)
        fill.shader = linear(surface, 408f, 0f to withAlpha(tint(se.water), if (se.ice) 0.5f else 0.22f), 1f to withAlpha(tint(se.deep), 0.82f))
        canvas.drawRect(-10f, surface - 1f, 490f, surface + 120f, fill); fill.shader = null
        if (se.ice) {
            fill.color = withAlpha(tint(c(0xFFE4F0F8)), 0.45f); canvas.drawRect(-10f, surface, 490f, surface + 120f, fill)
            line.color = withAlpha(c(0xFFFFFFFF), 0.6f); line.strokeWidth = 0.8f; canvas.drawPath(ice, line)
        }
        fill.color = withAlpha(c(0xFFFFFFFF), 0.4f); canvas.drawRect(-10f, surface - 0.5f, 490f, surface + 0.6f, fill)
        if (!se.ice) for (rp in ripples) {
            val yy = surface + rp.dy
            if (yy > 406f) continue
            fill.color = withAlpha(c(0xFFFFFFFF), rp.a * (0.55f + 0.45f * sin(t * 2f + rp.ph)))
            val x = ((rp.x + t * rp.v * amp) % 520f) - 20f
            canvas.drawRect(x, yy, x + rp.w * (0.5f + (yy - surface) / 90f), yy + 0.7f + (yy - surface) / 80f, fill)
        }
        if (!se.ice && ti.sunX > 40f && ti.sunX < 440f) repeat(40) {
            val yy = surface + 1f + rnd.nextFloat().pow(1.5f) * (406f - surface)
            val x = ti.sunX + (rnd.nextFloat() + rnd.nextFloat() + rnd.nextFloat() - 1.5f) * (3f + (yy - surface) * 0.35f)
            fill.color = withAlpha(if (ti.moon) c(0xFFDDE6FF) else mixColor(ti.glow, c(0xFFFFFFFF), 0.5f), 0.15f + rnd.nextFloat() * 0.45f)
            canvas.drawRect(x, yy, x + 1f + rnd.nextFloat() * 3.5f, yy + 0.6f, fill)
        }
        canvas.restore()
    }

    private fun pad(canvas: Canvas, px: Float, py: Float, rad: Float, flower: Boolean) {
        val green = tint(se.pad)
        canvas.save(); canvas.translate(px, py); canvas.scale(1f, 0.4f)
        fill.color = withAlpha(c(0xFF03141C), 0.28f); canvas.drawCircle(1.5f, 3.5f, rad, fill)
        fill.shader = radial(-rad * 0.2f, -rad * 0.2f, rad, 0f to mixColor(green, c(0xFFE8F5C8), 0.25f), 1f to mixColor(green, c(0xFF0C2010), 0.3f))
        val shape = padShapes.getOrPut(rad) { Path().apply { moveTo(0f, 0f); arcTo(-rad, -rad, rad, rad, 10f, 340f, false); close() } }
        canvas.drawPath(shape, fill); fill.shader = null
        line.color = withAlpha(c(0xFFFFFFFF), 0.16f); line.strokeWidth = 0.7f
        for (kk in 1 until 9) { val an = 0.18f + kk / 9f * (TAU - 0.36f); canvas.drawLine(0f, 0f, cos(an) * rad * 0.92f, sin(an) * rad * 0.92f, line) }
        canvas.restore()
        if (flower) lotus(canvas, px - rad * 0.25f, py - 1.5f)
    }

    private fun lotus(canvas: Canvas, fx: Float, fy: Float) {
        for (kk in 0 until 7) {
            canvas.save(); canvas.translate(fx, fy); canvas.rotate((kk - 3) * 24f)
            fill.color = tint(mixColor(c(0xFFF37FA8), c(0xFFFFE4EE), 0.35f + abs(kk - 3) * 0.1f))
            canvas.drawOval(-1.9f, -7.4f, 1.9f, 0.2f, fill)
            canvas.restore()
        }
        fill.color = tint(c(0xFFFFD34D)); canvas.drawCircle(fx, fy - 1f, 1.4f, fill)
    }

    private fun rubberDuck(canvas: Canvas, x: Float, y: Float) {
        val yellow = tint(c(0xFFFFD84D))
        fill.color = withAlpha(c(0xFF03141C), 0.25f); canvas.drawOval(x - 9f, y - 1f, x + 9f, y + 3f, fill)
        fill.color = yellow; canvas.drawOval(x - 8f, y - 6f, x + 8f, y + 2f, fill)
        canvas.drawCircle(x + 4f, y - 9f, 4.6f, fill)
        fill.color = tint(c(0xFFFF9F2E)); canvas.drawOval(x + 7f, y - 9.6f, x + 11.5f, y - 7.2f, fill)
        fill.color = c(0xFF3B2A20); canvas.drawCircle(x + 5.4f, y - 10f, 0.8f, fill)
        fill.color = tint(c(0xFFF5C400)); canvas.drawOval(x - 5f, y - 5f, x + 2f, y - 1.6f, fill)
    }

    private fun lanterns(canvas: Canvas) {
        val glow = time == SceneTime.NIGHT || time == SceneTime.SUNSET
        line.color = c(0xFF6D5A4B); line.strokeWidth = 0.9f
        scratch.reset(); scratch.moveTo(-4f, 250f); scratch.quadTo(240f, 300f, 484f, 254f); canvas.drawPath(scratch, line)
        val cols = listOf(c(0xFFFF7A6B), c(0xFFFFB74D), c(0xFFFFE082))
        for (i in 1 until 9) {
            val tt = i / 9f
            val x = (1 - tt) * (1 - tt) * -4f + 2 * (1 - tt) * tt * 240f + tt * tt * 484f
            val y = (1 - tt) * (1 - tt) * 250f + 2 * (1 - tt) * tt * 300f + tt * tt * 254f
            val col = cols[i % cols.size]
            if (glow) { fill.shader = radial(x, y + 8f, 16f, 0f to withAlpha(col, 0.55f), 1f to withAlpha(col, 0f)); canvas.drawCircle(x, y + 8f, 16f, fill); fill.shader = null }
            fill.color = col; canvas.drawRoundRect(x - 5f, y + 1f, x + 5f, y + 15f, 5f, 5f, fill)
            fill.color = c(0xFF6D5A4B); canvas.drawRect(x - 2.5f, y, x + 2.5f, y + 1.6f, fill)
        }
    }

    private fun reeds(canvas: Canvas, t: Float) {
        for (rd in reeds) {
            val sway = (sin(t * 1.5f + rd.x * 0.06f) * 0.07f + sin(t * 2.6f + rd.x * 0.2f) * 0.025f) * amp
            val tipX = rd.x + (rd.lean + sway) * rd.h
            val tipY = rd.base - rd.h
            val cx = rd.x + rd.lean * rd.h * 0.35f
            val cy = rd.base - rd.h * 0.6f
            // A quadratic curve, approximated by three straight pieces.
            var px = rd.x
            var py = rd.base
            var n = 0
            for (s in 1..3) {
                val u = s / 3f
                val qx = (1 - u) * (1 - u) * rd.x + 2 * (1 - u) * u * cx + u * u * tipX
                val qy = (1 - u) * (1 - u) * rd.base + 2 * (1 - u) * u * cy + u * u * tipY
                reedLine[n++] = px; reedLine[n++] = py; reedLine[n++] = qx; reedLine[n++] = qy
                px = qx; py = qy
            }
            line.color = tint(if (se.snow) c(0xFF9C9278) else c(0xFF3F6A2C)); line.strokeWidth = 1.8f
            canvas.drawLines(reedLine, 0, n, line)
            line.color = withAlpha(tint(c(0xFFB9D98A)), 0.45f); line.strokeWidth = 0.6f
            canvas.save(); canvas.translate(0.5f, 0f); canvas.drawLines(reedLine, 0, n, line); canvas.restore()
            if (rd.cat) {
                val ang = atan2(tipY - cy, tipX - cx)
                canvas.save(); canvas.translate(tipX - cos(ang) * 6f, tipY - sin(ang) * 6f); canvas.rotate(Math.toDegrees(ang.toDouble()).toFloat() + 90f)
                fill.color = tint(c(0xFF5C3B22)); canvas.drawOval(-2.4f, -7f, 2.4f, 7f, fill)
                fill.color = withAlpha(tint(c(0xFF8A5E3A)), 0.8f); canvas.drawOval(-1.1f, -6f, 0.6f, 5f, fill)
                canvas.restore()
            }
        }
    }

    private fun grass(canvas: Canvas, t: Float) {
        if (grassLines[0].isEmpty()) {
            val sizes = IntArray(grassLines.size)
            for (b in blades) sizes[b.color * 3 + b.width] += 8
            for (i in grassLines.indices) grassLines[i] = FloatArray(sizes[i])
        }
        grassCount.fill(0)
        for (b in blades) {
            val wind = (sin(t * 1.6f + b.x * 0.035f) * 0.45f + sin(t * 2.9f + b.x * 0.12f + b.ph) * 0.18f) * amp
            val i = b.color * 3 + b.width
            val a = grassLines[i]
            var n = grassCount[i]
            // Two segments: base to the bend, bend to the tip.
            val mx = b.x + wind * b.h * 0.22f + b.lean * 0.3f
            val my = b.y - b.h * 0.55f
            a[n++] = b.x; a[n++] = b.y; a[n++] = mx; a[n++] = my
            a[n++] = mx; a[n++] = my; a[n++] = b.x + wind * b.h * 0.6f + b.lean; a[n++] = b.y - b.h
            grassCount[i] = n
        }
        for (ci in se.grass.indices) for (wc in 0 until 3) {
            val i = ci * 3 + wc
            if (grassCount[i] == 0) continue
            line.color = tint(se.grass[ci]); line.strokeWidth = GRASS_WIDTHS[wc]
            canvas.drawLines(grassLines[i], 0, grassCount[i], line)
        }
        for (fl in flowers) {
            val wind = sin(t * 1.6f + fl.x * 0.035f) * 0.45f * amp
            val tx = fl.x + wind * fl.h * 0.6f
            val ty = fl.y - fl.h
            line.color = tint(c(0xFF4E7F2E)); line.strokeWidth = 0.8f
            canvas.drawLine(fl.x, fl.y, tx, ty, line)
            fill.color = tint(fl.color)
            for (kk in 0 until 5) { val an = kk * TAU / 5f + fl.ph; canvas.drawCircle(tx + cos(an) * fl.r, ty + sin(an) * fl.r * 0.7f, fl.r * 0.75f, fill) }
            fill.color = tint(c(0xFFF6C445)); canvas.drawCircle(tx, ty, fl.r * 0.55f, fill)
        }
    }

    private fun fishAndSparkles(canvas: Canvas, now: Long, dt: Float, ly: Float) {
        if (se.ice || time == SceneTime.NIGHT || reduced) return
        if (now > nextSpark && ly < 380f) { nextSpark = now + 380; sparks += Spark(70f + rnd.nextFloat() * 340f, min(386f, ly + 8f + rnd.nextFloat() * 42f)) }
        sparks.removeAll { it.age += dt; it.age >= 0.9f }
        fill.color = c(0xFFFFFFFF)
        for (k in sparks) {
            val z = sin(k.age / 0.9f * PI.toFloat()) * 3.5f
            scratch.reset(); scratch.moveTo(k.x, k.y - z)
            scratch.quadTo(k.x, k.y, k.x + z, k.y); scratch.quadTo(k.x, k.y, k.x, k.y + z); scratch.quadTo(k.x, k.y, k.x - z, k.y); scratch.quadTo(k.x, k.y, k.x, k.y - z)
            canvas.drawPath(scratch, fill)
        }
        if (fish == null && now > nextFish && ly < 368f) {
            if (nextFish == 0L) { nextFish = now + 1500 + rnd.nextLong(2500); return }
            fish = Fish(110f + rnd.nextFloat() * 220f, if (rnd.nextBoolean()) 1f else -1f, now)
            nextFish = now + 6000 + rnd.nextLong(5000)
        }
        val f = fish ?: return
        val k = (now - f.start) / 1100f
        if (k >= 1f) { fish = null; return }
        val fx = f.x0 + f.dir * 46f * k
        val fy = ly + 4f - 46f * sin(PI.toFloat() * k)
        val ang = atan2(-46f * PI.toFloat() * cos(PI.toFloat() * k), f.dir * 46f)
        canvas.save(); canvas.translate(fx, fy); canvas.rotate(Math.toDegrees(ang.toDouble()).toFloat()); if (f.dir < 0) canvas.scale(1f, -1f)
        fill.shader = linear(-5f, 5f, 0f to c(0xFFFF7A2A), 1f to c(0xFFFFD8B0)); canvas.drawOval(-9f, -4.6f, 9f, 4.6f, fill); fill.shader = null
        fill.color = c(0xFFFF8A3D); scratch.reset(); scratch.moveTo(-7f, 0f); scratch.lineTo(-14f, -5f); scratch.lineTo(-12f, 0f); scratch.lineTo(-14f, 5f); scratch.close(); canvas.drawPath(scratch, fill)
        fill.color = c(0xFFFFFFFF); canvas.drawCircle(-1f, -1.5f, 2.2f, fill)
        fill.color = c(0xFF1E1A33); canvas.drawCircle(4.5f, -1.2f, 1.2f, fill)
        canvas.restore()
        line.strokeWidth = 1.2f
        for ((cx, k0) in listOf(f.x0 to 0f, (f.x0 + f.dir * 46f) to 0.78f)) {
            val kk = (k - k0) / 0.22f
            if (kk > 0f && kk < 1f) { line.color = withAlpha(c(0xFFFFFFFF), 0.8f * (1f - kk)); canvas.drawOval(cx - 4f - 14f * kk, ly + 2f - 1.2f - 3f * kk, cx + 4f + 14f * kk, ly + 2f + 1.2f + 3f * kk, line) }
        }
    }

    private fun ambient(canvas: Canvas, t: Float, dt: Float, top: Float) {
        for (p in particles) when (p.kind) {
            P_BUTTERFLY -> {
                p.x += (p.tx - p.x) * dt * 0.5f + sin(t * 3f + p.ph) * 22f * dt
                p.y += (p.ty - p.y) * dt * 0.5f + cos(t * 2.3f + p.ph) * 18f * dt
                if (hypot(p.tx - p.x, p.ty - p.y) < 12f) { p.tx = 60f + rnd.nextFloat() * 360f; p.ty = 220f + rnd.nextFloat() * 180f }
                val flap = abs(sin(t * 14f + p.ph))
                canvas.save(); canvas.translate(p.x, p.y)
                fill.color = p.color
                for (sd in listOf(-1f, 1f)) {
                    val cx = sd * (3f * flap + 1f); val rx = 3.6f * flap + 0.6f
                    canvas.drawOval(cx - rx, -4.7f, cx + rx, 1.7f, fill)
                    val cx2 = sd * (2.2f * flap + 0.8f); val rx2 = 2.4f * flap + 0.4f
                    canvas.drawOval(cx2 - rx2, -0.2f, cx2 + rx2, 3.8f, fill)
                }
                fill.color = c(0xFF2E2234); canvas.drawOval(-0.8f, -3.2f, 0.8f, 3.2f, fill)
                canvas.restore()
            }
            P_FIREFLY -> {
                p.x += (p.vx + sin(t + p.ph) * 6f) * dt; p.y += (p.vy + cos(t * 0.8f + p.ph) * 5f) * dt
                if (p.x < 0f || p.x > 480f) p.vx = -p.vx
                if (p.y < 250f || p.y > 470f) p.vy = -p.vy
                val a = 0.2f + 0.8f * max(0f, sin(t * 2f + p.ph))
                fill.color = withAlpha(c(0xFFFFF7A8), a * 0.3f); canvas.drawCircle(p.x, p.y, 6f, fill)
                fill.color = withAlpha(c(0xFFFFF7A8), a); canvas.drawCircle(p.x, p.y, 1.8f, fill)
            }
            else -> {
                p.y += p.vy * dt; p.x += sin(t * 1.3f + p.ph) * p.sway * dt; p.rot += p.vr * dt
                if (p.y > 490f) {
                    val fresh = newParticle(p.kind, initial = false)
                    p.x = fresh.x; p.y = top - rnd.nextFloat() * 30f; p.vy = fresh.vy; p.sway = fresh.sway; p.size = fresh.size; p.color = fresh.color
                }
                canvas.save(); canvas.translate(p.x, p.y); canvas.rotate(Math.toDegrees(p.rot.toDouble()).toFloat())
                when (p.kind) {
                    P_SNOW -> { fill.color = withAlpha(c(0xFFFFFFFF), 0.85f); canvas.drawCircle(0f, 0f, p.size * 0.8f, fill); fill.color = withAlpha(c(0xFFFFFFFF), 0.22f); canvas.drawCircle(0f, 0f, p.size * 1.6f, fill) }
                    P_LEAF -> {
                        fill.color = p.color
                        scratch.reset(); scratch.moveTo(-p.size * 1.2f, 0f); scratch.quadTo(0f, -p.size * 0.9f, p.size * 1.2f, 0f); scratch.quadTo(0f, p.size * 0.9f, -p.size * 1.2f, 0f)
                        canvas.drawPath(scratch, fill)
                        line.color = withAlpha(c(0xFF3C1E0A), 0.35f); line.strokeWidth = 0.6f; canvas.drawLine(-p.size, 0f, p.size, 0f, line)
                    }
                    else -> { fill.color = p.color; canvas.drawOval(-p.size, -p.size * 0.55f, p.size, p.size * 0.55f, fill); fill.color = withAlpha(c(0xFFFFE3EE), 0.7f); canvas.drawOval(-p.size * 0.6f, -p.size * 0.3f, p.size * 0.2f, p.size * 0.2f, fill) }
                }
                canvas.restore()
            }
        }
    }

    fun release() {
        sky?.recycle(); land?.recycle(); front?.recycle(); upper?.recycle(); sprites.forEach { it.bitmap.recycle() }
        sky = null; land = null; front = null; upper = null; sprites = emptyList(); w = 0; h = 0
    }
}
