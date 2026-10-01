package com.waterbuddy.onboarding

import com.waterbuddy.core.designsystem.SceneTime
import android.Manifest
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.waterbuddy.core.designsystem.LightPillButton
import com.waterbuddy.core.designsystem.PondScene
import com.waterbuddy.core.designsystem.PrimaryButton
import com.waterbuddy.core.designsystem.RoundNextButton
import com.waterbuddy.core.designsystem.StepIndicator
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.model.Mood
import com.waterbuddy.feature.pet.PetView
import com.waterbuddy.feature.remind.BatteryOptimizationGuide

private const val SPLASH = 0
private const val INTRO_1 = 1
private const val INTRO_2 = 2
private const val GOAL = 3

@Composable
fun OnboardingScreen(onDone: () -> Unit, viewModel: OnboardingViewModel = hiltViewModel()) {
    var step by rememberSaveable { mutableIntStateOf(SPLASH) }
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    BackHandler(enabled = step > SPLASH) { step-- }

    when (step) {
        SPLASH -> Splash(onStart = { step = INTRO_1 })
        INTRO_1 -> IntroPage(
            index = 1,
            title = "A little friend\nfor a healthier you",
            body = "Drink water, fill the pond, and watch Olli grow happier every day.",
            mood = Mood.HAPPY,
            onNext = { step = INTRO_2 },
        )
        INTRO_2 -> IntroPage(
            index = 2,
            title = "More than hydration",
            body = "Olli reacts to your habits, plays and grows with you.",
            mood = Mood.PLAYFUL,
            features = listOf(
                Triple(Icons.Rounded.LocalDrink, "Drinks\nwith you", WaterColors.Blue),
                Triple(Icons.Rounded.Favorite, "Shows\nemotions", WaterColors.Heart),
                Triple(Icons.Rounded.Spa, "Grows\nover time", WaterColors.Leaf),
            ),
            onNext = { step = GOAL },
        )
        GOAL -> FormPage(
            index = 3,
            title = "Let's set your\ndaily goal",
            subtitle = "We'll make a plan from your details.",
            onBack = { step = INTRO_2 },
            action = {
                PrimaryButton(
                    "Continue",
                    onClick = { viewModel.save(); step = GOAL + 1 },
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = Icons.AutoMirrored.Rounded.ArrowForward,
                )
            },
        ) { GoalForm(draft, viewModel::edit) }
        else -> FormPage(
            index = null,
            title = "Your day with Olli",
            subtitle = "Olli reminds you while you're awake and stays quiet at night.",
            onBack = { step = GOAL },
            pet = Mood.HAPPY,
            action = { ReminderPermissionActions(onFinish = { viewModel.finish(onDone) }) },
        ) { DayForm(draft, viewModel::edit) }
    }
}

@Composable
private fun Splash(onStart: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        PondScene(Modifier.fillMaxSize(), level = 0.8f, time = SceneTime.DAY)
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(40.dp))
            Text(
                "Water\nBuddy",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.displayLarge.merge(
                    TextStyle(
                        brush = Brush.verticalGradient(listOf(WaterColors.BlueLight, WaterColors.BlueDeep)),
                        shadow = Shadow(Color.White, blurRadius = 18f),
                    ),
                ),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "Stay hydrated.\nA happier friend grows with you.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge,
                color = WaterColors.Navy,
            )
            Spacer(Modifier.weight(1f))
            PetView(Mood.HAPPY, size = 230.dp)
            Spacer(Modifier.height(20.dp))
            LightPillButton("Get Started", onClick = onStart, modifier = Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Rounded.ArrowForward)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun IntroPage(
    index: Int,
    title: String,
    body: String,
    mood: Mood,
    onNext: () -> Unit,
    features: List<Triple<ImageVector, String, Color>> = emptyList(),
) {
    Box(Modifier.fillMaxSize()) {
        PondScene(Modifier.fillMaxSize(), level = 0.75f, time = SceneTime.DAY)
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            StepIndicator(index, 3)
            Spacer(Modifier.height(18.dp))
            Text(title, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineLarge, color = WaterColors.Navy)
            Spacer(Modifier.height(10.dp))
            Text(body, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge, color = WaterColors.Navy.copy(alpha = 0.8f))
            Spacer(Modifier.weight(1f))
            PetView(mood, size = 230.dp)
            if (features.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    features.forEach { (icon, label, tint) -> FeatureBadge(icon, label, tint, Modifier.weight(1f)) }
                }
            }
            Spacer(Modifier.height(20.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                RoundNextButton(Icons.AutoMirrored.Rounded.ArrowForward, "Next", onClick = onNext)
            }
        }
    }
}

@Composable
private fun FeatureBadge(icon: ImageVector, label: String, tint: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(54.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.9f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint)
        }
        Text(
            label,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelMedium,
            color = WaterColors.Navy,
            modifier = Modifier.clip(MaterialTheme.shapes.small).background(Color.White.copy(alpha = 0.85f)).padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun FormPage(
    index: Int?,
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    action: @Composable () -> Unit,
    pet: Mood? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            Spacer(Modifier.weight(1f))
            if (index != null) StepIndicator(index, 3)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.size(48.dp))
        }
        pet?.let { PetView(it, Modifier.align(Alignment.CenterHorizontally), size = 120.dp) }
        Text(title, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        content()
        Spacer(Modifier.height(4.dp))
        action()
    }
}

/** "Allow reminders" (falls back to Settings after two denials), then "Start". */
@Composable
private fun ReminderPermissionActions(onFinish: () -> Unit) {
    val context = LocalContext.current
    fun notificationsOn() = NotificationManagerCompat.from(context).areNotificationsEnabled()
    var granted by remember { mutableStateOf(notificationsOn()) }
    var dialogBlocked by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        val activity = context as? ComponentActivity
        dialogBlocked = !ok && activity != null &&
            !activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
    }
    LifecycleResumeEffect(Unit) {
        granted = notificationsOn()
        onPauseOrDispose { }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (granted) {
            PrimaryButton("Start", onClick = onFinish, modifier = Modifier.fillMaxWidth(), trailingIcon = Icons.AutoMirrored.Rounded.ArrowForward)
        } else {
            PrimaryButton(
                if (dialogBlocked) "Turn on in Settings" else "Allow reminders",
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !dialogBlocked) {
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        runCatching { context.startActivity(BatteryOptimizationGuide.notificationSettingsIntent(context)) }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = onFinish) { Text("Maybe later") }
        }
        ReminderHealthBanner(includeNotifications = false)
    }
}
