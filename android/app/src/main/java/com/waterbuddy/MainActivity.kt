package com.waterbuddy

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import com.waterbuddy.core.designsystem.LocalPondTheme
import com.waterbuddy.core.designsystem.Sfx
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.waterbuddy.core.designsystem.ThemeMode
import com.waterbuddy.core.designsystem.WaterBuddyTheme
import com.waterbuddy.core.model.Appearance
import com.waterbuddy.art.ProvideArt
import com.waterbuddy.config.UpdateRequiredScreen
import com.waterbuddy.navigation.WaterBuddyNavHost
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        viewModel.onLink(intent?.data)
        setContent {
            val appearance by viewModel.appearance.collectAsStateWithLifecycle()
            val mode = when (appearance) {
                Appearance.SYSTEM -> ThemeMode.SYSTEM
                Appearance.LIGHT -> ThemeMode.LIGHT
                Appearance.DARK -> ThemeMode.DARK
            }
            val art by viewModel.art.collectAsStateWithLifecycle()
            val config by viewModel.config.collectAsStateWithLifecycle()
            val buddy by viewModel.buddy.collectAsStateWithLifecycle()
            val decor by viewModel.decor.collectAsStateWithLifecycle()
            val pondTheme by viewModel.pondTheme.collectAsStateWithLifecycle()
            val sounds by viewModel.soundEffects.collectAsStateWithLifecycle()
            Sfx.enabled = sounds
            WaterBuddyTheme(mode) {
                ProvideArt(art, buddy, decor, pondTheme) {
                    CompositionLocalProvider(LocalPondTheme provides pondTheme) {
                        Surface {
                            if (BuildConfig.VERSION_CODE < config.minSupportedVersion) {
                                UpdateRequiredScreen()
                            } else {
                                val start by viewModel.start.collectAsStateWithLifecycle()
                                val invite by viewModel.inviteCode.collectAsStateWithLifecycle()
                                start?.let { WaterBuddyNavHost(startDestination = it, inviteCode = invite, onInviteHandled = viewModel::inviteHandled) }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        viewModel.onLink(intent.data)
    }
}
