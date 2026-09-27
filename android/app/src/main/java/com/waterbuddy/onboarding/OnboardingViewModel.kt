package com.waterbuddy.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.domain.ReminderRescheduler
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.Activity
import com.waterbuddy.core.model.Climate
import com.waterbuddy.core.model.UserSettings
import com.waterbuddy.core.mood.GoalCalculator
import com.waterbuddy.core.mood.GoalFormula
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
    val climate: Climate = Climate.TEMPERATE,
    val wake: LocalTime = LocalTime.of(7, 0),
    val sleep: LocalTime = LocalTime.of(23, 0),
    val glassMl: Int = 250,
    /** The goal constants from the admin panel; not part of what's saved. */
    val formula: GoalFormula = GoalFormula.DEFAULT,
) {
    /** Weight is optional; blank or out-of-range input falls back to the default goal. */
    val weightKg: Double? get() = weightText.toDoubleOrNull()?.takeIf { it in 20.0..250.0 }

    fun toSettings() = UserSettings(weightKg, activity, climate, wake, sleep, glassMl)

    val goalMl: Int get() = GoalCalculator.dailyGoalMl(toSettings(), formula)

    companion object {
        fun from(s: UserSettings, formula: GoalFormula) = OnboardingDraft(
            formula = formula,
            weightText = s.weightKg?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() } ?: "",
            activity = s.activity,
            climate = s.climate,
            wake = s.wakeTime,
            sleep = s.sleepTime,
            glassMl = s.glassMl,
        )
    }
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val rescheduler: ReminderRescheduler,
    config: ConfigRepository,
) : ViewModel() {

    private val formula = config.config.value.goal
    private val _draft = MutableStateFlow(OnboardingDraft(formula = formula))
    val draft: StateFlow<OnboardingDraft> = _draft

    init {
        // Also used by the Settings screens that edit the goal and reminder times.
        viewModelScope.launch { settings.current()?.let { _draft.value = OnboardingDraft.from(it, formula) } }
    }

    fun edit(change: OnboardingDraft.() -> OnboardingDraft) = _draft.update(change)

    fun save() {
        viewModelScope.launch { persist() }
    }

    /** Saves, moves the next reminder to match, then calls [onDone]. */
    fun finish(onDone: () -> Unit) {
        viewModelScope.launch {
            persist()
            rescheduler.reschedule()
            onDone()
        }
    }

    /** First run writes everything; later edits keep fields this flow doesn't show (e.g. overlay mode). */
    private suspend fun persist() {
        val d = _draft.value
        if (settings.current() == null) {
            settings.save(d.toSettings())
        } else {
            settings.update { it.copy(weightKg = d.weightKg, activity = d.activity, climate = d.climate, wakeTime = d.wake, sleepTime = d.sleep, glassMl = d.glassMl) }
        }
    }
}
