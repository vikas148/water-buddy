package com.waterbuddy.feature.social

import com.waterbuddy.core.designsystem.SceneTime
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.data.social.FriendsRepository
import com.waterbuddy.core.data.social.problem
import com.waterbuddy.core.designsystem.FrostedCard
import com.waterbuddy.core.designsystem.PondScene
import com.waterbuddy.core.designsystem.WaterColors
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.core.model.Mood
import com.waterbuddy.core.network.ApiConfig
import com.waterbuddy.core.network.FriendDto
import com.waterbuddy.core.network.FriendMeDto
import com.waterbuddy.core.network.SharedPondDto
import com.waterbuddy.feature.pet.LocalBuddy
import com.waterbuddy.feature.pet.PetView
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class FriendsViewModel @Inject constructor(
    private val repository: FriendsRepository,
    settings: SettingsRepository,
    private val apiConfig: ApiConfig,
) : ViewModel() {
    val friends: StateFlow<List<FriendDto>?> = repository.friends
    val me: StateFlow<FriendMeDto?> = repository.me
    val localName: StateFlow<String?> = settings.displayName.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val messages = Channel<String>(Channel.BUFFERED)
    val snackbar: Flow<String> = messages.receiveAsFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _loading.value = true
            repository.refresh()
                .onSuccess { _error.value = null }
                .onFailure { _error.value = it.problem.message }
            _loading.value = false
        }
    }

    fun inviteText(code: String) =
        "Let's drink more water together! Add me on Water Buddy with my code $code, or tap ${apiConfig.baseUrl}f/$code"

    /** Returns an error message for the dialog, or null when saved. */
    suspend fun setName(name: String): String? = repository.setName(name).exceptionOrNull()?.problem?.message

    suspend fun add(code: String): String? {
        val result = repository.add(code)
        result.onSuccess { messages.send("${it.name} is now your friend! 🎉") }
        return result.exceptionOrNull()?.problem?.message
    }

    private val _pond = MutableStateFlow<SharedPondDto?>(null)
    val pond: StateFlow<SharedPondDto?> = _pond

    fun openPond(friend: FriendDto) {
        _pond.value = null
        viewModelScope.launch {
            repository.sharedPond(friend.id).onSuccess { _pond.value = it }.onFailure { messages.send(it.problem.message) }
        }
    }

    fun closePond() {
        _pond.value = null
    }

    fun nudge(friend: FriendDto) {
        viewModelScope.launch {
            repository.nudge(friend.id)
                .onSuccess { messages.send("You nudged ${friend.name} 💧") }
                .onFailure { messages.send(it.problem.message) }
            repository.refresh() // updates when the next nudge is allowed
        }
    }

    fun remove(friend: FriendDto) = run(repository::remove, friend, "${friend.name} was removed")

    fun block(friend: FriendDto) = run(repository::block, friend, "${friend.name} can't add you again")

    fun report(friend: FriendDto, reason: String, details: String, block: Boolean) {
        viewModelScope.launch {
            repository.report(friend.id, reason, details.ifBlank { null }, block)
                .onSuccess { messages.send("Thanks, we'll take a look.") }
                .onFailure { messages.send(it.problem.message) }
        }
    }

    private fun run(action: suspend (String) -> Result<Unit>, friend: FriendDto, done: String) {
        viewModelScope.launch {
            action(friend.id).onSuccess { messages.send(done) }.onFailure { messages.send(it.problem.message) }
        }
    }
}

