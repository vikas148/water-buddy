package com.waterbuddy.art

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.waterbuddy.core.data.art.ArtSlots
import com.waterbuddy.core.data.art.LocalArt
import com.waterbuddy.core.designsystem.LocalPondDecor
import com.waterbuddy.core.designsystem.LocalPondLayers
import com.waterbuddy.core.designsystem.PondLayers
import com.waterbuddy.core.designsystem.PondTheme
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.feature.pet.LocalBuddy
import com.waterbuddy.feature.pet.LocalBuddyRive
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Makes art published from the admin panel, and the active buddy, available to every screen below it. */
@Composable
fun ProvideArt(art: LocalArt, buddy: Buddy, decor: Set<String>, theme: PondTheme, content: @Composable () -> Unit) {
    val screenWidth = LocalContext.current.resources.displayMetrics.widthPixels
    val pond by produceState<PondLayers?>(initialValue = null, art, theme) {
        value = withContext(Dispatchers.IO) { loadPond(art, theme, screenWidth) }
    }
    CompositionLocalProvider(
        LocalBuddyRive provides { slug -> art.file(ArtSlots.buddyRive(slug)) },
        LocalBuddy provides buddy,
        LocalPondDecor provides decor,
        LocalPondLayers provides pond,
        content = content,
    )
}

/**
 * The theme's own layers (a seasonal pond never borrows the default pond's art: spring hills under
 * snow would look wrong). Layers the artist hasn't delivered yet are drawn in code.
 */
private fun loadPond(art: LocalArt, theme: PondTheme, targetWidth: Int): PondLayers? {
    val name = if (theme == PondTheme.DEFAULT) "default" else theme.name.lowercase()
    val (sky, far, water, front) = ArtSlots.POND_LAYERS
        .map { layer -> art.file(ArtSlots.pond(name, layer))?.let { decode(it, targetWidth) } }
    return if (listOf(sky, far, water, front).all { it == null }) null else PondLayers(sky, far, water, front)
}

/** Decodes at roughly screen width: full-size 1080x2340 layers would waste memory on smaller phones. */
private fun decode(file: File, targetWidth: Int): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= targetWidth) sample *= 2
    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()
