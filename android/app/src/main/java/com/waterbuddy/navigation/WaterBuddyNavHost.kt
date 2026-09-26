package com.waterbuddy.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.waterbuddy.Routes
import com.waterbuddy.feature.today.TodayScreen
import com.waterbuddy.onboarding.OnboardingScreen
import com.waterbuddy.onboarding.ReminderHealthBanner
import com.waterbuddy.settings.SettingsScreen

@Composable
fun WaterBuddyNavHost(startDestination: String) {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = startDestination) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(onDone = {
                nav.navigate(Routes.TODAY) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
            })
        }
        composable(Routes.TODAY) {
            TodayScreen(banner = { ReminderHealthBanner() }, onOpenSettings = { nav.navigate(Routes.SETTINGS) })
        }
        composable(Routes.SETTINGS) { SettingsScreen(onBack = { nav.popBackStack() }) }
    }
}
