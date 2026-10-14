package com.waterbuddy.onboarding

import android.app.Activity as AndroidActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.waterbuddy.account.GoogleSignIn
import com.waterbuddy.account.GoogleSignInOutcome
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.country.CountryGuess
import com.waterbuddy.core.data.domain.ReminderRescheduler
import com.waterbuddy.core.data.settings.ActiveBuddy
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.data.sync.SyncScheduler
import com.waterbuddy.core.model.Activity
import com.waterbuddy.core.model.Climate
import com.waterbuddy.core.model.Pregnancy
import com.waterbuddy.core.model.Sex
import com.waterbuddy.core.model.UserSettings
import com.waterbuddy.core.mood.GoalBreakdown
import com.waterbuddy.core.mood.GoalCalculator
import com.waterbuddy.core.mood.GoalFormula
import com.waterbuddy.core.network.AuthSession
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The free first buddies (pets.starter on the server). The catalog's names, so this works offline. */
data class StarterBuddy(val slug: String, val name: String, val blurb: String)

val STARTER_BUDDIES = listOf(
    StarterBuddy("koi", "Koi", "A lucky little koi who loves splashing around your pond."),
    StarterBuddy("olli", "Olli", "A baby otter who loves splashing and hugs his fish plush."),
    StarterBuddy("froggy", "Tadpole", "Grows into Froggy after a 7-day streak."),
    StarterBuddy("bunny", "Bunny", "Floppy ears, hops at every glass."),
    StarterBuddy("kitten", "Kitten", "Loves water (surprisingly)."),
    StarterBuddy("duckling", "Duckling", "Grows into a proud duck after a 30-day streak."),
)

/** Everything the sign-up survey asks, as typed. Units are only for display; settings are metric. */
data class OnboardingDraft(
    val name: String = "",
    val email: String? = null,
    val sex: Sex? = null,
    val birthYearText: String = "",
    val metric: Boolean = true,
    val heightText: String = "",
    val feetText: String = "",
    val inchesText: String = "",
    val weightText: String = "",
    val activity: Activity = Activity.LOW,
    val exerciseDays: Int = 0,
    val exerciseMinutes: Int = 30,
    val climate: Climate = Climate.TEMPERATE,
    val pregnancy: Pregnancy = Pregnancy.NONE,
    val wake: LocalTime = LocalTime.of(7, 0),
    val sleep: LocalTime = LocalTime.of(23, 0),
    val glassMl: Int = 250,
    /** Set when the person changes the recommended goal (their doctor's advice, say). */
    val goalOverride: Int? = null,
    val starter: String = "koi",
    /** Where they live (ISO 3166 code), filled in with the phone's guess. Sign-up only; More changes it later. */
    val country: String? = null,
    /** The goal constants from the admin panel; not part of what's saved. */
    val formula: GoalFormula = GoalFormula.DEFAULT,
) {
    val birthYear: Int? get() = birthYearText.toIntOrNull()?.takeIf { LocalDate.now().year - it in 5..120 }

    val heightCm: Double?
        get() = if (metric) heightText.toDoubleOrNull()?.takeIf { it in 80.0..250.0 }
        else {
            val feet = feetText.toIntOrNull() ?: return null
            ((feet * 12 + (inchesText.toDoubleOrNull() ?: 0.0)) * 2.54).takeIf { it in 80.0..250.0 }
        }

    val weightKg: Double?
        get() = weightText.toDoubleOrNull()?.let { if (metric) it else it * 0.453592 }?.takeIf { it in 20.0..300.0 }?.let { (it * 10).roundToInt() / 10.0 }

    val exerciseMinPerWeek: Int get() = exerciseDays * exerciseMinutes

    fun toSettings() = UserSettings(
        weightKg = weightKg,
        activity = activity,
        climate = climate,
        wakeTime = wake,
        sleepTime = sleep,
        glassMl = glassMl,
        goalMlOverride = goalOverride,
        heightCm = heightCm,
        sex = sex,
        birthYear = birthYear,
        exerciseMinPerWeek = exerciseMinPerWeek,
        pregnancy = if (sex == Sex.MALE) Pregnancy.NONE else pregnancy,
    )

    /** The recommended goal (ignoring any change the person made) and how it was worked out. */
    val recommended: GoalBreakdown get() = GoalCalculator.breakdown(toSettings().copy(goalMlOverride = null), formula)

    val goalMl: Int get() = goalOverride ?: recommended.totalMl

    companion object {
        /** Settings already saved, as the forms show them (Settings → Daily goal). */
        fun from(s: UserSettings, formula: GoalFormula, name: String?) = OnboardingDraft(
            formula = formula,
            name = name.orEmpty(),
            sex = s.sex,
            birthYearText = s.birthYear?.toString().orEmpty(),
            heightText = s.heightCm?.roundToInt()?.toString().orEmpty(),
            weightText = s.weightKg?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }.orEmpty(),
            activity = s.activity,
            exerciseDays = exercisePlan(s.exerciseMinPerWeek).first,
            exerciseMinutes = exercisePlan(s.exerciseMinPerWeek).second,
            climate = s.climate,
            pregnancy = s.pregnancy,
            wake = s.wakeTime,
            sleep = s.sleepTime,
            glassMl = s.glassMl,
            goalOverride = s.goalMlOverride,
        )
    }
}

