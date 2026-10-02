package com.waterbuddy

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.waterbuddy.core.designsystem.PondScene
import com.waterbuddy.core.designsystem.pondBankTop
import com.waterbuddy.core.designsystem.rememberSceneTime
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.core.model.Mood
import com.waterbuddy.feature.pet.Move
import com.waterbuddy.feature.pet.PetState
import com.waterbuddy.feature.pet.PetView
import com.waterbuddy.feature.pet.durationMs
import kotlinx.coroutines.delay

/**
 * Right after the start-up splash: Koi celebrates in the pond, then blows a kiss, then the app
 * fades in. Quiet (no sounds at every start); a tap skips it. [start] is false while the splash
 * is still showing, so it doesn't play unseen underneath.
 */
@Composable
fun StartupIntro(start: Boolean, onDone: () -> Unit) {
    val pet = remember { PetState() }
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(start) {
        if (!start) return@LaunchedEffect
        delay(LEAD_IN_MS)
        // Each move fully finishes before the next: a celebration won't let anything cut in.
        for (move in listOf(Move.CELEBRATE, Move.KISS)) {
            pet.play(move, quiet = true)
            delay(move.durationMs)
            while (pet.playing) delay(16)
        }
        // A moment to see the heart fly.
        delay(HOLD_MS)
        done()
    }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .semantics { contentDescription = "Koi says hi. Tap to skip." }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { done() },
    ) {
        PondScene(Modifier.fillMaxSize(), level = 0.85f, time = rememberSceneTime())
        val bank = with(LocalDensity.current) { pondBankTop(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()).toDp() }
        val size = minOf(260.dp, maxWidth * 0.68f)
        PetView(
            Mood.HAPPY,
            Modifier.align(Alignment.TopCenter).offset(y = bank - size * 0.93f),
            size = size,
            buddy = Buddy.KOI,
            state = pet,
        )
    }
}

/** The splash's fade-out first. */
private const val LEAD_IN_MS = 300L
private const val HOLD_MS = 350L
