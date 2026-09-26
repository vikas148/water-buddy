package com.waterbuddy.feature.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.TextButton
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.waterbuddy.core.data.domain.TodayStatus
import com.waterbuddy.core.model.DrinkLog
import com.waterbuddy.core.model.TimeOfDay
import com.waterbuddy.core.mood.MessagePacks
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

/**
 * Pond screen. [banner] is a slot for app-level notices (e.g. reminders are blocked),
 * so this feature doesn't need to know about permissions.
 */
@Composable
fun TodayScreen(
    banner: @Composable () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    viewModel: TodayViewModel = hiltViewModel(),
) {
    val status by viewModel.status.collectAsStateWithLifecycle()
    val current = status
    if (current == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // Removing is one tap, so always offer a way back instead of asking "are you sure?".
    val onRemove: (DrinkLog) -> Unit = { log ->
        viewModel.remove(log)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar("Removed ${log.amountMl} ml", actionLabel = "Undo", duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) viewModel.restore(log)
        }
    }
    Box(Modifier.fillMaxSize()) {
        TodayContent(current, banner, onAdd = viewModel::add, onRemove = onRemove, onOpenSettings = onOpenSettings)
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
    }
}

@Composable
private fun TodayContent(
    status: TodayStatus,
    banner: @Composable () -> Unit,
    onAdd: (Int) -> Unit,
    onRemove: (DrinkLog) -> Unit,
    onOpenSettings: () -> Unit,
) {
    // Keep the same line until the mood changes, instead of reshuffling every minute.
    val message = remember(status.mood) { MessagePacks.pick(status.mood) }
    val glass = status.settings.glassMl

    LazyColumn(
        modifier = Modifier.fillMaxSize().safeDrawingPadding(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    greeting(status.timeOfDay),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = onOpenSettings) { Text("Settings") }
            }
        }
        item { banner() }
        item {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(message, modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }
        item {
            Pond(status.percent, status.mood, Modifier.fillMaxWidth().height(320.dp))
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${status.totalMl} / ${status.goalMl} ml", style = MaterialTheme.typography.titleLarge)
                    Text("${status.percent}%", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                }
                LinearProgressIndicator(
                    progress = { (status.percent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(10.dp),
                )
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = { onAdd(150) }, Modifier.weight(1f)) { Text("+150 ml") }
                Button(onClick = { onAdd(glass) }, Modifier.weight(1.3f)) { Text("+$glass ml") }
                FilledTonalButton(onClick = { onAdd(500) }, Modifier.weight(1f)) { Text("+500 ml") }
            }
        }
        if (status.logs.isNotEmpty()) {
            item {
                Column {
                    Text("Today", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Swipe a drink left to remove it",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(status.logs, key = { it.id }) { log ->
                LogRow(log, onRemove)
                HorizontalDivider()
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

private val timeFormat = DateTimeFormatter.ofPattern("h:mm a")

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
                .padding(vertical = 14.dp)
                .semantics {
                    customActions = listOf(CustomAccessibilityAction("Remove") { onRemove(log); true })
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
    TimeOfDay.WAKE_UP, TimeOfDay.MORNING -> "Good morning"
    TimeOfDay.AFTER_LUNCH, TimeOfDay.AFTERNOON -> "Good afternoon"
    TimeOfDay.EVENING -> "Good evening"
    TimeOfDay.NIGHT -> "Good night"
}
