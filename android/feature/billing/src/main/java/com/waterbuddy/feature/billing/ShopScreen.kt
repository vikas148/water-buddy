package com.waterbuddy.feature.billing

import android.app.Activity
import androidx.activity.compose.LocalActivity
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.config.Flag
import com.waterbuddy.core.data.config.Premium
import com.waterbuddy.core.data.social.CollectionRepository
import com.waterbuddy.core.designsystem.FrostedCard
import com.waterbuddy.core.designsystem.PondScene
import com.waterbuddy.core.designsystem.SceneTime
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.designsystem.rememberSceneTime
import com.waterbuddy.core.model.Mood
import com.waterbuddy.feature.pet.LocalBuddy
import com.waterbuddy.feature.pet.PetView
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.NumberFormat
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class ShopViewModel @Inject constructor(
    private val billing: BillingRepository,
    configRepository: ConfigRepository,
    private val collection: CollectionRepository,
) : ViewModel() {
    sealed interface Packs {
        data object Loading : Packs
        data class Loaded(val packs: List<Pack>) : Packs
        data class Unavailable(val message: String) : Packs
    }

    val premium: StateFlow<Premium> = configRepository.config.map { it.premium }
        .stateIn(viewModelScope, SharingStarted.Eagerly, configRepository.config.value.premium)

    /** Droplets are spent in Collection, so packs are only sold while it's switched on (admin panel → Feature launches). */
    val packsOn: StateFlow<Boolean> = configRepository.config.map { it.isOn(Flag.COLLECTION) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, configRepository.config.value.isOn(Flag.COLLECTION))

    val droplets: StateFlow<Int?> = collection.collection.map { it?.droplets }
        .stateIn(viewModelScope, SharingStarted.Eagerly, collection.collection.value?.droplets)

    private val _packs = MutableStateFlow<Packs>(Packs.Loading)
    val packs: StateFlow<Packs> = _packs

    val purchase: StateFlow<PackState> = billing.packState

    init {
        billing.clearPackState()
        load()
        viewModelScope.launch {
            collection.refresh()
            // A pack paid for earlier but never added (the app closed mid-purchase) is added now.
            billing.syncPacks(announce = true)
        }
    }

    fun load() {
        viewModelScope.launch {
            _packs.value = Packs.Loading
            _packs.value = try {
                val list = billing.packs()
                if (list.isEmpty()) Packs.Unavailable("Droplet packs aren't in Google Play yet. Check back soon!") else Packs.Loaded(list)
            } catch (e: BillingUnavailableException) {
                Packs.Unavailable(e.message ?: "Google Play isn't available right now.")
            }
        }
    }

    fun buy(activity: Activity, pack: Pack) {
        viewModelScope.launch { billing.buyPack(activity, pack) }
    }

    fun dismiss() = billing.clearPackState()
}

