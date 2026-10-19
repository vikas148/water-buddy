package com.waterbuddy.feature.today

import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import com.waterbuddy.core.data.config.Flag

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalDensity
import com.waterbuddy.core.designsystem.SceneTime
import com.waterbuddy.core.designsystem.Sfx
import com.waterbuddy.core.designsystem.pondBankTop
import com.waterbuddy.core.designsystem.rememberSceneTime
import com.waterbuddy.feature.pet.Move
import com.waterbuddy.feature.pet.PetState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.waterbuddy.core.data.domain.TodayStatus
import com.waterbuddy.core.designsystem.FrostedCard
import com.waterbuddy.core.designsystem.IconTile
import com.waterbuddy.core.designsystem.PondScene
import com.waterbuddy.core.designsystem.PrimaryButton
import com.waterbuddy.core.designsystem.ProgressRing
import com.waterbuddy.core.designsystem.SpeechBubble
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.model.DrinkLog
import com.waterbuddy.core.model.Mood
import com.waterbuddy.core.model.TimeOfDay
import com.waterbuddy.core.mood.MessagePacks
import com.waterbuddy.feature.pet.PetView
import androidx.compose.foundation.shape.CircleShape
import com.waterbuddy.feature.pet.LocalBuddy
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.core.data.settings.Visit
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.launch

/**
 * Home: Olli floating in a pond that fills as you drink, the glasses ring, the main
 * Drink Water action and today's log. [banner] is a slot for app-level notices.
 */
