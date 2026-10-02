package com.waterbuddy.config

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.config.RemoteConfig
import com.waterbuddy.core.designsystem.PrimaryButton
import com.waterbuddy.core.model.Mood
import com.waterbuddy.feature.pet.LocalBuddy
import com.waterbuddy.feature.pet.PetView
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

@HiltViewModel
class RemoteConfigViewModel @Inject constructor(repository: ConfigRepository) : ViewModel() {
    val config: StateFlow<RemoteConfig> = repository.config
}

/**
 * The message the team sets in the admin panel (App config) while something is under
 * maintenance: a strip across the top, under the status bar, above every tab.
 */
@Composable
fun MaintenanceStrip(message: String) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
        }
    }
}

/** Shown instead of the app when this build is older than the minimum set in the admin panel. */
@Composable
fun UpdateRequiredScreen() {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            PetView(Mood.HAPPY, size = 160.dp)
            Text("Time for an update!", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                "${LocalBuddy.current.name} has learned new tricks. Please update Water Buddy to keep going. Your water log is safe.",
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PrimaryButton(
                text = "Update",
                onClick = {
                    val id = context.packageName
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id"))) }
                        .onFailure {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id")))
                            }
                        }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
