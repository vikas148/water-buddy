package com.waterbuddy.navigation

import com.waterbuddy.core.designsystem.SceneTime
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.waterbuddy.core.designsystem.FrostedCard
import com.waterbuddy.core.designsystem.PondScene
import com.waterbuddy.core.model.Mood
import androidx.compose.runtime.LaunchedEffect
import com.waterbuddy.core.data.config.Flag
import com.waterbuddy.feature.pet.CollectionScreen
import com.waterbuddy.feature.pet.PetView
import com.waterbuddy.feature.social.FriendsScreen
import com.waterbuddy.feature.today.TodayScreen
import com.waterbuddy.feature.today.stats.StatsScreen
import com.waterbuddy.config.MaintenanceStrip
import com.waterbuddy.config.PremiumGiftDialog
import com.waterbuddy.config.RemoteConfigViewModel
import com.waterbuddy.country.CountryPrompt
import androidx.activity.compose.LocalActivity
import com.waterbuddy.feature.ads.AdBanner
import com.waterbuddy.feature.ads.AdScreen
import com.waterbuddy.feature.ads.AdsStarter
import com.waterbuddy.feature.ads.AdsViewModel
import com.waterbuddy.feature.ads.RewardedAdCard
import com.waterbuddy.onboarding.ReminderHealthBanner
import com.waterbuddy.settings.MoreScreen

enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home),
    STATS("Stats", Icons.Rounded.BarChart),
    FRIENDS("Friends", Icons.Rounded.People),
    COLLECTION("Collection", Icons.Rounded.Pets),
    MORE("More", Icons.Rounded.Menu),
}

@Composable
fun MainShell(
    onOpenPet: () -> Unit,
    onOpenGoal: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenPeek: () -> Unit,
    onOpenPremium: () -> Unit,
    onOpenShop: () -> Unit,
    inviteCode: String? = null,
    onInviteHandled: () -> Unit = {},
    openTab: String? = null,
    onOpenTabHandled: () -> Unit = {},
    configViewModel: RemoteConfigViewModel = hiltViewModel(),
) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    // A link or campaign push that opens a tab.
    LaunchedEffect(openTab) {
        val target = Tab.entries.firstOrNull { it.name.equals(openTab, ignoreCase = true) } ?: return@LaunchedEffect
        tab = target
        onOpenTabHandled()
    }
    val config by configViewModel.config.collectAsStateWithLifecycle()
    val maintenance = config.maintenanceMessage
    // Koi's thank-you for joining the waitlist early (once).
    PremiumGiftDialog()
    // Accounts from before sign-up asked for it: where do you live? (once)
    CountryPrompt()
    // Ad consent (where the law asks for it) and the ad SDK, only once this user has ads.
    AdsStarter()
    val ads: AdsViewModel = hiltViewModel()
    val activity = LocalActivity.current
    val friendsOn = config.isOn(Flag.FRIENDS)
    // An invite link opens Friends with the code filled in.
    LaunchedEffect(inviteCode, friendsOn) {
        if (inviteCode != null) {
            if (friendsOn) tab = Tab.FRIENDS else onInviteHandled()
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            maintenance?.let { MaintenanceStrip(it) }
            // Below the strip, the tabs don't need to leave room for the status bar themselves.
            Box(Modifier.weight(1f).then(if (maintenance != null) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)) {
                when (tab) {
                    Tab.HOME -> TodayScreen(
                        banner = { ReminderHealthBanner() },
                        onOpenPet = onOpenPet,
                        onOpenReminders = onOpenReminders,
                        onOpenShop = onOpenShop,
                        onOpenStats = { tab = Tab.STATS },
                        onDrinkLogged = { activity?.let(ads::onDrinkLogged) },
                        footer = { AdBanner(AdScreen.HOME) },
                    )
                    Tab.STATS -> StatsScreen(onOpenPremium = onOpenPremium, footer = { AdBanner(AdScreen.STATS) })
                    // Both are switched on from the admin panel (Feature launches).
                    Tab.FRIENDS -> if (friendsOn) {
                        FriendsScreen(inviteCode = inviteCode, onInviteHandled = onInviteHandled, footer = { AdBanner(AdScreen.FRIENDS) })
                    } else {
                        ComingSoon(
                            title = "Friends are coming soon",
                            body = "Add friends by code, send gentle nudges, and see how everyone's day is going.",
                            icon = Icons.Rounded.People,
                        )
                    }
                    Tab.COLLECTION -> if (config.isOn(Flag.COLLECTION)) {
                        CollectionScreen(
                            onOpenPremium = onOpenPremium,
                            onOpenShop = onOpenShop,
                            freeDroplets = { RewardedAdCard(AdScreen.COLLECTION) },
                            footer = { AdBanner(AdScreen.COLLECTION) },
                        )
                    } else {
                        ComingSoon(
                            title = "Collection is coming soon",
                            body = "Earn Droplets for every glass and adopt new water buddies like Froggy and Ducky.",
                            icon = Icons.AutoMirrored.Rounded.ListAlt,
                        )
                    }
                    Tab.MORE -> MoreScreen(onOpenGoal = onOpenGoal, onOpenReminders = onOpenReminders, onOpenPeek = onOpenPeek, onOpenPet = onOpenPet, onOpenPremium = onOpenPremium, onOpenShop = onOpenShop)
                }
            }
        }
    }
}

/** Placeholder tab for features planned in v1.1 (see the roadmap in the build guide). */
@Composable
private fun ComingSoon(title: String, body: String, icon: ImageVector) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PondScene(Modifier.fillMaxWidth().height(360.dp), time = SceneTime.DAY)
        Column(
            Modifier.fillMaxSize().statusBarsPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PetView(Mood.PLAYFUL, Modifier.padding(top = 120.dp), size = 190.dp)
            FrostedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