/** Premium plus Droplet packs: everything the app sells, in one place. */
@Composable
fun ShopScreen(
    onBack: () -> Unit,
    onOpenPremium: () -> Unit,
    /** Above the packs: "watch an ad, get Droplets", when the admin panel turns it on. */
    freeDroplets: @Composable () -> Unit = {},
    viewModel: ShopViewModel = hiltViewModel(),
) {
    val premium by viewModel.premium.collectAsStateWithLifecycle()
    val packsOn by viewModel.packsOn.collectAsStateWithLifecycle()
    val droplets by viewModel.droplets.collectAsStateWithLifecycle()
    val packs by viewModel.packs.collectAsStateWithLifecycle()
    val purchase by viewModel.purchase.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    val time = rememberSceneTime()
    val ink = if (time == SceneTime.NIGHT || time == SceneTime.SUNSET) Color.White else WaterColors.Navy

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PondScene(Modifier.fillMaxWidth().height(330.dp), level = 0.85f, time = time)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = ink) }
                Text("Shop", style = MaterialTheme.typography.headlineMedium, color = ink, modifier = Modifier.weight(1f))
                if (packsOn && droplets != null) Balance(droplets!!)
            }
            Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.BottomCenter) {
                PetView(Mood.PLAYFUL, size = 150.dp)
            }

            PremiumHero(premium, onOpenPremium)

            if (packsOn) {
                Column(Modifier.padding(top = 10.dp)) {
                    Text("Droplet packs", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Adopt buddies and decorations sooner. Every glass still earns Droplets for free.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                freeDroplets()
                when (val p = packs) {
                    ShopViewModel.Packs.Loading -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(16.dp))
                    is ShopViewModel.Packs.Unavailable -> FrostedCard(Modifier.fillMaxWidth()) {
                        Text(p.message, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = viewModel::load, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Try again") }
                    }
                    is ShopViewModel.Packs.Loaded -> {
                        val smallest = p.packs.first()
                        p.packs.forEachIndexed { i, pack ->
                            PackCard(
                                pack = pack,
                                tier = i.coerceAtMost(2),
                                saving = savingPercent(pack, smallest),
                                popular = p.packs.size >= 3 && i == 1,
                                enabled = purchase != PackState.Verifying,
                                onBuy = { activity?.let { viewModel.buy(it, pack) } },
                            )
                        }
                    }
                }
                Text(
                    "Paid through Google Play. Droplets stay with your account and can't be swapped back for money.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
                )
            }
        }
    }

    PackDialogs(purchase, onDismiss = viewModel::dismiss)
}

@Composable
private fun Balance(droplets: Int) {
    Row(
        Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.9f)).padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(Icons.Rounded.WaterDrop, contentDescription = null, tint = WaterColors.Blue, modifier = Modifier.size(20.dp))
        Text(count(droplets), style = MaterialTheme.typography.titleSmall, color = WaterColors.Navy)
    }
}

private val premiumGlow = Brush.linearGradient(listOf(Color(0xFFFFC857), Color(0xFFFF8F6B), Color(0xFFE86A9A)))

/** The Premium card: what it gives, and the way to the plans (or a thank-you once subscribed). */
@Composable
private fun PremiumHero(premium: Premium, onOpenPremium: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .shadow(10.dp, shape, spotColor = Color(0xFFFF8F6B))
            .clip(shape)
            .background(premiumGlow)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.3f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.WorkspacePremium, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
            }
            Column {
                Text("Water Buddy Premium", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text(
                    if (premium.active) "You have it. Thank you! 💙" else "More pond, more buddies, your whole year.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.92f),
                )
            }
        }
        listOf("Seasonal ponds: blossom, autumn and snow", "Premium-only buddies", "All your history, your year and habit insights in Stats", "No ads").forEach { perk ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(20.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = Color(0xFFFF8F6B), modifier = Modifier.size(14.dp))
                }
                Text(perk, style = MaterialTheme.typography.bodyMedium, color = Color.White)
            }
        }
        Spacer(Modifier.height(2.dp))
        Surface(onClick = onOpenPremium, shape = CircleShape, color = Color.White, modifier = Modifier.fillMaxWidth().height(50.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Text(if (premium.active) "My Premium" else "See plans", style = MaterialTheme.typography.titleMedium, color = Color(0xFFE0603F))
            }
        }
    }
}

@Composable
private fun PackCard(pack: Pack, tier: Int, saving: Int, popular: Boolean, enabled: Boolean, onBuy: () -> Unit) {
    FrostedCard(Modifier.fillMaxWidth(), padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            DropletPile(tier, Modifier.size(64.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${count(pack.droplets)} Droplets", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (popular) Tag("Popular", WaterColors.Blue)
                    if (saving >= 5) Tag("Save $saving%", WaterColors.Leaf)
                }
            }
            Surface(onClick = onBuy, enabled = enabled, shape = RoundedCornerShape(16.dp), color = if (enabled) WaterColors.Blue else Color(0xFFB9C6DC)) {
                Text(pack.price, style = MaterialTheme.typography.titleSmall, color = Color.White, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            }
        }
    }
}

