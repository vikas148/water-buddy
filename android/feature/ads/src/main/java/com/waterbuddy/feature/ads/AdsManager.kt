package com.waterbuddy.feature.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.waterbuddy.core.data.config.Ads
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.social.CollectionRepository
import com.waterbuddy.core.network.ApiErrorDto
import com.waterbuddy.core.network.WaterBuddyApi
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import retrofit2.HttpException

/** How watching a rewarded ad ended. */
sealed interface RewardOutcome {
    data class Granted(val droplets: Int) : RewardOutcome
    /** Closed before the end: no Droplets. */
    data object NotFinished : RewardOutcome
    data class Failed(val message: String) : RewardOutcome
}

/**
 * Ads, as set on the admin panel's Ads page (where, which kinds, how often). Nothing happens for a
 * user without ads: Google's ad SDK isn't even started. With ads, consent is asked first where the
 * law requires it (EEA, UK; Google's consent form). Ads only ever show inside the app: never in the
 * peeking pet, never in notifications.
 */
@Singleton
class AdsManager @Inject constructor(
    @ApplicationContext private val context: Context,
    config: ConfigRepository,
    private val api: WaterBuddyApi,
    private val collection: CollectionRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences("ads", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    val ads: StateFlow<Ads> = config.config.map { it.ads }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, config.config.value.ads)

    private val _ready = MutableStateFlow(false)

    /** Consent settled (or not needed) and the SDK started: ads can be requested. */
    val ready: StateFlow<Boolean> = _ready

    private val _privacyOptions = MutableStateFlow(false)

    /** Where the law says people can change their ad consent later (a row in More). */
    val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptions

    private val _rewardedReady = MutableStateFlow(false)
    val rewardedReady: StateFlow<Boolean> = _rewardedReady

    /** Rewarded ads left today: the server's count, updated after each reward. */
    private val _rewardsLeft = MutableStateFlow<Int?>(null)
    val rewardsLeft: StateFlow<Int> = combine(ads, _rewardsLeft) { a, left -> left ?: a.rewarded?.remainingToday ?: 0 }
        .stateIn(scope, SharingStarted.Eagerly, 0)

    private var rewarded: RewardedAd? = null
    private var interstitial: InterstitialAd? = null
    private var preparing = false
    private var started = false

    init {
        // New settings (or a new day's count) from the server replace what we counted ourselves.
        scope.launch { ads.collect { _rewardsLeft.value = null; if (started) preload() } }
    }

    /**
     * At start, in the foreground (consent forms need an activity). Does nothing while this user has no
     * ads; safe to call again.
     */
    fun prepare(activity: Activity) {
        if (!ads.value.show || preparing || started) return
        preparing = true
        val consent = UserMessagingPlatform.getConsentInformation(activity)
        consent.requestConsentInfoUpdate(
            activity,
            ConsentRequestParameters.Builder().build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { error ->
                    if (error != null) Log.w(TAG, "Consent form: ${error.message}")
                    afterConsent(consent)
                }
            },
            { error ->
                // Offline, say: ads can still go ahead if consent was settled before.
                Log.w(TAG, "Consent info: ${error.message}")
                afterConsent(consent)
            },
        )
        // A consent already given in an earlier session lets ads start right away.
        if (consent.canRequestAds()) afterConsent(consent)
    }

    private fun afterConsent(consent: ConsentInformation) {
        _privacyOptions.value = consent.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        if (!consent.canRequestAds() || started) {
            preparing = false
            return
        }
        started = true
        scope.launch {
            withContext(Dispatchers.IO) { MobileAds.initialize(context) }
            _ready.value = true
            preparing = false
            preload()
        }
    }

    /** Google's form to change ad consent (the "Ad privacy choices" row in More). */
    fun showPrivacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { error -> if (error != null) Log.w(TAG, "Privacy options: ${error.message}") }
    }

    private fun preload() {
        if (!_ready.value) return
        if (ads.value.rewarded == null) {
            rewarded = null
            _rewardedReady.value = false
        } else if (rewarded == null) {
            loadRewarded()
        }
        if (ads.value.interstitial == null) interstitial = null else if (interstitial == null) loadInterstitial()
    }

    // --- Rewarded --------------------------------------------------------------------------

    private var loadingRewarded = false

    private fun loadRewarded() {
        val unit = ads.value.rewarded?.adUnitId ?: return
        if (loadingRewarded) return
        loadingRewarded = true
        RewardedAd.load(context, unit, AdRequest.Builder().build(), object : RewardedAdLoadCallback() {
            override fun onAdLoaded(ad: RewardedAd) {
                loadingRewarded = false
                rewarded = ad
                _rewardedReady.value = true
            }

            override fun onAdFailedToLoad(error: LoadAdError) {
                loadingRewarded = false
                Log.w(TAG, "Rewarded ad didn't load: ${error.message}")
                // Try again later (no fill now is common); the next screen visit or config refresh retries too.
                scope.launch {
                    delay(RETRY_MS)
                    if (rewarded == null) loadRewarded()
                }
            }
        })
    }

    /** Plays the rewarded ad; Droplets come from the server once it has been watched to the end. */
    fun showRewarded(activity: Activity, onDone: (RewardOutcome) -> Unit) {
        val ad = rewarded ?: return onDone(RewardOutcome.Failed("The ad isn't ready yet. Try again in a moment."))
        var earned = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                next()
                if (earned) claim(onDone) else onDone(RewardOutcome.NotFinished)
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                next()
                onDone(RewardOutcome.Failed("Couldn't play the ad. Try again later."))
            }

            private fun next() {
                rewarded = null
                _rewardedReady.value = false
                loadRewarded()
            }
        }
        ad.show(activity) { earned = true }
    }

    private fun claim(onDone: (RewardOutcome) -> Unit) {
        scope.launch {
            val outcome = try {
                val r = api.adReward()
                _rewardsLeft.value = r.remainingToday
                runCatching { collection.refresh() }
                RewardOutcome.Granted(r.granted)
            } catch (e: HttpException) {
                if (e.code() == 429) _rewardsLeft.value = 0
                RewardOutcome.Failed(serverMessage(e) ?: "Couldn't add your Droplets. Try again later.")
            } catch (e: IOException) {
                RewardOutcome.Failed("Couldn't reach Water Buddy to add your Droplets. Check your connection.")
            }
            onDone(outcome)
        }
    }

    private fun serverMessage(e: HttpException): String? = runCatching {
        e.response()?.errorBody()?.string()?.let { json.decodeFromString(ApiErrorDto.serializer(), it).message }
    }.getOrNull()

    // --- Full screen -----------------------------------------------------------------------

    private var loadingInterstitial = false

    private fun loadInterstitial() {
        val unit = ads.value.interstitial?.adUnitId ?: return
        if (loadingInterstitial) return
        loadingInterstitial = true
        InterstitialAd.load(context, unit, AdRequest.Builder().build(), object : InterstitialAdLoadCallback() {
            override fun onAdLoaded(ad: InterstitialAd) {
                loadingInterstitial = false
                interstitial = ad
            }

            override fun onAdFailedToLoad(error: LoadAdError) {
                loadingInterstitial = false
                Log.w(TAG, "Full-screen ad didn't load: ${error.message}")
            }
        })
    }

    private var interstitialState: InterstitialState
        get() = InterstitialState(
            drinksSince = prefs.getInt(K_DRINKS, 0),
            lastShownAtMs = prefs.getLong(K_LAST, 0L).takeIf { it > 0 },
            shownToday = prefs.getInt(K_TODAY, 0),
            day = prefs.getString(K_DAY, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        )
        set(s) {
            prefs.edit()
                .putInt(K_DRINKS, s.drinksSince)
                .putLong(K_LAST, s.lastShownAtMs ?: 0L)
                .putInt(K_TODAY, s.shownToday)
                .putString(K_DAY, s.day?.toString())
                .apply()
        }

    /** After a drink is logged on Home: now and then (as set in the admin panel), a full-screen ad. */
    fun onDrinkLogged(activity: Activity) {
        val rules = ads.value.interstitial ?: return
        if (!_ready.value) return
        val today = LocalDate.now()
        val state = interstitialState.afterDrink(today)
        interstitialState = state
        val ad = interstitial
        if (ad == null) {
            loadInterstitial()
            return
        }
        if (!state.due(rules, System.currentTimeMillis(), today)) return
        scope.launch {
            // Let the pond fill and the "+250 ml" float up first.
            delay(SHOW_DELAY_MS)
            if (activity.isFinishing || activity.isDestroyed || interstitial !== ad) return@launch
            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() = loadInterstitial()
                override fun onAdFailedToShowFullScreenContent(error: AdError) = loadInterstitial()
            }
            interstitial = null
            interstitialState = interstitialState.shown(System.currentTimeMillis(), today)
            ad.show(activity)
        }
    }

    private companion object {
        const val TAG = "Ads"
        const val RETRY_MS = 60_000L
        const val SHOW_DELAY_MS = 1_500L
        const val K_DRINKS = "interstitial_drinks"
        const val K_LAST = "interstitial_last"
        const val K_TODAY = "interstitial_today"
        const val K_DAY = "interstitial_day"
    }
}