/** The minutes chips the survey offers for one exercise session. */
val EXERCISE_MINUTES = listOf(15, 30, 45, 60, 90, 120)

/** Days and minutes a session (from the chips) closest to a weekly total; (0, 30) for none. */
fun exercisePlan(minutesPerWeek: Int): Pair<Int, Int> {
    if (minutesPerWeek <= 0) return 0 to 30
    return (1..7).flatMap { d -> EXERCISE_MINUTES.map { m -> d to m } }
        .minWith(compareBy({ kotlin.math.abs(it.first * it.second - minutesPerWeek) }, { it.first }))
}

/** The sign-in step. */
sealed interface SignInState {
    data object Idle : SignInState
    data object Working : SignInState
    data class Error(val message: String) : SignInState
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val rescheduler: ReminderRescheduler,
    private val google: GoogleSignIn,
    private val session: AuthSession,
    private val scheduler: SyncScheduler,
    config: ConfigRepository,
    countryGuess: CountryGuess,
) : ViewModel() {

    private val formula = config.config.value.goal
    private val _draft = MutableStateFlow(OnboardingDraft(formula = formula, country = countryGuess.guess()))
    val draft: StateFlow<OnboardingDraft> = _draft

    private val _signIn = MutableStateFlow<SignInState>(SignInState.Idle)
    val signIn: StateFlow<SignInState> = _signIn

    init {
        // Also used by the Settings screens that edit the goal and reminder times.
        viewModelScope.launch {
            settings.current()?.let { saved ->
                _draft.value = OnboardingDraft.from(saved, formula, settings.displayName.first()).copy(email = session.email)
            }
        }
    }

    fun edit(change: OnboardingDraft.() -> OnboardingDraft) = _draft.update(change)

    /**
     * "Continue with Google". [onNewAccount] continues the survey (name and email filled in);
     * [onRestored] is for a returning account, whose pond came back, so sign-up is done.
     */
    fun continueWithGoogle(activity: AndroidActivity, onNewAccount: () -> Unit, onRestored: () -> Unit) {
        if (_signIn.value == SignInState.Working) return
        _signIn.value = SignInState.Working
        viewModelScope.launch {
            when (val r = google.signIn(activity)) {
                is GoogleSignInOutcome.SignedIn -> {
                    _signIn.value = SignInState.Idle
                    if (r.restored) {
                        rescheduler.reschedule()
                        onRestored()
                    } else {
                        _draft.update { d -> d.copy(email = r.email, name = d.name.ifBlank { r.name?.substringBefore(' ').orEmpty().take(20) }) }
                        onNewAccount()
                    }
                }
                GoogleSignInOutcome.Cancelled -> _signIn.value = SignInState.Idle
                is GoogleSignInOutcome.Failed -> _signIn.value = SignInState.Error(r.message)
            }
        }
    }

    fun save() {
        viewModelScope.launch { persist(firstRun = false) }
    }

    /** Saves, moves the next reminder to match, then calls [onDone]. */
    fun finish(onDone: () -> Unit) {
        viewModelScope.launch {
            persist(firstRun = settings.current() == null)
            rescheduler.reschedule()
            onDone()
        }
    }

    /**
     * First run writes everything, adopts the first buddy and sends the answers to the server; later
     * edits keep fields this flow doesn't show (overlay mode, peek position).
     */
    private suspend fun persist(firstRun: Boolean) {
        val d = _draft.value
        val next = d.toSettings()
        if (settings.current() == null) settings.save(next)
        else settings.update {
            it.copy(
                weightKg = next.weightKg, activity = next.activity, climate = next.climate, wakeTime = next.wakeTime,
                sleepTime = next.sleepTime, glassMl = next.glassMl, goalMlOverride = next.goalMlOverride, heightCm = next.heightCm,
                sex = next.sex, birthYear = next.birthYear, exerciseMinPerWeek = next.exerciseMinPerWeek, pregnancy = next.pregnancy,
            )
        }
        d.name.trim().takeIf { it.isNotEmpty() }?.let { settings.setDisplayName(it) }
        if (firstRun) {
            val buddy = STARTER_BUDDIES.first { it.slug == d.starter }
            val catalog = mapOf("froggy" to Triple("Froggy", "Tadpole", 7), "duckling" to Triple("Ducky", "Duckling", 30))[buddy.slug]
            settings.setActiveBuddy(ActiveBuddy(buddy.slug, catalog?.first ?: buddy.name, catalog?.second, catalog?.third))
            settings.setPendingStarter(buddy.slug)
            d.country?.let { settings.setCountry(it) }
        }
        scheduler.requestAccountSync(Duration.ofSeconds(1))
    }
}
