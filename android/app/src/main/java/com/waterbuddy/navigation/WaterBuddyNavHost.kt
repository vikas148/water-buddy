package com.waterbuddy.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.waterbuddy.Routes
import com.waterbuddy.feature.billing.PaywallScreen
import com.waterbuddy.feature.billing.ShopScreen
import com.waterbuddy.feature.pet.PetPlayScreen
import com.waterbuddy.onboarding.OnboardingScreen
import com.waterbuddy.settings.GoalEditScreen
import com.waterbuddy.settings.PeekSettingsScreen
import com.waterbuddy.settings.RemindersEditScreen

@Composable
fun WaterBuddyNavHost(startDestination: String, inviteCode: String? = null, onInviteHandled: () -> Unit = {}) {
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }
    NavHost(navController = nav, startDestination = startDestination) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(onDone = {
                nav.navigate(Routes.MAIN) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
            })
        }
        composable(Routes.MAIN) {
            MainShell(
                onOpenPet = { nav.navigate(Routes.PET) },
                onOpenGoal = { nav.navigate(Routes.GOAL) },
                onOpenReminders = { nav.navigate(Routes.REMINDERS) },
                onOpenPeek = { nav.navigate(Routes.PEEK) },
                onOpenPremium = { nav.navigate(Routes.PREMIUM) },
                onOpenShop = { nav.navigate(Routes.SHOP) },
                inviteCode = inviteCode,
                onInviteHandled = onInviteHandled,
            )
        }
        composable(Routes.PET) { PetPlayScreen(onBack = back) }
        composable(Routes.GOAL) { GoalEditScreen(onBack = back) }
        composable(Routes.REMINDERS) { RemindersEditScreen(onBack = back) }
        composable(Routes.PEEK) { PeekSettingsScreen(onBack = back) }
        composable(Routes.PREMIUM) { PaywallScreen(onBack = back) }
        composable(Routes.SHOP) { ShopScreen(onBack = back, onOpenPremium = { nav.navigate(Routes.PREMIUM) }) }
    }
}
