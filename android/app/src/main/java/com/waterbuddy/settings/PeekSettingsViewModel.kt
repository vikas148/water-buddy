package com.waterbuddy.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.config.Flag
import com.waterbuddy.core.data.domain.PeekController
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.OverlayMode
import com.waterbuddy.core.model.PeekEdge
import com.waterbuddy.core.model.PeekSize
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
    config: ConfigRepository,
) : ViewModel() {

    /** False while the feature is turned off from the admin panel. */
    val available: StateFlow<Boolean> = config.config
        .map { it.isOn(Flag.PEEK_OVERLAY) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val overlayMode: StateFlow<OverlayMode> = settings.settings
        .map { it?.overlayMode ?: OverlayMode.OFF }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OverlayMode.OFF)

    val peekEdge: StateFlow<PeekEdge> = settings.settings
        .map { it?.peekEdge ?: PeekEdge.RIGHT }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PeekEdge.RIGHT)

    val peekSize: StateFlow<PeekSize> = settings.settings
        .map { it?.peekSize ?: PeekSize.MEDIUM }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PeekSize.MEDIUM)

    // The running overlay follows these settings by itself.
    fun setPeekEdge(edge: PeekEdge) {
        viewModelScope.launch { settings.setPeekEdge(edge) }
    }

    fun setPeekSize(size: PeekSize) {
        viewModelScope.launch { settings.setPeekSize(size) }
    }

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
