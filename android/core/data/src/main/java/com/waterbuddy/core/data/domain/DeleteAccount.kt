package com.waterbuddy.core.data.domain

import com.waterbuddy.core.network.AuthSession
import com.waterbuddy.core.network.WaterBuddyApi
import javax.inject.Inject

/**
 * Deletes the account on the server (and with it every synced drink), then everything on
 * the phone, so the app starts over at onboarding. Google Play requires this in the app.
 * Needs a connection; throws if the server call fails, and then nothing local is touched.
 */
class DeleteAccount @Inject constructor(
    private val api: WaterBuddyApi,
    private val clear: ClearLocalData,
    private val session: AuthSession,
) {
    suspend operator fun invoke() {
        api.deleteAccount()
        clear()
        session.signOut()
    }
}
