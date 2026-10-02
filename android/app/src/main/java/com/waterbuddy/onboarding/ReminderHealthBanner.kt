package com.waterbuddy.onboarding

import android.app.AlarmManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.waterbuddy.feature.pet.LocalBuddy
import com.waterbuddy.feature.remind.BatteryOptimizationGuide

private enum class Issue { NOTIFICATIONS_OFF, EXACT_ALARMS_OFF, BATTERY_RESTRICTED }

/**
 * Explains anything that would stop reminders from arriving, with a button to fix it.
 * Re-checks every time the screen resumes (e.g. coming back from Settings).
 * [includeNotifications] is false where the screen already has its own notification prompt.
 */
@Composable
fun ReminderHealthBanner(includeNotifications: Boolean = true) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }
    val issue = remember(refresh) { detect(context, includeNotifications) } ?: return

    val name = LocalBuddy.current.name
    val (text, action) = when (issue) {
        Issue.NOTIFICATIONS_OFF -> "Notifications are off, so $name can't remind you." to "Turn on"
        Issue.EXACT_ALARMS_OFF -> "Allow \"Alarms & reminders\" so reminders arrive on time." to "Allow"
        Issue.BATTERY_RESTRICTED -> (BatteryOptimizationGuide.brandTip() ?: "Battery saver may delay reminders.") to "Open settings"
    }
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text, color = MaterialTheme.colorScheme.onErrorContainer)
            TextButton(onClick = {
                val intent = when (issue) {
                    Issue.NOTIFICATIONS_OFF -> BatteryOptimizationGuide.notificationSettingsIntent(context)
                    Issue.EXACT_ALARMS_OFF -> BatteryOptimizationGuide.exactAlarmSettingsIntent(context)
                    Issue.BATTERY_RESTRICTED -> BatteryOptimizationGuide.appSettingsIntent(context)
                }
                intent?.let { runCatching { context.startActivity(it) } }
            }) { Text(action) }
        }
    }
}

private fun detect(context: Context, includeNotifications: Boolean): Issue? {
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
        return if (includeNotifications) Issue.NOTIFICATIONS_OFF else null
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        !context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    ) {
        return Issue.EXACT_ALARMS_OFF
    }
    if (BatteryOptimizationGuide.brandTip() != null && !BatteryOptimizationGuide.isIgnoringOptimizations(context)) {
        return Issue.BATTERY_RESTRICTED
    }
    return null
}
