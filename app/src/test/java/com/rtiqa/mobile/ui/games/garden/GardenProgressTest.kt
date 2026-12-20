package com.rtiqa.mobile.ui.games.garden

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GardenProgressTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun concurrentPracticeIsIdempotentAndScopedToTheDisplayedAccount() = runBlocking {
        val job = SupervisorJob()
        val db = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
            temp.root.resolve("garden.preferences_pb")
        }
        try {
            val a = GardenRound.start(Track.ARABIC, emptySet(), 0)
            val b = GardenRound.start(Track.ENGLISH, emptySet(), 0)
            val solved = a.answer(a.target)
            coroutineScope {
                val store = GardenProgressStore(db, this)
                repeat(2) { store.finishMission("one", journey(true).first().missions.first()) }
                store.collectFlower("guest", a)
                repeat(5) { store.collectFlower("one", solved) }
                store.collectFlower("one", b.answer(b.target))
                store.collectFlower("two", b.answer(b.target))
            }
            val reopened = GardenProgressStore(db, this)
            assertEquals(setOf("ARABIC:ا", "ENGLISH:A", "journey.2.ar.ا.find"), reopened.observe("one").first().learned)
            assertEquals(setOf("ENGLISH:A"), reopened.observe("two").first().learned)
            assertTrue(reopened.observe("guest").first().learned.isEmpty())
        } finally {
            job.cancelAndJoin()
        }
    }
    @Test fun adventureCompletionIsOwnerScopedAndRejectedBeforeTheGoal() = runBlocking {
        val job = SupervisorJob()
        val db = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
            temp.root.resolve("world.preferences_pb")
        }
        try {
            val level = WorldLevel(WorldKind.BRIDGE, 1, true)
            val start = SpatialWorld(level)
            var world = start.move(0, 1).interact().move(0, 1).interact()
            repeat(6) { world = world.move(0, 1) }
            val complete = world.interact()
            assertTrue(complete.complete)
            coroutineScope {
                val store = GardenProgressStore(db, this)
                store.finishAdventure("one", start)
                store.finishAdventure("two", world)
                repeat(2) { store.finishAdventure("one", complete) }
            }
            val reopened = GardenProgressStore(db, this)
            assertEquals(setOf(level.id), reopened.observe("one").first().learned)
            assertTrue(reopened.observe("two").first().learned.isEmpty())
        } finally {
            job.cancelAndJoin()
        }
    }
}
