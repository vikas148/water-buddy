package com.waterbuddy.onboarding

import com.waterbuddy.core.designsystem.SceneTime
import android.Manifest
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.feature.pet.LocalBuddy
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
private const val SIGN_UP = 3
private const val ABOUT = 4
private const val BODY = 5
private const val ROUTINE = 6
private const val PLACE = 7
private const val GOAL = 8
private const val BUDDY = 9
private const val REMINDERS = 10

/** Survey pages after sign-up, for the step dots. */
private const val SURVEY_PAGES = 7

private fun StarterBuddy.asBuddy() = Buddy(slug, name, grownUp = slug !in setOf("froggy", "duckling"))

/**
 * First run: intro, sign up with Google (or carry on as a guest), a short survey that works out the
 * daily goal, picking a first buddy, and reminders. A returning Google account skips straight to Home
 * with its pond restored.
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit, viewModel: OnboardingViewModel = hiltViewModel()) {
    var step by rememberSaveable { mutableIntStateOf(SPLASH) }
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val signIn by viewModel.signIn.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    BackHandler(enabled = step > SPLASH) { step-- }
    val next: () -> Unit = { step++ }
    val back: () -> Unit = { step-- }

    when (step) {
        SPLASH -> Splash(onStart = { step = INTRO_1 })
        INTRO_1 -> IntroPage(
            index = 1,
            title = "A little friend\nfor a healthier you",
            body = "Drink water, fill the pond, and watch your buddy grow happier every day.",
            mood = Mood.HAPPY,
            onNext = { step = INTRO_2 },
        )
        INTRO_2 -> IntroPage(
            index = 2,
            title = "More than hydration",
            body = "Your buddy reacts to your habits, plays and grows with you.",
            mood = Mood.PLAYFUL,
            features = listOf(
                Triple(Icons.Rounded.LocalDrink, "Drinks\nwith you", WaterColors.Blue),
                Triple(Icons.Rounded.Favorite, "Shows\nemotions", WaterColors.Heart),
                Triple(Icons.Rounded.Spa, "Grows\nover time", WaterColors.Leaf),
            ),
            onNext = { step = SIGN_UP },
        )
        SIGN_UP -> SignUpPage(
            state = signIn,
            onGoogle = { activity?.let { viewModel.continueWithGoogle(it, onNewAccount = { step = ABOUT }, onRestored = onDone) } },
            onGuest = { viewModel.clearSignInError(); step = ABOUT },
            onBack = { step = INTRO_2 },
        )
        ABOUT -> SurveyPage(1, "Tell us about you", "A few questions to work out how much water you need.", back, next) { AboutForm(draft, viewModel::edit) }
        BODY -> SurveyPage(2, "Your body", "Water needs follow your size.", back, next) { BodyForm(draft, viewModel::edit) }
        ROUTINE -> SurveyPage(3, "Your daily activity", "Moving and sweating use up water.", back, next) { RoutineForm(draft, viewModel::edit) }
        PLACE -> SurveyPage(4, "Where you live", "Heat makes you lose more water.", back, next) { PlaceForm(draft, viewModel::edit) }
        GOAL -> SurveyPage(5, "Your daily goal", "Worked out from your answers.", back, next, nextLabel = "Looks good") { GoalResult(draft, viewModel::edit) }
        BUDDY -> {
            val buddy = STARTER_BUDDIES.first { it.slug == draft.starter }
            SurveyPage(6, "Adopt your buddy", "Pick a friend to live in your pond. You can adopt more later with Droplets.", back, next, nextLabel = "Adopt ${buddy.name}") {
                BuddyPicker(draft.starter) { slug -> viewModel.edit { copy(starter = slug) } }
            }
        }
        else -> FormPage(
            index = 7,
            total = SURVEY_PAGES,
            title = "Your day together",
            subtitle = "Reminders come while you're awake and stay quiet at night.",
            onBack = { step = BUDDY },
            pet = Mood.HAPPY,
            buddy = STARTER_BUDDIES.first { it.slug == draft.starter }.asBuddy(),
            action = { ReminderPermissionActions(onFinish = { viewModel.finish(onDone) }) },
        ) { DayForm(draft, viewModel::edit) }
    }
}

@Composable
private fun SurveyPage(
    index: Int,
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    onNext: () -> Unit,
    nextLabel: String = "Continue",
    content: @Composable ColumnScope.() -> Unit,
) = FormPage(
    index = index,
    total = SURVEY_PAGES,
    title = title,
    subtitle = subtitle,
    onBack = onBack,
    action = { PrimaryButton(nextLabel, onClick = onNext, modifier = Modifier.fillMaxWidth(), trailingIcon = Icons.AutoMirrored.Rounded.ArrowForward) },
    content = content,
)

/** "Continue with Google", or carry on as a guest. */
@Composable
private fun SignUpPage(state: SignInState, onGoogle: () -> Unit, onGuest: () -> Unit, onBack: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        PondScene(Modifier.fillMaxSize(), level = 0.8f, time = SceneTime.DAY)
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = WaterColors.Navy) }
            }
            StepIndicator(3, 3)
            Spacer(Modifier.height(18.dp))
            Text("Create your account", textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineLarge, color = WaterColors.Navy)
            Spacer(Modifier.height(10.dp))
            Text(
                "Sign up with Google to keep your pond, buddies and water history safe, and bring them to a new phone.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge,
                color = WaterColors.Navy.copy(alpha = 0.85f),
            )
            Spacer(Modifier.weight(1f))
            PetView(Mood.HAPPY, size = 200.dp)
            Spacer(Modifier.height(20.dp))
            if (state is SignInState.Error) {
                Text(
                    state.message,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Color.White.copy(alpha = 0.9f)).padding(12.dp),
                )
                Spacer(Modifier.height(10.dp))
            }
            GoogleButton(working = state == SignInState.Working, onClick = onGoogle)
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onGuest, enabled = state != SignInState.Working) {
                Text("Use without an account", color = WaterColors.Navy)
            }
        }
    }
}

