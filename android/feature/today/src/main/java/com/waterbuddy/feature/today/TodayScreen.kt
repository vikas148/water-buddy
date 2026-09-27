package com.waterbuddy.feature.today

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
    viewModel: TodayViewModel = hiltViewModel(),
) {
    val status by viewModel.status.collectAsStateWithLifecycle()
    val nextReminder by viewModel.nextReminder.collectAsStateWithLifecycle()
    val visit by viewModel.visit.collectAsStateWithLifecycle()
    val buddyName = LocalBuddy.current.name
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var celebrating by remember { mutableStateOf<DrinkLog?>(null) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is TodayEvent.Logged -> celebrating = event.log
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
            onRemove = onRemove,
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(8.dp))
        celebrating?.let { log ->
            DrinkCelebration(log.amountMl, onDismiss = {
                celebrating = null
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar("You're amazing! $buddyName is so happy 💙", actionLabel = "Undo", duration = SnackbarDuration.Short)
                    if (result == SnackbarResult.ActionPerformed) viewModel.remove(log)
                }
            })
        }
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
    onRemove: (DrinkLog) -> Unit,
) {
    val glass = status.settings.glassMl
    var pickingAmount by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PondHero(status, visit, onBell)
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

/** The pond scene with the greeting, the glasses ring and Olli floating at the water line. */
@Composable
private fun PondHero(status: TodayStatus, visit: Visit?, onBell: () -> Unit) {
    val progress = status.totalMl.toFloat() / status.goalMl.coerceAtLeast(1)
    // Empty pond sits low; a full pond reaches up toward the ring.
    val waterTop = 0.88f - 0.24f * progress.coerceIn(0f, 1f)
    val night = status.timeOfDay == TimeOfDay.NIGHT
    val message = remember(status.mood, status.config.messages) { MessagePacks.pick(status.mood, pack = status.config.messages) }
    val glass = status.settings.glassMl
    val drank = status.totalMl / glass
    val goalGlasses = (status.goalMl + glass - 1) / glass

    BoxWithConstraints(Modifier.fillMaxWidth().height(560.dp)) {
        val heroHeight = maxHeight
        PondScene(Modifier.fillMaxSize(), waterTop = waterTop, night = night)

        // Header.
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(greeting(status.timeOfDay), style = MaterialTheme.typography.headlineMedium, color = if (night) Color.White else WaterColors.Navy)
                Text(subtitle(status, LocalBuddy.current.name), style = MaterialTheme.typography.bodyMedium, color = if (night) Color.White.copy(alpha = 0.85f) else WaterColors.Navy.copy(alpha = 0.75f))
            }
            IconButton(onClick = onBell) {
                Icon(Icons.Rounded.NotificationsNone, contentDescription = "Reminder settings", tint = if (night) Color.White else WaterColors.Navy)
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
                Text("$drank / $goalGlasses", style = MaterialTheme.typography.displaySmall, color = WaterColors.BlueDeep)
                Text("glasses", style = MaterialTheme.typography.labelMedium, color = WaterColors.Navy)
                Text(
                    "${liters(status.totalMl)} of ${liters(status.goalMl)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = WaterColors.Navy.copy(alpha = 0.7f),
                )
            }
        }

        // Olli floats at the surface; the front water covers the lower body.
        val petSize = 168.dp
        val surfaceY = heroHeight * waterTop
        val petTop = surfaceY - petSize * 0.62f
        PetView(status.mood, Modifier.offset(x = 12.dp, y = petTop), size = petSize)
        SpeechBubble(
            message,
            Modifier.offset(x = 170.dp, y = petTop - 6.dp).widthIn(max = 190.dp),
        )
        // A friend's buddy came over after they nudged.
        if (visit != null) {
            val guestSize = 76.dp
            Column(
                Modifier.align(Alignment.TopEnd).offset(x = (-12).dp, y = surfaceY - guestSize * 0.62f - 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "${visit.friendName} is visiting!",
                    style = MaterialTheme.typography.labelSmall,
                    color = WaterColors.Navy,
                    modifier = Modifier.background(Color.White.copy(alpha = 0.85f), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                )
                PetView(Mood.PLAYFUL, size = guestSize, buddy = Buddy(visit.pet, visit.friendName))
            }
        }
        FrontWater(Modifier.fillMaxWidth().height(heroHeight - surfaceY + 2.dp).align(Alignment.BottomCenter), night)
        // Soft fade from the pond into the page instead of a hard edge.
        val page = MaterialTheme.colorScheme.background
        Box(
            Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(page.copy(alpha = 0f), page))),
        )
    }
}

/** Translucent water in front of Olli so Olli looks like they're sitting in the pond. */
@Composable
private fun FrontWater(modifier: Modifier, night: Boolean) {
    Canvas(modifier) {
        val top = size.height * 0.0f
        val path = Path().apply {
            moveTo(0f, size.height)
            lineTo(0f, top + 6f)
            val steps = 24
            for (i in 0..steps) {
                val x = size.width * i / steps
                lineTo(x, top + 6f + 5f * sin(i / steps.toFloat() * 4 * PI.toFloat()))
            }
            lineTo(size.width, size.height)
            close()
        }
        // Clear near the surface so Olli's belly stays visible, deeper blue further down.
        val colors = if (night) {
            listOf(Color(0x334F8FC4), Color(0x99285A8A), Color(0xDD173E68))
        } else {
            listOf(Color(0x2E7FD8F5), Color(0x8842AEE3), Color(0xDD2386C4))
        }
        drawPath(path, Brush.verticalGradient(colors))
        drawLine(Color.White.copy(alpha = 0.6f), Offset(0f, top + 6f), Offset(size.width, top + 6f), strokeWidth = 3f)
    }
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
