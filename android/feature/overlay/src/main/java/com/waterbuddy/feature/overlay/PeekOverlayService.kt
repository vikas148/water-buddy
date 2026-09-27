package com.waterbuddy.feature.overlay

import android.annotation.SuppressLint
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
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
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
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.LogSource
import com.waterbuddy.core.model.Mood
import com.waterbuddy.core.model.OverlayMode
import com.waterbuddy.feature.pet.LocalPetRive
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlin.math.hypot
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The opt-in edge-peeking pet: a small overlay window over other apps.
 *
 * - The window is exactly the size of what's drawn, so it never blocks touches elsewhere.
 * - Hidden (and not touchable) while the screen is off, during calls, or when another app
 *   is full screen. While peeking the pet is a still image, so no frames are rendered.
 * - Tap once to bring the pet out holding a glass, tap again to log it. Two steps, so a
 *   stray touch at the screen edge never logs water.
 */
@AndroidEntryPoint
class PeekOverlayService : LifecycleService(), SavedStateRegistryOwner {
    @Inject lateinit var observeToday: ObserveTodayStatus
    @Inject lateinit var logDrink: LogDrink
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var artRepository: ArtRepository

    private val savedStateController = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private val windowManager by lazy { getSystemService(WindowManager::class.java) }
    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private val position by lazy { getSharedPreferences("peek_overlay", MODE_PRIVATE) }

    private val state = MutableStateFlow(PeekState.PEEK)
    private val mood = MutableStateFlow(Mood.HAPPY)
    private val onRightEdge = MutableStateFlow(true)
    private val glassMl = MutableStateFlow(250)

    private var petView: ComposeView? = null
    private var probeView: View? = null
    // Tracked here because a view only reports isAttachedToWindow a frame after addView.
    private var petAdded = false
    private lateinit var params: WindowManager.LayoutParams

    private var mode: OverlayMode? = null
    private var lastStartId = 0
    private var lastTotalMl: Int? = null
    private var stateTimer: Job? = null

    private var appInForeground = false
    private var screenOff = false
    private var inCall = false
    private var otherAppFullscreen = false

    override fun onCreate() {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        super.onCreate()
        isRunning = true
        startInForeground()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        addPetWindow()
        addFullscreenProbe()
        ProcessLifecycleOwner.get().lifecycle.addObserver(appVisibility)
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.addOnModeChangedListener(mainExecutor, callListener)
            callListener.onModeChanged(audioManager.mode)
        }

        lifecycleScope.launch {
            settings.settings.map { it?.overlayMode ?: OverlayMode.OFF }.distinctUntilChanged().collect {
                mode = it
                evaluate()
            }
        }
        lifecycleScope.launch {
            observeToday().collect { status ->
                mood.value = status.mood
                glassMl.value = status.settings.glassMl
                // Water logged somewhere else (app, notification) while Olli is out: celebrate.
                val before = lastTotalMl
                lastTotalMl = status.totalMl
                if (before != null && status.totalMl > before && state.value == PeekState.ALERT) celebrate()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        lastStartId = startId
        when (intent?.action) {
            ACTION_ALERT -> showOut(REMINDER_OUT_MS)
            ACTION_HANDLED -> if (state.value == PeekState.ALERT) goBack()
            ACTION_TURN_OFF -> lifecycleScope.launch { settings.setOverlayMode(OverlayMode.OFF) }
        }
        evaluate()
        return START_STICKY
    }

    /** Stop when the mode says so; "at reminders" mode only lives while the pet is out. */
    private fun evaluate() {
        when (mode ?: return) {
            OverlayMode.OFF -> stopSelf(lastStartId)
            OverlayMode.REMINDER_ONLY -> if (state.value == PeekState.PEEK) stopSelf(lastStartId)
            OverlayMode.ALWAYS_PEEK -> Unit
        }
    }

    private fun onTap() {
        when (state.value) {
            PeekState.PEEK -> showOut(TAP_OUT_MS)
            PeekState.ALERT -> {
                lifecycleScope.launch { logDrink(glassMl.value, LogSource.OVERLAY) }
                celebrate()
            }
            PeekState.CELEBRATE -> Unit
        }
    }

    private fun showOut(durationMs: Long) = setState(PeekState.ALERT, durationMs)

    private fun celebrate() = setState(PeekState.CELEBRATE, CELEBRATE_MS)

    private fun goBack() {
        stateTimer?.cancel()
        state.value = PeekState.PEEK
        layoutWindow()
        evaluate()
    }

    private fun setState(new: PeekState, durationMs: Long) {
        stateTimer?.cancel()
        state.value = new
        layoutWindow()
        stateTimer = lifecycleScope.launch {
            delay(durationMs)
            goBack()
        }
    }

    // --- Windows -------------------------------------------------------------------------

    private fun addPetWindow() {
        onRightEdge.value = position.getBoolean(KEY_RIGHT, true)
        params = WindowManager.LayoutParams(
            dp(windowWidth(PeekState.PEEK).value),
            dp(WINDOW_HEIGHT.value),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Hardware acceleration is off by default for windows added from a service; the
            // Rive pet draws into a TextureView, which needs it.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            y = (position.getFloat(KEY_Y_FRACTION, 0.35f) * screenHeight()).toInt()
        }
        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@PeekOverlayService)
            setViewTreeSavedStateRegistryOwner(this@PeekOverlayService)
            setContent {
                val s by state.collectAsState()
                val m by mood.collectAsState()
                val right by onRightEdge.collectAsState()
                val glass by glassMl.collectAsState()
                val art by artRepository.art.collectAsState()
                CompositionLocalProvider(LocalPetRive provides art.file(ArtSlots.OLLI_RIVE)) {
                    PeekContent(s, m, right, glass, onTap = ::onTap)
                }
            }
            setOnTouchListener(DragOrTap())
        }
        petView = view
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

