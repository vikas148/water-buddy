package com.waterbuddy.feature.today.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.domain.History
import com.waterbuddy.core.data.domain.ObserveHistory
import com.waterbuddy.core.data.domain.ObserveTodayStatus
import com.waterbuddy.core.data.domain.TodayStatus
import com.waterbuddy.core.designsystem.FrostedCard
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.model.DayTotal
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class StatsViewModel @Inject constructor(observeHistory: ObserveHistory, observeToday: ObserveTodayStatus, config: ConfigRepository) : ViewModel() {
    /** A year, for the Premium year view; streaks come from the same days. */
    val history: StateFlow<History?> = observeHistory(days = 366).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val premium: StateFlow<Boolean> = config.config.map { it.premium.active }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), config.config.value.premium.active)
    val today: StateFlow<TodayStatus?> = observeToday().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

private enum class Range(val label: String) { DAY("Day"), WEEK("Week"), MONTH("Month"), YEAR("Year") }

/** Streak goals shared with the app's evolution story: tadpole, frog, legend. */
data class Achievement(val days: Int, val title: String)

val Achievements = listOf(Achievement(7, "Tadpole"), Achievement(30, "Frog"), Achievement(100, "Legend"))

@Composable
fun StatsScreen(onOpenPremium: () -> Unit, viewModel: StatsViewModel = hiltViewModel()) {
    val history by viewModel.history.collectAsStateWithLifecycle()
    val today by viewModel.today.collectAsStateWithLifecycle()
    val premium by viewModel.premium.collectAsStateWithLifecycle()
    var range by rememberSaveable { mutableRange() }

    val h = history
    if (h == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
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
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            Range.entries.forEachIndexed { i, r ->
                SegmentedButton(selected = range == r, onClick = { range = r }, shape = SegmentedButtonDefaults.itemShape(i, Range.entries.size)) { Text(r.label) }
            }
        }
        FrostedCard(Modifier.fillMaxWidth()) {
            when (range) {
                Range.DAY -> DayChart(today)
                Range.WEEK -> RangeChart(h.last(7), h.today.goalMl, labels = { it.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) })
                Range.MONTH -> RangeChart(h.last(30), h.today.goalMl, labels = { if (it.date.dayOfMonth % 5 == 1) it.date.dayOfMonth.toString() else "" })
                Range.YEAR -> if (premium) {
                    RangeChart(
                        monthlyAverages(h.days, h.today.date, h.today.goalMl),
                        h.today.goalMl,
                        labels = { it.date.month.getDisplayName(TextStyle.NARROW, Locale.getDefault()) },
                        title = "Your year: average per day",
                    )
                } else {
                    PremiumTeaser(Icons.Rounded.CalendarMonth, "Your whole year", "See every month at a glance with Premium.", onOpenPremium)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val averageDays = when (range) {
                Range.YEAR -> if (premium) 365 else 7
                Range.MONTH -> 30
                else -> 7
            }
            StatCard("Daily average", liters(h.averageMl(averageDays)), Icons.Rounded.WaterDrop, WaterColors.Blue, Modifier.weight(1f))
            StatCard("Current streak", "${h.currentStreak} ${if (h.currentStreak == 1) "day" else "days"}", Icons.Rounded.LocalFireDepartment, WaterColors.Sun, Modifier.weight(1f))
        }
        Text("Insights", style = MaterialTheme.typography.titleLarge)
        if (premium) {
            InsightCards(Insights.from(h.days))
        } else {
            FrostedCard(Modifier.fillMaxWidth()) {
                PremiumTeaser(
                    Icons.Rounded.Insights,
                    "Get to know your habits",
                    "Your best weekday, how this month compares, and your biggest day. Part of Premium.",
                    onOpenPremium,
                )
            }
        }
        Text("Achievements", style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Achievements.forEach { a -> AchievementBadge(a, unlocked = h.bestStreak >= a.days, Modifier.weight(1f)) }
        }
        Text(
            "Best streak: ${h.bestStreak} ${if (h.bestStreak == 1) "day" else "days"}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun mutableRange() = androidx.compose.runtime.mutableStateOf(Range.WEEK)

private val shortDate = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())

@Composable
private fun RangeChart(days: List<DayTotal>, goalMl: Int, labels: (DayTotal) -> String, title: String? = null) {
    val maxMl = maxOf(goalMl, days.maxOfOrNull { it.totalMl } ?: 0).coerceAtLeast(1)
    val scheme = MaterialTheme.colorScheme
    Text(
        title ?: "${days.first().date.format(shortDate)} – ${days.last().date.format(shortDate)}",
        style = MaterialTheme.typography.titleSmall,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(170.dp)
            .semantics { contentDescription = days.joinToString { "${it.date.format(shortDate)}: ${it.totalMl} ml" } },
    ) {
        val slot = size.width / days.size
        val barWidth = slot * (if (days.size > 10) 0.6f else 0.5f)
        days.forEachIndexed { i, d ->
            val barHeight = size.height * d.totalMl / maxMl
            val left = i * slot + (slot - barWidth) / 2
            drawRoundRect(scheme.surfaceVariant, Offset(left, 0f), Size(barWidth, size.height), CornerRadius(barWidth / 2))
            if (barHeight > 0f) {
                drawRoundRect(
                    Brush.verticalGradient(
                        if (d.met) listOf(WaterColors.BlueLight, WaterColors.BlueDeep) else listOf(Color(0xFF9CCBFF), WaterColors.BlueLight),
                        startY = size.height - barHeight,
                        endY = size.height,
                    ),
                    Offset(left, size.height - barHeight),
                    Size(barWidth, barHeight),
                    CornerRadius(barWidth / 2),
                )
            }
        }
        val goalY = size.height * (1f - goalMl.toFloat() / maxMl)
        drawLine(WaterColors.Sun, Offset(0f, goalY), Offset(size.width, goalY), strokeWidth = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
    }
    Row(Modifier.fillMaxWidth()) {
        days.forEach { d ->
            Text(labels(d), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, color = scheme.onSurfaceVariant)
        }
    }
}

/** Today by hour, from wake-up to bedtime. */
@Composable
private fun DayChart(today: TodayStatus?) {
    if (today == null) return
    val start = today.window.wakeAt
    val hours = java.time.Duration.between(start, today.window.sleepAt).toHours().toInt().coerceIn(1, 24)
    val perHour = IntArray(hours)
    today.logs.forEach { log ->
        val at = java.time.LocalDateTime.ofInstant(log.loggedAt, ZoneId.systemDefault())
        val h = java.time.Duration.between(start, at).toHours().toInt()
        if (h in 0 until hours) perHour[h] += log.amountMl
    }
    val maxMl = (perHour.maxOrNull() ?: 0).coerceAtLeast(today.settings.glassMl)
    val scheme = MaterialTheme.colorScheme
    Text("Today · ${liters(today.totalMl)} of ${liters(today.goalMl)}", style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(8.dp))
    Canvas(Modifier.fillMaxWidth().height(150.dp).semantics { contentDescription = "Water by hour today" }) {
        val slot = size.width / hours
        val barWidth = slot * 0.55f
        perHour.forEachIndexed { i, ml ->
            val left = i * slot + (slot - barWidth) / 2
            drawRoundRect(scheme.surfaceVariant, Offset(left, 0f), Size(barWidth, size.height), CornerRadius(barWidth / 2))
            val barHeight = size.height * ml / maxMl
            if (barHeight > 0) drawRoundRect(WaterColors.Blue, Offset(left, size.height - barHeight), Size(barWidth, barHeight), CornerRadius(barWidth / 2))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val fmt = DateTimeFormatter.ofPattern("h a", LocalConfiguration.current.locales[0])
        Text(start.format(fmt), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        Text(today.window.sleepAt.format(fmt), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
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
            insights.biggestDay?.let { "Biggest day, ${it.date.format(shortDate)}" } ?: "Biggest day",
            insights.biggestDay?.let { liters(it.totalMl) } ?: "–",
            Icons.Rounded.WaterDrop,
            WaterColors.Water,
            Modifier.weight(1f),
        )
    }
}

@Composable
private fun StatCard(title: String, value: String, icon: ImageVector, tint: Color, modifier: Modifier) {
    FrostedCard(modifier) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = tint)
            Text(value, style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun AchievementBadge(a: Achievement, unlocked: Boolean, modifier: Modifier) {
    FrostedCard(modifier, padding = 10.dp) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(
                Modifier.size(56.dp).clip(CircleShape).background(if (unlocked) Color(0xFFE3F6E8) else MaterialTheme.colorScheme.surfaceVariant).alpha(if (unlocked) 1f else 0.45f),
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
        drawArc(FrogDark, 20f, 140f, false, Offset(w * 0.32f, h * 0.52f), Size(w * 0.36f, h * 0.2f), style = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.04f))
    }
}

private fun liters(ml: Int): String =
    if (ml % 1000 == 0) "${ml / 1000} L" else String.format(Locale.getDefault(), "%.1f L", ml / 1000.0)
