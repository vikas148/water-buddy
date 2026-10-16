package com.waterbuddy.feature.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.domain.LogDrink
import com.waterbuddy.core.data.domain.ObserveHistory
import com.waterbuddy.core.data.domain.ObserveTodayStatus
import com.waterbuddy.core.data.domain.ReminderRescheduler
import com.waterbuddy.core.data.domain.TodayStatus
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.data.settings.Visit
import com.waterbuddy.core.model.DrinkLog
import com.waterbuddy.core.model.LogSource
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface TodayEvent {
    data class Logged(val log: DrinkLog) : TodayEvent
    data class ReminderMoved(val at: LocalDateTime?) : TodayEvent
}

@HiltViewModel
class TodayViewModel @Inject constructor(
    observeToday: ObserveTodayStatus,
    observeHistory: ObserveHistory,
    settings: SettingsRepository,
    private val logDrink: LogDrink,
    private val reminders: ReminderRescheduler,
    private val clock: Clock,
) : ViewModel() {

    val status: StateFlow<TodayStatus?> = observeToday()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Days in a row the goal was reached, for the home header. */
    val streak: StateFlow<Int> = observeHistory(days = 120).map { it.currentStreak }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val nextReminder: StateFlow<LocalDateTime?> = settings.nextReminderAt
        .map { ms -> ms?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), clock.zone) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** A friend's buddy visiting after they nudged, for a few hours. */
    val visit: StateFlow<Visit?> = settings.visit
        .map { v -> v?.takeIf { System.currentTimeMillis() - it.atEpochMs < VISIT_MS } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _events = Channel<TodayEvent>(Channel.BUFFERED)
    val events: Flow<TodayEvent> = _events.receiveAsFlow()

    fun add(amountMl: Int) {
        viewModelScope.launch { _events.send(TodayEvent.Logged(logDrink(amountMl, LogSource.APP))) }
    }

    fun remove(log: DrinkLog) {
        viewModelScope.launch { logDrink.remove(log) }
    }

    fun restore(log: DrinkLog) {
        viewModelScope.launch { logDrink.restore(log) }
    }

    fun snooze() = moveReminder { reminders.snoozeFor(SNOOZE_MINUTES) }

    fun skip() = moveReminder { reminders.skipNext() }

    private fun moveReminder(action: suspend () -> Unit) {
        viewModelScope.launch {
            action()
            _events.send(TodayEvent.ReminderMoved(nextReminder.value))
        }
    }

    private companion object {
        const val SNOOZE_MINUTES = 30L
        const val VISIT_MS = 6 * 60 * 60 * 1000L
    }
}
