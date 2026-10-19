package com.waterbuddy.feature.pet

import com.waterbuddy.core.designsystem.SceneTime
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.domain.ObserveHistory
import com.waterbuddy.core.data.social.CollectionRepository
import com.waterbuddy.core.data.social.problem
import com.waterbuddy.core.designsystem.FrostedCard
import com.waterbuddy.core.designsystem.PondDecorPreview
import com.waterbuddy.core.designsystem.PondScene
import com.waterbuddy.core.designsystem.PrimaryButton
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.core.model.Mood
import com.waterbuddy.core.network.CollectionDto
import com.waterbuddy.core.network.PetDto
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class CollectionViewModel @Inject constructor(
    private val repository: CollectionRepository,
    history: ObserveHistory,
    config: ConfigRepository,
) : ViewModel() {
    val collection: StateFlow<CollectionDto?> = repository.collection
    /** Premium-only buddies can be adopted while this is on. */
    val premium: StateFlow<Boolean> = config.config.map { it.premium.active }.stateIn(viewModelScope, SharingStarted.Eagerly, config.config.value.premium.active)
    /** This phone's best streak; the server's may be higher (from another phone). */
    val localBestStreak: StateFlow<Int> = history().map { it.bestStreak }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val messages = Channel<String>(Channel.BUFFERED)
    val snackbar: Flow<String> = messages.receiveAsFlow()

    /** Items waiting for the server (buying), so their button can say so and not be pressed twice. */
    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy: StateFlow<Set<String>> = _busy

    private fun working(slug: String, on: Boolean) {
        _busy.value = if (on) _busy.value + slug else _busy.value - slug
    }

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _loading.value = true
            repository.refresh().onSuccess { _error.value = null }.onFailure { _error.value = it.problem.message }
            _loading.value = false
        }
    }

    fun adopt(pet: PetDto) {
        if (pet.slug in _busy.value) return
        working(pet.slug, true)
        viewModelScope.launch {
            repository.adopt(pet.slug)
                .onSuccess { messages.send(if (pet.kind == "decor") "${pet.name} added to your pond! 🎉" else "Welcome, ${pet.youngName ?: pet.name}! 🎉") }
                .onFailure { messages.send(it.problem.message) }
            working(pet.slug, false)
        }
    }

    /** The decoration flips at once (the sheet shows it); a message only if the server says no. */
    fun place(pet: PetDto, on: Boolean) {
        viewModelScope.launch {
            repository.place(pet.slug, on)
                .onFailure { messages.send("Couldn't ${if (on) "add ${pet.name} to" else "take ${pet.name} out of"} your pond. ${it.problem.message}") }
        }
    }

    fun activate(pet: PetDto) {
        viewModelScope.launch {
            repository.activate(pet.slug)
                .onSuccess { messages.send("${pet.youngName ?: pet.name} moved into your pond!") }
                .onFailure { messages.send(it.problem.message) }
        }
    }
}

private fun rarityColor(rarity: String) = when (rarity) {
    "rare" -> Color(0xFF3F7FE0)
    "epic" -> Color(0xFF8E6BD8)
    "legendary" -> Color(0xFFFFA83D)
    else -> Color(0xFF4CB782)
}

