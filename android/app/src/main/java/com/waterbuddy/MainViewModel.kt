package com.waterbuddy

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.domain.PeekController
import com.waterbuddy.core.data.domain.ReminderRescheduler
import com.waterbuddy.core.data.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class MainViewModel @Inject constructor(
    settings: SettingsRepository,
    rescheduler: ReminderRescheduler,
    peek: PeekController,
) : ViewModel() {

    /** Null while loading; then the route to open first. */
    private val _start = MutableStateFlow<String?>(null)
    val start: StateFlow<String?> = _start

    init {
        viewModelScope.launch {
            val onboarded = settings.current() != null
            _start.value = if (onboarded) Routes.TODAY else Routes.ONBOARDING
            // Opening the app is a good moment to make sure the next reminder is scheduled.
            if (onboarded) rescheduler.reschedule()
            // The app is in the foreground here, so it's allowed to (re)start the peeking pet.
            peek.refresh()
        }
    }
}

object Routes {
    const val ONBOARDING = "onboarding"
    const val TODAY = "today"
    const val SETTINGS = "settings"
}
