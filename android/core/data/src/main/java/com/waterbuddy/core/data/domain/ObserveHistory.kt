package com.waterbuddy.core.data.domain

import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.db.DrinkLogDao
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.DayTotal
import com.waterbuddy.core.mood.DailyTotals
import com.waterbuddy.core.mood.DayWindow
import com.waterbuddy.core.mood.GoalCalculator
import com.waterbuddy.core.mood.LoggedDrink
import com.waterbuddy.core.mood.Streaks
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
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

data class History(
    /** Oldest first, one entry per day (days without drinks included), ending today. */
    val days: List<DayTotal>,
    /** Every drink in [days], oldest first. */
    val drinks: List<LoggedDrink>,
    val currentStreak: Int,
    val bestStreak: Int,
    /** The awake window, for drawing a day hour by hour. */
    val wakeTime: LocalTime,
    val sleepTime: LocalTime,
) {
    val today: DayTotal get() = days.last()
    fun last(n: Int): List<DayTotal> = days.takeLast(n)
    fun averageMl(n: Int): Int = last(n).filter { it.totalMl > 0 }.map { it.totalMl }.average().let { if (it.isNaN()) 0 else it.toInt() }
    fun day(date: LocalDate): DayTotal? = days.firstOrNull { it.date == date }
    fun drinksOn(date: LocalDate): List<LoggedDrink> = drinks.filter { it.day == date }

    /** The first day anything was logged; null before the first drink. */
    val firstDay: LocalDate? get() = drinks.firstOrNull()?.day
}

/**
 * Daily totals for the stats screen and streaks, bucketed by hydration day (a drink at 1 AM counts
 * toward the day you were still awake in). Each past day is judged against the goal it had then. Moves
 * on to the new day by itself, so screens that stay open overnight don't count from yesterday.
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
            hydrationDays(settings.wakeTime, settings.sleepTime).flatMapLatest { todayDate ->
                val first = DayWindow.of(todayDate.minusDays(days - 1L), settings.wakeTime, settings.sleepTime)
                val fromMs = first.dayStart.atZone(clock.zone).toInstant().toEpochMilli()
                val goal = GoalCalculator.dailyGoalMl(settings, formula)
                dao.observeSince(fromMs).map { rows ->
                    val drinks = rows.map { row ->
                        val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(row.loggedAtEpochMs), clock.zone)
                        val day = DayWindow.containing(at, settings.wakeTime, settings.sleepTime).wakeAt.toLocalDate()
                        LoggedDrink(day, at, row.amountMl, row.goalMl)
                    }.filter { !it.day.isAfter(todayDate) }
                    val list = DailyTotals.of(drinks, todayDate.minusDays(days - 1L), todayDate, goal)
                    History(list, drinks, Streaks.current(list, todayDate), Streaks.best(list), settings.wakeTime, settings.sleepTime)
                }
            }
        }

    /** Today's hydration day, emitted again whenever it changes (checked every minute). */
    private fun hydrationDays(wake: LocalTime, sleep: LocalTime): Flow<LocalDate> = flow {
        while (true) {
            val now = LocalDateTime.now(clock)
            emit(DayWindow.containing(now, wake, sleep).wakeAt.toLocalDate())
            delay((60 - now.second) * 1000L)
        }
    }.distinctUntilChanged()
}