/** Earn Droplets by drinking; adopt new buddies with them; choose who lives in the pond. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionScreen(
    onOpenPremium: () -> Unit,
    onOpenShop: () -> Unit = {},
    /** Under the Droplets card: "watch an ad, get Droplets", when the admin panel turns it on. */
    freeDroplets: @Composable () -> Unit = {},
    /** At the very bottom: a banner, when the admin panel puts one here. */
    footer: @Composable () -> Unit = {},
    viewModel: CollectionViewModel = hiltViewModel(),
) {
    val collection by viewModel.collection.collectAsStateWithLifecycle()
    val premium by viewModel.premium.collectAsStateWithLifecycle()
    val localBest by viewModel.localBestStreak.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var selected by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { viewModel.snackbar.collect { snackbar.showSnackbar(it) } }

    val c = collection
    val best = maxOf(localBest, c?.streak?.best ?: 0)
    fun grownUp(p: PetDto) = p.evolvesAtStreak == null || best >= p.evolvesAtStreak!!

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PondScene(Modifier.fillMaxWidth().height(260.dp), time = SceneTime.DAY)
        PullToRefreshBox(isRefreshing = loading, onRefresh = viewModel::refresh, modifier = Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
                contentPadding = PaddingValues(20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(span = { GridItemSpan(2) }) {
                    Column {
                        Text("Collection", style = MaterialTheme.typography.headlineMedium, color = WaterColors.Navy)
                        Text("Drink to earn Droplets, then adopt new buddies.", style = MaterialTheme.typography.bodyMedium, color = WaterColors.Navy.copy(alpha = 0.8f))
                        Spacer(Modifier.height(48.dp))
                        FrostedCard(Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Rounded.WaterDrop, contentDescription = null, tint = WaterColors.Blue, modifier = Modifier.size(36.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("${c?.droplets ?: "–"} Droplets", style = MaterialTheme.typography.headlineSmall)
                                    val r = c?.rules
                                    Text(
                                        if (r != null) "1 for every glass (up to ${r.maxPerDay} a day), +${r.goalBonus} when you reach your goal." else "Earned by drinking water.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = WaterColors.Sun, modifier = Modifier.size(18.dp))
                                Text(" Best streak: $best ${if (best == 1) "day" else "days"}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                TextButton(onClick = onOpenShop) { Text("Get more") }
                            }
                        }
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) }
                        Box(Modifier.padding(top = 12.dp)) { freeDroplets() }
                    }
                }
                items(c?.pets.orEmpty().filter { it.kind != "decor" }, key = { it.slug }) { pet ->
                    BuddyCard(pet, active = c?.active == pet.slug, grownUp = grownUp(pet), premium = premium, onClick = { selected = pet.slug })
                }
                val decorations = c?.pets.orEmpty().filter { it.kind == "decor" }
                if (decorations.isNotEmpty()) {
                    item(span = { GridItemSpan(2) }) {
                        Column(Modifier.padding(top = 12.dp)) {
                            Text("Pond decorations", style = MaterialTheme.typography.titleLarge)
                            Text("Make your pond yours. Switch them on and off any time.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(decorations, key = { it.slug }) { d -> DecorCard(d, onClick = { selected = d.slug }) }
                }
                item(span = { GridItemSpan(2) }) { footer() }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }

    val pet = c?.pets?.firstOrNull { it.slug == selected }
    if (pet != null && c != null && pet.kind == "decor") {
        ModalBottomSheet(onDismissRequest = { selected = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            DecorSheet(pet, c.droplets, buying = pet.slug in busy, onBuy = { viewModel.adopt(pet) }, onPlace = { on -> viewModel.place(pet, on) }, onOpenShop = { selected = null; onOpenShop() })
        }
    } else if (pet != null && c != null) {
        // Fully open, so the Adopt button is never hidden below the fold.
        ModalBottomSheet(onDismissRequest = { selected = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            BuddySheet(
                pet = pet,
                grownUp = grownUp(pet),
                best = best,
                droplets = c.droplets,
                active = c.active == pet.slug,
                premium = premium,
                adopting = pet.slug in busy,
                onAdopt = { viewModel.adopt(pet) },
                onOpenPremium = { selected = null; onOpenPremium() },
                onOpenShop = { selected = null; onOpenShop() },
                onActivate = { viewModel.activate(pet); selected = null },
            )
        }
    }
}

@Composable
private fun DecorCard(d: PetDto, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
            .then(if (d.placed) Modifier.border(2.dp, WaterColors.Leaf, shape) else Modifier)
            .clickable(role = Role.Button, onClickLabel = "Open ${d.name}", onClick = onClick)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PondDecorPreview(d.slug, Modifier.size(96.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFFDDF1FB)))
        Text(d.name, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
        Text(
            when {
                d.placed -> "In your pond"
                d.owned -> "Yours"
                else -> "${d.price} Droplets"
            },
            style = MaterialTheme.typography.labelMedium,
            color = if (d.placed) WaterColors.Leaf else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DecorSheet(d: PetDto, droplets: Int, buying: Boolean, onBuy: () -> Unit, onPlace: (Boolean) -> Unit, onOpenShop: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PondDecorPreview(d.slug, Modifier.size(160.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xFFDDF1FB)))
        Text(d.name, style = MaterialTheme.typography.headlineSmall)
        Text(d.description, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (d.owned) PlacedStatus(d.placed)
        when {
            !d.owned -> {
                val short = d.price - droplets
                PrimaryButton(
                    when {
                        buying -> "Buying…"
                        short > 0 -> "$short more Droplets needed"
                        else -> "Buy for ${d.price} Droplets"
                    },
                    onClick = onBuy,
                    enabled = short <= 0 && !buying,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (short > 0) TextButton(onClick = onOpenShop) { Text("Get Droplets in the Shop") }
            }
            d.placed -> PrimaryButton("Take it out of my pond", onClick = { onPlace(false) }, modifier = Modifier.fillMaxWidth())
            else -> PrimaryButton("Put it in my pond", onClick = { onPlace(true) }, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Whether an owned decoration is in the pond right now: a green tick, or a grey "not in". */
@Composable
private fun PlacedStatus(placed: Boolean) {
    val color = if (placed) WaterColors.Leaf else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.12f)).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(if (placed) Icons.Rounded.CheckCircle else Icons.Rounded.RemoveCircleOutline, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Text(if (placed) "In your pond" else "Not in your pond", style = MaterialTheme.typography.labelLarge, color = color)
    }
}

private fun displayName(p: PetDto, grownUp: Boolean) = if (grownUp) p.name else p.youngName ?: p.name

@Composable
private fun BuddyCard(pet: PetDto, active: Boolean, grownUp: Boolean, premium: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
            .then(if (active) Modifier.border(2.dp, WaterColors.Blue, shape) else Modifier)
            .clickable(role = Role.Button, onClickLabel = "Open ${pet.name}", onClick = onClick)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(96.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFFDDF1FB)), contentAlignment = Alignment.Center) {
            PetView(
                Mood.HAPPY,
                size = 88.dp,
                // Every buddy, adopted or not, keeps busy: waves, dances, giggles, blows kisses.
                fidget = true,
                // Unowned evolving buddies show as you'd adopt them: young.
                buddy = Buddy(pet.slug, pet.name, grownUp = if (pet.owned) grownUp else pet.evolvesAtStreak == null),
            )
        }
        Text(displayName(pet, pet.owned && grownUp), style = MaterialTheme.typography.titleSmall)
        Text(
            when {
                active -> "In your pond"
                pet.owned -> "Yours"
                pet.premiumOnly && !premium -> "Premium"
                else -> "${pet.price} Droplets"
            },
            style = MaterialTheme.typography.labelMedium,
            color = if (active) WaterColors.Blue else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            pet.rarity.replaceFirstChar { it.uppercase() },
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(rarityColor(pet.rarity)).padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun BuddySheet(
    pet: PetDto,
    grownUp: Boolean,
    best: Int,
    droplets: Int,
    active: Boolean,
    premium: Boolean,
    adopting: Boolean,
    onAdopt: () -> Unit,
    onActivate: () -> Unit,
    onOpenPremium: () -> Unit,
    onOpenShop: () -> Unit,
) {
    val shownGrown = if (pet.owned) grownUp else pet.evolvesAtStreak == null
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PetView(Mood.HAPPY, size = 150.dp, buddy = Buddy(pet.slug, pet.name, grownUp = shownGrown), interactive = true, fidget = true)
        Text(displayName(pet, shownGrown), style = MaterialTheme.typography.headlineSmall)
        Text(pet.description, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        pet.evolvesAtStreak?.let { days ->
            FrostedCard(Modifier.fillMaxWidth()) {
                Text(
                    if (pet.owned && grownUp) "All grown up! 🎉"
                    else "Grows up at a $days-day streak. Your best streak so far: $best ${if (best == 1) "day" else "days"}.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        when {
            active -> Text("Living in your pond 💙", style = MaterialTheme.typography.titleMedium, color = WaterColors.Blue)
            pet.owned -> PrimaryButton("Move into my pond", onClick = onActivate, modifier = Modifier.fillMaxWidth())
            pet.premiumOnly && !premium -> {
                Text("${pet.name} comes with Premium", style = MaterialTheme.typography.titleMedium)
                PrimaryButton("See Premium", onClick = onOpenPremium, modifier = Modifier.fillMaxWidth())
            }
            else -> {
                val short = pet.price - droplets
                PrimaryButton(
                    when {
                        adopting -> "Adopting…"
                        short > 0 -> "$short more Droplets needed"
                        else -> "Adopt for ${pet.price} Droplets"
                    },
                    onClick = onAdopt,
                    enabled = short <= 0 && !adopting,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (short > 0) TextButton(onClick = onOpenShop) { Text("Get Droplets in the Shop") }
            }
        }
    }
}
