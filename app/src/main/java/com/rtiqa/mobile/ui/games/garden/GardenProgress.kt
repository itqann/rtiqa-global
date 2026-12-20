package com.rtiqa.mobile.ui.games.garden

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal data class GardenProgress(val learned: Set<String> = emptySet(), val unavailable: Boolean = false)

/** Use the existing app store. No answers, drawings or XP enter the competitive games queue. */
internal class GardenProgressStore(
    private val data: DataStore<Preferences>,
    private val scope: CoroutineScope
) {
    private val failedOwner = MutableStateFlow<String?>(null)
    private fun key(owner: String) = stringSetPreferencesKey("play_garden.v1.$owner")

    fun observe(owner: String): Flow<GardenProgress> = data.data
        .map { GardenProgress(it[key(owner)].orEmpty()) }
        .catch { if (it is IOException) emit(GardenProgress(unavailable = true)) else throw it }
        .combine(failedOwner) { progress, failed ->
            progress.copy(unavailable = progress.unavailable || failed == owner)
        }
        .distinctUntilChanged()

    fun collectFlower(owner: String, round: GardenRound) {
        if (!round.solved) return
        save(owner, round.track.id(round.target))
    }

    fun finishMission(owner: String, mission: Mission) = save(owner, mission.id)

    fun finishAdventure(owner: String, world: SpatialWorld) {
        if (world.complete && SpatialWorld.restore(world.level, world.snapshot()).complete) save(owner, world.level.id)
    }

    private fun save(owner: String, lessonId: String) {
        // Scope outlives the destination. Capture the owner before the asynchronous edit.
        scope.launch {
            try {
                data.edit { prefs -> prefs[key(owner)] = prefs[key(owner)].orEmpty() + lessonId }
                failedOwner.compareAndSet(owner, null)
            } catch (_: IOException) {
                failedOwner.value = owner
            }
        }
    }
}