@Composable
private fun Tag(text: String, color: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(color).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** One drop for the small pack, a few for the middle one, a heap for the big one. */
@Composable
private fun DropletPile(tier: Int, modifier: Modifier) {
    Canvas(modifier) {
        val u = size.minDimension / 64f
        val drops = when (tier) {
            0 -> listOf(Triple(32f, 38f, 15f))
            1 -> listOf(Triple(18f, 44f, 10f), Triple(46f, 44f, 10f), Triple(32f, 36f, 14f))
            else -> listOf(Triple(12f, 48f, 8f), Triple(52f, 48f, 8f), Triple(22f, 40f, 10f), Triple(42f, 40f, 10f), Triple(32f, 32f, 13f))
        }
        drops.forEach { (x, y, r) -> drop(Offset(x * u, y * u), r * u) }
        if (tier == 2) sparkle(Offset(54f * u, 14f * u), 5f * u)
    }
}

private fun DrawScope.drop(c: Offset, r: Float) {
    val path = Path().apply {
        moveTo(c.x, c.y - 1.6f * r)
        cubicTo(c.x + 0.2f * r, c.y - r, c.x + r, c.y - 0.4f * r, c.x + r, c.y + 0.15f * r)
        cubicTo(c.x + r, c.y + 0.75f * r, c.x + 0.55f * r, c.y + r, c.x, c.y + r)
        cubicTo(c.x - 0.55f * r, c.y + r, c.x - r, c.y + 0.75f * r, c.x - r, c.y + 0.15f * r)
        cubicTo(c.x - r, c.y - 0.4f * r, c.x - 0.2f * r, c.y - r, c.x, c.y - 1.6f * r)
        close()
    }
    drawPath(path, Brush.verticalGradient(listOf(WaterColors.BlueLight, WaterColors.BlueDeep), startY = c.y - 1.6f * r, endY = c.y + r))
    drawOval(Color.White.copy(alpha = 0.75f), topLeft = Offset(c.x - 0.55f * r, c.y - 0.35f * r), size = androidx.compose.ui.geometry.Size(0.32f * r, 0.5f * r))
}

private fun DrawScope.sparkle(c: Offset, r: Float) {
    val path = Path().apply {
        moveTo(c.x, c.y - r)
        quadraticTo(c.x, c.y, c.x + r, c.y)
        quadraticTo(c.x, c.y, c.x, c.y + r)
        quadraticTo(c.x, c.y, c.x - r, c.y)
        quadraticTo(c.x, c.y, c.x, c.y - r)
        close()
    }
    drawPath(path, WaterColors.Sun)
}

@Composable
private fun PackDialogs(state: PackState, onDismiss: () -> Unit) {
    when (state) {
        PackState.Idle -> Unit
        PackState.Verifying -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Adding your Droplets…") },
            text = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { CircularProgressIndicator(Modifier.size(24.dp)); Text("Checking with Google Play.") } },
            confirmButton = {},
        )
        is PackState.Added -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(if (state.droplets > 0) "+${count(state.droplets)} Droplets! 💧" else "Already added") },
            text = {
                Text(
                    (if (state.droplets > 0) "${LocalBuddy.current.name} is doing a happy dance. " else "Those Droplets were already in your account. ") +
                        "You have ${count(state.balance)} Droplets to spend in Collection.",
                )
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Yay") } },
        )
        PackState.Pending -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Payment pending") },
            text = { Text("Your Droplets arrive as soon as Google Play confirms the payment. You can close the app; they'll be added next time you open it.") },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        )
        is PackState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("That didn't work") },
            text = { Text(state.message) },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        )
    }
}

/** How much cheaper each Droplet is than in the smallest pack, as a whole percent. */
internal fun savingPercent(pack: Pack, smallest: Pack): Int {
    if (pack.droplets <= 0 || smallest.droplets <= 0 || smallest.priceMicros <= 0 || pack.currency != smallest.currency) return 0
    val each = pack.priceMicros.toDouble() / pack.droplets
    val base = smallest.priceMicros.toDouble() / smallest.droplets
    return ((1 - each / base) * 100).roundToInt().coerceAtLeast(0)
}

private fun count(n: Int): String = NumberFormat.getIntegerInstance().format(n)
