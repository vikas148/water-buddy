package com.waterbuddy.feature.today.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.domain.History
import com.waterbuddy.core.data.domain.ObserveHistory
import com.waterbuddy.core.designsystem.FrostedCard
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.model.DayTotal
import com.waterbuddy.core.mood.DayWindow
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class StatsViewModel @Inject constructor(observeHistory: ObserveHistory, config: ConfigRepository) : ViewModel() {
    /** The year the app keeps; free users browse the last 30 days of it. */
    val history: StateFlow<History?> = observeHistory(days = PREMIUM_HISTORY_DAYS.toInt()).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val premium: StateFlow<Boolean> = config.config.map { it.premium.active }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), config.config.value.premium.active)
}

/** Streak goals shared with the app's evolution story: tadpole, frog, legend. */
data class Achievement(val days: Int, val title: String)

val Achievements = listOf(Achievement(7, "Tadpole"), Achievement(30, "Frog"), Achievement(100, "Legend"))

@Composable
fun StatsScreen(
    onOpenPremium: () -> Unit,
    /** At the very bottom: a banner, when the admin panel puts one here. */
    footer: @Composable () -> Unit = {},
    viewModel: StatsViewModel = hiltViewModel(),
) {
    val history by viewModel.history.collectAsStateWithLifecycle()
    val premium by viewModel.premium.collectAsStateWithLifecycle()
    var range by rememberSaveable { mutableStateOf(Range.WEEK) }
    // A day inside the page shown; null follows today (also after midnight).
    var anchor by rememberSaveable { mutableStateOf<Long?>(null) }

    val h = history
    if (h == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val today = h.today.date
    val period = Period.containing(range, anchor?.let(LocalDate::ofEpochDay) ?: today)
    fun show(r: Range, date: LocalDate) {
        range = r
        anchor = date.takeIf { it != today }?.toEpochDay()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Your Progress", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        StreakCard(h, onDay = { show(Range.DAY, it) })

        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            Range.entries.forEachIndexed { i, r ->
                SegmentedButton(
                    selected = range == r,
                    onClick = {
                        // The new page shows the same moment: the day picked, else today if it's on the page.
                        val keep = if (today in period) today else period.end
                        show(r, if (r == Range.YEAR) today else keep)
                    },
                    shape = SegmentedButtonDefaults.itemShape(i, Range.entries.size),
                ) { Text(r.label) }
            }
        }

        val locked = range == Range.YEAR && !premium
        if (!locked) {
            PeriodBar(
                period = period,
                today = today,
                back = backFrom(period, today, h.firstDay, premium),
                forward = canGoForward(period, today),
                onBack = { show(range, period.previous().end) },
                onForward = { show(range, minOf(period.next().start, today)) },
                onToday = { show(range, today) },
                onPremium = onOpenPremium,
            )
        }
        FrostedCard(Modifier.fillMaxWidth()) {
            when (range) {
                Range.DAY -> DayView(h, period.start)
                Range.WEEK -> WeekView(h, period, today, onOpenDay = { show(Range.DAY, it) })
                Range.MONTH -> MonthView(h, period, today, onOpenDay = { show(Range.DAY, it) })
                Range.YEAR -> if (premium) {
                    YearView(h, today, onOpenMonth = { show(Range.MONTH, it) })
                } else {
                    PremiumTeaser(Icons.Rounded.CalendarMonth, "Your whole year", "See every month at a glance, and tap one to look inside. Part of Premium.", onOpenPremium)
                }
            }
        }
        if (!locked) Summary(range, h, period, today)

        AchievementsSection(h)

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Insights", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            PremiumLabel()
        }
        if (premium) {
            InsightCards(Insights.from(h.days))
            PatternCards(Patterns.from(h.drinks, today))
        } else {
            PremiumStatsTeaser(onOpenPremium)
        }
        footer()
    }
}

// ---------------------------------------------------------------------------------------------
// Streak

