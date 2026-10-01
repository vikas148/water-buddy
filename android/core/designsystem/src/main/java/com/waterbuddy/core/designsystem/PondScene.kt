package com.waterbuddy.core.designsystem

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import java.time.LocalTime
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** The pond's light. [now] follows the phone's clock. */
enum class SceneTime {
    MORNING, DAY, SUNSET, NIGHT;

    companion object {
        fun at(hour: Int): SceneTime = when (hour) {
            in 5..9 -> MORNING
            in 10..16 -> DAY
            in 17..19 -> SUNSET
            else -> NIGHT
        }

        fun now(): SceneTime = at(LocalTime.now().hour)
    }
}

/** The light picked in More → Pond light, or null to follow the clock. The app provides it. */
val LocalSceneLight = staticCompositionLocalOf<SceneTime?> { null }

/** The pond's light: the one picked in More, otherwise the time of day (checked once a minute). */
@Composable
fun rememberSceneTime(): SceneTime {
    val time by produceState(SceneTime.now()) {
        while (true) {
            delay(60_000)
            value = SceneTime.now()
        }
    }
    return LocalSceneLight.current ?: time
}

/**
 * The pond everyone lives in: mountains, forest, trees and a pond that mirrors them, grass in
 * the wind, and the season's petals, leaves or snow (see [PondTheme]). [level] is how full the
 * pond is, 0 to 1; changes animate. The near bank, where buddies stand, starts at [pondBankTop].
 *
 * Published artist layers ([LocalPondLayers]) replace the painted ones they cover.
 * [animate] = false draws one still frame (thumbnails, previews).
 */
@Composable
fun PondScene(
    modifier: Modifier = Modifier,
    level: Float = 0.8f,
    time: SceneTime = rememberSceneTime(),
    animate: Boolean = true,
    decor: Set<String> = LocalPondDecor.current,
    theme: PondTheme = LocalPondTheme.current,
) {
    val context = LocalContext.current
    val reduced = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val painter = remember(theme, time, decor, reduced) { PondPainter(theme, time, decor, reduced) }
    DisposableEffect(painter) { onDispose { painter.release() } }
    val shown by animateFloatAsState(level.coerceIn(0f, 1f), tween(1400, easing = FastOutSlowInEasing), label = "pond level")
    val clock = remember { mutableLongStateOf(0L) }
    if (animate && !reduced) {
        LaunchedEffect(painter) {
            // About 30 frames a second is plenty for drifting clouds and grass, at half the battery cost.
            while (true) withFrameMillis { ms -> if (ms - clock.longValue >= 32) clock.longValue = ms }
        }
    }
    val layers = LocalPondLayers.current
    val art = remember(layers) {
        layers?.let { ArtLayers(it.sky?.asAndroidBitmap(), it.far?.asAndroidBitmap(), it.water?.asAndroidBitmap(), it.front?.asAndroidBitmap()) }
    }
    Canvas(modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
        val now = clock.longValue
        drawIntoCanvas { canvas -> painter.draw(canvas.nativeCanvas, size.width.roundToInt(), size.height.roundToInt(), now, shown, art) }
    }
}

/** A still pond in [theme], for pickers. Ignores published pond art. */
@Composable
fun PondThemeSwatch(theme: PondTheme, modifier: Modifier = Modifier, time: SceneTime = SceneTime.DAY) {
    CompositionLocalProvider(LocalPondLayers provides null) {
        PondScene(modifier, level = 0.85f, time = time, animate = false, decor = emptySet(), theme = theme)
    }
}

/**
 * Pond art published from the admin panel (docs/design/artist-brief.md, section 4).
 * Any layer may be missing; missing layers are painted in code.
 */
class PondLayers(val sky: ImageBitmap?, val far: ImageBitmap?, val water: ImageBitmap?, val front: ImageBitmap?)

val LocalPondLayers = staticCompositionLocalOf<PondLayers?> { null }
