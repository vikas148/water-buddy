package com.waterbuddy.core.data.domain

/**
 * Implemented by the overlay feature. Lives here so reminders and screens can drive the
 * edge-peeking pet without depending on feature:overlay.
 */
interface PeekController {
    /** A reminder just fired: bring the pet out holding a glass (if the user opted in). */
    suspend fun onReminderDue()

    /** The reminder was answered elsewhere (notification action, in-app log). */
    fun onReminderHandled()

    /** Start or stop the overlay to match the current mode and permission. */
    suspend fun refresh()
}