/**
 * Friends: share your code, add theirs, see how their day is going, nudge them to drink.
 * [inviteCode] comes from an invite link and opens the Add dialog pre-filled.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendsScreen(
    inviteCode: String? = null,
    onInviteHandled: () -> Unit = {},
    /** At the very bottom: a banner, when the admin panel puts one here. */
    footer: @Composable () -> Unit = {},
    viewModel: FriendsViewModel = hiltViewModel(),
) {
    val friends by viewModel.friends.collectAsStateWithLifecycle()
    val me by viewModel.me.collectAsStateWithLifecycle()
    val localName by viewModel.localName.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var adding by rememberSaveable { mutableStateOf<String?>(null) }
    var reporting by remember { mutableStateOf<FriendDto?>(null) }
    var pondWith by remember { mutableStateOf<FriendDto?>(null) }
    val pond by viewModel.pond.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.snackbar.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(inviteCode) {
        if (inviteCode != null) {
            adding = inviteCode
            onInviteHandled()
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PondScene(Modifier.fillMaxWidth().height(260.dp), time = SceneTime.DAY)
        PullToRefreshBox(isRefreshing = loading, onRefresh = viewModel::refresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize().statusBarsPadding(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text("Friends", style = MaterialTheme.typography.headlineMedium, color = WaterColors.Navy)
                    Text("Nudge each other when it's time for a glass.", style = MaterialTheme.typography.bodyMedium, color = WaterColors.Navy.copy(alpha = 0.8f))
                    Spacer(Modifier.height(40.dp))
                }
                if (me != null && me?.name == null && localName == null) {
                    item { NameCard(onSave = viewModel::setName) }
                }
                item {
                    CodeCard(
                        code = me?.code,
                        onShare = { code ->
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, viewModel.inviteText(code))
                            context.startActivity(Intent.createChooser(send, "Invite a friend"))
                        },
                        onAdd = { adding = "" },
                    )
                }
                error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) } }
                val list = friends
                if (list != null && list.isEmpty()) {
                    item {
                        Text(
                            "No friends yet. Share your code, or add a friend's code, to drink together.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                        )
                    }
                }
                items(list.orEmpty(), key = { it.id }) { friend ->
                    FriendRow(
                        friend,
                        onOpen = {
                            pondWith = friend
                            viewModel.openPond(friend)
                        },
                        onNudge = { viewModel.nudge(friend) },
                        onRemove = { viewModel.remove(friend) },
                        onBlock = { viewModel.block(friend) },
                        onReport = { reporting = friend },
                    )
                }
                item { footer() }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }

    adding?.let { initial ->
        AddFriendDialog(initial, onAdd = viewModel::add, onDismiss = { adding = null })
    }
    pondWith?.let { friend ->
        ModalBottomSheet(
            onDismissRequest = { pondWith = null; viewModel.closePond() },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            SharedPondSheet(friend.name, pond)
        }
    }
    reporting?.let { friend ->
        ReportDialog(friend.name, onReport = { reason, details, block -> viewModel.report(friend, reason, details, block) }, onDismiss = { reporting = null })
    }
}

@Composable
private fun NameCard(onSave: suspend (String) -> String?) {
    var name by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    FrostedCard(Modifier.fillMaxWidth()) {
        Text("What should friends call you?", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(24); error = null },
            singleLine = true,
            placeholder = { Text("Your first name") },
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { scope.launch { error = onSave(name) } }, enabled = name.isNotBlank(), modifier = Modifier.align(Alignment.End)) {
            Text("Save")
        }
    }
}

@Composable
private fun CodeCard(code: String?, onShare: (String) -> Unit, onAdd: () -> Unit) {
    FrostedCard(Modifier.fillMaxWidth()) {
        Text("Your friend code", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            code ?: "······",
            style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Monospace, letterSpacing = 6.sp, fontWeight = FontWeight.Bold),
            color = WaterColors.BlueDeep,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { code?.let(onShare) }, enabled = code != null) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Invite")
            }
            FilledTonalButton(onClick = onAdd) {
                Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add friend")
            }
        }
    }
}

private fun liters(ml: Int) = if (ml % 1000 == 0) "${ml / 1000} L" else "%.1f L".format(ml / 1000.0)

