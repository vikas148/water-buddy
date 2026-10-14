package com.waterbuddy.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Chair
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Construction
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.waterbuddy.core.model.Pregnancy
import com.waterbuddy.core.model.Sex
import com.waterbuddy.country.CountryField
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

typealias Edit = (OnboardingDraft.() -> OnboardingDraft) -> Unit

@Composable
private fun Question(title: String, hint: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { (value, label) -> FilterChip(selected = selected == value, onClick = { onPick(value) }, label = { Text(label) }) }
    }
}

@Composable
private fun NumberField(value: String, onChange: (String) -> Unit, suffix: String, placeholder: String, modifier: Modifier = Modifier, decimal: Boolean = false) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() || (decimal && it == '.') }.take(5)) },
        placeholder = { Text(placeholder) },
        suffix = { Text(suffix) },
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier,
    )
}

/** Name (what friends see), sex and year of birth. */
@Composable
fun AboutForm(draft: OnboardingDraft, edit: Edit) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        draft.email?.let {
            FrostedCard(Modifier.fillMaxWidth()) {
                Text("Signed in with Google", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(it, style = MaterialTheme.typography.titleMedium)
            }
        }
        Question("Your name", "Friends see it. You can change it any time.") {
            OutlinedTextField(
                value = draft.name,
                onValueChange = { v -> edit { copy(name = v.take(20)) } },
                placeholder = { Text("Optional") },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Question("Sex", "Bodies of different sizes and makeup need different amounts of water.") {
            Chips(listOf(Sex.FEMALE to "Female", Sex.MALE to "Male", Sex.OTHER to "Other", null to "Prefer not to say"), draft.sex) { edit { copy(sex = it) } }
        }
        Question("Year of birth", "Water needs change a little with age.") {
            NumberField(draft.birthYearText, { v -> edit { copy(birthYearText = v.take(4)) } }, suffix = draft.birthYear?.let { "age ${LocalDate.now().year - it}" } ?: "", placeholder = "e.g. 1995", modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Height and weight, metric or imperial. */
@Composable
fun BodyForm(draft: OnboardingDraft, edit: Edit) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Chips(listOf(true to "cm · kg", false to "ft · lb"), draft.metric) { m -> edit { copy(metric = m) } }
        Question("Height") {
            if (draft.metric) {
                NumberField(draft.heightText, { v -> edit { copy(heightText = v) } }, "cm", "e.g. 170", Modifier.fillMaxWidth())
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField(draft.feetText, { v -> edit { copy(feetText = v.take(1)) } }, "ft", "5", Modifier.weight(1f))
                    NumberField(draft.inchesText, { v -> edit { copy(inchesText = v.take(2)) } }, "in", "7", Modifier.weight(1f))
                }
            }
        }
        Question("Weight", "The biggest part of your goal: about 35 ml for every kg.") {
            NumberField(draft.weightText, { v -> edit { copy(weightText = v) } }, if (draft.metric) "kg" else "lb", if (draft.metric) "e.g. 65" else "e.g. 145", Modifier.fillMaxWidth(), decimal = true)
        }
        Text(
            "Both are optional, but they make your goal fit you. They're only used to work it out.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** What a usual day is like, and how much exercise. */
@Composable
fun RoutineForm(draft: OnboardingDraft, edit: Edit) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Question("Your usual day") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val options: List<Triple<Activity, String, ImageVector>> = listOf(
                    Triple(Activity.LOW, "Mostly\nsitting", Icons.Rounded.Chair),
                    Triple(Activity.MODERATE, "On my\nfeet", Icons.Rounded.DirectionsWalk),
                    Triple(Activity.HIGH, "Physical\nwork", Icons.Rounded.Construction),
                )
                options.forEach { (value, label, icon) ->
                    ChoiceCard(label, icon, draft.activity == value, onClick = { edit { copy(activity = value) } }, modifier = Modifier.weight(1f))
                }
            }
        }
        Question("Exercise days a week", "Sports, gym, running, a brisk walk: anything that makes you sweat.") {
            Chips((0..7).map { it to if (it == 0) "None" else "$it" }, draft.exerciseDays) { d -> edit { copy(exerciseDays = d) } }
        }
        if (draft.exerciseDays > 0) {
            Question("Minutes each time") {
                Chips(EXERCISE_MINUTES.map { it to "$it min" }, draft.exerciseMinutes) { m -> edit { copy(exerciseMinutes = m) } }
            }
        }
    }
}

/** Where they live (sign-up only; More changes it later), filled in with the phone's guess. */
@Composable
fun CountryForm(draft: OnboardingDraft, edit: Edit) {
    Question("Your country", "So you get the offers and features meant for where you live.") {
        CountryField(draft.country) { c -> edit { copy(country = c) } }
    }
}

/** Climate, and pregnancy or breastfeeding. */
@Composable
fun PlaceForm(draft: OnboardingDraft, edit: Edit) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Question("Your weather most days") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(
                    Triple(Climate.COOL, "Cool", "Under 15 °C") to Icons.Rounded.AcUnit,
                    Triple(Climate.TEMPERATE, "Mild", "15 to 25 °C") to Icons.Rounded.Thermostat,
                    Triple(Climate.HOT, "Hot", "25 to 32 °C") to Icons.Rounded.WbSunny,
                    Triple(Climate.VERY_HOT, "Very hot", "Over 32 °C, or humid heat") to Icons.Rounded.Whatshot,
                ).chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { (c, icon) ->
                            ChoiceCard("${c.second}\n${c.third}", icon, draft.climate == c.first, onClick = { edit { copy(climate = c.first) } }, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        if (draft.sex != Sex.MALE) {
            Question("Are you pregnant or breastfeeding?", "Both need extra water. This stays on your phone.") {
                Chips(listOf(Pregnancy.NONE to "No", Pregnancy.PREGNANT to "Pregnant", Pregnancy.BREASTFEEDING to "Breastfeeding"), draft.pregnancy) { p -> edit { copy(pregnancy = p) } }
            }
        }
    }
}

/** The goal, how it was worked out, and a way to change it. */
@Composable
fun GoalResult(draft: OnboardingDraft, edit: Edit) {
    val recommended = draft.recommended
    val goal = draft.goalMl
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        FrostedCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalIconButton(onClick = { edit { copy(goalOverride = (goal - 250).coerceAtLeast(500)) } }) {
                    Icon(Icons.Rounded.Remove, contentDescription = "250 ml less")
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.WaterDrop, contentDescription = null, tint = WaterColors.Blue, modifier = Modifier.size(36.dp))
                    Text(liters(goal), style = MaterialTheme.typography.displaySmall, color = WaterColors.Blue)
                    Text("about ${(goal + draft.glassMl - 1) / draft.glassMl} glasses of ${draft.glassMl} ml", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalIconButton(onClick = { edit { copy(goalOverride = (goal + 250).coerceAtMost(8000)) } }) {
                    Icon(Icons.Rounded.Add, contentDescription = "250 ml more")
                }
            }
            if (draft.goalOverride != null && draft.goalOverride != recommended.totalMl) {
                TextButton(onClick = { edit { copy(goalOverride = null) } }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Use the recommended ${liters(recommended.totalMl)}")
                }
            }
        }
        Text("How we worked it out", style = MaterialTheme.typography.titleSmall)
        FrostedCard(Modifier.fillMaxWidth()) {
            recommended.parts.forEachIndexed { i, part ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(part.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text((if (i == 0) "" else "+ ") + "${part.ml} ml", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text("Recommended", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(liters(recommended.totalMl), style = MaterialTheme.typography.titleSmall, color = WaterColors.Blue)
            }
            recommended.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)) }
        }
        Text(
            "Based on EFSA and US National Academies guidance for water from drinks (food adds about a fifth more). " +
                "General guidance, not medical advice. If a doctor gave you a fluid limit, set your goal to that.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Everything that sets the goal, on one screen (Settings → Daily goal). */
@Composable
fun GoalForm(draft: OnboardingDraft, edit: Edit) {
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        GoalResult(draft, edit)
        AboutForm(draft.copy(email = null), edit)
        BodyForm(draft, edit)
        RoutineForm(draft, edit)
        PlaceForm(draft, edit)
    }
}

/** Wake-up time and bedtime. */
@Composable
fun TimesForm(draft: OnboardingDraft, edit: Edit) {
    FrostedCard(Modifier.fillMaxWidth()) {
        TimeRow("Wake up", Icons.Rounded.WbSunny, draft.wake) { edit { copy(wake = it) } }
        TimeRow("Bedtime", Icons.Rounded.Bedtime, draft.sleep) { edit { copy(sleep = it) } }
    }
}

@Composable
fun GlassForm(draft: OnboardingDraft, edit: Edit) {
    Question("Your usual glass") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(200, 250, 300, 500).forEach { ml ->
                ChoiceCard("$ml ml", Icons.Rounded.WaterDrop, draft.glassMl == ml, onClick = { edit { copy(glassMl = ml) } }, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Wake-up time, bedtime and glass size. Used in onboarding and Settings. */
@Composable
fun DayForm(draft: OnboardingDraft, edit: Edit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TimesForm(draft, edit)
        GlassForm(draft, edit)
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

fun liters(ml: Int): String = if (ml % 1000 == 0) "${ml / 1000} L" else String.format(Locale.getDefault(), "%.2f L", ml / 1000.0).replace(Regex("0 L$"), " L")
