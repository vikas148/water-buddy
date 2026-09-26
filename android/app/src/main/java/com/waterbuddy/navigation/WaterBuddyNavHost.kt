package com.waterbuddy.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.waterbuddy.feature.today.TodayScreen
import com.waterbuddy.onboarding.OnboardingScreen

@Composable
fun WaterBuddyNavHost() {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = "onboarding") {
        composable("onboarding") { OnboardingScreen(onDone = { nav.navigate("today") }) }
        composable("today") { TodayScreen() }
    }
}
