package com.waterbuddy.feature.pet

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.SportsVolleyball
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.domain.ObserveTodayStatus
import com.waterbuddy.core.designsystem.FrostedCard
import com.waterbuddy.core.designsystem.IconTile
import com.waterbuddy.core.designsystem.PondScene
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.model.Mood
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class PetPlayViewModel @Inject constructor(observeToday: ObserveTodayStatus) : ViewModel() {
    val mood: StateFlow<Mood> = observeToday().map { it.mood }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Mood.HAPPY)
}

private data class Heart(val id: Long, val start: Offset)

/** Tap, stroke and play with Olli. Pure fun; nothing here affects hydration data. */
@Composable
fun PetPlayScreen(onBack: () -> Unit, viewModel: PetPlayViewModel = hiltViewModel()) {
    val baseMood by viewModel.mood.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val hearts = remember { mutableStateListOf<Heart>() }
    var love by remember { mutableFloatStateOf(0.2f) }
    var playing by remember { mutableStateOf(false) }
    var reaction by remember { mutableStateOf<PetReaction?>(null) }
    var dragDistance by remember { mutableFloatStateOf(0f) }
    var strokes by remember { mutableIntStateOf(0) }

    fun addHeart(at: Offset) {
        hearts += Heart(System.nanoTime(), at)
        love = (love + 0.04f).coerceAtMost(1f)
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun boop(at: Offset) {
        addHeart(at)
        reaction = PetReaction(PetReaction.Kind.TAP)
    }

    // Happy while being loved, whatever the hydration mood; sleepy Olli stays sleepy.
    val mood = when {
        playing -> Mood.CELEBRATING
        baseMood == Mood.SLEEPY -> Mood.SLEEPY
        love > 0.6f -> Mood.HAPPY
        else -> baseMood
    }

    val name = LocalBuddy.current.name
    Box(Modifier.fillMaxSize()) {
        PondScene(Modifier.fillMaxSize(), waterTop = 0.74f, night = baseMood == Mood.SLEEPY)
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = WaterColors.Navy) }
            }
            Text("Tap, pet, and play\nwith $name!", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, color = WaterColors.Navy)
            Text("$name loves your attention 💙", style = MaterialTheme.typography.bodyMedium, color = WaterColors.Navy.copy(alpha = 0.8f))
            Spacer(Modifier.weight(1f))
            Box(contentAlignment = Alignment.Center) {
                PetView(
                    mood,
                    Modifier
                        .semantics {
                            contentDescription = "$name. Tap to pet."
                            onClick { boop(Offset.Zero); true }
                        }
                        .pointerInput(Unit) { detectTapGestures { boop(it) } }
                        .pointerInput(Unit) {
                            detectDragGestures { change, drag ->
                                // A heart for every stroke of about a finger's width.
                                dragDistance += drag.getDistance()
                                if (dragDistance > 60f) {
                                    dragDistance = 0f
                                    addHeart(change.position)
                                    // Olli leans into the hand every few strokes.
                                    if (strokes++ % 4 == 0) reaction = PetReaction(PetReaction.Kind.PET)
                                }
                            }
                        },
                    size = 280.dp,
                    reaction = reaction,
                )
                hearts.forEach { heart -> androidx.compose.runtime.key(heart.id) { FloatingHeart(heart.start) { hearts.remove(heart) } } }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconTile("Pet", Icons.Rounded.Favorite, WaterColors.Heart, onClick = { boop(Offset.Zero) }, modifier = Modifier.weight(1f))
                IconTile("Play", Icons.Rounded.SportsVolleyball, WaterColors.Sun, onClick = {
                    if (!playing) {
                        playing = true
                        reaction = PetReaction(PetReaction.Kind.PLAY)
                        love = (love + 0.1f).coerceAtMost(1f)
                        scope.launch { delay(2200); playing = false }
                    }
                }, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            FrostedCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.Favorite, contentDescription = null, tint = WaterColors.Heart)
                    Text(if (love >= 1f) "$name feels so loved!" else "$name feels loved", style = MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { love }, modifier = Modifier.fillMaxWidth().height(10.dp), color = WaterColors.Heart)
            }
        }
    }
}

@Composable
private fun FloatingHeart(start: Offset, onDone: () -> Unit) {
    val rise = remember { Animatable(0f) }
    val drift = remember { Random.nextInt(-40, 40) }
    LaunchedEffect(Unit) {
        rise.animateTo(1f, tween(1100))
        onDone()
    }
    Icon(
        Icons.Rounded.Favorite,
        contentDescription = null,
        tint = WaterColors.Heart,
        modifier = Modifier
            .offset { IntOffset((start.x / 3 + drift * rise.value).roundToInt(), (-60 - 260 * rise.value).roundToInt()) }
            .size((22 + 14 * rise.value).dp)
            .alpha(1f - rise.value),
    )
}
