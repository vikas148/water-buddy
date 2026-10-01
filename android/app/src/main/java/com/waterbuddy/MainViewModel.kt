package com.waterbuddy

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.art.ArtRepository
import com.waterbuddy.core.data.art.LocalArt
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.config.RemoteConfig
import com.waterbuddy.core.data.social.CollectionRepository
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.core.data.domain.PeekController
import com.waterbuddy.core.data.domain.ReminderRescheduler
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.designsystem.PondTheme
import com.waterbuddy.core.designsystem.SceneTime
import com.waterbuddy.core.model.Appearance
import com.waterbuddy.core.network.WaterBuddyApi
import com.waterbuddy.feature.billing.BillingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class MainViewModel @Inject constructor(
    settings: SettingsRepository,
    rescheduler: ReminderRescheduler,
    peek: PeekController,
    artRepository: ArtRepository,
    configRepository: ConfigRepository,
    collection: CollectionRepository,
    billing: BillingRepository,
    private val api: WaterBuddyApi,
) : ViewModel() {

    /** The buddy living in the pond (Olli until another is chosen in the collection). */
    val buddy: StateFlow<Buddy> = collection.buddy.stateIn(viewModelScope, SharingStarted.Eagerly, Buddy.OLLI)

    /** Pond decorations switched on in the collection. */
    val decor: StateFlow<Set<String>> = collection.decor.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Flags and settings from the admin panel (built-in values until fetched). */
    val config: StateFlow<RemoteConfig> = configRepository.config

    /** The pond's light picked in More, or null to follow the clock. */
    val pondLight: StateFlow<SceneTime?> = settings.pondLight
        .map { name -> SceneTime.entries.firstOrNull { it.name == name } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Buddy sound effects on or off (More → Sound effects). */
    val soundEffects: StateFlow<Boolean> = settings.soundEffects.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** The seasonal pond picked in More; only shown while Premium is on. */
    val pondTheme: StateFlow<PondTheme> = combine(settings.pondTheme, configRepository.config) { name, config ->
        if (!config.premium.active) PondTheme.DEFAULT
        else PondTheme.entries.firstOrNull { it.name == name } ?: PondTheme.DEFAULT
    }.stateIn(viewModelScope, SharingStarted.Eagerly, PondTheme.DEFAULT)

    /** Art published from the admin panel (empty until downloaded). */
    val art: StateFlow<LocalArt> = artRepository.art

    /** A friend code from an invite link, until the Friends tab has taken it. */
    private val _inviteCode = MutableStateFlow<String?>(null)
    val inviteCode: StateFlow<String?> = _inviteCode

    /** A screen to open from a link or a campaign push (shop, premium, pet, or a tab), until it's open. */
    private val _openTarget = MutableStateFlow<String?>(null)
    val openTarget: StateFlow<String?> = _openTarget

    fun onLink(uri: android.net.Uri?) {
        if (uri?.scheme != "waterbuddy") return
        when (uri.host) {
            "friend" -> uri.lastPathSegment?.uppercase()?.filter { it.isLetterOrDigit() }?.takeIf { it.length in 6..10 }?.let { _inviteCode.value = it }
            "open" -> {
                _openTarget.value = uri.pathSegments.firstOrNull()?.lowercase()
                // A tapped campaign push: counts towards its open rate in the admin panel.
                uri.getQueryParameter("c")?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.let { id ->
                    viewModelScope.launch { runCatching { api.campaignOpened(id) } }
                }
            }
        }
    }

    fun openHandled() {
        _openTarget.value = null
    }

    fun inviteHandled() {
        _inviteCode.value = null
    }

    /** Null while loading; then the route to open first. */
    private val _start = MutableStateFlow<String?>(null)
    val start: StateFlow<String?> = _start

    val appearance: StateFlow<Appearance> = settings.appearance
        .stateIn(viewModelScope, SharingStarted.Eagerly, Appearance.SYSTEM)

    init {
        viewModelScope.launch {
            val onboarded = settings.current() != null
            _start.value = if (onboarded) Routes.MAIN else Routes.ONBOARDING
            // Opening the app is a good moment to make sure the next reminder is scheduled.
            if (onboarded) rescheduler.reschedule()
            // The app is in the foreground here, so it's allowed to (re)start the peeking pet.
            peek.refresh()
        }
        // Finishes purchases the app didn't get to confirm, and restores Premium after a reinstall.
        billing.syncPurchases()
    }
}

object Routes {
    const val ONBOARDING = "onboarding"
    const val MAIN = "main"
    const val PET = "pet"
    const val GOAL = "goal"
    const val REMINDERS = "reminders"
    const val PEEK = "peek"
    const val PREMIUM = "premium"
    const val SHOP = "shop"
}