/** White pill with Google's "G", as Google's sign-in button guidelines describe. */
@Composable
fun GoogleButton(working: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, label: String = "Continue with Google") {
    Surface(
        onClick = onClick,
        enabled = !working,
        shape = CircleShape,
        color = Color.White,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, Color(0xFFDADCE0)),
        modifier = modifier.fillMaxWidth().height(56.dp),
    ) {
        Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (working) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                Spacer(Modifier.size(12.dp))
                Text("Signing in…", style = MaterialTheme.typography.titleMedium, color = WaterColors.Navy)
            } else {
                GoogleG(Modifier.size(22.dp))
                Spacer(Modifier.size(12.dp))
                Text(label, style = MaterialTheme.typography.titleMedium, color = Color(0xFF1F1F1F))
            }
        }
    }
}

/** Google's four-colour "G", drawn so no image file is needed. */
@Composable
private fun GoogleG(modifier: Modifier) {
    Canvas(modifier) {
        val stroke = size.minDimension * 0.22f
        val inset = stroke / 2
        val arc = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(inset, inset)
        val style = Stroke(width = stroke)
        drawArc(Color(0xFFEA4335), startAngle = -150f, sweepAngle = 105f, useCenter = false, topLeft = topLeft, size = arc, style = style)
        drawArc(Color(0xFFFBBC05), startAngle = 150f, sweepAngle = 60f, useCenter = false, topLeft = topLeft, size = arc, style = style)
        drawArc(Color(0xFF34A853), startAngle = 45f, sweepAngle = 105f, useCenter = false, topLeft = topLeft, size = arc, style = style)
        drawArc(Color(0xFF4285F4), startAngle = -10f, sweepAngle = 55f, useCenter = false, topLeft = topLeft, size = arc, style = style)
        drawRect(Color(0xFF4285F4), topLeft = Offset(size.width / 2, size.height / 2 - stroke / 2), size = Size(size.width / 2 - inset / 2, stroke))
    }
}

/** The free first buddies; the picked one is big and can be poked. */
@Composable
private fun BuddyPicker(selected: String, onPick: (String) -> Unit) {
    val picked = STARTER_BUDDIES.first { it.slug == selected }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PetView(Mood.HAPPY, size = 180.dp, buddy = picked.asBuddy(), interactive = true)
        Text(picked.name, style = MaterialTheme.typography.headlineSmall)
        Text(picked.blurb, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            STARTER_BUDDIES.forEach { b ->
                val on = b.slug == selected
                Column(
                    Modifier
                        .clip(MaterialTheme.shapes.large)
                        .background(if (on) WaterColors.Blue.copy(alpha = 0.15f) else Color.Transparent)
                        .clickable(role = Role.RadioButton, onClickLabel = "Pick ${b.name}") { onPick(b.slug) }
                        .padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PetView(Mood.HAPPY, size = 52.dp, animated = false, buddy = b.asBuddy())
                    Text(b.name, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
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
    total: Int = 3,
    pet: Mood? = null,
    buddy: Buddy? = null,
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
            if (index != null) StepIndicator(index, total)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.size(48.dp))
        }
        pet?.let { PetView(it, Modifier.align(Alignment.CenterHorizontally), size = 120.dp, buddy = buddy ?: LocalBuddy.current) }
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