@Composable
private fun StreakCard(h: History, onDay: (LocalDate) -> Unit) {
    val status = StreakStatus(h.currentStreak, h.bestStreak, h.today.totalMl, h.today.goalMl)
    FrostedCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(WaterColors.Sun.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = WaterColors.Sun, modifier = Modifier.size(34.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    "${status.current}-day streak",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Best: ${status.best} ${if (status.best == 1) "day" else "days"} · a day counts when you reach your goal",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(status.message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp, bottom = 10.dp))
        // The last 7 days: tap one to see it.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            h.last(7).forEach { d ->
                val isToday = d == h.today
                Column(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button, onClickLabel = "See ${d.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())}") { onDay(d.date) }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                        .semantics { contentDescription = dayDescription(d) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        if (isToday) "Today" else d.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    DayDot(d, size = 32.dp, outlined = isToday)
                }
            }
        }
    }
}

/** A day as a ring that fills toward the goal; full and ticked when reached. */
@Composable
private fun DayDot(d: DayTotal?, size: Dp, outlined: Boolean = false, selected: Boolean = false, label: String? = null, future: Boolean = false) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val fraction = if (d == null || d.goalMl <= 0) 0f else (d.totalMl.toFloat() / d.goalMl).coerceIn(0f, 1f)
    Box(Modifier.size(size).alpha(if (future) 0.35f else 1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = this.size.minDimension * 0.12f
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            if (d?.met == true) {
                drawCircle(WaterColors.Blue)
            } else {
                drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                if (fraction > 0f) drawArc(WaterColors.BlueLight, -90f, 360f * fraction, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            if (selected) drawCircle(WaterColors.Navy, radius = this.size.minDimension / 2, style = Stroke(stroke * 0.8f))
            else if (outlined) drawCircle(WaterColors.Sun, radius = this.size.minDimension / 2, style = Stroke(stroke * 0.6f))
        }
        when {
            label != null -> Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = if (d?.met == true) Color.White else MaterialTheme.colorScheme.onSurface,
            )
            d?.met == true -> Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.55f))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The page header: ‹ title ›

@Composable
private fun PeriodBar(
    period: Period,
    today: LocalDate,
    back: Back,
    forward: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onToday: () -> Unit,
    onPremium: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        when (back) {
            Back.OPEN -> IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Earlier") }
            Back.PREMIUM -> IconButton(onClick = onPremium) {
                Box {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Older history comes with Premium", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = WaterColors.Sun, modifier = Modifier.size(12.dp).align(Alignment.TopEnd))
                }
            }
            Back.NONE -> IconButton(onClick = {}, enabled = false) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = null) }
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(periodTitle(period, today), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            if (today !in period) {
                Text(
                    "Back to today",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onToday).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        IconButton(onClick = onForward, enabled = forward) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = if (forward) "Later" else null) }
    }
}

private fun periodTitle(p: Period, today: LocalDate): String {
    val locale = Locale.getDefault()
    return when (p.range) {
        Range.DAY -> when (p.start) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> p.start.format(DateTimeFormatter.ofPattern("EEE, MMM d", locale))
        }
        Range.WEEK -> {
            val start = p.start.format(DateTimeFormatter.ofPattern("MMM d", locale))
            val end = p.end.format(DateTimeFormatter.ofPattern(if (p.start.month == p.end.month) "d" else "MMM d", locale))
            "$start – $end"
        }
        Range.MONTH -> p.start.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale))
        Range.YEAR -> "Last 12 months"
    }
}

// ---------------------------------------------------------------------------------------------
// Bars, shared by the day, week and year pages

private data class Bar(val label: String, val fraction: Float, val met: Boolean, val future: Boolean, val description: String)

