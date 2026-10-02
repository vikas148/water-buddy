package com.waterbuddy.feature.pet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.domain.ObserveTodayStatus
import com.waterbuddy.core.designsystem.PondScene
import com.waterbuddy.core.designsystem.SceneTime
import com.waterbuddy.core.designsystem.SpeechBubble
import com.waterbuddy.core.designsystem.Sfx
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.designsystem.pondBankTop
import com.waterbuddy.core.designsystem.rememberSceneTime
import com.waterbuddy.core.model.Mood
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class PetPlayViewModel @Inject constructor(observeToday: ObserveTodayStatus) : ViewModel() {
    val mood: StateFlow<Mood> = observeToday().map { it.mood }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Mood.HAPPY)
}

/** Emotions to try, in the order of the preview the designs were picked from. */
private val PLAY_EMOTIONS = listOf(
    Emotion.HAPPY, Emotion.EXCITED, Emotion.LOVE, Emotion.LAUGHING, Emotion.SURPRISED, Emotion.SHY,
    Emotion.SILLY, Emotion.CURIOUS, Emotion.PROUD, Emotion.THIRSTY, Emotion.SLEEPY, Emotion.DIZZY,
)
private val PLAY_MOVES = listOf(Move.BOING, Move.GIGGLE, Move.WAVE, Move.DANCE, Move.KISS, Move.YAWN, Move.LOOK_AROUND, Move.DRINK, Move.CELEBRATE, Move.DIZZY)

private fun pokeLine(move: Move, name: String): String = when (move) {
    Move.GIGGLE -> listOf("Hehe, that tickles!", "Not the belly!", "Hahaha!").random()
    Move.DIZZY -> "Whoa… too many pokes!"
    Move.SURPRISE -> "Huh? Oh, hi!"
    Move.LAUNCH -> "Wheeee!"
    else -> listOf("Boing!", "Again!", "$name loves this!").random()
}

/** Play with the buddy: poke, stroke, squish, and try every emotion and move. Nothing here affects hydration data. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PetPlayScreen(onBack: () -> Unit, viewModel: PetPlayViewModel = hiltViewModel()) {
    val baseMood by viewModel.mood.collectAsStateWithLifecycle()
    val pet = remember { PetState() }
    val name = LocalBuddy.current.name
    var line by remember { mutableStateOf("Tap my head or belly, stroke me, or hold me down!") }
    val clock = rememberSceneTime()
    val sleepy = pet.emotion == Emotion.SLEEPY || (pet.emotion == null && baseMood == Mood.SLEEPY)
    val time = if (sleepy) SceneTime.NIGHT else clock
    val dark = time == SceneTime.NIGHT || time == SceneTime.SUNSET

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            PondScene(Modifier.fillMaxSize(), level = 0.85f, time = time)
            val density = LocalDensity.current
            val bank = with(density) { pondBankTop(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()).toDp() }
            val petSize = minOf(270.dp, maxWidth * 0.7f, maxHeight * 0.56f)
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = if (dark) Color.White else WaterColors.Navy) }
                Text("Play with $name", style = MaterialTheme.typography.titleLarge, color = if (dark) Color.White else WaterColors.Navy)
            }
            PetView(
                baseMood,
                Modifier.align(Alignment.TopCenter).offset(y = bank - petSize * 0.93f),
                size = petSize,
                state = pet,
                interactive = true,
                onPoke = { line = pokeLine(it, name) },
                fidget = true,
            )
            // Drawn after the buddy, so hearts and z's float behind the bubble, not over its text.
            SpeechBubble(line, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 60.dp, end = 16.dp).widthIn(max = 220.dp))
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Emotions", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PlayChip("Today's mood", pet.emotion == null) { pet.emotion = null; Sfx.play("tick"); line = "This is how I feel today." }
                PLAY_EMOTIONS.forEach { e ->
                    PlayChip(e.label, pet.emotion == e) {
                        pet.emotion = e
                        Sfx.play("tick")
                        if (e == Emotion.SURPRISED) pet.play(Move.SURPRISE)
                    }
                }
            }
            Text("Moves", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PLAY_MOVES.forEach { m -> PlayChip(m.label, false) { pet.play(m) } }
            }
        }
    }
}

@Composable
private fun PlayChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        shape = RoundedCornerShape(14.dp),
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = WaterColors.Blue, selectedLabelColor = Color.White),
        modifier = Modifier.clip(RoundedCornerShape(14.dp)),
    )
}
