package com.waterbuddy.core.data.social

import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.network.AddFriendDto
import com.waterbuddy.core.network.FriendDto
import com.waterbuddy.core.network.FriendMeDto
import com.waterbuddy.core.network.NudgeResultDto
import com.waterbuddy.core.network.ReportDto
import com.waterbuddy.core.network.SharedPondDto
import com.waterbuddy.core.network.WaterBuddyApi
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Friends and their progress today. Kept in memory; the list is fetched when the tab opens. */
@Singleton
class FriendsRepository @Inject constructor(
    private val api: WaterBuddyApi,
    private val settings: SettingsRepository,
    private val account: AccountSync,
) {
    private val _friends = MutableStateFlow<List<FriendDto>?>(null)
    val friends: StateFlow<List<FriendDto>?> = _friends

    private val _me = MutableStateFlow<FriendMeDto?>(null)
    val me: StateFlow<FriendMeDto?> = _me

    suspend fun refresh(): Result<List<FriendDto>> = apiCall {
        // Friends see our name and progress, so make sure the server has them first.
        account.syncProfile()
        _me.value = api.friendMe()
        api.friends().also { _friends.value = it }
    }

    /** Saves the name locally and on the server (where it's checked for rude words). */
    suspend fun setName(name: String): Result<Unit> = apiCall {
        val clean = name.trim().replace(Regex("\\s+"), " ")
        api.updateProfile(com.waterbuddy.core.network.ProfileDto(name = clean))
        settings.setDisplayName(clean)
        _me.value = _me.value?.copy(name = clean)
    }

    suspend fun add(code: String): Result<FriendDto> = apiCall {
        api.addFriend(AddFriendDto(code)).also { added ->
            _friends.value = ((_friends.value ?: emptyList()).filter { it.id != added.id } + added).sortedBy { it.name.lowercase() }
        }
    }

    suspend fun remove(id: String): Result<Unit> = apiCall {
        api.removeFriend(id)
        drop(id)
    }

    suspend fun block(id: String): Result<Unit> = apiCall {
        api.blockFriend(id)
        drop(id)
    }

    suspend fun report(id: String, reason: String, details: String?, block: Boolean): Result<Unit> = apiCall {
        api.reportFriend(id, ReportDto(reason, details, block))
        if (block) drop(id)
    }

    suspend fun nudge(id: String): Result<NudgeResultDto> = apiCall { api.nudge(id) }

    suspend fun sharedPond(id: String): Result<SharedPondDto> = apiCall { api.sharedPond(id) }

    private fun drop(id: String) {
        _friends.value = _friends.value?.filter { it.id != id }
    }

    fun clear() {
        _friends.value = null
        _me.value = null
    }
}
