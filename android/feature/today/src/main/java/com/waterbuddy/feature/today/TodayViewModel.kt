package com.waterbuddy.feature.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.domain.LogDrink
import com.waterbuddy.core.data.domain.ObserveTodayStatus
import com.waterbuddy.core.data.domain.TodayStatus
import com.waterbuddy.core.model.DrinkLog
import com.waterbuddy.core.model.LogSource
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class TodayViewModel @Inject constructor(
    observeToday: ObserveTodayStatus,
    private val logDrink: LogDrink,
) : ViewModel() {

    val status: StateFlow<TodayStatus?> = observeToday()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun add(amountMl: Int) {
        viewModelScope.launch { logDrink(amountMl, LogSource.APP) }
    }

    fun remove(log: DrinkLog) {
        viewModelScope.launch { logDrink.remove(log) }
    }

    fun restore(log: DrinkLog) {
        viewModelScope.launch { logDrink.restore(log) }
    }
}