@Composable
private fun Bars(bars: List<Bar>, selected: Int?, onSelect: (Int) -> Unit, goalFraction: Float?, animationKey: Any, height: Dp = 170.dp) {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(animationKey) {
        grow.snapTo(0f)
        grow.animateTo(1f, tween(durationMillis = 550, easing = FastOutSlowInEasing))
    }
    val track = MaterialTheme.colorScheme.surfaceVariant
    Box(Modifier.fillMaxWidth().height(height)) {
        Row(Modifier.fillMaxSize()) {
            bars.forEachIndexed { i, b ->
                val dim = selected != null && selected != i
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(enabled = !b.future, role = Role.Button, onClickLabel = "Show details") { onSelect(i) }
                        .semantics { contentDescription = b.description }
                        .drawBehind {
                            val barWidth = size.width * if (bars.size > 10) 0.62f else 0.5f
                            val left = (size.width - barWidth) / 2
                            val corner = CornerRadius(barWidth / 2)
                            drawRoundRect(track.copy(alpha = if (b.future) 0.4f else 1f), Offset(left, 0f), Size(barWidth, size.height), corner)
                            val barHeight = size.height * b.fraction.coerceIn(0f, 1f) * grow.value
                            if (barHeight > 0f) {
                                val colors = if (b.met) listOf(WaterColors.BlueLight, WaterColors.BlueDeep) else listOf(Color(0xFF9CCBFF), WaterColors.BlueLight)
                                drawRoundRect(
                                    Brush.verticalGradient(colors, startY = size.height - barHeight, endY = size.height),
                                    Offset(left, size.height - barHeight),
                                    Size(barWidth, barHeight),
                                    corner,
                                    alpha = if (dim) 0.45f else 1f,
                                )
                            }
                            if (selected == i) {
                                drawRoundRect(WaterColors.Navy, Offset(left - 3f, -3f), Size(barWidth + 6f, size.height + 6f), CornerRadius(barWidth / 2 + 3f), style = Stroke(3.dp.toPx()))
                            }
                        },
                )
            }
        }
        if (goalFraction != null) {
            Canvas(Modifier.fillMaxSize()) {
                val y = size.height * (1f - goalFraction.coerceIn(0f, 1f))
                drawLine(WaterColors.Sun, Offset(0f, y), Offset(size.width, y), strokeWidth = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        bars.forEach { b ->
            Text(b.label, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** What was tapped, and a way to look closer. */
@Composable
private fun Callout(title: String, detail: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(WaterColors.Blue.copy(alpha = 0.08f))
            .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

private fun dayDescription(d: DayTotal): String {
    val date = d.date.format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.getDefault()))
    return "$date: ${liters(d.totalMl)} of ${liters(d.goalMl)}" + if (d.met) ", goal reached" else ""
}

private fun dayDetail(d: DayTotal): String {
    val percent = if (d.goalMl > 0) d.totalMl * 100 / d.goalMl else 0
    return "${liters(d.totalMl)} of ${liters(d.goalMl)} · $percent%" + if (d.met) " · goal reached ✓" else ""
}

// ---------------------------------------------------------------------------------------------
// Pages

/** One day, hour by hour from wake-up to bedtime, and its drinks. */
@Composable
private fun DayView(h: History, date: LocalDate) {
    val day = h.day(date) ?: DayTotal(date, 0, h.today.goalMl)
    val drinks = h.drinksOn(date)
    val window = DayWindow.of(date, h.wakeTime, h.sleepTime)
    val hours = Duration.between(window.wakeAt, window.sleepAt).toHours().toInt().coerceIn(1, 24)
    val perHour = IntArray(hours)
    val countPerHour = IntArray(hours)
    drinks.forEach { d ->
        val i = Duration.between(window.wakeAt, d.at).toHours().toInt()
        if (i in 0 until hours) {
            perHour[i] += d.ml
            countPerHour[i]++
        }
    }
    val outside = drinks.filter { Duration.between(window.wakeAt, it.at).toHours().toInt() !in 0 until hours }.sumOf { it.ml }
    val maxMl = maxOf(perHour.maxOrNull() ?: 0, 250)
    val locale = LocalConfiguration.current.locales[0]
    val hourFormat = DateTimeFormatter.ofPattern("ha", locale)
    var selected by rememberSaveable(date) { mutableStateOf<Int?>(null) }

    Text(dayDetail(day), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(8.dp))
    val bars = (0 until hours).map { i ->
        val start = window.wakeAt.plusHours(i.toLong())
        Bar(
            label = if (i % 3 == 0) start.format(hourFormat).lowercase(locale) else "",
            fraction = perHour[i].toFloat() / maxMl,
            met = day.met,
            future = start.isAfter(LocalDateTime.now()),
            description = "${start.format(hourFormat)}: ${perHour[i]} ml",
        )
    }
    Bars(bars, selected, onSelect = { selected = if (selected == it) null else it }, goalFraction = null, animationKey = date, height = 140.dp)
    selected?.let { i ->
        val start = window.wakeAt.plusHours(i.toLong())
        val n = countPerHour[i]
        Callout(
            "${start.format(hourFormat)} – ${start.plusHours(1).format(hourFormat)}",
            if (n == 0) "Nothing logged" else "${liters(perHour[i])} in $n ${if (n == 1) "drink" else "drinks"}",
        )
    }
    Spacer(Modifier.height(12.dp))
    if (drinks.isEmpty()) {
        Text("Nothing logged this day.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        val timeFormat = DateTimeFormatter.ofPattern("h:mm a", locale)
        Text("Drinks", style = MaterialTheme.typography.titleSmall)
        drinks.sortedByDescending { it.at }.forEach { d ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.LocalDrink, contentDescription = null, tint = WaterColors.Blue, modifier = Modifier.size(18.dp))
                Text(d.at.format(timeFormat), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp).weight(1f))
                Text("${d.ml} ml", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            }
        }
        if (outside > 0) {
            Text(
                "${liters(outside)} was logged outside your waking hours.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A calendar week as bars; tap one for the day. */
@Composable
private fun WeekView(h: History, period: Period, today: LocalDate, onOpenDay: (LocalDate) -> Unit) {
    val days = (0 until period.length).map { period.start.plusDays(it.toLong()) }
    val totals = days.map { d -> h.day(d) }
    val goal = totals.lastOrNull { it != null }?.goalMl ?: h.today.goalMl
    val maxMl = maxOf(goal, totals.maxOfOrNull { it?.totalMl ?: 0 } ?: 0).coerceAtLeast(1)
    var selected by rememberSaveable(period.start) { mutableStateOf<Int?>(null) }
    val bars = days.mapIndexed { i, d ->
        val t = totals[i]
        Bar(
            label = d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
            fraction = (t?.totalMl ?: 0).toFloat() / maxMl,
            met = t?.met == true,
            future = d.isAfter(today),
            description = t?.let(::dayDescription) ?: d.toString(),
        )
    }
    Bars(bars, selected, onSelect = { selected = if (selected == it) null else it }, goalFraction = goal.toFloat() / maxMl, animationKey = period.start)
    selected?.let { i ->
        val t = totals[i] ?: DayTotal(days[i], 0, goal)
        Callout(days[i].format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault())), dayDetail(t), "See the day") { onOpenDay(days[i]) }
    }
}

/** A month as a calendar: each day fills toward its goal. */
@Composable
private fun MonthView(h: History, period: Period, today: LocalDate, onOpenDay: (LocalDate) -> Unit) {
    val locale = Locale.getDefault()
    val firstDayOfWeek = WeekFields.of(locale).firstDayOfWeek
    val lead = (period.start.dayOfWeek.value - firstDayOfWeek.value + 7) % 7
    var selected by rememberSaveable(period.start) { mutableStateOf<Int?>(null) }
    val cells: List<LocalDate?> = List(lead) { null } + (0 until period.length).map { period.start.plusDays(it.toLong()) }

    Row(Modifier.fillMaxWidth()) {
        (0 until 7).forEach { i ->
            Text(
                firstDayOfWeek.plus(i.toLong()).getDisplayName(TextStyle.NARROW, locale),
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Spacer(Modifier.height(6.dp))
    cells.chunked(7).forEach { week ->
        Row(Modifier.fillMaxWidth()) {
            (0 until 7).forEach { i ->
                val date = week.getOrNull(i)
                Box(Modifier.weight(1f).aspectRatio(1f).padding(3.dp), contentAlignment = Alignment.Center) {
                    if (date != null) {
                        val total = h.day(date)
                        val future = date.isAfter(today)
                        val index = date.dayOfMonth - 1
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .clickable(enabled = !future, role = Role.Button, onClickLabel = "Show details") { selected = if (selected == index) null else index }
                                .semantics { contentDescription = total?.let(::dayDescription) ?: date.toString() },
                            contentAlignment = Alignment.Center,
                        ) {
                            DayDot(total, size = 36.dp, outlined = date == today, selected = selected == index, label = date.dayOfMonth.toString(), future = future)
                        }
                    }
                }
            }
        }
    }
    val upToToday = (0 until period.length).map { period.start.plusDays(it.toLong()) }.filter { !it.isAfter(today) }.mapNotNull { h.day(it) }
    Text(
        "${upToToday.count { it.met }} goal days this month",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
    )
    selected?.let { i ->
        val date = period.start.plusDays(i.toLong())
        val t = h.day(date) ?: DayTotal(date, 0, h.today.goalMl)
        Callout(date.format(DateTimeFormatter.ofPattern("EEEE, MMM d", locale)), dayDetail(t), "See the day") { onOpenDay(date) }
    }
}

/** Premium: the last 12 months, each bar the average day; tap one to open that month. */
@Composable
private fun YearView(h: History, today: LocalDate, onOpenMonth: (LocalDate) -> Unit) {
    val goal = h.today.goalMl
    val months = monthlyAverages(h.days, today, goal)
    val maxMl = maxOf(goal, months.maxOfOrNull { it.totalMl } ?: 0).coerceAtLeast(1)
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    Text("Average day, month by month", style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(8.dp))
    val bars = months.map { m ->
        Bar(
            label = m.date.month.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
            fraction = m.totalMl.toFloat() / maxMl,
            met = m.met,
            future = false,
            description = "${m.date.month.getDisplayName(TextStyle.FULL, Locale.getDefault())}: ${liters(m.totalMl)} a day",
        )
    }
    Bars(bars, selected, onSelect = { selected = if (selected == it) null else it }, goalFraction = goal.toFloat() / maxMl, animationKey = "year")
    selected?.let { i ->
        val month = YearMonth.from(months[i].date)
        val inMonth = h.days.filter { YearMonth.from(it.date) == month }
        Callout(
            month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())),
            if (months[i].totalMl == 0) "Nothing logged" else "${liters(months[i].totalMl)} a day on average · ${inMonth.count { it.met }} goal days",
            "See the month",
        ) { onOpenMonth(month.atDay(1)) }
    }
}

// ---------------------------------------------------------------------------------------------
// Totals for the page shown

@Composable
private fun Summary(range: Range, h: History, period: Period, today: LocalDate) {
    if (range == Range.DAY) {
        val day = h.day(period.start) ?: DayTotal(period.start, 0, h.today.goalMl)
        val drinks = h.drinksOn(period.start)
        val first = drinks.minByOrNull { it.at }?.at?.toLocalTime()
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard("Total", liters(day.totalMl), Icons.Rounded.WaterDrop, WaterColors.Blue, Modifier.weight(1f))
            StatCard("Of your goal", "${if (day.goalMl > 0) day.totalMl * 100 / day.goalMl else 0}%", Icons.Rounded.EmojiEvents, WaterColors.Leaf, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard("Drinks", drinks.size.toString(), Icons.Rounded.LocalDrink, WaterColors.Heart, Modifier.weight(1f))
            StatCard("First glass", first?.let(::clock) ?: "–", Icons.Rounded.WbSunny, WaterColors.Sun, Modifier.weight(1f))
        }
        return
    }
    val days = h.days.filter { it.date in period && !it.date.isAfter(today) }
    val s = PeriodSummary.of(days)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatCard("Total", liters(s.totalMl), Icons.Rounded.WaterDrop, WaterColors.Blue, Modifier.weight(1f))
        StatCard("Daily average", liters(s.averageMl), Icons.AutoMirrored.Rounded.TrendingUp, WaterColors.Water, Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatCard("Goal days", "${s.goalDays} of ${s.days}", Icons.Rounded.EmojiEvents, WaterColors.Leaf, Modifier.weight(1f))
        StatCard(
            s.bestDay?.let { "Best day, ${it.date.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()))}" } ?: "Best day",
            s.bestDay?.let { liters(it.totalMl) } ?: "–",
            Icons.Rounded.LocalFireDepartment,
            WaterColors.Sun,
            Modifier.weight(1f),
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Achievements

@Composable
private fun AchievementsSection(h: History) {
    Text("Achievements", style = MaterialTheme.typography.titleLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Achievements.forEach { a -> AchievementBadge(a, unlocked = h.bestStreak >= a.days, Modifier.weight(1f)) }
    }
    val next = Achievements.firstOrNull { it.days > h.bestStreak }
    FrostedCard(Modifier.fillMaxWidth()) {
        if (next == null) {
            Text("You've earned every badge. Legend! 🏆", style = MaterialTheme.typography.bodyMedium)
        } else {
            val current = h.currentStreak.coerceAtMost(next.days)
            Text("Next: the ${next.title} badge", style = MaterialTheme.typography.titleSmall)
            Text(
                "$current of ${next.days} days in a row",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LinearProgressIndicator(
                progress = { current.toFloat() / next.days },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(8.dp).clip(CircleShape),
                color = WaterColors.Leaf,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Premium

@Composable
private fun PremiumLabel() {
    Row(
        Modifier.clip(CircleShape).background(WaterColors.Sun.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = WaterColors.Sun, modifier = Modifier.size(14.dp))
        Text("Premium", style = MaterialTheme.typography.labelMedium, color = WaterColors.Sun)
    }
}

/** What Premium adds to Stats, for free users. */
@Composable
private fun PremiumStatsTeaser(onOpenPremium: () -> Unit) {
    FrostedCard(Modifier.fillMaxWidth()) {
        Text("Get to know your habits", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        listOf(
            Icons.Rounded.History to "All your history (free: the last 30 days)",
            Icons.Rounded.CalendarMonth to "Your whole year, month by month",
            Icons.Rounded.Schedule to "When in the day you drink the most",
            Icons.Rounded.WbSunny to "Your usual first and last glass",
            Icons.Rounded.Insights to "Best weekday, biggest day, and this month vs the last",
            Icons.Rounded.WaterDrop to "All-time water and days tracked",
        ).forEach { (icon, text) ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = WaterColors.Sun, modifier = Modifier.size(20.dp))
                Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 10.dp).weight(1f))
                Icon(Icons.Rounded.Lock, contentDescription = "Premium", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            }
        }
        TextButton(onClick = onOpenPremium, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text("See Premium")
        }
    }
}

/** A locked Premium feature: what it is, and a way to the paywall. */
@Composable
private fun PremiumTeaser(icon: ImageVector, title: String, body: String, onOpenPremium: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(WaterColors.Sun.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = WaterColors.Sun)
        }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        TextButton(onClick = onOpenPremium) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text("See Premium")
        }
    }
}

@Composable
private fun InsightCards(insights: Insights) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatCard("Goal days, last 30", "${insights.goalDays30} of 30", Icons.Rounded.EmojiEvents, WaterColors.Leaf, Modifier.weight(1f))
        StatCard(
            "Best weekday",
            insights.bestWeekday?.getDisplayName(TextStyle.FULL, Locale.getDefault()) ?: "Soon",
            Icons.Rounded.CalendarMonth,
            WaterColors.Heart,
            Modifier.weight(1f),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatCard(
            "Vs. 30 days before",
            insights.monthChangePercent?.let { if (it >= 0) "+$it%" else "$it%" } ?: "–",
            Icons.AutoMirrored.Rounded.TrendingUp,
            WaterColors.Blue,
            Modifier.weight(1f),
        )
        StatCard(
            insights.biggestDay?.let { "Biggest day, ${it.date.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()))}" } ?: "Biggest day",
            insights.biggestDay?.let { liters(it.totalMl) } ?: "–",
            Icons.Rounded.WaterDrop,
            WaterColors.Water,
            Modifier.weight(1f),
        )
    }
}

private val PartColors = mapOf(
    PartOfDay.MORNING to Color(0xFFFFC857),
    PartOfDay.AFTERNOON to Color(0xFF4FC3F7),
    PartOfDay.EVENING to Color(0xFF7E8CE0),
    PartOfDay.NIGHT to Color(0xFF34406B),
)

@Composable
private fun PatternCards(p: Patterns) {
    FrostedCard(Modifier.fillMaxWidth()) {
        Text("When you drink", style = MaterialTheme.typography.titleSmall)
        Text("Your water by part of the day, last 30 days", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        if (p.shares.isEmpty()) {
            Text("Log a few drinks to see your pattern.", style = MaterialTheme.typography.bodyMedium)
        } else {
            Row(Modifier.fillMaxWidth().height(18.dp).clip(CircleShape)) {
                PartOfDay.entries.forEach { part ->
                    val share = p.shares[part] ?: 0
                    if (share > 0) Box(Modifier.weight(share.toFloat()).fillMaxHeight().background(PartColors.getValue(part)))
                }
            }
            Spacer(Modifier.height(8.dp))
            PartOfDay.entries.forEach { part ->
                Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(PartColors.getValue(part)))
                    Text(part.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp).width(96.dp))
                    Text("${p.shares[part] ?: 0}%", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatCard("Usual first glass", p.firstGlass?.let(::clock) ?: "Soon", Icons.Rounded.WbSunny, WaterColors.Sun, Modifier.weight(1f))
        StatCard("Usual last glass", p.lastGlass?.let(::clock) ?: "Soon", Icons.Rounded.Bedtime, WaterColors.Navy, Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatCard("All-time water", liters(p.lifetimeMl.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()), Icons.Rounded.WaterDrop, WaterColors.Blue, Modifier.weight(1f))
        StatCard("Days tracked", "${p.daysTracked} · ${p.drinks} drinks", Icons.Rounded.CalendarMonth, WaterColors.Leaf, Modifier.weight(1f))
    }
}

private fun clock(time: LocalTime): String = time.format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))

@Composable
private fun StatCard(title: String, value: String, icon: ImageVector, tint: Color, modifier: Modifier) {
    FrostedCard(modifier) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = tint)
            Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        }
    }
}

@Composable
private fun AchievementBadge(a: Achievement, unlocked: Boolean, modifier: Modifier) {
    FrostedCard(modifier, padding = 10.dp) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(if (unlocked) Color(0xFFE3F6E8) else MaterialTheme.colorScheme.surfaceVariant)
                    .then(if (unlocked) Modifier.border(2.dp, WaterColors.Leaf, CircleShape) else Modifier)
                    .alpha(if (unlocked) 1f else 0.45f),
                contentAlignment = Alignment.Center,
            ) {
                when (a.days) {
                    7 -> Tadpole(Modifier.size(40.dp))
                    30 -> Frog(Modifier.size(40.dp))
                    else -> Icon(Icons.Rounded.EmojiEvents, contentDescription = null, tint = WaterColors.Sun, modifier = Modifier.size(34.dp))
                }
                if (!unlocked) Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp).align(Alignment.BottomEnd))
            }
            Text("${a.days} days", style = MaterialTheme.typography.labelMedium)
            Text(a.title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val FrogGreen = Color(0xFF5CC46A)
private val FrogDark = Color(0xFF2F8A43)

@Composable
private fun Tadpole(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawCircle(FrogDark, radius = w * 0.24f, center = Offset(w * 0.38f, h * 0.45f))
        val tail = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.55f, h * 0.40f)
            cubicTo(w * 0.75f, h * 0.30f, w * 0.80f, h * 0.65f, w * 0.95f, h * 0.55f)
            cubicTo(w * 0.80f, h * 0.75f, w * 0.70f, h * 0.50f, w * 0.55f, h * 0.55f)
            close()
        }
        drawPath(tail, FrogDark)
        drawCircle(Color.White, radius = w * 0.06f, center = Offset(w * 0.32f, h * 0.40f))
        drawCircle(Color.Black, radius = w * 0.03f, center = Offset(w * 0.32f, h * 0.40f))
    }
}

@Composable
private fun Frog(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawOval(FrogGreen, topLeft = Offset(w * 0.12f, h * 0.35f), size = Size(w * 0.76f, h * 0.55f))
        listOf(0.32f, 0.68f).forEach { x ->
            drawCircle(FrogGreen, radius = w * 0.14f, center = Offset(w * x, h * 0.34f))
            drawCircle(Color.White, radius = w * 0.09f, center = Offset(w * x, h * 0.33f))
            drawCircle(Color.Black, radius = w * 0.045f, center = Offset(w * x, h * 0.34f))
        }
        drawArc(FrogDark, 20f, 140f, false, Offset(w * 0.32f, h * 0.52f), Size(w * 0.36f, h * 0.2f), style = Stroke(w * 0.04f))
    }
}
