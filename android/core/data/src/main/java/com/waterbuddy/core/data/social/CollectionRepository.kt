package com.waterbuddy.core.data.social

import android.content.Context
import com.waterbuddy.core.data.domain.ObserveHistory
import com.waterbuddy.core.data.settings.ActiveBuddy
import com.waterbuddy.core.data.settings.SettingsRepository
import com.waterbuddy.core.model.Buddy
import com.waterbuddy.core.network.CollectionDto
import com.waterbuddy.core.network.PlaceDto
import com.waterbuddy.core.network.WaterBuddyApi
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * Droplets and the buddy collection. The server owns the balance (it's what can be spent);
 * the last answer is kept on disk so the Collection tab and the active buddy work offline.
 */
@Singleton
class CollectionRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val api: WaterBuddyApi,
    private val settings: SettingsRepository,
    private val history: ObserveHistory,
) {
    private val file = File(context.filesDir, "collection.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val _collection = MutableStateFlow(load())
    val collection: StateFlow<CollectionDto?> = _collection

    /**
     * The buddy to show everywhere. Evolving buddies grow up once the best streak (on this
     * phone or on the server, whichever is higher) reaches their mark, and never shrink back.
     */
    val buddy: Flow<Buddy> = combine(
        settings.activeBuddy,
        history().map { it.bestStreak }.onStart { emit(0) }.distinctUntilChanged(),
        _collection.map { it?.streak?.best ?: 0 }.distinctUntilChanged(),
    ) { active, localBest, serverBest ->
        val grownUp = active.evolvesAtStreak == null || maxOf(localBest, serverBest) >= active.evolvesAtStreak
        Buddy(active.slug, if (grownUp) active.name else active.youngName ?: active.name, grownUp)
    }.distinctUntilChanged()

    /** Pond decorations switched on (drawn by the pond on every screen). */
    val decor: Flow<Set<String>> = _collection.map { it?.decor?.toSet() ?: emptySet() }.distinctUntilChanged()

    private fun load(): CollectionDto? = runCatching {
        if (file.isFile) json.decodeFromString(CollectionDto.serializer(), file.readText()) else null
    }.getOrNull()

    private suspend fun store(c: CollectionDto): CollectionDto {
        withContext(Dispatchers.IO) { file.writeText(json.encodeToString(CollectionDto.serializer(), c)) }
        _collection.value = c
        val active = c.pets.firstOrNull { it.slug == c.active }
        if (active != null) settings.setActiveBuddy(ActiveBuddy(active.slug, active.name, active.youngName, active.evolvesAtStreak))
        return c
    }

    suspend fun refresh(): Result<CollectionDto> = apiCall { store(api.collection()) }

    suspend fun adopt(slug: String): Result<CollectionDto> = apiCall { store(api.adopt(slug)) }

    /** Moves an owned buddy into the pond: shown straight away, put back if the server says no. */
    suspend fun activate(slug: String): Result<CollectionDto> {
        val before = _collection.value
        val pet = before?.pets?.firstOrNull { it.slug == slug && it.owned }
        val previous = settings.activeBuddy.first()
        if (before != null && pet != null) {
            _collection.value = before.copy(active = slug)
            settings.setActiveBuddy(ActiveBuddy(pet.slug, pet.name, pet.youngName, pet.evolvesAtStreak))
        }
        val result = apiCall { store(api.activate(slug)) }
        if (result.isFailure) {
            _collection.value?.let { now -> if (now.active == slug) _collection.value = now.copy(active = previous.slug) }
            settings.setActiveBuddy(previous)
        }
        return result
    }

    /** Switches a decoration on or off: shown straight away, switched back if the server says no. */
    suspend fun place(slug: String, on: Boolean): Result<CollectionDto> {
        _collection.value?.let { _collection.value = it.placing(slug, on) }
        return apiCall { store(api.place(slug, PlaceDto(on))) }
            .onFailure { _collection.value?.let { _collection.value = it.placing(slug, !on) } }
    }

    private fun CollectionDto.placing(slug: String, on: Boolean) = copy(
        decor = if (on) (decor + slug).distinct() else decor - slug,
        pets = pets.map { if (it.slug == slug) it.copy(placed = on) else it },
    )

    /** After account deletion. */
    fun clear() {
        file.delete()
        _collection.value = null
    }
}
