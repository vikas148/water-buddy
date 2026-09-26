package com.waterbuddy.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.waterbuddy.core.model.Activity
import com.waterbuddy.core.model.Climate
import com.waterbuddy.core.model.Mood
import com.waterbuddy.feature.pet.PetView
import com.waterbuddy.feature.remind.BatteryOptimizationGuide
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun OnboardingScreen(onDone: () -> Unit, viewModel: OnboardingViewModel = hiltViewModel()) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val draft by viewModel.draft.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (step) {
            0 -> Welcome(onNext = { step = 1 })
            1 -> GoalStep(draft, viewModel::edit, onNext = { viewModel.save(); step = 2 })
            else -> PermissionsStep(onFinish = { viewModel.finish(onDone) })
        }
    }
}

@Composable
private fun Welcome(onNext: () -> Unit) {
    Spacer(Modifier.height(48.dp))
    PetView(Mood.HAPPY, size = 180.dp)
    Text("Hi, I'm Momo!", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
    Text(
        "I live in a little pond that fills up when you drink water. Keep me splashing and I'll keep you hydrated.",
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyLarge,
    )
    Spacer(Modifier.height(24.dp))
    Button(onClick = onNext, Modifier.fillMaxWidth()) { Text("Let's go") }
}

@Composable
private fun GoalStep(
    draft: OnboardingDraft,
    edit: (OnboardingDraft.() -> OnboardingDraft) -> Unit,
    onNext: () -> Unit,
) {
    Text("Your daily goal", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)

    OutlinedTextField(
        value = draft.weightText,
        onValueChange = { v -> edit { copy(weightText = v.filter { it.isDigit() || it == '.' }.take(5)) } },
        label = { Text("Weight in kg (optional)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )

    Labeled("How active are you?") {
        Segmented(Activity.entries, draft.activity, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) {
            edit { copy(activity = it) }
        }
    }
    Labeled("Your climate") {
        Segmented(Climate.entries, draft.climate, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) {
            edit { copy(climate = it) }
        }
    }
    Labeled("Glass size") {
        Segmented(listOf(200, 250, 300, 500), draft.glassMl, { "$it ml" }) { edit { copy(glassMl = it) } }
    }
    TimeStepper("Wake up", draft.wake) { edit { copy(wake = it) } }
    TimeStepper("Sleep", draft.sleep) { edit { copy(sleep = it) } }

    Text("${draft.goalMl} ml a day", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
    Text(
        "General guidance, not medical advice. If you have a medical condition, check with your doctor.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
    Button(onClick = onNext, Modifier.fillMaxWidth()) { Text("Next") }
}

@Composable
private fun PermissionsStep(onFinish: () -> Unit) {
    val context = LocalContext.current
    fun notificationsOn() = NotificationManagerCompat.from(context).areNotificationsEnabled()
    var granted by remember { mutableStateOf(notificationsOn()) }
    // After two denials Android stops showing the dialog, so send the user to Settings instead.
    var dialogBlocked by rememberSaveable { mutableStateOf(false) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        val activity = context as? ComponentActivity
        dialogBlocked = !ok && activity != null &&
            !activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
    }
    LifecycleResumeEffect(Unit) {
        granted = notificationsOn()
        onPauseOrDispose { }
    }

    Spacer(Modifier.height(24.dp))
    PetView(Mood.TIRED, size = 150.dp)
    Text("Can I nudge you?", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    Text(
        "I'll send a gentle reminder when my pond gets low. You can log a glass right from the notification. I stay quiet at night.",
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyLarge,
    )
    if (!granted) {
        Button(
            onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !dialogBlocked) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    runCatching { context.startActivity(BatteryOptimizationGuide.notificationSettingsIntent(context)) }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (dialogBlocked) "Turn on in Settings" else "Allow reminders")
        }
    }
    ReminderHealthBanner(includeNotifications = false)
    if (granted) {
        Button(onClick = onFinish, Modifier.fillMaxWidth()) { Text("Start") }
    } else {
        OutlinedButton(onClick = onFinish, Modifier.fillMaxWidth()) { Text("Maybe later") }
    }
}

@Composable
private fun Labeled(label: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        content()
    }
}

@Composable
private fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
            ) { Text(label(option)) }
        }
    }
}

private val clockFormat = DateTimeFormatter.ofPattern("h:mm a")

@Composable
private fun TimeStepper(label: String, time: LocalTime, onChange: (LocalTime) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        OutlinedButton(onClick = { onChange(time.minusMinutes(30)) }) { Text("−") }
        Text(time.format(clockFormat), Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { onChange(time.plusMinutes(30)) }) { Text("+") }
    }
}
