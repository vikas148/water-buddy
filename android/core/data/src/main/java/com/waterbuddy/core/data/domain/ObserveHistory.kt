package com.waterbuddy.core.data.domain

import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.db.DrinkLogDao
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.DayTotal
import com.waterbuddy.core.mood.DayWindow
import com.waterbuddy.core.mood.GoalCalculator
import com.waterbuddy.core.mood.Streaks
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

data class History(
    /** Oldest first, one entry per day (days without drinks included), ending today. */
    val days: List<DayTotal>,
    val currentStreak: Int,
    val bestStreak: Int,
) {
    val today: DayTotal get() = days.last()
    fun last(n: Int): List<DayTotal> = days.takeLast(n)
    fun averageMl(n: Int): Int = last(n).filter { it.totalMl > 0 }.map { it.totalMl }.average().let { if (it.isNaN()) 0 else it.toInt() }
}

/**
 * Daily totals for the stats screen and streaks, bucketed by hydration day (a drink at
 * 1 AM counts toward the day you were still awake in). Uses today's goal for every day
 * until per-day goals are stored.
 */
class ObserveHistory @Inject constructor(
    private val dao: DrinkLogDao,
    private val settingsRepository: SettingsRepository,
    private val configRepository: ConfigRepository,
    private val clock: Clock,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    operator fun invoke(days: Int = 120): Flow<History> =
        combine(settingsRepository.settings.filterNotNull(), configRepository.config.map { it.goal }.distinctUntilChanged(), ::Pair).flatMapLatest { (settings, formula) ->
            val now = LocalDateTime.now(clock)
            val today = DayWindow.containing(now, settings.wakeTime, settings.sleepTime)
            val first = DayWindow.of(today.wakeAt.toLocalDate().minusDays(days - 1L), settings.wakeTime, settings.sleepTime)
            val fromMs = first.dayStart.atZone(clock.zone).toInstant().toEpochMilli()
            val goal = GoalCalculator.dailyGoalMl(settings, formula)
            dao.observeSince(fromMs).map { rows ->
                val totals = HashMap<LocalDate, Int>()
                for (row in rows) {
                    val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(row.loggedAtEpochMs), clock.zone)
                    val date = DayWindow.containing(at, settings.wakeTime, settings.sleepTime).wakeAt.toLocalDate()
                    totals[date] = (totals[date] ?: 0) + row.amountMl
                }
                val todayDate = today.wakeAt.toLocalDate()
                val list = (days - 1 downTo 0).map { back ->
                    val d = todayDate.minusDays(back.toLong())
                    DayTotal(d, totals[d] ?: 0, goal)
                }
                History(list, Streaks.current(list, todayDate), Streaks.best(list))
            }
        }
}
