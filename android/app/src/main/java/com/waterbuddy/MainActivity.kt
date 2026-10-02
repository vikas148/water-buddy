package com.waterbuddy

import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import android.view.animation.AccelerateInterpolator
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import com.waterbuddy.core.designsystem.LocalPondTheme
import com.waterbuddy.core.designsystem.LocalSceneLight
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
        // Olli pops out of the pond (drawable/splash_animated.xml) while the app gets ready.
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        val shownAt = SystemClock.uptimeMillis()
        // Long enough to see the animation, and until the first screen is known.
        splash.setKeepOnScreenCondition { viewModel.start.value == null || SystemClock.uptimeMillis() - shownAt < SPLASH_MIN_MS }
        splash.setOnExitAnimationListener { provider ->
            // Olli comes closer as the pond fades into the app.
            provider.iconView.animate().scaleX(1.4f).scaleY(1.4f).setDuration(EXIT_MS).setInterpolator(AccelerateInterpolator()).start()
            provider.view.animate().alpha(0f).setStartDelay(EXIT_MS / 3).setDuration(EXIT_MS).withEndAction { provider.remove() }.start()
        }
        // The volume keys control the buddy sounds (media volume) while the app is open.
        volumeControlStream = AudioManager.STREAM_MUSIC
        enableEdgeToEdge()
        // Only a fresh start: after a rotation the link was already handled.
        if (savedInstanceState == null) viewModel.onLink(intent?.data)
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
            val light by viewModel.pondLight.collectAsStateWithLifecycle()
            Sfx.enabled = sounds
            WaterBuddyTheme(mode) {
                ProvideArt(art, buddy, decor, pondTheme) {
                    CompositionLocalProvider(LocalPondTheme provides pondTheme, LocalSceneLight provides light) {
                        Surface {
                            if (BuildConfig.VERSION_CODE < config.minSupportedVersion) {
                                UpdateRequiredScreen()
                            } else {
                                val start by viewModel.start.collectAsStateWithLifecycle()
                                val invite by viewModel.inviteCode.collectAsStateWithLifecycle()
                                val open by viewModel.openTarget.collectAsStateWithLifecycle()
                                start?.let {
                                    WaterBuddyNavHost(
                                        startDestination = it,
                                        inviteCode = invite,
                                        onInviteHandled = viewModel::inviteHandled,
                                        openTarget = open,
                                        onOpenHandled = viewModel::openHandled,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val SPLASH_MIN_MS = 1000L
        const val EXIT_MS = 300L
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        viewModel.onLink(intent.data)
    }
}
