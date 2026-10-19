package com.waterbuddy.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.waterbuddy.Routes
import com.waterbuddy.feature.billing.PaywallScreen
import com.waterbuddy.feature.billing.ShopScreen
import com.waterbuddy.feature.ads.AdScreen
import com.waterbuddy.feature.ads.RewardedAdCard
import com.waterbuddy.feature.pet.PetPlayScreen
import com.waterbuddy.onboarding.OnboardingScreen
import com.waterbuddy.settings.GoalEditScreen
import com.waterbuddy.settings.PeekSettingsScreen
import com.waterbuddy.settings.RemindersEditScreen

/** Tabs of the main screen a link can open (the rest are screens of their own). */
private val TAB_LINKS = setOf("home", "stats", "friends", "collection", "more")

@Composable
fun WaterBuddyNavHost(
    startDestination: String,
    inviteCode: String? = null,
    onInviteHandled: () -> Unit = {},
    openTarget: String? = null,
    onOpenHandled: () -> Unit = {},
) {
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }
    // waterbuddy://open/<screen>: screens open on top of the main screen; tabs are picked by MainShell.
    LaunchedEffect(openTarget) {
        val target = openTarget ?: return@LaunchedEffect
        if (startDestination != Routes.MAIN) return@LaunchedEffect onOpenHandled()
        when (target) {
            "shop" -> nav.navigate(Routes.SHOP) { launchSingleTop = true }
            "premium" -> nav.navigate(Routes.PREMIUM) { launchSingleTop = true }
            "pet" -> nav.navigate(Routes.PET) { launchSingleTop = true }
            in TAB_LINKS -> {
                nav.popBackStack(Routes.MAIN, inclusive = false)
                return@LaunchedEffect
            }
        }
        onOpenHandled()
    }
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
                openTab = openTarget?.takeIf { it in TAB_LINKS },
                onOpenTabHandled = onOpenHandled,
            )
        }
        composable(Routes.PET) { PetPlayScreen(onBack = back) }
        composable(Routes.GOAL) { GoalEditScreen(onBack = back) }
        composable(Routes.REMINDERS) { RemindersEditScreen(onBack = back) }
        composable(Routes.PEEK) { PeekSettingsScreen(onBack = back) }
        composable(Routes.PREMIUM) { PaywallScreen(onBack = back) }
        composable(Routes.SHOP) { ShopScreen(onBack = back, onOpenPremium = { nav.navigate(Routes.PREMIUM) }, freeDroplets = { RewardedAdCard(AdScreen.SHOP) }) }
    }
}
