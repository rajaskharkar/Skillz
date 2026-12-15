package com.kingkharnivore.skillz.model.state.flow

import com.kingkharnivore.skillz.data.model.entity.HorizonKind
import com.kingkharnivore.skillz.model.FlowMode
import org.junit.Assert.*
import org.junit.Test

class FlowQueueTest {
    private val first = QueuedFlow(title = "Read", journey = "Study", mode = FlowMode.SOFT)
    private val second = first.copy(id = "second") // Intentionally identical plans.
    private val third = QueuedFlow(title = "Run", journey = "Fitness", mode = FlowMode.POWER,
        activityId = 12, activityKind = HorizonKind.HABIT)
    private val queue = FlowQueue(items = listOf(first, second, third))

    @Test fun addingDefaultsToBottomAndTopBecomesTheNextItem() {
        val bottom = FlowQueue().add(first).add(second)
        assertEquals(listOf(first, second), bottom.items)
        assertEquals(listOf(third, first, second), bottom.add(third, atTop = true).items)
    }

    @Test fun importingADeckTwiceKeepsOrderMetadataAndIndependentItemIdentities() {
        val deck = listOf(third, first, second)
        val active = queue.consume(second, "active")
        val once = active.addDeck(deck, atTop = false)
        val twice = once.addDeck(deck, atTop = true)
        val expected = deck + active.items + deck
        assertEquals(expected.map { it.copy(id = "") }, twice.items.map { it.copy(id = "") })
        assertEquals(twice.items.size, twice.items.distinctBy { it.id }.size)
        assertTrue(twice.items.take(deck.size).none { item -> deck.any { it.id == item.id } })
        assertEquals(active.launched, twice.launched)
        assertEquals(active.launchedFlowId, twice.launchedFlowId)
    }

    @Test fun startingThirdAndEditingItsJourneyRestoresExactlyOneCopyToTheFront() {
        val started = queue.consume(third, "current")
        assertEquals(listOf(first, second), started.items)
        val draft = third.applyTo(FlowUiState())
        assertEquals(started, started.afterEdit("current", draft))
        assertEquals(started, started.afterEdit("other", draft.withEditedTitle("Walk")))
        val edited = draft.withEditedTagName("Outdoors")
        val restored = started.afterEdit("current", edited).afterEdit("current", edited.withEditedTitle("Walk"))
        assertEquals(listOf(third, first, second), restored.items)
        assertNull(edited.originPlanId)
        assertEquals(12L, restored.items.first().activityId)
        assertEquals("Outdoors", edited.tagName)
    }

    @Test fun reorderAndLaunchUseIdentityEvenWhenTitlesAndJourneysMatch() {
        val reordered = queue.move(second.id, 0)
        assertEquals(listOf(second, first, third), reordered.items)
        val started = reordered.consume(second, "next")
        assertEquals(listOf(first, third), started.items)
        assertEquals(listOf(second, first, third),
            started.afterEdit("next", second.applyTo(FlowUiState()).withEditedTitle("Rest")).items)
    }

    @Test fun applyingQueuedFlowReplacesAssociationsAndPreservesSessionState() {
        val timer = StopwatchState(isRunning = true, elapsedMs = 12_000)
        val current = FlowUiState(mode = FlowMode.POWER, stopwatch = timer, isInFlowMode = true,
            originPulseId = 28, originPulseTitle = "Old idea", movementBonusEligibleAtStart = true)
        val updated = third.applyTo(current)
        assertEquals(timer, updated.stopwatch)
        assertTrue(updated.isInFlowMode)
        assertTrue(updated.movementBonusEligibleAtStart)
        assertNull(updated.originPulseId)
        assertEquals(12L, updated.originPlanId)
        val idea = third.copy(activityKind = HorizonKind.IDEA).applyTo(updated)
        assertNull(idea.originPlanId)
        assertEquals(12L, idea.originPulseId)
        assertEquals(listOf(first, second, third), queue.items)
    }

    @Test fun applyingSoftFlowClearsSurge() {
        val idle = FlowUiState(mode = FlowMode.FLOW, isSurgeOn = true, surgePlannedMs = 60_000)
        val soft = first.applyTo(idle)
        assertFalse(soft.isSurgeOn)
        assertNull(soft.surgePlannedMs)
    }
}