@Composable
private fun FriendRow(friend: FriendDto, onOpen: () -> Unit, onNudge: () -> Unit, onRemove: () -> Unit, onBlock: () -> Unit, onReport: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val waitMinutes = friend.canNudgeAt?.let { runCatching { Duration.between(Instant.now(), Instant.parse(it)).toMinutes() + 1 }.getOrNull() }?.takeIf { it > 0 }
    FrostedCard(Modifier.fillMaxWidth().clickable(onClickLabel = "Open your shared pond with ${friend.name}", onClick = onOpen), padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFFDDF1FB)), contentAlignment = Alignment.Center) {
                PetView(
                    if (friend.percent >= 100) Mood.CELEBRATING else Mood.HAPPY,
                    size = 52.dp,
                    animated = false,
                    buddy = Buddy(friend.pet, friend.name),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(friend.name, style = MaterialTheme.typography.titleMedium)
                LinearProgressIndicator(
                    progress = { friend.percent / 100f },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                    color = WaterColors.Blue,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    drawStopIndicator = {},
                )
                Text(
                    "${liters(friend.todayMl)} of ${liters(friend.goalMl)} today" + if (friend.percent >= 100) " · goal reached! 🎉" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "More for ${friend.name}")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Remove friend") }, onClick = { menu = false; onRemove() })
                        DropdownMenuItem(text = { Text("Block") }, onClick = { menu = false; onBlock() })
                        DropdownMenuItem(text = { Text("Report") }, onClick = { menu = false; onReport() })
                    }
                }
                FilledTonalButton(onClick = onNudge, enabled = waitMinutes == null && friend.percent < 100) {
                    Text(
                        when {
                            friend.percent >= 100 -> "Done!"
                            waitMinutes != null -> if (waitMinutes >= 60) "In 1 h" else "In $waitMinutes min"
                            else -> "Nudge"
                        },
                    )
                }
            }
        }
    }
}

/** Both buddies in one pond that fills only as far as the one furthest behind. */
@Composable
private fun SharedPondSheet(friendName: String, pond: SharedPondDto?) {
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Your pond with $friendName", style = MaterialTheme.typography.titleLarge)
        Text(
            "It only fills up when you both drink.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(Modifier.fillMaxWidth().height(240.dp).padding(horizontal = 16.dp).clip(RoundedCornerShape(24.dp))) {
            val level = (pond?.level ?: 0) / 100f
            PondScene(Modifier.fillMaxSize(), level = level)
            if (pond != null) {
                Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    // This phone knows whether its own buddy has grown up yet; the server doesn't.
                    PetView(if (pond.me.percent >= 100) Mood.CELEBRATING else Mood.HAPPY, size = 84.dp, buddy = LocalBuddy.current)
                    PetView(if (pond.friend.percent >= 100) Mood.CELEBRATING else Mood.HAPPY, size = 84.dp, buddy = Buddy(pond.friend.pet, pond.friend.name))
                }
            }
        }
        if (pond == null) {
            Text("Filling the pond…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("You: ${pond.me.percent}%", style = MaterialTheme.typography.titleSmall)
                Text("Pond: ${pond.level}%", style = MaterialTheme.typography.titleSmall, color = WaterColors.Blue)
                Text("${pond.friend.name}: ${pond.friend.percent}%", style = MaterialTheme.typography.titleSmall)
            }
            Text(
                when {
                    pond.streak.current > 0 -> "Shared streak: ${pond.streak.current} ${if (pond.streak.current == 1) "day" else "days"} 🔥"
                    pond.streak.best > 0 -> "Best shared streak: ${pond.streak.best} days. Start a new one today!"
                    else -> "Reach your goals on the same day to start a shared streak."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun AddFriendDialog(initial: String, onAdd: suspend (String) -> String?, onDismiss: () -> Unit) {
    var code by rememberSaveable { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a friend") },
        text = {
            OutlinedTextField(
                value = code,
                onValueChange = { code = it.uppercase().filter(Char::isLetterOrDigit).take(8); error = null },
                label = { Text("Their friend code") },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            )
        },
        confirmButton = {
            TextButton(
                enabled = code.length >= 6 && !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        error = onAdd(code)
                        busy = false
                        if (error == null) onDismiss()
                    }
                },
            ) { Text(if (busy) "Adding…" else "Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ReportDialog(name: String, onReport: (reason: String, details: String, block: Boolean) -> Unit, onDismiss: () -> Unit) {
    val reasons = listOf("name" to "Their name", "nudges" to "Too many nudges", "other" to "Something else")
    var reason by remember { mutableStateOf("name") }
    var details by remember { mutableStateOf("") }
    var block by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Report $name") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                reasons.forEach { (key, label) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = reason == key, role = Role.RadioButton, onClick = { reason = key }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = reason == key, onClick = null)
                        Text(label, Modifier.padding(start = 8.dp))
                    }
                }
                OutlinedTextField(details, { details = it.take(500) }, label = { Text("Anything else? (optional)") }, modifier = Modifier.fillMaxWidth())
                Row(Modifier.clickable { block = !block }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = block, onCheckedChange = null)
                    Text("Also block $name", Modifier.padding(start = 8.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onReport(reason, details, block); onDismiss() }) { Text("Report") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
