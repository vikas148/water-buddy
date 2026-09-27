package com.waterbuddy.core.data.domain

import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.config.RemoteConfig
import com.waterbuddy.core.data.repository.DrinkRepository
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.DrinkLog
import com.waterbuddy.core.model.Mood
import com.waterbuddy.core.model.TimeOfDay
import com.waterbuddy.core.model.UserSettings
import com.waterbuddy.core.mood.DayWindow
import com.waterbuddy.core.mood.GoalCalculator
import com.waterbuddy.core.mood.Hydration
import com.waterbuddy.core.mood.MoodEngine
import java.time.Clock
import java.time.LocalDateTime
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

data class TodayStatus(
    val settings: UserSettings,
    val window: DayWindow,
    val logs: List<DrinkLog>,
    val totalMl: Int,
    val goalMl: Int,
    val percent: Int,
    val timeOfDay: TimeOfDay,
    val behindSchedule: Boolean,
    val mood: Mood,
    /** Flags, message packs and settings from the admin panel. */
    val config: RemoteConfig,
)

/** Everything the pond, pet and notifications need, recomputed on every log and every minute. */
class ObserveTodayStatus @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val drinks: DrinkRepository,
    private val configRepository: ConfigRepository,
    private val clock: Clock,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    operator fun invoke(): Flow<TodayStatus> =
        settingsRepository.settings.filterNotNull().flatMapLatest { settings ->
            minuteTicker()
                .map { now -> DayWindow.containing(now, settings.wakeTime, settings.sleepTime) }
                .distinctUntilChanged()
                .flatMapLatest { window ->
                    combine(drinks.observeBetween(window.dayStart, window.dayEnd), minuteTicker(), configRepository.config) { logs, now, config ->
                        build(settings, window, logs, now, config)
                    }
                }
        }

    /** One-shot snapshot for receivers and schedulers that can't collect a flow. */
    suspend fun now(): TodayStatus? {
        val settings = settingsRepository.current() ?: return null
        val now = LocalDateTime.now(clock)
        val window = DayWindow.containing(now, settings.wakeTime, settings.sleepTime)
        val total = drinks.totalBetween(window.dayStart, window.dayEnd)
        return build(settings, window, emptyList(), now, configRepository.config.value, totalOverride = total)
    }

    private fun build(
        settings: UserSettings,
        window: DayWindow,
        logs: List<DrinkLog>,
        now: LocalDateTime,
        config: RemoteConfig,
        totalOverride: Int? = null,
    ): TodayStatus {
        val total = totalOverride ?: logs.sumOf { it.amountMl }
        val goal = GoalCalculator.dailyGoalMl(settings, config.goal)
        val percent = Hydration.percent(total, goal)
        val timeOfDay = window.timeOfDay(now)
        val behind = Hydration.isBehindSchedule(window, now, total, goal, settings.glassMl)
        val mood = MoodEngine.mood(timeOfDay, percent, behind, streak = 0, minutesSinceLastNudge = null)
        return TodayStatus(settings, window, logs, total, goal, percent, timeOfDay, behind, mood, config)
    }

    private fun minuteTicker(): Flow<LocalDateTime> = flow {
        while (true) {
            val now = LocalDateTime.now(clock)
            emit(now)
            delay((60 - now.second) * 1000L)
        }
    }
}
