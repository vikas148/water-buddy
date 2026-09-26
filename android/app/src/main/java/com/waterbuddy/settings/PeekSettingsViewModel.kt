package com.waterbuddy.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.domain.PeekController
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.OverlayMode
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class PeekSettingsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val peek: PeekController,
) : ViewModel() {

    val overlayMode: StateFlow<OverlayMode> = settings.settings
        .map { it?.overlayMode ?: OverlayMode.OFF }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OverlayMode.OFF)

    fun setOverlayMode(mode: OverlayMode) {
        viewModelScope.launch {
            settings.setOverlayMode(mode)
            peek.refresh()
        }
    }

    /** Called when returning from the system permission screen. */
    fun refreshPeek() {
        viewModelScope.launch { peek.refresh() }
    }
}
