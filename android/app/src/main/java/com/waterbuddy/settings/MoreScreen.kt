package com.waterbuddy.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.waterbuddy.BuildConfig
import com.waterbuddy.core.data.domain.History
import com.waterbuddy.core.data.domain.ObserveHistory
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.designsystem.FrostedCard
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.model.Appearance
import com.waterbuddy.core.model.Mood
import com.waterbuddy.core.model.OverlayMode
import com.waterbuddy.core.model.UserSettings
import com.waterbuddy.core.mood.GoalCalculator
import com.waterbuddy.feature.pet.PetView
import com.waterbuddy.feature.remind.BatteryOptimizationGuide
import com.waterbuddy.feature.today.stats.Achievements
import com.waterbuddy.onboarding.ReminderHealthBanner
import com.waterbuddy.onboarding.liters
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class MoreViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    observeHistory: ObserveHistory,
) : ViewModel() {
    val settings: StateFlow<UserSettings?> = settingsRepository.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val history: StateFlow<History?> = observeHistory().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val appearance: StateFlow<Appearance> = settingsRepository.appearance.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Appearance.SYSTEM)

    fun setAppearance(value: Appearance) {
        viewModelScope.launch { settingsRepository.setAppearance(value) }
    }
}

private val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())

@Composable
fun MoreScreen(
    onOpenGoal: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenPeek: () -> Unit,
    onOpenPet: () -> Unit,
    viewModel: MoreViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val appearance by viewModel.appearance.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val s = settings ?: return

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        ProfileCard(history, onOpenPet)
        ReminderHealthBanner()

        FrostedCard(Modifier.fillMaxWidth(), padding = 4.dp) {
            SettingRow(Icons.Rounded.Flag, WaterColors.Blue, "Daily goal", liters(GoalCalculator.dailyGoalMl(s)), onOpenGoal)
            Divider()
            SettingRow(Icons.Rounded.Schedule, WaterColors.Sun, "Reminders", "${s.wakeTime.format(timeFormat)} – ${s.sleepTime.format(timeFormat)}", onOpenReminders)
            Divider()
            SettingRow(
                Icons.Rounded.Visibility,
                WaterColors.Leaf,
                "Peeking pet",
                when (s.overlayMode) {
                    OverlayMode.OFF -> "Off"
                    OverlayMode.REMINDER_ONLY -> "At reminders"
                    OverlayMode.ALWAYS_PEEK -> "Always"
                },
                onOpenPeek,
            )
            Divider()
            SettingRow(Icons.Rounded.Notifications, WaterColors.Heart, "Notifications", "", onClick = {
                runCatching { context.startActivity(BatteryOptimizationGuide.notificationSettingsIntent(context)) }
            })
            Divider()
            SettingRow(Icons.Rounded.Pets, Color(0xFF8E6BD8), "Play with Olli", "", onOpenPet)
        }

        FrostedCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconBadge(Icons.Rounded.DarkMode, WaterColors.Navy)
                Text("Appearance", style = MaterialTheme.typography.titleSmall)
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                val options = listOf(Appearance.SYSTEM to "System", Appearance.LIGHT to "Light", Appearance.DARK to "Dark")
                options.forEachIndexed { i, (value, label) ->
                    SegmentedButton(selected = appearance == value, onClick = { viewModel.setAppearance(value) }, shape = SegmentedButtonDefaults.itemShape(i, options.size)) {
                        Text(label)
                    }
                }
            }
        }

        Text(
            "Water Buddy ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ProfileCard(history: History?, onOpenPet: () -> Unit) {
    val streak = history?.currentStreak ?: 0
    val best = history?.bestStreak ?: 0
    val next = Achievements.firstOrNull { it.days > best }
    FrostedCard(Modifier.fillMaxWidth().clickable(onClick = onOpenPet)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFFDDF1FB)), contentAlignment = Alignment.Center) {
                PetView(Mood.HAPPY, size = 60.dp, animated = false)
            }
            Column(Modifier.weight(1f)) {
                Text("Olli", style = MaterialTheme.typography.titleLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = WaterColors.Sun, modifier = Modifier.size(18.dp))
                    Text(" $streak-day streak", style = MaterialTheme.typography.bodyMedium)
                }
                if (next != null) {
                    Text(
                        "${next.days - maxOf(streak, 0)} more days to reach ${next.title}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingRow(icon: ImageVector, tint: Color, title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconBadge(icon, tint)
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun IconBadge(icon: ImageVector, tint: Color) {
    Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Divider() = HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
