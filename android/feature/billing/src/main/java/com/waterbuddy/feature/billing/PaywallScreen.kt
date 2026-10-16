package com.waterbuddy.feature.billing

import com.waterbuddy.core.designsystem.SceneTime
import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.config.Premium
import com.waterbuddy.core.designsystem.FrostedCard
import com.waterbuddy.core.designsystem.LocalPondLayers
import com.waterbuddy.core.designsystem.PondScene
import com.waterbuddy.core.designsystem.PondTheme
import com.waterbuddy.core.designsystem.PrimaryButton
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.model.Mood
import com.waterbuddy.feature.pet.LocalBuddy
import com.waterbuddy.feature.pet.PetView
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class PaywallViewModel @Inject constructor(
    private val billing: BillingRepository,
    private val configRepository: ConfigRepository,
) : ViewModel() {
    sealed interface Plans {
        data object Loading : Plans
        data class Loaded(val plans: List<Plan>) : Plans
        data class Unavailable(val message: String) : Plans
    }

    val premium: StateFlow<Premium> = configRepository.config.map { it.premium }
        .stateIn(viewModelScope, SharingStarted.Eagerly, configRepository.config.value.premium)

    /** Which plan starts selected is an experiment (admin panel → Experiments → paywall_plan). */
    val preferredPlan: String = configRepository.config.value.experiments[BillingRepository.PLAN_EXPERIMENT] ?: "yearly"

    private val _plans = MutableStateFlow<Plans>(Plans.Loading)
    val plans: StateFlow<Plans> = _plans

    val purchase: StateFlow<PurchaseState> = billing.state

    init {
        billing.clearState()
        load()
        // Premium may have changed elsewhere (a promo from support, a purchase on another phone).
        viewModelScope.launch { runCatching { configRepository.refresh() } }
    }

    fun load() {
        viewModelScope.launch {
            _plans.value = Plans.Loading
            _plans.value = try {
                val list = billing.plans()
                if (list.isEmpty()) Plans.Unavailable("Premium isn't available in Google Play yet. Check back soon!") else Plans.Loaded(list)
            } catch (e: BillingUnavailableException) {
                Plans.Unavailable(e.message ?: "Google Play isn't available right now.")
            }
        }
    }

    fun buy(activity: Activity, plan: Plan) {
        viewModelScope.launch { billing.buy(activity, plan) }
    }

    fun restore() {
        viewModelScope.launch { billing.restore() }
    }

    fun dismiss() = billing.clearState()
}

private data class Perk(val icon: ImageVector, val tint: Color, val title: String, val body: String)

private val perks = listOf(
    Perk(Icons.Rounded.Landscape, Color(0xFFE58AB2), "Seasonal ponds", "Cherry blossom, autumn and snowy winter looks for your pond."),
    Perk(Icons.Rounded.Pets, WaterColors.Leaf, "Premium buddies", "Some new buddies come only with Premium."),
    Perk(Icons.Rounded.Insights, WaterColors.Blue, "Your full story in Stats", "All your history and your year, plus when you drink most, your usual first glass and best weekday."),
    Perk(Icons.Rounded.Favorite, WaterColors.Heart, "No ads, ever", "Premium pays for new buddies and art, so the free app stays ad-free too."),
)