    // Olli is already on screen inside the app, so the edge copy steps aside there.
    private val hiddenBySystem get() = screenOff || inCall || otherAppFullscreen || appInForeground

    private val appVisibility = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_START -> appInForeground = true
            Lifecycle.Event.ON_STOP -> appInForeground = false
            else -> return@LifecycleEventObserver
        }
        layoutWindow()
    }

    /**
     * Applies size, edge and visibility. While hidden, the window is removed entirely rather
     * than left invisible: Android 12+ can block touches that pass through another app's
     * overlay, so an invisible window could still get in the way.
     */
    private fun layoutWindow() {
        val view = petView ?: return
        params.width = dp(windowWidth(state.value).value)
        params.x = if (onRightEdge.value) screenWidth() - params.width else 0
        when {
            hiddenBySystem -> if (petAdded) {
                windowManager.removeView(view)
                petAdded = false
            }
            petAdded -> windowManager.updateViewLayout(view, params)
            else -> {
                windowManager.addView(view, params)
                petAdded = true
            }
        }
    }

    private inner class DragOrTap : View.OnTouchListener {
        private val slop = ViewConfiguration.get(this@PeekOverlayService).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false

        @SuppressLint("ClickableViewAccessibility") // taps are also exposed through Compose semantics
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && hypot(dx, dy) > slop) dragging = true
                    if (dragging) {
                        params.x = (startX + dx).toInt().coerceIn(0, screenWidth() - params.width)
                        params.y = (startY + dy).toInt().coerceIn(0, screenHeight() - params.height)
                        windowManager.updateViewLayout(v, params)
                    }
                }
                MotionEvent.ACTION_UP -> if (dragging) snapToEdge() else onTap()
                MotionEvent.ACTION_CANCEL -> if (dragging) snapToEdge()
            }
            return true
        }
    }

    private fun snapToEdge() {
        onRightEdge.value = params.x + params.width / 2 > screenWidth() / 2
        position.edit()
            .putBoolean(KEY_RIGHT, onRightEdge.value)
            .putFloat(KEY_Y_FRACTION, params.y.toFloat() / screenHeight())
            .apply()
        layoutWindow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        params.y = (position.getFloat(KEY_Y_FRACTION, 0.35f) * screenHeight()).toInt()
        layoutWindow()
    }

    // --- System conditions ---------------------------------------------------------------

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOff = intent.action == Intent.ACTION_SCREEN_OFF
            layoutWindow()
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

    private fun startInForeground() {
        val channel = NotificationChannel(CHANNEL_ID, "Peeking pet", NotificationManager.IMPORTANCE_MIN).apply {
            description = "Shown while Olli peeks from the edge of your screen"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val turnOff = PendingIntent.getService(
            this, 0, Intent(this, PeekOverlayService::class.java).setAction(ACTION_TURN_OFF),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_peek)
            .setContentTitle("Olli is peeking")
            .setContentText("Tap Olli twice to log a glass. Drag to move.")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, "Turn off", turnOff)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    override fun onDestroy() {
        isRunning = false
        stateTimer?.cancel()
        petView?.let { if (petAdded) windowManager.removeView(it) }
        probeView?.let { windowManager.removeView(it) }
        if (petView != null) {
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
        const val ACTION_TURN_OFF = "com.waterbuddy.peek.TURN_OFF"

        /** Process-local; lets callers avoid starting the service just to tell it nothing. */
        @Volatile
        var isRunning = false
            private set

        private const val CHANNEL_ID = "peek"
        private const val NOTIFICATION_ID = 2
        private const val REMINDER_OUT_MS = 10 * 60_000L
        private const val TAP_OUT_MS = 6_000L
        private const val CELEBRATE_MS = 2_500L
        private const val KEY_RIGHT = "right_edge"
        private const val KEY_Y_FRACTION = "y_fraction"
    }
}
