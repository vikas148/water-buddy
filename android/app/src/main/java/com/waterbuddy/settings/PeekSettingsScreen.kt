package com.waterbuddy.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.waterbuddy.core.model.Mood
import com.waterbuddy.core.model.OverlayMode
import com.waterbuddy.core.model.PeekEdge
import com.waterbuddy.core.model.PeekSize
import com.waterbuddy.feature.pet.LocalBuddy
import com.waterbuddy.feature.pet.PetView
import com.waterbuddy.onboarding.ReminderHealthBanner

@Composable
fun PeekSettingsScreen(onBack: () -> Unit, viewModel: PeekSettingsViewModel = hiltViewModel()) {
    val mode by viewModel.overlayMode.collectAsStateWithLifecycle()
    val edge by viewModel.peekEdge.collectAsStateWithLifecycle()
    val size by viewModel.peekSize.collectAsStateWithLifecycle()
    val available by viewModel.available.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var canDrawOverlays by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    LifecycleResumeEffect(Unit) {
        val granted = Settings.canDrawOverlays(context)
        if (granted && !canDrawOverlays) viewModel.refreshPeek() // just came back from granting it
        canDrawOverlays = granted
        onPauseOrDispose { }
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Back") }
            Text("Peeking pet", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        }
        ReminderHealthBanner()

        val name = LocalBuddy.current.name
        PeekPreview(edge, size)
        Text(
            "$name can peek from the edge of your screen while you use other apps, and does a little move now and then. " +
                "Tap $name for quick actions (like logging a glass), and drag to move $name to another edge.",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (!available) {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(
                    "Peeking is paused for everyone for now while we make it better. $name will be back at the screen edge soon.",
                    modifier = Modifier.padding(16.dp),
                )
            }
            return@Column
        }
        Choice(
            "Show $name",
            listOf(OverlayMode.OFF to "Off", OverlayMode.REMINDER_ONLY to "At reminders", OverlayMode.ALWAYS_PEEK to "Always"),
            mode,
            viewModel::setOverlayMode,
        )
        if (mode != OverlayMode.OFF && !canDrawOverlays) {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "To peek over other apps, Water Buddy needs the \"Display over other apps\" permission. " +
                            "Tap Allow, find Water Buddy in the list and switch it on.",
                    )
                    Button(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
                            )
                        }
                    }) { Text("Allow") }
                }
            }
        }
        if (mode != OverlayMode.OFF) {
            Choice("Size", listOf(PeekSize.SMALL to "Small", PeekSize.MEDIUM to "Medium", PeekSize.LARGE to "Large"), size, viewModel::setPeekSize)
            Choice("Edge", listOf(PeekEdge.LEFT to "Left", PeekEdge.RIGHT to "Right", PeekEdge.BOTTOM to "Bottom"), edge, viewModel::setPeekEdge)
        }
        Text(
            "$name sleeps while your phone is locked (so it uses no battery) and waves when you unlock it. " +
                "It also hides during calls and when another app is full screen. Need a break? Tap $name and choose Hide, or use the notification.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun <T> Choice(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, (value, label) ->
                SegmentedButton(
                    selected = selected == value,
                    onClick = { onSelect(value) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                ) { Text(label) }
            }
        }
    }
}

/** Shows what the feature looks like (with the chosen size and edge) before asking for the permission. */
@Composable
private fun PeekPreview(edge: PeekEdge, size: PeekSize) {
    val pet = size.petDp.dp
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        val align = when (edge) {
            PeekEdge.LEFT -> Alignment.CenterStart
            PeekEdge.RIGHT -> Alignment.CenterEnd
            PeekEdge.BOTTOM -> Alignment.BottomCenter
        }
        Box(Modifier.height(120.dp).fillMaxWidth().clipToBounds(), contentAlignment = align) {
            // Same share of the buddy shows as over other apps: most of the face, the rest behind the edge.
            val hidden = if (edge == PeekEdge.BOTTOM) pet * 0.45f else pet * 0.3f
            val shift = when (edge) {
                PeekEdge.LEFT -> Modifier.offset(x = -hidden)
                PeekEdge.RIGHT -> Modifier.offset(x = hidden)
                PeekEdge.BOTTOM -> Modifier.offset(y = hidden)
            }
            PetView(Mood.HAPPY, shift, size = pet, animated = false)
        }
    }
}
