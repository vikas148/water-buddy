package com.waterbuddy

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.waterbuddy.navigation.WaterBuddyNavHost
import com.waterbuddy.ui.WaterBuddyTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WaterBuddyTheme {
                Surface {
                    val start by viewModel.start.collectAsStateWithLifecycle()
                    start?.let { WaterBuddyNavHost(startDestination = it) }
                }
            }
        }
    }
}
