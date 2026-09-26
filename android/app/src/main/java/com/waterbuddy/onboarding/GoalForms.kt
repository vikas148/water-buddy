package com.waterbuddy.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.waterbuddy.core.designsystem.ChoiceCard
import com.waterbuddy.core.designsystem.FrostedCard
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.model.Activity
import com.waterbuddy.core.model.Climate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Weight, activity and climate, with the recommended goal. Used in onboarding and Settings. */
@Composable
fun GoalForm(draft: OnboardingDraft, edit: (OnboardingDraft.() -> OnboardingDraft) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Your weight", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = draft.weightText,
                onValueChange = { v -> edit { copy(weightText = v.filter { it.isDigit() || it == '.' }.take(5)) } },
                placeholder = { Text("Optional") },
                suffix = { Text("kg") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Activity level", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val options: List<Triple<Activity, String, ImageVector>> = listOf(
                    Triple(Activity.LOW, "Low", Icons.Rounded.DirectionsWalk),
                    Triple(Activity.MODERATE, "Moderate", Icons.Rounded.WaterDrop),
                    Triple(Activity.HIGH, "High", Icons.Rounded.Bolt),
                )
                options.forEach { (value, label, icon) ->
                    ChoiceCard(label, icon, draft.activity == value, onClick = { edit { copy(activity = value) } }, modifier = Modifier.weight(1f))
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Climate", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(Climate.TEMPERATE to "Normal", Climate.HOT to "Hot", Climate.VERY_HOT to "Very hot").forEach { (value, label) ->
                    FilterChip(
                        selected = draft.climate == value,
                        onClick = { edit { copy(climate = value) } },
                        label = { Text(label, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        RecommendedGoalCard(draft.goalMl, draft.glassMl)
    }
}

@Composable
fun RecommendedGoalCard(goalMl: Int, glassMl: Int) {
    FrostedCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Rounded.WaterDrop, contentDescription = null, tint = WaterColors.Blue, modifier = Modifier.size(48.dp))
            Column {
                Text("Recommended daily goal", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(liters(goalMl), style = MaterialTheme.typography.headlineMedium, color = WaterColors.Blue)
                Text("about ${(goalMl + glassMl - 1) / glassMl} glasses", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            "General guidance, not medical advice. If you have a medical condition, check with your doctor.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Wake-up time, bedtime and glass size. Used in onboarding and Settings. */
@Composable
fun DayForm(draft: OnboardingDraft, edit: (OnboardingDraft.() -> OnboardingDraft) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        FrostedCard(Modifier.fillMaxWidth()) {
            TimeRow("Wake up", Icons.Rounded.WbSunny, draft.wake) { edit { copy(wake = it) } }
            TimeRow("Bedtime", Icons.Rounded.Bedtime, draft.sleep) { edit { copy(sleep = it) } }
        }
        Text("Your usual glass", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(200, 250, 300, 500).forEach { ml ->
                ChoiceCard("$ml ml", Icons.Rounded.WaterDrop, draft.glassMl == ml, onClick = { edit { copy(glassMl = ml) } }, modifier = Modifier.weight(1f))
            }
        }
    }
}

private val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())

@Composable
private fun TimeRow(label: String, icon: ImageVector, time: LocalTime, onChange: (LocalTime) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, contentDescription = null, tint = WaterColors.Sun)
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        FilledTonalIconButton(onClick = { onChange(time.minusMinutes(30)) }) {
            Icon(Icons.Rounded.Remove, contentDescription = "$label 30 minutes earlier")
        }
        // Fixed width so the buttons line up whatever the time's length.
        Text(time.format(timeFormat), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.width(92.dp))
        FilledTonalIconButton(onClick = { onChange(time.plusMinutes(30)) }) {
            Icon(Icons.Rounded.Add, contentDescription = "$label 30 minutes later")
        }
    }
}

fun liters(ml: Int): String = if (ml % 1000 == 0) "${ml / 1000} L" else String.format(Locale.getDefault(), "%.1f L", ml / 1000.0)
