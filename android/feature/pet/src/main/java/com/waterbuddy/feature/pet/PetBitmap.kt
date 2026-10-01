package com.waterbuddy.feature.pet

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.core.model.Mood

/**
 * A buddy as a plain bitmap, for places Compose can't draw into (notification avatars):
 * head and shoulders on a light blue circle. Replaced by the artist's avatar PNGs once they exist.
 */
fun petBitmap(mood: Mood, sizePx: Int, buddy: Buddy = Buddy.OLLI): Bitmap {
    val image = ImageBitmap(sizePx, sizePx)
    val species = speciesFor(buddy)
    val pose = Motion().update(0L, mood.toEmotion(), species, still = true)
    val px = sizePx.toFloat()
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(px, px)) {
        drawCircle(Color(0xFFDDF1FB))
        // Zoomed in on the face: the top two thirds of the 200 x 200 drawing.
        val k = px / 150f
        withTransform({ scale(k, k, Offset.Zero); translate(-25f, -10f) }) { drawBuddy(species, pose) }
    }
    return image.asAndroidBitmap()
}
