package com.waterbuddy.feature.overlay

import androidx.lifecycle.LifecycleService

/**
 * Opt-in edge-peeking pet. TYPE_APPLICATION_OVERLAY window (~56 dp, FLAG_NOT_FOCUSABLE), sized to the pet only.
 * States: hidden, peek (eyes only), alert (holding glass), celebrate. Draggable, snaps to edges.
 * Auto-hide on fullscreen, video, calls, keyboard, screen off. Throttle to 30 fps; stop rendering when hidden.
 * Modes: always peek, peek only at reminder time, off.
 */
class PeekOverlayService : LifecycleService()
