package com.waterbuddy.feature.overlay

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.waterbuddy.core.data.art.ArtRepository
import com.waterbuddy.core.data.art.ArtSlots
import com.waterbuddy.core.data.domain.LogDrink
import com.waterbuddy.core.data.domain.ObserveTodayStatus
import com.waterbuddy.core.data.domain.ReminderAlerts
import com.waterbuddy.core.data.domain.ReminderRescheduler
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.config.Flag
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.designsystem.ThemeMode
import com.waterbuddy.core.designsystem.WaterBuddyTheme
import com.waterbuddy.core.model.Appearance
import com.waterbuddy.core.model.DrinkLog
import com.waterbuddy.core.model.LogSource
import com.waterbuddy.core.model.Mood
import com.waterbuddy.core.model.OverlayMode
import com.waterbuddy.core.model.PeekEdge
import com.waterbuddy.core.model.PeekSize
import com.waterbuddy.core.mood.MessagePacks
import com.waterbuddy.core.data.social.CollectionRepository
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.feature.pet.LocalBuddy
import com.waterbuddy.feature.pet.LocalBuddyRive
import com.waterbuddy.feature.pet.PetReaction
import dagger.hilt.android.AndroidEntryPoint
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import kotlin.math.hypot
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The opt-in edge-peeking pet: a small overlay window over other apps.
 *
 * - The window is exactly the size of what's drawn, so it never blocks touches elsewhere.
 * - Gone (window removed, nothing drawn) while the screen is off or locked, during calls, when
 *   another app is full screen, or for an hour when the user asks. It waves when the phone
 *   is unlocked again.
 * - While tucked away the pet is still, with a small quiet move every few seconds; frames are
 *   only drawn during those moves.
 * - Tap for quick actions (log, snooze, skip, pet, hide). Logging is always the menu's button,
 *   so a stray touch or drag at the screen edge never logs water.
 * - Drag to move along an edge or to another one (left, right, bottom).
 */
@AndroidEntryPoint
class PeekOverlayService : LifecycleService(), SavedStateRegistryOwner {
    @Inject lateinit var observeToday: ObserveTodayStatus
    @Inject lateinit var logDrink: LogDrink
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var artRepository: ArtRepository
    @Inject lateinit var reminders: ReminderRescheduler
    @Inject lateinit var alerts: ReminderAlerts
    @Inject lateinit var config: ConfigRepository
    @Inject lateinit var collection: CollectionRepository

    private val savedStateController = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private val windowManager by lazy { getSystemService(WindowManager::class.java) }
    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private val prefs by lazy { getSharedPreferences("peek_overlay", MODE_PRIVATE) }

    private val state = MutableStateFlow<PeekState>(PeekState.Peek)
    private val layout = MutableStateFlow<PeekLayout?>(null)
    private val reaction = MutableStateFlow<PetReaction?>(null)
    private val mood = MutableStateFlow(Mood.HAPPY)
    private val glassMl = MutableStateFlow(250)
    private val edge = MutableStateFlow(PeekEdge.RIGHT)
    private val size = MutableStateFlow(PeekSize.MEDIUM)
    private val appearance = MutableStateFlow(Appearance.SYSTEM)
    private val snoozeMinutes = MutableStateFlow(10)

    private var rootView: View? = null
    private var probeView: View? = null
    // Tracked here because a view only reports isAttachedToWindow a frame after addView.
    private var petAdded = false
    private lateinit var params: WindowManager.LayoutParams

    private var mode: OverlayMode? = null
    private var lastStartId = 0
    private var lastTotalMl: Int? = null
    private var stateTimer: Job? = null
    private var unhideTimer: Job? = null

    /** A reminder fired and hasn't been answered yet (logged, snoozed or skipped). */
    private var reminderDue = false

    private var appInForeground = false
    /** Screen off, or on but still at the lock screen. */
    private var locked = false
    private var inCall = false
    private var otherAppFullscreen = false
    private var hiddenUntilMs = 0L

