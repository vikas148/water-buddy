package com.waterbuddy.feature.ads

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.waterbuddy.core.data.config.Ads
import com.waterbuddy.core.designsystem.FrostedCard
import com.waterbuddy.core.designsystem.WaterColors
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDateTime
import java.time.LocalTime
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

@HiltViewModel
class AdsViewModel @Inject constructor(private val manager: AdsManager) : ViewModel() {
    val ads: StateFlow<Ads> = manager.ads
    val ready: StateFlow<Boolean> = manager.ready
    val rewardedReady: StateFlow<Boolean> = manager.rewardedReady
    val rewardsLeft: StateFlow<Int> = manager.rewardsLeft
    val privacyOptionsRequired: StateFlow<Boolean> = manager.privacyOptionsRequired

    fun prepare(activity: Activity) = manager.prepare(activity)
    fun bannerOn(screen: String, now: LocalTime) = manager.bannerOn(screen, now)
    fun rewardBlocked(now: LocalDateTime) = manager.rewardBlocked(now)
    fun watch(activity: Activity, onDone: (RewardOutcome) -> Unit) = manager.showRewarded(activity, onDone)
    fun onDrinkLogged(activity: Activity) = manager.onDrinkLogged(activity)
    fun privacyOptions(activity: Activity) = manager.showPrivacyOptions(activity)
}

/** Screens with ads; the admin panel picks which (Ads → Banner, Rewarded). */
object AdScreen {
    const val HOME = "home"
    const val STATS = "stats"
    const val FRIENDS = "friends"
    const val COLLECTION = "collection"
    const val MORE = "more"
    const val SHOP = "shop"
}

/** The time now, updated every minute (ad hours start and end on the minute). */
@Composable
private fun rememberNow(): LocalDateTime {
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            delay((60 - LocalDateTime.now().second) * 1000L)
            value = LocalDateTime.now()
        }
    }
    return now
}

/**
 * Asks for ad consent where needed and starts ads, once this user has any. Put once in the main
 * screen; it does nothing for users without ads.
 */
@Composable
fun AdsStarter(viewModel: AdsViewModel = hiltViewModel()) {
    val ads by viewModel.ads.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    LaunchedEffect(ads.show, activity) {
        if (ads.show && activity != null) viewModel.prepare(activity)
    }
}

/** A banner at the bottom of [screen], when the admin panel puts one there (in its ad hours). Nothing otherwise. */
@Composable
fun AdBanner(screen: String, modifier: Modifier = Modifier, viewModel: AdsViewModel = hiltViewModel()) {
    val ads by viewModel.ads.collectAsStateWithLifecycle()
    val ready by viewModel.ready.collectAsStateWithLifecycle()
    val now = rememberNow()
    if (!ready || ads.banner == null) return
    val banner = viewModel.bannerOn(screen, now.toLocalTime()) ?: return
    BoxWithConstraints(modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        val width = maxWidth.value.toInt()
        AndroidView(
            factory = { context ->
                AdView(context).apply {
                    adUnitId = banner.adUnitId
                    setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, width))
                    loadAd(AdRequest.Builder().build())
                }
            },
            onRelease = { it.destroy() },
        )
    }
}

/** "Watch an ad, get 20 Droplets" on [screen]: only when the admin panel turns rewarded ads on there for this user. */
@Composable
fun RewardedAdCard(screen: String, modifier: Modifier = Modifier, viewModel: AdsViewModel = hiltViewModel()) {
    val ads by viewModel.ads.collectAsStateWithLifecycle()
    val ready by viewModel.ready.collectAsStateWithLifecycle()
    val loaded by viewModel.rewardedReady.collectAsStateWithLifecycle()
    val left by viewModel.rewardsLeft.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    var playing by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    // Re-checked every minute and after each ad (the count and the ad hours change).
    val now = rememberNow()
    val rewarded = ads.rewarded?.takeIf { screen in it.screens } ?: return
    if (!ready) return
    val blocked = remember(now, left, playing, ads) { viewModel.rewardBlocked(LocalDateTime.now()) }

    FrostedCard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.PlayCircle, contentDescription = null, tint = WaterColors.Blue, modifier = Modifier.size(36.dp))
            Column(Modifier.weight(1f)) {
                Text("Watch an ad, get ${rewarded.droplets} Droplets", style = MaterialTheme.typography.titleSmall)
                Text(
                    blocked ?: "$left left today",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalButton(
                enabled = blocked == null && loaded && !playing && activity != null,
                onClick = {
                    val a = activity ?: return@FilledTonalButton
                    playing = true
                    note = null
                    viewModel.watch(a) { outcome ->
                        playing = false
                        note = when (outcome) {
                            is RewardOutcome.Granted -> "+${outcome.droplets} Droplets 💧 Thanks for watching!"
                            RewardOutcome.NotFinished -> "Watch to the end to get your Droplets."
                            is RewardOutcome.Failed -> outcome.message
                        }
                    }
                },
            ) {
                if (playing || (blocked == null && !loaded)) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text("Watch")
                }
            }
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
    }
}

/** "Ad privacy choices", where the law requires a way to change ad consent (EEA, UK). */
@Composable
fun AdPrivacyChoices(viewModel: AdsViewModel = hiltViewModel()) {
    val required by viewModel.privacyOptionsRequired.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    if (!required || activity == null) return
    TextButton(onClick = { viewModel.privacyOptions(activity) }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
        Text("  Ad privacy choices")
    }
}
