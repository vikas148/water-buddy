package com.waterbuddy.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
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
import com.waterbuddy.core.designsystem.FrostedCard
import com.waterbuddy.core.designsystem.PondScene
import com.waterbuddy.core.model.Mood
import com.waterbuddy.feature.pet.PetView
import com.waterbuddy.feature.today.TodayScreen
import com.waterbuddy.feature.today.stats.StatsScreen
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
) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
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
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                Tab.HOME -> TodayScreen(banner = { ReminderHealthBanner() }, onOpenPet = onOpenPet, onOpenReminders = onOpenReminders)
                Tab.STATS -> StatsScreen()
                Tab.FRIENDS -> ComingSoon(
                    title = "Friends are coming soon",
                    body = "Add friends by code, send gentle nudges, and share a pond that stays full only when you both drink.",
                    icon = Icons.Rounded.People,
                )
                Tab.COLLECTION -> ComingSoon(
                    title = "Collection is coming soon",
                    body = "Earn Droplets for every glass, adopt new water buddies like Froggy and Luna, and decorate your pond.",
                    icon = Icons.AutoMirrored.Rounded.ListAlt,
                )
                Tab.MORE -> MoreScreen(onOpenGoal = onOpenGoal, onOpenReminders = onOpenReminders, onOpenPeek = onOpenPeek, onOpenPet = onOpenPet)
            }
        }
    }
}

/** Placeholder tab for features planned in v1.1 (see the roadmap in the build guide). */
@Composable
private fun ComingSoon(title: String, body: String, icon: ImageVector) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PondScene(Modifier.fillMaxWidth().height(360.dp), waterTop = 0.72f)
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
