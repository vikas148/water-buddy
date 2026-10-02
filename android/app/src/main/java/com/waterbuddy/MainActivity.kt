package com.waterbuddy

import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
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

    /** The start-up splash has gone, so the intro can play where it's seen. */
    private val splashGone = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Koi pops out of the pond (drawable/splash_animated.xml) while the app gets ready.
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        val shownAt = SystemClock.uptimeMillis()
        // Long enough to see the animation, and until the first screen is known.
        // The system takes the splash away itself (removing it from here flashed it back for a frame);
        // Koi then celebrates in his pond (StartupIntro).
        splash.setKeepOnScreenCondition {
            val keep = viewModel.start.value == null || SystemClock.uptimeMillis() - shownAt < SPLASH_MIN_MS
            if (!keep) splashGone.value = true
            keep
        }
        // The volume keys control the buddy sounds (media volume) while the app is open.
        volumeControlStream = AudioManager.STREAM_MUSIC
        enableEdgeToEdge()
        // Only a fresh start: after a rotation the link was already handled.
        if (savedInstanceState == null) viewModel.onLink(intent?.data)
        // The celebration only on a fresh start, not after a rotation.
        val introOnStart = savedInstanceState == null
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
                                var intro by rememberSaveable { mutableStateOf(introOnStart) }
                                // If the splash's exit is never reported, start anyway after a moment.
                                var startIntro by remember { mutableStateOf(false) }
                                LaunchedEffect(Unit) {
                                    withTimeoutOrNull(INTRO_FALLBACK_MS) { snapshotFlow { splashGone.value }.first { it } }
                                    startIntro = true
                                }
                                AnimatedVisibility(visible = intro, enter = EnterTransition.None, exit = fadeOut(tween(INTRO_FADE_MS))) {
                                    StartupIntro(start = startIntro, onDone = { intro = false })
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
        const val INTRO_FALLBACK_MS = 4_000L
        const val INTRO_FADE_MS = 450
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        viewModel.onLink(intent.data)
    }
}