@Composable
fun TodayScreen(
    banner: @Composable () -> Unit = {},
    onOpenPet: () -> Unit = {},
    onOpenReminders: () -> Unit = {},
    onOpenShop: () -> Unit = {},
    onOpenStats: () -> Unit = {},
    /** After each glass logged here (the app may show a full-screen ad now and then). */
    onDrinkLogged: () -> Unit = {},
    /** At the very bottom: a banner, when the admin panel puts one here. */
    footer: @Composable () -> Unit = {},
    viewModel: TodayViewModel = hiltViewModel(),
) {
    val status by viewModel.status.collectAsStateWithLifecycle()
    val streak by viewModel.streak.collectAsStateWithLifecycle()
    val drinkLogged by rememberUpdatedState(onDrinkLogged)
    val nextReminder by viewModel.nextReminder.collectAsStateWithLifecycle()
    val visit by viewModel.visit.collectAsStateWithLifecycle()
    val buddyName = LocalBuddy.current.name
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val pet = remember { PetState() }
    // Bumped on every logged glass, so the "+250 ml" label floats up again.
    var splash by remember { mutableStateOf<DrinkLog?>(null) }
    var goalParty by remember { mutableStateOf(false) }
    var lastTotal by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is TodayEvent.Logged -> {
                    // The buddy drinks along while the pond fills up.
                    pet.play(Move.DRINK)
                    splash = event.log
                    drinkLogged()
                    launch {
                        snackbar.currentSnackbarData?.dismiss()
                        val result = snackbar.showSnackbar("+${event.log.amountMl} ml logged. $buddyName says thanks 💙", actionLabel = "Undo", duration = SnackbarDuration.Short)
                        if (result == SnackbarResult.ActionPerformed) viewModel.remove(event.log)
                    }
                }
                is TodayEvent.ReminderMoved -> launch {
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar(event.at?.let { "Next reminder ${formatReminder(it)}" } ?: "No more reminders today")
                }
            }
        }
    }

    val current = status
    if (current == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    // Crossing the goal (not opening the app after it) throws a party.
    LaunchedEffect(current.totalMl, current.goalMl) {
        val before = lastTotal
        if (before != null && before < current.goalMl && current.totalMl >= current.goalMl) {
            goalParty = true
            pet.play(Move.CELEBRATE)
        }
        lastTotal = current.totalMl
    }

    val onRemove: (DrinkLog) -> Unit = { log ->
        viewModel.remove(log)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar("Removed ${log.amountMl} ml", actionLabel = "Undo", duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) viewModel.restore(log)
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        HomeContent(
            status = current,
            nextReminder = nextReminder,
            visit = visit,
            banner = banner,
            onDrink = viewModel::add,
            onSnooze = viewModel::snooze,
            onSkip = viewModel::skip,
            onPet = onOpenPet,
            onBell = onOpenReminders,
            onShop = onOpenShop,
            onRemove = onRemove,
            pet = pet,
            splash = splash,
            streak = streak,
            onStreak = onOpenStats,
            footer = footer,
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(8.dp))
        if (goalParty) GoalCelebration(current.totalMl, buddyName, onDismiss = { goalParty = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeContent(
    status: TodayStatus,
    nextReminder: LocalDateTime?,
    visit: Visit?,
    banner: @Composable () -> Unit,
    onDrink: (Int) -> Unit,
    onSnooze: () -> Unit,
    onSkip: () -> Unit,
    onPet: () -> Unit,
    onBell: () -> Unit,
    onShop: () -> Unit,
    onRemove: (DrinkLog) -> Unit,
    pet: PetState,
    splash: DrinkLog?,
    streak: Int,
    onStreak: () -> Unit,
    footer: @Composable () -> Unit,
) {
    val glass = status.settings.glassMl
    var pickingAmount by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PondHero(status, visit, onBell, onShop, pet, splash, streak, onStreak)
        Column(Modifier.padding(horizontal = 20.dp).offset(y = (-28).dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            PrimaryButton("Drink Water", onClick = { onDrink(glass) }, modifier = Modifier.fillMaxWidth(), leadingIcon = Icons.Rounded.Add)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Text("+$glass ml", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { pickingAmount = true }) { Text("Other amount") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconTile("Snooze", Icons.Rounded.Snooze, WaterColors.Blue, onSnooze, Modifier.weight(1f))
                IconTile("Skip", Icons.Rounded.SkipNext, WaterColors.Sun, onSkip, Modifier.weight(1f))
                IconTile("Pet ${LocalBuddy.current.name}", Icons.Rounded.Favorite, WaterColors.Heart, onPet, Modifier.weight(1f))
            }
            Text(
                nextReminder?.let { "Next reminder ${formatReminder(it)}" } ?: "No reminder scheduled",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            banner()
            if (status.logs.isNotEmpty()) TodayLog(status.logs, onRemove)
            footer()
            Spacer(Modifier.height(8.dp))
        }
    }

    if (pickingAmount) {
        ModalBottomSheet(onDismissRequest = { pickingAmount = false }) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("How much did you drink?", style = MaterialTheme.typography.titleLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(100, 150, 200, 250, 300, 350, 500, 750, 1000).forEach { ml ->
                        FilterChip(
                            selected = false,
                            onClick = { pickingAmount = false; onDrink(ml) },
                            label = { Text("$ml ml") },
                            leadingIcon = { Icon(Icons.Rounded.LocalDrink, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/**
 * The pond with the greeting, the glasses ring, and the buddy standing on the bank. The pond
 * fills up with the day's water, and its light follows the time of day.
 */
/** Golden "Premium" pill in the home header; opens the Shop. */
@Composable
private fun PremiumChip(onClick: () -> Unit) {
    Row(
        Modifier
            .shadow(6.dp, CircleShape, spotColor = Color(0xFFFF8F6B))
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFFFFC857), Color(0xFFFF8F6B))))
            .clickable(role = Role.Button, onClickLabel = "Open the Shop", onClick = onClick)
            .padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(Icons.Rounded.WorkspacePremium, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        Text("Premium", style = MaterialTheme.typography.labelLarge, color = Color.White)
    }
}

@Composable
private fun PondHero(status: TodayStatus, visit: Visit?, onBell: () -> Unit, onShop: () -> Unit, pet: PetState, splash: DrinkLog?, streak: Int, onStreak: () -> Unit) {
    val progress = status.totalMl.toFloat() / status.goalMl.coerceAtLeast(1)
    val clock = rememberSceneTime()
    // A sleeping buddy sleeps under the stars; otherwise the light picked in More, or the clock.
    val time = if (status.mood == Mood.SLEEPY) SceneTime.NIGHT else clock
    val dark = time == SceneTime.NIGHT || time == SceneTime.SUNSET
    val ink = if (dark) Color.White else WaterColors.Navy
    val name = LocalBuddy.current.name
    val message = remember(status.mood, status.config.messages) { MessagePacks.pick(status.mood, pack = status.config.messages) }
    var line by remember(message) { mutableStateOf(message) }
    val glass = status.settings.glassMl
    val drank = status.totalMl / glass
    val goalGlasses = (status.goalMl + glass - 1) / glass

    BoxWithConstraints(Modifier.fillMaxWidth().height(640.dp)) {
        // Never quite empty: a low pond still has some water in it.
        PondScene(Modifier.fillMaxSize(), level = 0.3f + 0.7f * progress.coerceIn(0f, 1f), time = time)

        // Header.
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(greeting(status.timeOfDay), style = MaterialTheme.typography.headlineMedium, color = ink)
                Text(subtitle(status, name), style = MaterialTheme.typography.bodyMedium, color = ink.copy(alpha = 0.85f))
                if (streak > 0) {
                    Row(
                        Modifier
                            .padding(top = 6.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = if (dark) 0.18f else 0.75f))
                            .clickable(role = Role.Button, onClickLabel = "See your stats", onClick = onStreak)
                            .padding(start = 8.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = WaterColors.Sun, modifier = Modifier.size(16.dp))
                        Text(" $streak-day streak", style = MaterialTheme.typography.labelLarge, color = ink)
                    }
                }
            }
            // Free users see a golden Premium button; subscribers get a quiet Shop icon (for Droplet packs).
            if (!status.config.premium.active) {
                PremiumChip(onShop)
            } else if (status.config.isOn(Flag.COLLECTION)) {
                IconButton(onClick = onShop) { Icon(Icons.Rounded.Storefront, contentDescription = "Shop", tint = ink) }
            }
            IconButton(onClick = onBell) {
                Icon(Icons.Rounded.NotificationsNone, contentDescription = "Reminder settings", tint = ink)
            }
        }

        // Glasses ring.
        ProgressRing(
            progress = progress,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 84.dp).size(184.dp)
                .semantics { contentDescription = "$drank of $goalGlasses glasses, ${status.totalMl} of ${status.goalMl} millilitres" },
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.LocalDrink, contentDescription = null, tint = WaterColors.Blue, modifier = Modifier.size(30.dp))
                Text("$drank / $goalGlasses", style = MaterialTheme.typography.displaySmall, color = WaterColors.BlueDeep, modifier = Modifier.bumpOn(drank))
                Text("glasses", style = MaterialTheme.typography.labelMedium, color = WaterColors.Navy)
                Text(
                    "${liters(status.totalMl)} of ${liters(status.goalMl)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = WaterColors.Navy.copy(alpha = 0.7f),
                )
            }
        }

        // The buddy stands on the near bank; tap, stroke or squish it.
        val density = LocalDensity.current
        val bank = with(density) { pondBankTop(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()).toDp() }
        val petSize = 210.dp
        val petTop = bank - petSize * 0.93f
        PetView(
            status.mood,
            Modifier.offset(x = 4.dp, y = petTop),
            size = petSize,
            state = pet,
            interactive = true,
            onPoke = { line = pokeLine(it, name) },
            fidget = true,
        )
        SpeechBubble(line, Modifier.align(Alignment.TopEnd).offset(x = (-12).dp, y = petTop + 4.dp).widthIn(max = 180.dp))
        splash?.let { FloatingAmount(it, Modifier.offset(x = 4.dp + petSize / 2 - 44.dp, y = petTop - 6.dp)) }
        // A friend's buddy came over after they nudged.
        if (visit != null) {
            val guestSize = 104.dp
            Column(
                Modifier.align(Alignment.TopEnd).offset(x = (-8).dp, y = bank - guestSize * 0.93f - 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "${visit.friendName} is visiting!",
                    style = MaterialTheme.typography.labelSmall,
                    color = WaterColors.Navy,
                    modifier = Modifier.background(Color.White.copy(alpha = 0.85f), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                )
                PetView(Mood.PLAYFUL, size = guestSize, buddy = Buddy(visit.pet, visit.friendName), interactive = true)
            }
        }
        // Soft fade from the pond into the page instead of a hard edge.
        val page = MaterialTheme.colorScheme.background
        Box(
            Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(page.copy(alpha = 0f), page))),
        )
    }
}

private fun pokeLine(move: Move, name: String): String = when (move) {
    Move.GIGGLE -> listOf("Hehe, that tickles!", "Not the belly!", "Hahaha!").random()
    Move.DIZZY -> "Whoa… too many pokes!"
    Move.SURPRISE -> "Huh? Oh, hi!"
    Move.LAUNCH -> "Wheeee!"
    else -> listOf("Boing!", "Again!", "$name loves you!").random()
}

/** "+250 ml" floating up from the buddy after a glass. */
@Composable
private fun FloatingAmount(log: DrinkLog, modifier: Modifier) {
    val rise = remember(log.id) { Animatable(0f) }
    LaunchedEffect(log.id) { rise.animateTo(1f, tween(1300)) }
    val t = rise.value
    if (t >= 1f) return
    Text(
        "+${log.amountMl} ml",
        style = MaterialTheme.typography.titleMedium,
        color = WaterColors.Blue,
        modifier = modifier
            .offset(y = (-80 * t).dp)
            .scale(if (t < 0.15f) 0.7f + 2.6f * t else 1.09f - 0.09f * t)
            .alpha(if (t < 0.15f) t / 0.15f else 1f - ((t - 0.5f) / 0.5f).coerceIn(0f, 1f))
            .background(Color.White, CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** Pops [this] a little bigger and back whenever [value] changes. */
@Composable
private fun Modifier.bumpOn(value: Int): Modifier {
    val pop = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        if (value != seen) {
            seen = value
            pop.snapTo(1.35f)
            pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.4f))
        }
    }
    return this.scale(pop.value)
}

@Composable
private fun TodayLog(logs: List<DrinkLog>, onRemove: (DrinkLog) -> Unit) {
    FrostedCard(Modifier.fillMaxWidth(), padding = 12.dp) {
        Text("Today", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 4.dp))
        Text(
            "Swipe a drink left to remove it",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        logs.forEachIndexed { i, log ->
            androidx.compose.runtime.key(log.id) { LogRow(log, onRemove) }
            if (i < logs.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

private val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())

/**
 * Removing takes a deliberate swipe, so a stray tap can never delete a drink.
 * Screen-reader users get the same action through the accessibility actions menu.
 */
@Composable
private fun LogRow(log: DrinkLog, onRemove: (DrinkLog) -> Unit) {
    SwipeToDismissBox(
        // Plain remember, not saveable: a restored row must come back un-swiped, or it would
        // count as dismissed again the moment it reappears.
        state = remember { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, positionalThreshold = { it * 0.4f }) },
        enableDismissFromStartToEnd = false,
        onDismiss = { onRemove(log) },
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Text("Remove", color = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 4.dp, vertical = 12.dp)
                .semantics { customActions = listOf(CustomAccessibilityAction("Remove") { onRemove(log); true }) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Rounded.LocalDrink, contentDescription = null, tint = WaterColors.Blue)
            Text("${log.amountMl} ml", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(
                log.loggedAt.atZone(ZoneId.systemDefault()).format(timeFormat),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun greeting(timeOfDay: TimeOfDay) = when (timeOfDay) {
    TimeOfDay.WAKE_UP, TimeOfDay.MORNING -> "Good morning!"
    TimeOfDay.AFTER_LUNCH, TimeOfDay.AFTERNOON -> "Good afternoon!"
    TimeOfDay.EVENING -> "Good evening!"
    TimeOfDay.NIGHT -> "Good night!"
}

private fun subtitle(status: TodayStatus, name: String) = when {
    status.mood == Mood.CELEBRATING || status.percent >= 100 -> "Goal reached! $name is so proud 💙"
    status.mood == Mood.SLEEPY -> "$name is resting. See you in the morning."
    status.behindSchedule -> "$name's pond is getting low."
    else -> "Keep going, you're doing great! 💙"
}

internal fun liters(ml: Int): String =
    if (ml % 1000 == 0) "${ml / 1000} L" else String.format(Locale.getDefault(), "%.1f L", ml / 1000.0)

private val dayFormat = DateTimeFormatter.ofPattern("EEE h:mm a", Locale.getDefault())

internal fun formatReminder(at: LocalDateTime): String {
    val today = LocalDateTime.now().toLocalDate()
    return when (at.toLocalDate()) {
        today -> "at ${at.format(timeFormat)}"
        today.plusDays(1) -> "tomorrow at ${at.format(timeFormat)}"
        else -> at.format(dayFormat)
    }
}