    override fun onCreate() {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        super.onCreate()
        isRunning = true
        locked = !getSystemService(PowerManager::class.java).isInteractive || getSystemService(KeyguardManager::class.java).isKeyguardLocked
        startInForeground()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        hiddenUntilMs = prefs.getLong(KEY_HIDDEN_UNTIL, 0L)
        scheduleUnhide()
        addPetWindow()
        addFullscreenProbe()
        ProcessLifecycleOwner.get().lifecycle.addObserver(appVisibility)
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT) },
            // Exported: USER_PRESENT comes from System UI, not the system itself, and a not-exported
            // receiver never gets it. All three are protected broadcasts no other app can send.
            ContextCompat.RECEIVER_EXPORTED,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.addOnModeChangedListener(mainExecutor, callListener)
            callListener.onModeChanged(audioManager.mode)
        }

        lifecycleScope.launch {
            settings.settings.filterNotNull().map { Triple(it.overlayMode, it.peekEdge, it.peekSize) }.distinctUntilChanged().collect { (m, e, s) ->
                mode = m
                edge.value = e
                size.value = s
                layoutWindow()
                evaluate()
            }
        }
        lifecycleScope.launch { settings.appearance.collect { appearance.value = it } }
        lifecycleScope.launch {
            collection.buddy.map { it.name }.distinctUntilChanged().collect { name ->
                buddyName = name
                prefs.edit().putString(KEY_BUDDY_NAME, name).apply()
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
            }
        }
        lifecycleScope.launch {
            config.config.collect { c ->
                snoozeMinutes.value = c.snoozeMinutes
                // Turned off from the admin panel: step aside until it's back on.
                if (!c.isOn(Flag.PEEK_OVERLAY)) stopSelf()
            }
        }
        lifecycleScope.launch {
            observeToday().collect { status ->
                mood.value = status.mood
                glassMl.value = status.settings.glassMl
                // Water logged somewhere else (app, notification) while the buddy is asking: celebrate.
                val before = lastTotalMl
                lastTotalMl = status.totalMl
                if (before != null && status.totalMl > before && state.value is PeekState.Alert) {
                    reminderDue = false
                    celebrate(status.totalMl - before, log = null)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        lastStartId = startId
        when (intent?.action) {
            ACTION_ALERT -> {
                reminderDue = true
                if (!hiddenForNow) lifecycleScope.launch { showAlert() }
            }
            ACTION_HANDLED -> {
                reminderDue = false
                if (state.value is PeekState.Alert || state.value is PeekState.Menu) goBack()
            }
            ACTION_HIDE -> hideForAnHour()
            ACTION_TURN_OFF -> lifecycleScope.launch { settings.setOverlayMode(OverlayMode.OFF) }
        }
        evaluate()
        return START_STICKY
    }

    /** Stop when the mode says so; "at reminders" mode only lives while the pet is out. */
    private fun evaluate() {
        when (mode ?: return) {
            OverlayMode.OFF -> stopSelf(lastStartId)
            OverlayMode.REMINDER_ONLY -> if (state.value == PeekState.Peek) stopSelf(lastStartId)
            OverlayMode.ALWAYS_PEEK -> Unit
        }
    }

    // --- States --------------------------------------------------------------------------

    private suspend fun showAlert() {
        val status = observeToday().first()
        val since = status.logs.maxOfOrNull { it.loggedAt }?.let { Duration.between(it, Instant.now()).toMinutes() }
        val config = status.config
        val line = MessagePacks.bubble(status.mood, settings.snoozeCount.first(), since, pack = config.messages, sassy = config.isOn(Flag.SASSY_MESSAGES))
        show(PeekState.Alert(line), REMINDER_OUT_MS)
    }

    private fun show(new: PeekState, durationMs: Long) {
        stateTimer?.cancel()
        state.value = new
        layoutWindow()
        stateTimer = lifecycleScope.launch {
            delay(durationMs)
            goBack()
        }
    }

    private fun goBack() {
        stateTimer?.cancel()
        state.value = PeekState.Peek
        layoutWindow()
        evaluate()
    }

    private fun say(line: String) = show(PeekState.Say(line), SAY_MS)

    private fun react(kind: PetReaction.Kind) {
        reaction.value = PetReaction(kind)
    }

    private fun celebrate(ml: Int, log: DrinkLog?) {
        react(PetReaction.Kind.DRINK)
        show(PeekState.Celebrate(ml, log), if (log != null) CELEBRATE_UNDO_MS else CELEBRATE_MS)
    }

    /** Only from the menu's Log button: a deliberate tap, never a stray touch. */
    private fun quickLog() {
        val ml = glassMl.value
        reminderDue = false
        lifecycleScope.launch { celebrate(ml, logDrink(ml, LogSource.OVERLAY)) }
    }

    private val actions = object : PeekActions {
        override fun tap() {
            when (state.value) {
                PeekState.Peek, is PeekState.Alert -> show(PeekState.Menu(reminderDue), MENU_MS)
                is PeekState.Menu -> goBack()
                is PeekState.Celebrate, is PeekState.Say -> react(PetReaction.Kind.TAP)
            }
        }

        override fun log() = quickLog()

        override fun snooze() {
            val wasDue = reminderDue
            reminderDue = false
            lifecycleScope.launch {
                if (wasDue) {
                    settings.setSnoozeCount(settings.snoozeCount.first() + 1)
                    alerts.dismiss()
                }
                reminders.snoozeFor(snoozeMinutes.value.toLong())
            }
            say(if (wasDue) "Okay! See you in ${snoozeMinutes.value} min 💤" else "I'll remind you in ${snoozeMinutes.value} min!")
        }

        override fun skip() {
            val wasDue = reminderDue
            reminderDue = false
            lifecycleScope.launch {
                if (wasDue) {
                    alerts.dismiss()
                    reminders.reschedule()
                } else {
                    reminders.skipNext()
                }
            }
            say(if (wasDue) "Okay, next time! 💙" else "Skipped the next reminder")
        }

        override fun pet() {
            react(PetReaction.Kind.PET)
            say("Hehe, that tickles! 💕")
        }

        override fun hide() = hideForAnHour()

        override fun openApp() {
            goBack()
            packageManager.getLaunchIntentForPackage(packageName)?.let {
                runCatching { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { e -> Log.w(TAG, "Couldn't open the app", e) }
            }
        }

        override fun close() = goBack()

        override fun undo() {
            val log = (state.value as? PeekState.Celebrate)?.log ?: return
            lifecycleScope.launch { logDrink.remove(log) }
            say("Okay, undone!")
        }
    }

    // --- Hiding --------------------------------------------------------------------------

    private val hiddenForNow get() = System.currentTimeMillis() < hiddenUntilMs

    private fun hideForAnHour() {
        hiddenUntilMs = System.currentTimeMillis() + HIDE_MS
        prefs.edit().putLong(KEY_HIDDEN_UNTIL, hiddenUntilMs).apply()
        goBack()
        scheduleUnhide()
    }

    private fun scheduleUnhide() {
        unhideTimer?.cancel()
        val wait = hiddenUntilMs - System.currentTimeMillis()
        if (wait <= 0) return
        unhideTimer = lifecycleScope.launch {
            delay(wait)
            layoutWindow()
        }
    }

    // --- Windows -------------------------------------------------------------------------

    private fun addPetWindow() {
        params = WindowManager.LayoutParams(
            1,
            1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            BASE_FLAGS,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        val compose = ComposeView(this).apply {
            setContent {
                val s by state.collectAsState()
                val l by layout.collectAsState()
                val m by mood.collectAsState()
                val e by edge.collectAsState()
                val petSize by size.collectAsState()
                val glass by glassMl.collectAsState()
                val r by reaction.collectAsState()
                val a by appearance.collectAsState()
                val snooze by snoozeMinutes.collectAsState()
                val art by artRepository.art.collectAsState()
                val buddy by collection.buddy.collectAsState(initial = Buddy.KOI)
                val theme = when (a) {
                    Appearance.SYSTEM -> ThemeMode.SYSTEM
                    Appearance.LIGHT -> ThemeMode.LIGHT
                    Appearance.DARK -> ThemeMode.DARK
                }
                WaterBuddyTheme(theme) {
                    CompositionLocalProvider(
                        LocalBuddyRive provides { slug -> art.file(ArtSlots.buddyRive(slug)) },
                        LocalBuddy provides buddy,
                    ) {
                        l?.let { PeekContent(s, it, e, m, glass, snooze, petSize.petDp.dp, r, actions) }
                    }
                }
            }
        }
        val root = PeekRoot(this).apply {
            addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            setViewTreeLifecycleOwner(this@PeekOverlayService)
            setViewTreeSavedStateRegistryOwner(this@PeekOverlayService)
        }
        rootView = root
        layoutWindow()
    }

    /**
     * A 1 px wide, untouchable, invisible window spanning the screen height. Its insets tell
     * us whether the status bar is showing; when another app hides it (video, games), we hide.
     */
    private fun addFullscreenProbe() {
        val probe = View(this)
        val probeParams = WindowManager.LayoutParams(
            1,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSPARENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        ViewCompat.setOnApplyWindowInsetsListener(probe) { _, insets ->
            otherAppFullscreen = !insets.isVisible(WindowInsetsCompat.Type.statusBars())
            layoutWindow()
            insets
        }
        windowManager.addView(probe, probeParams)
        probeView = probe
    }

    // The buddy is already on screen inside the app, so the edge copy steps aside there.
    private val hidden get() = locked || inCall || otherAppFullscreen || appInForeground || hiddenForNow

    private val appVisibility = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_START -> appInForeground = true
            Lifecycle.Event.ON_STOP -> appInForeground = false
            else -> return@LifecycleEventObserver
        }
        layoutWindow()
    }

    private fun computeLayout(s: PeekState): PeekLayout = PeekGeometry.layout(
        edge = edge.value,
        screenW = screenWidth(),
        screenH = screenHeight(),
        pet = dp(size.value.petDp.toFloat()),
        anchor = anchor(edge.value),
        tucked = s == PeekState.Peek,
        content = contentSize(s)?.let { dp(it.width.value) to dp(it.height.value) },
        gap = dp(CONTENT_GAP.value),
    )

    /**
     * Applies size, position and visibility. While hidden, the window is removed entirely
     * rather than left invisible: Android 12+ can block touches that pass through another
     * app's overlay, so an invisible window could still get in the way.
     */
    private fun layoutWindow() {
        val view = rootView ?: return
        // A missed unlock broadcast must never keep the pet away for good.
        if (locked && getSystemService(PowerManager::class.java).isInteractive && !getSystemService(KeyguardManager::class.java).isKeyguardLocked) locked = false
        val s = state.value
        val l = computeLayout(s)
        layout.value = l
        params.x = l.window.x
        params.y = l.window.y
        params.width = l.window.w
        params.height = l.window.h
        // Touches elsewhere close the menu; only asked for while it's open, to not wake up on every touch.
        params.flags = if (s is PeekState.Menu) BASE_FLAGS or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH else BASE_FLAGS
        when {
            hidden -> if (petAdded) {
                // Removing the window ends its drawing; the next one starts fresh, so forget the
                // last reaction rather than replay it.
                windowManager.removeView(view)
                petAdded = false
                reaction.value = null
            }
            petAdded -> windowManager.updateViewLayout(view, params)
            else -> {
                windowManager.addView(view, params)
                petAdded = true
            }
        }
    }

    private fun anchor(e: PeekEdge): Float = prefs.getFloat(
        "anchor_${e.name.lowercase()}",
        if (e == PeekEdge.BOTTOM) 0.85f else prefs.getFloat(KEY_LEGACY_Y_FRACTION, 0.35f),
    )

    /** Owns touches that start on the pet (Rive's view would take them otherwise); the menu buttons keep theirs. */
    private inner class PeekRoot(context: Context) : FrameLayout(context) {
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                if (state.value is PeekState.Menu) goBack()
                return true
            }
            return super.dispatchTouchEvent(e)
        }

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked != MotionEvent.ACTION_DOWN) return false
            val pet = layout.value?.pet ?: return false
            return e.x >= pet.x && e.x < pet.right && e.y >= pet.y && e.y < pet.bottom
        }

        @SuppressLint("ClickableViewAccessibility") // taps are also exposed through Compose semantics
        override fun onTouchEvent(e: MotionEvent): Boolean = gestures.onTouch(e)
    }

    private val gestures = object {
        // Lazy: the service has no context yet while its fields are being set up.
        private val slop by lazy { ViewConfiguration.get(this@PeekOverlayService).scaledTouchSlop }
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false

        private val canDrag get() = state.value.let { it == PeekState.Peek || it is PeekState.Alert || it is PeekState.Say }

        fun onTouch(e: MotionEvent): Boolean {
            // The window moves while dragging, so use screen coordinates.
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && canDrag && hypot(dx, dy) > slop) dragging = true
                    if (dragging && petAdded) {
                        params.x = (startX + dx).toInt().coerceIn(0, maxOf(0, screenWidth() - params.width))
                        params.y = (startY + dy).toInt().coerceIn(0, maxOf(0, screenHeight() - params.height))
                        windowManager.updateViewLayout(rootView, params)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    // A drag only ever moves the pet (it used to log water on a swipe up, which
                    // happened by accident too easily).
                    if (dragging) drop() else actions.tap()
                    finish()
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (dragging) drop()
                    finish()
                }
            }
            return true
        }

        private fun finish() {
            dragging = false
        }
    }

    /** Snaps a dragged pet to the nearest edge and remembers where it was dropped. */
    private fun drop() {
        val pet = layout.value?.pet ?: return
        val onScreen = PxRect(params.x + pet.x, params.y + pet.y, pet.w, pet.h)
        val w = screenWidth()
        val h = screenHeight()
        val newEdge = PeekGeometry.edgeFor(onScreen.centerX, onScreen.centerY, w, h)
        prefs.edit().putFloat("anchor_${newEdge.name.lowercase()}", PeekGeometry.anchorFor(newEdge, onScreen, w, h)).apply()
        if (newEdge != edge.value) {
            edge.value = newEdge
            lifecycleScope.launch { settings.setPeekEdge(newEdge) }
        }
        layoutWindow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        layoutWindow()
    }

    // --- System conditions ---------------------------------------------------------------

    /**
     * Off or locked: the window goes away, so nothing is drawn and the phone can sleep. Back
     * when the phone is unlocked (USER_PRESENT), or when the screen comes on with no lock.
     */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val wasLocked = locked
            locked = when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> true
                Intent.ACTION_USER_PRESENT -> false
                else -> getSystemService(KeyguardManager::class.java).isKeyguardLocked
            }
            layoutWindow()
            if (wasLocked && !locked && petAdded) react(PetReaction.Kind.HELLO)
        }
    }

    // Lazy: OnModeChangedListener only exists on Android 12+, and is only touched behind that check.
    @delegate:RequiresApi(Build.VERSION_CODES.S)
    private val callListener by lazy {
        AudioManager.OnModeChangedListener { m ->
            inCall = m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION
            layoutWindow()
        }
    }

    // --- Foreground notification ---------------------------------------------------------

    /** The buddy in the pond, for the notification; the last one known until the collection loads. */
    private var buddyName = ""

    private fun startInForeground() {
        buddyName = prefs.getString(KEY_BUDDY_NAME, null) ?: Buddy.KOI.name
        val channel = NotificationChannel(CHANNEL_ID, "Peeking pet", NotificationManager.IMPORTANCE_MIN).apply {
            description = "Shown while your buddy peeks from the edge of your screen"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
    }

    private fun notification(): Notification {
        fun serviceIntent(action: String, request: Int) = PendingIntent.getService(
            this, request, Intent(this, PeekOverlayService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_peek)
            .setContentTitle("$buddyName is peeking")
            .setContentText("Tap $buddyName for quick actions, or drag to move.")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, "Hide for 1 hour", serviceIntent(ACTION_HIDE, 1))
            .addAction(0, "Turn off", serviceIntent(ACTION_TURN_OFF, 0))
            .build()
    }

    override fun onDestroy() {
        isRunning = false
        stateTimer?.cancel()
        unhideTimer?.cancel()
        rootView?.let { if (petAdded) windowManager.removeView(it) }
        probeView?.let { windowManager.removeView(it) }
        if (rootView != null) {
            ProcessLifecycleOwner.get().lifecycle.removeObserver(appVisibility)
            unregisterReceiver(screenReceiver)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) audioManager.removeOnModeChangedListener(callListener)
        }
        super.onDestroy()
    }

    private fun dp(value: Float) = (value * resources.displayMetrics.density).toInt()
    private fun screenWidth() = resources.displayMetrics.widthPixels
    private fun screenHeight() = resources.displayMetrics.heightPixels

    companion object {
        const val ACTION_ALERT = "com.waterbuddy.peek.ALERT"
        const val ACTION_HANDLED = "com.waterbuddy.peek.HANDLED"
        const val ACTION_REFRESH = "com.waterbuddy.peek.REFRESH"
        const val ACTION_HIDE = "com.waterbuddy.peek.HIDE"
        const val ACTION_TURN_OFF = "com.waterbuddy.peek.TURN_OFF"

        /** Process-local; lets callers avoid starting the service just to tell it nothing. */
        @Volatile
        var isRunning = false
            private set

        private const val TAG = "PeekOverlay"
        private const val CHANNEL_ID = "peek"
        private const val NOTIFICATION_ID = 2
        private const val BASE_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                // Off by default for windows added from a service; the Rive pet's TextureView needs it.
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        private const val REMINDER_OUT_MS = 10 * 60_000L
        private const val MENU_MS = 15_000L
        private const val SAY_MS = 2_500L
        private const val CELEBRATE_MS = 2_500L
        private const val CELEBRATE_UNDO_MS = 4_500L
        private const val HIDE_MS = 60 * 60_000L
        private const val KEY_HIDDEN_UNTIL = "hidden_until"
        private const val KEY_BUDDY_NAME = "buddy_name"
        private const val KEY_LEGACY_Y_FRACTION = "y_fraction"
    }
}
