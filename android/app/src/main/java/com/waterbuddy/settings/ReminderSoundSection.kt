package com.waterbuddy.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.data.sound.CustomSoundStore
import com.waterbuddy.core.data.sound.ReminderSound
import com.waterbuddy.core.data.sound.ReminderSound.Tone
import com.waterbuddy.core.designsystem.FrostedCard
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.feature.remind.ReminderSoundPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class ReminderSoundViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val custom: CustomSoundStore,
    private val player: ReminderSoundPlayer,
) : ViewModel() {
    /** Settings can come back from a backup without the file (it's never backed up): then there's no own sound. */
    val sound: StateFlow<ReminderSound> = settings.reminderSound
        .map { s ->
            if (s.customName == null || custom.file.isFile) s
            else s.copy(customName = null, tone = if (s.tone == Tone.CUSTOM) Tone.CHIME else s.tone)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ReminderSound())

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing
    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing
    /** The last pick's outcome: the file's name, or why it was turned down. */
    private val _message = MutableStateFlow<Pair<Boolean, String>?>(null)
    val message: StateFlow<Pair<Boolean, String>?> = _message

    private var test: Job? = null

    private fun change(transform: (ReminderSound) -> ReminderSound) {
        viewModelScope.launch { settings.setReminderSound(transform(settings.reminderSound.first())) }
    }

    /** Picks a sound and plays it, so people hear what they chose. */
    fun pick(tone: Tone) {
        change { it.copy(tone = tone) }
        play(sound.value.copy(tone = tone))
    }

    fun setLoud(on: Boolean) = change { it.copy(loud = on) }

    fun setVolume(percent: Int) {
        change { it.copy(volume = percent) }
        play(sound.value.copy(volume = percent))
    }

    fun play(s: ReminderSound = sound.value) {
        test?.cancel()
        test = viewModelScope.launch {
            _playing.value = true
            try {
                player.play(s)
            } finally {
                _playing.value = false
            }
        }
    }

    fun import(uri: Uri) {
        _importing.value = true
        viewModelScope.launch {
            _message.value = when (val r = custom.import(uri)) {
                is CustomSoundStore.Result.Saved -> true to "\"${r.name}\" is your reminder sound now."
                is CustomSoundStore.Result.Rejected -> false to r.reason
            }
            _importing.value = false
            if (sound.value.tone == Tone.CUSTOM) play(settings.reminderSound.first())
        }
    }

    fun removeCustom() {
        _message.value = null
        viewModelScope.launch { custom.remove() }
    }
}

/** Which sound reminders make, how loud, and a person's own sound (kept on this phone only). */
@Composable
fun ReminderSoundSection(viewModel: ReminderSoundViewModel = hiltViewModel()) {
    val s by viewModel.sound.collectAsStateWithLifecycle()
    val playing by viewModel.playing.collectAsStateWithLifecycle()
    val importing by viewModel.importing.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    // The system file picker, showing only audio files.
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::import) }

    FrostedCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null, tint = WaterColors.Blue)
            Text("Reminder sound", style = MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.padding(top = 6.dp)) {
            ToneRow("Water Buddy chime", s.tone == Tone.CHIME) { viewModel.pick(Tone.CHIME) }
            ToneRow("Water drops", s.tone == Tone.DROPS) { viewModel.pick(Tone.DROPS) }
            ToneRow("Phone's notification sound", s.tone == Tone.PHONE) { viewModel.pick(Tone.PHONE) }
            ToneRow(
                label = s.customName?.let { "My sound: $it" } ?: "My own sound",
                selected = s.tone == Tone.CUSTOM,
                onClick = { if (s.customName != null) viewModel.pick(Tone.CUSTOM) else pickFile.launch(arrayOf("audio/*")) },
            )
            Row(Modifier.padding(start = 40.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { pickFile.launch(arrayOf("audio/*")) }, enabled = !importing) {
                    Text(if (s.customName == null) "Pick a sound from your phone" else "Change")
                }
                if (s.customName != null) TextButton(onClick = viewModel::removeCustom) { Text("Remove") }
                if (importing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
            message?.let { (ok, text) ->
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ok) WaterColors.Leaf else MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(start = 40.dp, bottom = 4.dp),
                )
            }
            ToneRow("Silent (vibrate only)", s.tone == Tone.SILENT) { viewModel.pick(Tone.SILENT) }
        }

        if (s.tone != Tone.SILENT) {
            Text("Volume", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
            var volume by remember(s.volume) { mutableFloatStateOf(s.volume.toFloat()) }
            Slider(
                value = volume,
                onValueChange = { volume = it },
                onValueChangeFinished = { viewModel.setVolume(volume.toInt()) },
                valueRange = 10f..100f,
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Extra loud", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Uses your alarm volume, so a low notification volume can't hide it. Still quiet when your phone is on silent, vibrate or Do Not Disturb.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = s.loud, onCheckedChange = viewModel::setLoud)
            }
            OutlinedButton(onClick = { viewModel.play() }, enabled = !playing, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(if (playing) "  Playing…" else "  Play a test")
            }
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
            Text(
                "Your own sound stays on this phone. It's never uploaded or backed up.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ToneRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
