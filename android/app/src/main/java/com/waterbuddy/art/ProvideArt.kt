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
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.feature.pet.LocalBuddy
import com.waterbuddy.feature.pet.LocalBuddyRive
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Makes art published from the admin panel, and the active buddy, available to every screen below it. */
@Composable
fun ProvideArt(art: LocalArt, buddy: Buddy, decor: Set<String>, content: @Composable () -> Unit) {
    val screenWidth = LocalContext.current.resources.displayMetrics.widthPixels
    val pond by produceState<PondLayers?>(initialValue = null, art) {
        value = withContext(Dispatchers.IO) { loadPond(art, screenWidth) }
    }
    CompositionLocalProvider(
        LocalBuddyRive provides { slug -> art.file(ArtSlots.buddyRive(slug)) },
        LocalBuddy provides buddy,
        LocalPondDecor provides decor,
        LocalPondLayers provides pond,
        content = content,
    )
}

private fun loadPond(art: LocalArt, targetWidth: Int): PondLayers? {
    val (sky, far, water, front) = listOf(ArtSlots.POND_SKY, ArtSlots.POND_FAR, ArtSlots.POND_WATER, ArtSlots.POND_FRONT)
        .map { slot -> art.file(slot)?.let { decode(it, targetWidth) } }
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
