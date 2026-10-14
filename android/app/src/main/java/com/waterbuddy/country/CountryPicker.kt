package com.waterbuddy.country

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.country.Countries
import com.waterbuddy.core.data.country.CountryGuess
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.data.sync.SyncScheduler
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.model.Mood
import com.waterbuddy.feature.pet.PetView
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Duration
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Where the person lives. Feature launches and offers can target countries from the admin panel,
 * and the phone's own idea of its country is often wrong, so people pick it: at sign-up, once for
 * older accounts, and any time in More.
 */
@HiltViewModel
class CountryViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val scheduler: SyncScheduler,
    guess: CountryGuess,
) : ViewModel() {
    /** The phone's best guess, to fill in the question. */
    val guess: String? = guess.guess()

    /** Picked by the person; null until then. */
    val picked: StateFlow<String?> = settings.country.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Ask once: never picked and never "Not now". False while loading, so the question doesn't flash. */
    val ask: StateFlow<Boolean> = combine(settings.country, settings.countryAsked) { country, asked -> country == null && !asked }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun pick(code: String) {
        viewModelScope.launch {
            settings.setCountry(code)
            scheduler.requestAccountSync(Duration.ofSeconds(1))
        }
    }

    fun notNow() {
        viewModelScope.launch { settings.setCountryAsked() }
    }
}

/** Once, for accounts from before the country question, filled in with the phone's guess. */
@Composable
fun CountryPrompt(viewModel: CountryViewModel = hiltViewModel()) {
    val ask by viewModel.ask.collectAsStateWithLifecycle()
    if (!ask) return
    var picked by rememberSaveable { mutableStateOf(viewModel.guess) }
    AlertDialog(
        onDismissRequest = viewModel::notNow,
        properties = DialogProperties(dismissOnClickOutside = false),
        icon = { PetView(Mood.HAPPY, size = 96.dp) },
        title = { Text("Where do you live?", textAlign = TextAlign.Center) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    "So you get the offers and features meant for your country. You can change it any time in More.",
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                CountryField(picked) { picked = it }
            }
        },
        confirmButton = { TextButton(enabled = picked != null, onClick = { picked?.let(viewModel::pick) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = viewModel::notNow) { Text("Not now") } },
    )
}

/** Looks like a text field showing "🇮🇳 India"; tapping it opens the list of countries. */
@Composable
fun CountryField(code: String?, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val country = code?.let { Countries.named(it) }
    Surface(
        onClick = { open = true },
        shape = MaterialTheme.shapes.medium,
        color = Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                country?.label ?: "Pick your country",
                style = MaterialTheme.typography.bodyLarge,
                color = if (country == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Change country")
        }
    }
    if (open) CountryPickerSheet(code, onPick = { onPick(it); open = false }, onDismiss = { open = false })
}

/** Every country with a search box; the current one is at the top until something is typed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CountryPickerSheet(selected: String?, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val all = remember { Countries.all() }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(query, selected) {
        val found = Countries.search(all, query)
        val current = found.firstOrNull { it.code == selected }
        if (query.isBlank() && current != null) listOf(current) + (found - current) else found
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Where do you live?", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(40) },
                placeholder = { Text("Search countries") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        LazyColumn(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            items(shown, key = { it.code }) { c ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.RadioButton, onClickLabel = "Pick ${c.name}") { onPick(c.code) }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(c.flag, style = MaterialTheme.typography.titleLarge)
                    Text(c.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    if (c.code == selected) Icon(Icons.Rounded.Check, contentDescription = "Picked", tint = WaterColors.Blue)
                }
            }
            if (shown.isEmpty()) {
                item {
                    Text(
                        "No country matches “${query.trim()}”.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp),
                    )
                }
            }
        }
    }
}
