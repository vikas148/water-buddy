package com.waterbuddy.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.domain.ReminderRescheduler
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.Activity
import com.waterbuddy.core.model.Climate
import com.waterbuddy.core.model.UserSettings
import com.waterbuddy.core.mood.GoalCalculator
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalTime
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OnboardingDraft(
    val weightText: String = "",
    val activity: Activity = Activity.MODERATE,
    val climate: Climate = Climate.HOT,
    val wake: LocalTime = LocalTime.of(7, 0),
    val sleep: LocalTime = LocalTime.of(23, 0),
    val glassMl: Int = 250,
) {
    /** Weight is optional; blank or out-of-range input falls back to the default goal. */
    val weightKg: Double? get() = weightText.toDoubleOrNull()?.takeIf { it in 20.0..250.0 }

    fun toSettings() = UserSettings(weightKg, activity, climate, wake, sleep, glassMl)

    val goalMl: Int get() = GoalCalculator.dailyGoalMl(toSettings())
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val rescheduler: ReminderRescheduler,
) : ViewModel() {

    private val _draft = MutableStateFlow(OnboardingDraft())
    val draft: StateFlow<OnboardingDraft> = _draft

    fun edit(change: OnboardingDraft.() -> OnboardingDraft) = _draft.update(change)

    fun save() {
        viewModelScope.launch { settings.save(_draft.value.toSettings()) }
    }

    /** Call after permissions are settled so the first alarm uses the best mode available. */
    fun finish(onDone: () -> Unit) {
        viewModelScope.launch {
            settings.save(_draft.value.toSettings())
            rescheduler.reschedule()
            onDone()
        }
    }
}
