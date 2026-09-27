package com.waterbuddy

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.art.ArtRepository
import com.waterbuddy.core.data.art.LocalArt
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.config.RemoteConfig
import com.waterbuddy.core.data.domain.PeekController
import com.waterbuddy.core.data.domain.ReminderRescheduler
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.Appearance
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class MainViewModel @Inject constructor(
    settings: SettingsRepository,
    rescheduler: ReminderRescheduler,
    peek: PeekController,
    artRepository: ArtRepository,
    configRepository: ConfigRepository,
) : ViewModel() {

    /** Flags and settings from the admin panel (built-in values until fetched). */
    val config: StateFlow<RemoteConfig> = configRepository.config

    /** Art published from the admin panel (empty until downloaded). */
    val art: StateFlow<LocalArt> = artRepository.art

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
    }
}

object Routes {
    const val ONBOARDING = "onboarding"
    const val MAIN = "main"
    const val PET = "pet"
    const val GOAL = "goal"
    const val REMINDERS = "reminders"
    const val PEEK = "peek"
}