@Composable
fun PaywallScreen(onBack: () -> Unit, viewModel: PaywallViewModel = hiltViewModel()) {
    val premium by viewModel.premium.collectAsStateWithLifecycle()
    val plans by viewModel.plans.collectAsStateWithLifecycle()
    val purchase by viewModel.purchase.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    var selected by rememberSaveable { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // A peek at one of the seasonal ponds, drawn (the user's own pond art is for their theme).
        CompositionLocalProvider(LocalPondLayers provides null) {
            PondScene(Modifier.fillMaxWidth().height(300.dp), level = 0.85f, time = SceneTime.DAY, theme = PondTheme.BLOSSOM, decor = emptySet())
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = WaterColors.Navy) }
            }
            PetView(Mood.PLAYFUL, size = 150.dp, modifier = Modifier.padding(top = 40.dp))
            FrostedCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = WaterColors.Sun)
                    Text("Water Buddy Premium", style = MaterialTheme.typography.headlineSmall)
                }
                Text(
                    "More pond, more buddies, and your whole year with ${LocalBuddy.current.name}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                )
                perks.forEach { PerkRow(it) }
            }

            if (premium.active) {
                ActivePremium(premium)
            } else {
                when (val p = plans) {
                    PaywallViewModel.Plans.Loading -> CircularProgressIndicator(Modifier.padding(16.dp))
                    is PaywallViewModel.Plans.Unavailable -> FrostedCard(Modifier.fillMaxWidth()) {
                        Text(p.message, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = viewModel::load, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Try again") }
                    }
                    is PaywallViewModel.Plans.Loaded -> {
                        val list = p.plans
                        val chosen = list.firstOrNull { it.basePlanId == selected }
                            ?: list.firstOrNull { it.basePlanId == viewModel.preferredPlan }
                            ?: list.first()
                        val monthly = list.firstOrNull { it.months == 1 }
                        list.forEach { plan ->
                            PlanCard(plan, selected = plan == chosen, saving = monthly?.let { savingPercent(plan, it) } ?: 0, onClick = { selected = plan.basePlanId })
                        }
                        PrimaryButton(
                            if (chosen.trialDays > 0) "Start my ${chosen.trialDays}-day free trial" else "Get Premium",
                            onClick = { activity?.let { viewModel.buy(it, chosen) } },
                            enabled = purchase != PurchaseState.Verifying,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            (if (chosen.trialDays > 0) "Free for ${chosen.trialDays} days, then ${chosen.price} a ${period(chosen.months)}. " else "${chosen.price} a ${period(chosen.months)}, renews automatically. ") +
                                "Cancel anytime in Google Play.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                TextButton(onClick = viewModel::restore) { Text("Restore purchase") }
            }
        }
    }

    PurchaseDialogs(purchase, onDismiss = viewModel::dismiss, onDone = { viewModel.dismiss(); onBack() })
}

@Composable
private fun PerkRow(perk: Perk) {
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(perk.tint.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(perk.icon, contentDescription = null, tint = perk.tint, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(perk.title, style = MaterialTheme.typography.titleSmall)
            Text(perk.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PlanCard(plan: Plan, selected: Boolean, saving: Int, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) colors.primaryContainer else colors.surface)
            .border(BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant), shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (plan.months == 12) "Yearly" else if (plan.months == 1) "Monthly" else "${plan.months} months", style = MaterialTheme.typography.titleMedium)
                if (saving > 0) {
                    Text(
                        "Save $saving%",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(WaterColors.Leaf).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            if (plan.trialDays > 0) Text("${plan.trialDays} days free", style = MaterialTheme.typography.bodySmall, color = WaterColors.Blue)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(plan.price, style = MaterialTheme.typography.titleMedium)
            Text(
                if (plan.months > 1) "${money(plan.perMonthMicros, plan.currency)} a month" else "a month",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ActivePremium(premium: Premium) {
    val context = LocalContext.current
    val until = premium.until?.let { runCatching { Instant.parse(it) }.getOrNull() }
        ?.atZone(ZoneId.systemDefault())?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    FrostedCard(Modifier.fillMaxWidth()) {
        Text("You have Premium 💙", style = MaterialTheme.typography.titleLarge)
        Text(
            when {
                until == null -> "Thanks for supporting Water Buddy!"
                premium.plan == null -> "A Premium gift, until $until."
                premium.inTrial -> "Free trial until $until."
                premium.autoRenew -> "Renews on $until."
                else -> "Premium until $until. It won't renew."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            "Try a seasonal pond: More → Pond theme.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (premium.plan != null) {
            TextButton(onClick = {
                val uri = Uri.parse("https://play.google.com/store/account/subscriptions?sku=${BillingRepository.PRODUCT_ID}&package=${context.packageName}")
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            }) { Text("Manage in Google Play") }
        }
    }
}

@Composable
private fun PurchaseDialogs(state: PurchaseState, onDismiss: () -> Unit, onDone: () -> Unit) {
    when (state) {
        PurchaseState.Idle -> Unit
        PurchaseState.Verifying -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Switching Premium on…") },
            text = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { CircularProgressIndicator(Modifier.size(24.dp)); Text("Checking with Google Play.") } },
            confirmButton = {},
        )
        PurchaseState.Done -> AlertDialog(
            onDismissRequest = onDone,
            title = { Text("Premium is on! 🎉") },
            text = { Text("Thank you! Pick a seasonal pond in More → Pond theme, and check out your year in Stats.") },
            confirmButton = { TextButton(onClick = onDone) { Text("Yay") } },
        )
        PurchaseState.Pending -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Payment pending") },
            text = { Text("Premium switches on as soon as Google Play confirms your payment. You can close the app; it'll happen by itself.") },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        )
        is PurchaseState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("That didn't work") },
            text = { Text(state.message) },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        )
    }
}

private fun period(months: Int) = when (months) {
    12 -> "year"
    1 -> "month"
    else -> "$months months"
}

private fun money(micros: Long, currency: String): String = runCatching {
    NumberFormat.getCurrencyInstance().apply { this.currency = Currency.getInstance(currency) }.format(micros / 1_000_000.0)
}.getOrDefault("")
