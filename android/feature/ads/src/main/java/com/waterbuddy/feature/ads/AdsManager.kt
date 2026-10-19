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
import java.lang.ref.WeakReference
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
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
 * Ads, exactly as set on the admin panel's Ads page: where, which kinds, when (ad hours) and how
 * often. Nothing happens for a user without ads: Google's ad SDK isn't even started. With ads,
 * consent is asked first where the law requires it (EEA, UK; Google's consent form). Ads only ever
 * show inside the app: never in the peeking pet, never in notifications.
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
    private var loadingRewarded = false
    private var loadingInterstitial = false

    /** The app was opened and is waiting for a full-screen ad to load ("open" trigger), until it's too late. */
    private var pendingOpen: Pair<WeakReference<Activity>, Long>? = null
    private var openHandled = false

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
                    afterConsent(consent, activity)
                }
            },
            { error ->
                // Offline, say: ads can still go ahead if consent was settled before.
                Log.w(TAG, "Consent info: ${error.message}")
                afterConsent(consent, activity)
            },
        )
        // A consent already given in an earlier session lets ads start right away.
        if (consent.canRequestAds()) afterConsent(consent, activity)
    }

    private fun afterConsent(consent: ConsentInformation, activity: Activity) {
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
            onAppOpened(activity)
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
                // No fill now is common: try again in a minute.
                scope.launch {
                    delay(RETRY_MS)
                    if (rewarded == null) loadRewarded()
                }
            }
        })
    }

    /** Today's rewarded ads on this phone (the server keeps the real count). */
    private var rewardTimes: List<LocalDateTime>
        get() = prefs.getString(K_REWARDS, null).orEmpty().split(',').mapNotNull { runCatching { LocalDateTime.parse(it) }.getOrNull() }
            .filter { it.toLocalDate() == LocalDate.now() }
        set(v) {
            prefs.edit().putString(K_REWARDS, v.joinToString(",")).apply()
        }

    /**
     * Why a rewarded ad can't be watched at [now], for the card ("Next one at 8:00 PM"), or null when it
     * can. Follows the limits and ad hours from the admin panel; the server checks them again.
     */
    fun rewardBlocked(now: LocalDateTime): String? {
        val r = ads.value.rewarded ?: return "No rewarded ads right now."
        if (rewardsLeft.value <= 0) return "That's all for today. More tomorrow!"
        val times = rewardTimes
        val last = times.lastOrNull()
        if (last != null && last.plusSeconds(r.minSecondsBetween.toLong()).isAfter(now)) return "Next one in a moment."
        if (!r.timing.allows(now.toLocalTime(), times.map { it.toLocalTime() })) return r.timing.next(now.toLocalTime())?.let { (slot, tomorrow) -> "Next one ${if (tomorrow) "tomorrow " else ""}at ${clock(slot.from)}." }
        return null
    }

    /** Plays the rewarded ad; Droplets come from the server once it has been watched to the end. */
    fun showRewarded(activity: Activity, onDone: (RewardOutcome) -> Unit) {
        rewardBlocked(LocalDateTime.now())?.let { return onDone(RewardOutcome.Failed(it)) }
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
                rewardTimes = rewardTimes + LocalDateTime.now()
                runCatching { collection.refresh() }
                RewardOutcome.Granted(r.granted)
            } catch (e: HttpException) {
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

    // --- Banner ----------------------------------------------------------------------------

    /** Whether the banner may show on [screen] at [now] (its screens and ad hours). */
    fun bannerOn(screen: String, now: LocalTime): Ads.Banner? = ads.value.banner?.takeIf { screen in it.screens && it.timing.open(now) }

    // --- Full screen -----------------------------------------------------------------------

    private fun loadInterstitial() {
        val unit = ads.value.interstitial?.adUnitId ?: return
        if (loadingInterstitial) return
        loadingInterstitial = true
        InterstitialAd.load(context, unit, AdRequest.Builder().build(), object : InterstitialAdLoadCallback() {
            override fun onAdLoaded(ad: InterstitialAd) {
                loadingInterstitial = false
                interstitial = ad
                // The app opened while it was loading: show it now if that was only just now.
                pendingOpen?.let { (ref, at) ->
                    pendingOpen = null
                    val activity = ref.get()
                    if (activity != null && System.currentTimeMillis() - at < OPEN_WAIT_MS) trigger(activity, AdTrigger.OPEN, afterDelay = false)
                }
            }

            override fun onAdFailedToLoad(error: LoadAdError) {
                loadingInterstitial = false
                pendingOpen = null
                Log.w(TAG, "Full-screen ad didn't load: ${error.message}")
            }
        })
    }

    private var interstitialState: InterstitialState
        get() = InterstitialState(
            drinksSince = prefs.getInt(K_DRINKS, 0),
            shownToday = prefs.getString(K_SHOWN, null).orEmpty().split(',').mapNotNull { runCatching { LocalDateTime.parse(it) }.getOrNull() },
            day = prefs.getString(K_DAY, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        )
        set(s) {
            prefs.edit()
                .putInt(K_DRINKS, s.drinksSince)
                .putString(K_SHOWN, s.shownToday.joinToString(","))
                .putString(K_DAY, s.day?.toString())
                .apply()
        }

    /** After a glass is logged on Home. */
    fun onDrinkLogged(activity: Activity) {
        if (ads.value.interstitial == null || !_ready.value) return
        interstitialState = interstitialState.afterDrink(LocalDate.now())
        trigger(activity, AdTrigger.DRINK, afterDelay = true)
    }

    /** Once per app start, when ads are ready. */
    private fun onAppOpened(activity: Activity) {
        if (openHandled) return
        openHandled = true
        val rules = ads.value.interstitial ?: return
        if (AdTrigger.OPEN.key !in rules.triggers) return
        if (!interstitialState.due(rules, AdTrigger.OPEN, LocalDateTime.now())) return
        if (interstitial == null) {
            pendingOpen = WeakReference(activity) to System.currentTimeMillis()
            loadInterstitial()
        } else {
            trigger(activity, AdTrigger.OPEN, afterDelay = true)
        }
    }

    private fun trigger(activity: Activity, trigger: AdTrigger, afterDelay: Boolean) {
        val rules = ads.value.interstitial ?: return
        val ad = interstitial
        if (ad == null) {
            loadInterstitial()
            return
        }
        if (!interstitialState.due(rules, trigger, LocalDateTime.now())) return
        scope.launch {
            // Let the pond fill and the "+250 ml" float up (or the app open) first.
            if (afterDelay) delay(rules.delaySeconds * 1000L)
            if (activity.isFinishing || activity.isDestroyed || interstitial !== ad) return@launch
            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() = loadInterstitial()
                override fun onAdFailedToShowFullScreenContent(error: AdError) = loadInterstitial()
            }
            interstitial = null
            interstitialState = interstitialState.shown(LocalDateTime.now())
            ad.show(activity)
        }
    }

    private companion object {
        const val TAG = "Ads"
        const val RETRY_MS = 60_000L
        /** After the app opens, a full-screen ad that takes longer than this to load is skipped. */
        const val OPEN_WAIT_MS = 8_000L
        const val K_DRINKS = "interstitial_drinks"
        const val K_SHOWN = "interstitial_shown"
        const val K_DAY = "interstitial_day"
        const val K_REWARDS = "reward_times"

        fun clock(t: LocalTime): String = t.format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
    }
}
