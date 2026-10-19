package com.waterbuddy.settings

import androidx.activity.compose.LocalActivity
import com.waterbuddy.account.GoogleSignIn
import com.waterbuddy.account.GoogleSignInOutcome
import com.waterbuddy.onboarding.GoogleButton

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Switch
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import android.content.Intent
import com.waterbuddy.config.WAITLIST_GIFT
import com.waterbuddy.config.giftEnds
import com.waterbuddy.country.CountryPickerSheet
import com.waterbuddy.feature.ads.AdBanner
import com.waterbuddy.feature.ads.AdPrivacyChoices
import com.waterbuddy.feature.ads.AdScreen
import com.waterbuddy.country.CountryViewModel
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.country.Countries
import com.waterbuddy.core.data.config.Flag
import com.waterbuddy.core.data.config.RemoteConfig
import com.waterbuddy.core.data.domain.DeleteAccount
import com.waterbuddy.core.data.domain.SignOut
import com.waterbuddy.core.data.domain.History
import com.waterbuddy.core.network.AuthSession
import com.waterbuddy.core.data.domain.ObserveHistory
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.designsystem.FrostedCard
import com.waterbuddy.core.designsystem.PondTheme
import com.waterbuddy.core.designsystem.PondThemeSwatch
import com.waterbuddy.core.designsystem.SceneTime
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.model.Appearance
import com.waterbuddy.core.model.Mood
import com.waterbuddy.core.model.OverlayMode
import com.waterbuddy.core.model.UserSettings
import com.waterbuddy.core.mood.GoalCalculator
import com.waterbuddy.feature.pet.LocalBuddy
import com.waterbuddy.feature.pet.PetView
import com.waterbuddy.feature.remind.BatteryOptimizationGuide
import com.waterbuddy.feature.today.stats.Achievements
import com.waterbuddy.onboarding.ReminderHealthBanner
import com.waterbuddy.onboarding.liters
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class MoreViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    observeHistory: ObserveHistory,
    configRepository: ConfigRepository,
    private val deleteAccount: DeleteAccount,
    private val signOut: SignOut,
    private val session: AuthSession,
    private val google: GoogleSignIn,
) : ViewModel() {
    /** The Google account, or null for a guest. */
    private val _account = MutableStateFlow(if (session.hasGoogleAccount) session.email else null)
    val account: StateFlow<String?> = _account

    sealed interface Linking {
        data object Idle : Linking
        data object Working : Linking
        data class Done(val message: String) : Linking
        data class Failed(val message: String) : Linking
    }

    private val _linking = MutableStateFlow<Linking>(Linking.Idle)
    val linking: StateFlow<Linking> = _linking

    /** A guest signs up with Google: this phone's pond is kept (or a pond already on that account comes back). */
    fun linkGoogle(activity: android.app.Activity) {
        if (_linking.value == Linking.Working) return
        _linking.value = Linking.Working
        viewModelScope.launch {
            _linking.value = when (val r = google.signIn(activity)) {
                is GoogleSignInOutcome.SignedIn -> {
                    _account.value = r.email ?: session.email
                    Linking.Done(if (r.restored) "Welcome back! Your pond from that account is here." else "Your pond is now saved to ${r.email ?: "your Google account"}.")
                }
                GoogleSignInOutcome.Cancelled -> Linking.Idle
                is GoogleSignInOutcome.Failed -> Linking.Failed(r.message)
            }
        }
    }

    val config: StateFlow<RemoteConfig> = configRepository.config

    sealed interface Deletion {
        data object Idle : Deletion
        data object Working : Deletion
        data object Done : Deletion
        data class Failed(val message: String) : Deletion
    }

    private val _deletion = MutableStateFlow<Deletion>(Deletion.Idle)
    val deletion: StateFlow<Deletion> = _deletion

    fun deleteAccount() {
        _deletion.value = Deletion.Working
        viewModelScope.launch {
            _deletion.value = try {
                deleteAccount.invoke()
                Deletion.Done
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Deletion.Failed(
                    if (e is IOException) "Couldn't reach Water Buddy. Check your internet connection and try again."
                    else "Something went wrong. Please try again in a bit.",
                )
            }
        }
    }

    fun dismissDeletionError() {
        _deletion.value = Deletion.Idle
    }

    sealed interface Leaving {
        data object Idle : Leaving
        data object Working : Leaving
        /** Some drinks couldn't be saved to the server (no connection); signing out now loses them. */
        data class Unsaved(val count: Int) : Leaving
        data object Done : Leaving
        data class Failed(val message: String) : Leaving
    }

    private val _leaving = MutableStateFlow<Leaving>(Leaving.Idle)
    val leaving: StateFlow<Leaving> = _leaving

    /** Signs out of Google on this phone; the pond stays on the account. [force]: even with unsaved drinks. */
    fun signOut(force: Boolean = false) {
        if (_leaving.value == Leaving.Working) return
        _leaving.value = Leaving.Working
        viewModelScope.launch {
            _leaving.value = try {
                signOut.invoke(force)
                google.forgetAccount()
                Leaving.Done
            } catch (e: SignOut.UnsavedDrinks) {
                Leaving.Unsaved(e.count)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Leaving.Failed("Something went wrong. Please try again in a bit.")
            }
        }
    }

    fun dismissSignOut() {
        _leaving.value = Leaving.Idle
    }

    val settings: StateFlow<UserSettings?> = settingsRepository.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val history: StateFlow<History?> = observeHistory().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val appearance: StateFlow<Appearance> = settingsRepository.appearance.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Appearance.SYSTEM)

    fun setAppearance(value: Appearance) {
        viewModelScope.launch { settingsRepository.setAppearance(value) }
    }

    val pondLight: StateFlow<SceneTime?> = settingsRepository.pondLight
        .map { name -> SceneTime.entries.firstOrNull { it.name == name } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setPondLight(light: SceneTime?) {
        viewModelScope.launch { settingsRepository.setPondLight(light?.name) }
    }

    val soundEffects: StateFlow<Boolean> = settingsRepository.soundEffects.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setSoundEffects(on: Boolean) {
        viewModelScope.launch { settingsRepository.setSoundEffects(on) }
    }

    /** The picked seasonal pond (the app shows it only while Premium is on). */
    val pondTheme: StateFlow<PondTheme> = settingsRepository.pondTheme
        .map { name -> PondTheme.entries.firstOrNull { it.name == name } ?: PondTheme.DEFAULT }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PondTheme.DEFAULT)

    fun setPondTheme(theme: PondTheme) {
        viewModelScope.launch { settingsRepository.setPondTheme(theme.name) }
    }
}

