package com.waterbuddy.feature.remind

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * Some OEMs kill background alarms aggressively. We show a per-brand hint and a deep link
 * to the right settings screen so reminders keep arriving.
 */
object BatteryOptimizationGuide {

    fun isIgnoringOptimizations(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    /** A short, brand-specific tip, or null for brands that behave well. */
    fun brandTip(): String? = when (Build.MANUFACTURER.lowercase()) {
        "xiaomi", "redmi", "poco" -> "Settings → Apps → Water Buddy → Battery saver → No restrictions, and turn on Autostart."
        "oppo", "realme", "oneplus" -> "Settings → Battery → Water Buddy → Allow background activity, and turn on Auto launch."
        "vivo", "iqoo" -> "Settings → Battery → Background power consumption → Water Buddy → Allow."
        "samsung" -> "Settings → Battery → Background usage limits → remove Water Buddy from Sleeping apps."
        "huawei", "honor" -> "Settings → Battery → App launch → Water Buddy → Manage manually, allow all."
        else -> null
    }

    /** Opens the app's own settings page, where every brand exposes battery options. */
    fun appSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    /** Opens this app's notification settings, where a blocked app can be switched back on. */
    fun notificationSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

    /** Opens the "Alarms & reminders" permission page (Android 12+). */
    fun exactAlarmSettingsIntent(context: Context): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
        } else {
            null
        }
}
