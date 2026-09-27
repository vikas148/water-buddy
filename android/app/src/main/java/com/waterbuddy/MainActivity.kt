package com.waterbuddy

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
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
        setContent {
            val appearance by viewModel.appearance.collectAsStateWithLifecycle()
            val mode = when (appearance) {
                Appearance.SYSTEM -> ThemeMode.SYSTEM
                Appearance.LIGHT -> ThemeMode.LIGHT
                Appearance.DARK -> ThemeMode.DARK
            }
            val art by viewModel.art.collectAsStateWithLifecycle()
            val config by viewModel.config.collectAsStateWithLifecycle()
            WaterBuddyTheme(mode) {
                ProvideArt(art) {
                    Surface {
                        if (BuildConfig.VERSION_CODE < config.minSupportedVersion) {
                            UpdateRequiredScreen()
                        } else {
                            val start by viewModel.start.collectAsStateWithLifecycle()
                            start?.let { WaterBuddyNavHost(startDestination = it) }
                        }
                    }
                }
            }
        }
    }
}