private val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())

@Composable
fun MoreScreen(
    onOpenGoal: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenPeek: () -> Unit,
    onOpenPet: () -> Unit,
    onOpenPremium: () -> Unit,
    onOpenShop: () -> Unit = {},
    viewModel: MoreViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val appearance by viewModel.appearance.collectAsStateWithLifecycle()
    val config by viewModel.config.collectAsStateWithLifecycle()
    val deletion by viewModel.deletion.collectAsStateWithLifecycle()
    val leaving by viewModel.leaving.collectAsStateWithLifecycle()
    val pondTheme by viewModel.pondTheme.collectAsStateWithLifecycle()
    val sounds by viewModel.soundEffects.collectAsStateWithLifecycle()
    val light by viewModel.pondLight.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Start over at sign-up in a fresh task once everything is gone from the phone.
    LaunchedEffect(deletion, leaving) {
        if (deletion == MoreViewModel.Deletion.Done || leaving == MoreViewModel.Leaving.Done) {
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
        }
    }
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
        AccountCard(viewModel)
        PremiumCard(
            config.premium.active,
            onOpenPremium,
            onOpenShop,
            gift = config.premium.takeIf { it.active && it.gift == WAITLIST_GIFT }?.let { p -> "Your free month for joining early" + (p.giftEnds()?.let { ", until $it" } ?: "") },
        )
        ReminderHealthBanner()

        FrostedCard(Modifier.fillMaxWidth(), padding = 4.dp) {
            SettingRow(Icons.Rounded.Flag, WaterColors.Blue, "Daily goal", liters(GoalCalculator.dailyGoalMl(s, config.goal)), onOpenGoal)
            Divider()
            SettingRow(Icons.Rounded.Schedule, WaterColors.Sun, "Reminders", "${s.wakeTime.format(timeFormat)} – ${s.sleepTime.format(timeFormat)}", onOpenReminders)
            Divider()
            CountryRow()
            // Hidden while the admin panel has the feature turned off.
            if (config.isOn(Flag.PEEK_OVERLAY)) {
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
            }
            Divider()
            SettingRow(Icons.Rounded.Notifications, WaterColors.Heart, "Notifications", "", onClick = {
                runCatching { context.startActivity(BatteryOptimizationGuide.notificationSettingsIntent(context)) }
            })
            Divider()
            SettingRow(Icons.Rounded.Pets, Color(0xFF8E6BD8), "Play with ${LocalBuddy.current.name}", "", onOpenPet)
            Divider()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconBadge(Icons.Rounded.MusicNote, WaterColors.Sun)
                Text("Sound effects", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Switch(checked = sounds, onCheckedChange = viewModel::setSoundEffects)
            }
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

        PondThemePicker(
            selected = if (config.premium.active) pondTheme else PondTheme.DEFAULT,
            premium = config.premium.active,
            light = light,
            onPick = { t -> if (config.premium.active || t == PondTheme.DEFAULT) viewModel.setPondTheme(t) else onOpenPremium() },
            onPickLight = viewModel::setPondLight,
        )

        DeleteAccountSection(deletion, onDelete = viewModel::deleteAccount, onDismissError = viewModel::dismissDeletionError)
        AdPrivacyChoices()
        AdBanner(AdScreen.MORE)

        Text(
            "Water Buddy ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Signed in with Google, or a guest with a way to sign up. */
@Composable
private fun AccountCard(viewModel: MoreViewModel) {
    val account by viewModel.account.collectAsStateWithLifecycle()
    val linking by viewModel.linking.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    FrostedCard(Modifier.fillMaxWidth()) {
        val email = account
        if (email != null) {
            Text("Signed in with Google", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(email, style = MaterialTheme.typography.titleMedium)
            Text(
                "Your pond, buddies and history are saved. Sign in with this account on a new phone to get them back.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            SignOutButton(viewModel)
        } else {
            Text("You're using Water Buddy as a guest", style = MaterialTheme.typography.titleSmall)
            Text(
                "Sign up with Google to keep your pond safe and use it on another phone. Everything here stays.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
            )
            GoogleButton(working = linking == MoreViewModel.Linking.Working, onClick = { activity?.let(viewModel::linkGoogle) }, label = "Sign up with Google")
        }
        when (val l = linking) {
            is MoreViewModel.Linking.Done -> Text(l.message, style = MaterialTheme.typography.bodySmall, color = WaterColors.Leaf, modifier = Modifier.padding(top = 8.dp))
            is MoreViewModel.Linking.Failed -> Text(l.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
            else -> Unit
        }
    }
}

/** "Sign out", after asking; warns first if some drinks aren't on the server yet. */
@Composable
private fun SignOutButton(viewModel: MoreViewModel) {
    val leaving by viewModel.leaving.collectAsStateWithLifecycle()
    var confirming by remember { mutableStateOf(false) }
    val working = leaving == MoreViewModel.Leaving.Working
    OutlinedButton(onClick = { confirming = true }, enabled = !working, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(if (working) "  Signing out…" else "  Sign out")
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Sign out?") },
            text = { Text("Your pond stays saved to your Google account. Sign in again any time to get it back.") },
            confirmButton = { TextButton(onClick = { confirming = false; viewModel.signOut() }) { Text("Sign out") } },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
        )
    }
    when (val l = leaving) {
        is MoreViewModel.Leaving.Unsaved -> AlertDialog(
            onDismissRequest = viewModel::dismissSignOut,
            title = { Text("Some drinks aren't saved yet") },
            text = {
                Text(
                    (if (l.count == 1) "1 drink isn't" else "${l.count} drinks aren't") +
                        " saved to your account yet, because there's no connection. If you sign out now, they're lost. " +
                        "Connect to the internet and try again to keep them.",
                )
            },
            confirmButton = { TextButton(onClick = viewModel::dismissSignOut) { Text("Wait") } },
            dismissButton = {
                TextButton(onClick = { viewModel.signOut(force = true) }) { Text("Sign out anyway", color = MaterialTheme.colorScheme.error) }
            },
        )
        is MoreViewModel.Leaving.Failed -> AlertDialog(
            onDismissRequest = viewModel::dismissSignOut,
            title = { Text("Couldn't sign out") },
            text = { Text(l.message) },
            confirmButton = { TextButton(onClick = viewModel::dismissSignOut) { Text("OK") } },
        )
        else -> Unit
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
                Text(LocalBuddy.current.name, style = MaterialTheme.typography.titleLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = WaterColors.Sun, modifier = Modifier.size(18.dp))
                    Text(" $streak-day streak", style = MaterialTheme.typography.bodyMedium)
                }
                if (next != null) {
                    Text(
                        "${next.days - maxOf(streak, 0)} more days to earn the ${next.title} badge",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PremiumCard(active: Boolean, onClick: () -> Unit, onOpenShop: () -> Unit, gift: String? = null) {
    FrostedCard(Modifier.fillMaxWidth(), padding = 4.dp) {
        SettingRow(
            Icons.Rounded.AutoAwesome,
            WaterColors.Sun,
            if (active) "Premium" else "Get Water Buddy Premium",
            if (active) "Active" else "",
            onClick,
            subtitle = if (active) gift else "Seasonal ponds, premium buddies and your year in Stats",
        )
        Divider()
        SettingRow(Icons.Rounded.Storefront, WaterColors.Blue, "Shop", "", onOpenShop, subtitle = "Premium and Droplet packs")
    }
}

/** Seasonal ponds are a Premium perk; Spring (the normal pond) is always free. */
@Composable
private fun PondThemePicker(selected: PondTheme, premium: Boolean, light: SceneTime?, onPick: (PondTheme) -> Unit, onPickLight: (SceneTime?) -> Unit) {
    FrostedCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(Icons.Rounded.Landscape, Color(0xFFE58AB2))
            Text("Pond theme", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (!premium) Text("Premium", style = MaterialTheme.typography.labelMedium, color = WaterColors.Sun)
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PondTheme.entries.forEach { t ->
                val locked = !premium && t != PondTheme.DEFAULT
                val shape = RoundedCornerShape(14.dp)
                Column(
                    Modifier.weight(1f).clip(shape).clickable(role = Role.RadioButton, onClickLabel = t.label) { onPick(t) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.8f)
                            .clip(shape)
                            .border(if (t == selected) 3.dp else 1.dp, if (t == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape),
                    ) {
                        PondThemeSwatch(t, Modifier.fillMaxSize(), time = light ?: SceneTime.DAY)
                        if (locked) {
                            Icon(
                                Icons.Rounded.Lock,
                                contentDescription = "Premium",
                                tint = Color.White,
                                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x66000000)).padding(3.dp),
                            )
                        }
                    }
                    Text(t.label, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 1)
                }
            }
        }
        Text("Pond light", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 14.dp))
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val options = listOf<Pair<SceneTime?, String>>(null to "Follow the clock", SceneTime.MORNING to "Morning", SceneTime.DAY to "Day", SceneTime.SUNSET to "Sunset", SceneTime.NIGHT to "Night")
            options.forEach { (value, label) ->
                FilterChip(selected = light == value, onClick = { onPickLight(value) }, label = { Text(label) })
            }
        }
    }
}

@Composable
private fun SettingRow(icon: ImageVector, tint: Color, title: String, value: String, onClick: () -> Unit, subtitle: String? = null) {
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
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (value.isNotEmpty()) Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Where they live: what they picked, or the phone's guess until then. */
@Composable
private fun CountryRow(viewModel: CountryViewModel = hiltViewModel()) {
    val picked by viewModel.picked.collectAsStateWithLifecycle()
    var picking by rememberSaveable { mutableStateOf(false) }
    val code = picked ?: viewModel.guess
    SettingRow(Icons.Rounded.Public, Color(0xFF26A69A), "Country", code?.let { Countries.named(it)?.label }.orEmpty(), onClick = { picking = true })
    if (picking) CountryPickerSheet(code, onPick = { viewModel.pick(it); picking = false }, onDismiss = { picking = false })
}

@Composable
private fun IconBadge(icon: ImageVector, tint: Color) {
    Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun DeleteAccountSection(deletion: MoreViewModel.Deletion, onDelete: () -> Unit, onDismissError: () -> Unit) {
    var confirming by remember { mutableStateOf(false) }
    TextButton(onClick = { confirming = true }, modifier = Modifier.fillMaxWidth()) {
        Text("Delete my account and data", color = MaterialTheme.colorScheme.error)
    }
    if (confirming || deletion == MoreViewModel.Deletion.Working) {
        val working = deletion == MoreViewModel.Deletion.Working
        AlertDialog(
            onDismissRequest = { if (!working) confirming = false },
            title = { Text("Delete everything?") },
            text = {
                Text(
                    "This deletes your account, every drink you've logged and your settings, on this phone and on our servers. " +
                        "It can't be undone.",
                )
            },
            confirmButton = {
                TextButton(enabled = !working, onClick = { confirming = false; onDelete() }) {
                    Text(if (working) "Deleting…" else "Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(enabled = !working, onClick = { confirming = false }) { Text("Cancel") } },
        )
    }
    if (deletion is MoreViewModel.Deletion.Failed) {
        AlertDialog(
            onDismissRequest = onDismissError,
            title = { Text("Couldn't delete your account") },
            text = { Text(deletion.message) },
            confirmButton = { TextButton(onClick = onDismissError) { Text("OK") } },
        )
    }
}

@Composable
private fun Divider() = HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
