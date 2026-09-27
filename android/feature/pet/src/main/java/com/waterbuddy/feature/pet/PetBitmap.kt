package com.waterbuddy.feature.pet

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.core.model.Mood

/**
 * A buddy as a plain bitmap, for places Compose can't draw into (notification avatars).
 * Replaced by the artist's 192 px avatar PNGs once they exist.
 */
fun petBitmap(mood: Mood, sizePx: Int, buddy: Buddy = Buddy.OLLI): Bitmap {
    val image = ImageBitmap(sizePx, sizePx)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(sizePx.toFloat(), sizePx.toFloat())) {
        drawCircle(Color(0xFFDDF1FB))
        drawBuddy(buddy, mood, blink = 1f)
    }
    return image.asAndroidBitmap()
}
