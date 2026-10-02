package com.waterbuddy.config

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.config.Premium
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.core.model.Mood
import com.waterbuddy.feature.pet.PetView
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The waitlist's free month (see the backend's WaitlistService.claimFreePremium). */
const val WAITLIST_GIFT = "waitlist"

/** "October 30", when the gifted Premium ends; null if unknown. */
fun Premium.giftEnds(): String? = until?.let {
    runCatching { Instant.parse(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMMM d", Locale.getDefault())) }.getOrNull()
}

@HiltViewModel
class PremiumGiftViewModel @Inject constructor(
    config: ConfigRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    /** The gift to thank them for, until they've seen it once. */
    val unseen: StateFlow<Premium?> = combine(config.config, settings.premiumGiftSeen) { c, seen ->
        c.premium.takeIf { it.active && it.gift == WAITLIST_GIFT && it.until != seen }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun seen(p: Premium) {
        viewModelScope.launch { settings.setPremiumGiftSeen(p.until.orEmpty()) }
    }
}

/** Once, when the free month for joining the waitlist starts: Koi says thank you. */
@Composable
fun PremiumGiftDialog(viewModel: PremiumGiftViewModel = hiltViewModel()) {
    val gift by viewModel.unseen.collectAsStateWithLifecycle()
    val p = gift ?: return
    AlertDialog(
        onDismissRequest = { viewModel.seen(p) },
        icon = { PetView(Mood.CELEBRATING, size = 120.dp, buddy = Buddy.KOI) },
        title = { Text("A gift from Koi 🎁", textAlign = TextAlign.Center) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Thanks for joining the waitlist before launch! You've got 1 month of Premium, free" +
                        (p.giftEnds()?.let { ", until $it." } ?: "."),
                    textAlign = TextAlign.Center,
                )
                Text(
                    "Seasonal ponds, premium buddies and your year in Stats are all unlocked.",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { viewModel.seen(p) }) { Text("Yay, thank you!") } },
    )
}
