package com.kingkharnivore.skillz.utils.arc

import com.kingkharnivore.skillz.ui.model.ArcRuntimeState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ArcContinuationLifecycleTest {
    private val end = 10_000_000L

    @Test
    fun `first saved Flow automatically seeds second Flow through five minute boundary`() = runBlocking {
        for (firstIsSoft in listOf(false, true)) {
            for (gap in listOf(0L, 4 * 60_000L, 5 * 60_000L)) {
                val first = ArcRuntimeState.afterFirstFlow(123L, end - 600_000L, end, firstIsSoft)
                val store = FakeStore()
                ArcContinuationLifecycle(store).completeArc(first, end)
                assertNull(store.active)

                // Recreate the lifecycle just as a new screen/process would.
                val next = ArcContinuationLifecycle(store)
                    .resolveForFlowStart(end + gap)!!
                assertEquals(123L, next.arcId)
                assertEquals(2, next.sessionCountInArc + 1)
                assertEquals(first.startedAtMs, next.startedAtMs)
                assertEquals(
                    if (firstIsSoft) ArcRuntimeState.BASE_MULTIPLIER else ArcRules.START_MULTIPLIER,
                    next.multiplier, 0.0
                )
                assertNull(store.recent)
            }
        }
    }

    @Test
    fun `first saved Flow cannot seed a second Flow after deadline`() = runBlocking {
        val store = FakeStore()
        val lifecycle = ArcContinuationLifecycle(store)
        lifecycle.completeArc(ArcRuntimeState.afterFirstFlow(123L, end - 600_000L, end, false), end)
        assertNull(lifecycle.resolveForFlowStart(end + 5 * 60_000L + 1))
        assertNull(store.recent)
        assertNull(store.active)
    }

    @Test
    fun `legacy age is restored before checking longer grace deadlines`() = runBlocking {
        val hour = 60 * 60_000L
        for ((age, budget) in listOf(24 * hour to 30 * 60_000L, 72 * hour to 60 * 60_000L)) {
            for (recent in listOf(false, true)) {
                for (overDeadline in listOf(0L, 1L)) {
                    val store = if (recent) FakeStore(recent = finalArc()) else FakeStore(active = finalArc())
                    val lifecycle = ArcContinuationLifecycle(store) { end - age }
                    val next = lifecycle.resolveForFlowStart(end + budget + overDeadline)
                    if (overDeadline == 0L) {
                        assertEquals(end - age, next!!.startedAtMs)
                        assertEquals(123L, next.arcId)
                    } else {
                        assertNull(next)
                        assertNull(store.active)
                        assertNull(store.recent)
                    }
                }
            }
        }
    }

    @Test
    fun `planned Arc clock starts with first Flow and is preserved on subsequent starts`() = runBlocking {
        val store = FakeStore(active = finalArc().copy(sessionCountInArc = 0))
        val lifecycle = ArcContinuationLifecycle(store)
        val first = lifecycle.resolveForFlowStart(end)!!
        assertEquals(end, first.startedAtMs)
        store.active = first.copy(sessionCountInArc = 1, lastSessionEndTimeMs = end + 60_000L)
        assertEquals(end, lifecycle.resolveForFlowStart(end + 120_000L)!!.startedAtMs)
    }

    @Test
    fun `legacy active and recent Arcs recover original start from saved Flows`() = runBlocking {
        for (recent in listOf(false, true)) {
            val store = if (recent) FakeStore(recent = finalArc()) else FakeStore(active = finalArc())
            val lifecycle = ArcContinuationLifecycle(store) { id ->
                assertEquals(123L, id)
                end - 1_000_000L
            }
            assertEquals(end - 1_000_000L, lifecycle.resolveForFlowStart(end)!!.startedAtMs)
        }
    }

    @Test
    fun `each new Flow resets pause accounting for active and recent Arcs`() = runBlocking {
        for (isRecent in listOf(false, true)) {
            val previous = finalArc().copy(pauseUsedMs = 240_000L, pauseStartedAtMs = end - 60_000L)
            val store = if (isRecent) FakeStore(recent = previous) else FakeStore(active = previous)

            val started = ArcContinuationLifecycle(store)
                .resolveForFlowStart(end + 60_000L)!!

            assertEquals(0L, started.pauseUsedMs)
            assertNull(started.pauseStartedAtMs)
            assertEquals(previous.arcId, started.arcId)
            assertEquals(previous.sessionCountInArc, started.sessionCountInArc)
            assertEquals(started, store.active)
        }
    }

    @Test
    fun `completed Arc resumes with final state at every eligible boundary`() = runBlocking {
        listOf(0L, 2 * 60_000L, 4 * 60_000L + 59_000L, ArcRules.GRACE_WINDOW_MS)
            .forEach { gap ->
                val store = FakeStore(active = finalArc())
                val lifecycle = ArcContinuationLifecycle(store)

                lifecycle.completeArc(store.active!!, end)
                val resumed = lifecycle.resolveForFlowStart(end + gap)

                assertEquals(123L, resumed?.arcId)
                assertEquals(5, resumed?.sessionCountInArc)
                assertEquals(1.6, resumed?.multiplier ?: 0.0, 0.0)
                assertEquals(6, resumed!!.sessionCountInArc + 1)
                assertSame(resumed, store.active)
                assertNull(store.recent)
            }
    }

    @Test
    fun `completed Arc expires only when Flow actually starts after boundary`() = runBlocking {
        listOf(ArcRules.GRACE_WINDOW_MS + 1L, 6 * 60_000L).forEach { gap ->
            val store = FakeStore(active = finalArc())
            val lifecycle = ArcContinuationLifecycle(store)
            lifecycle.completeArc(store.active!!, end)

            assertNull(lifecycle.resolveForFlowStart(end + gap))
            assertNull(store.active)
            assertNull(store.recent)
        }
    }

    @Test
    fun `opening screen does not promote or mutate completed candidate`() = runBlocking {
        val completed = finalArc()
        val store = FakeStore(active = completed)
        val lifecycle = ArcContinuationLifecycle(store)
        lifecycle.completeArc(completed, end)

        // ViewModel/screen creation only reads active state; no start transition occurs.
        assertNull(store.loadActive())
        assertEquals(completed, store.loadRecentlyEnded())
        assertFalse(store.operations.contains("saveActive"))

        // Opening at +4m cannot make a later +6m Start eligible.
        assertNull(lifecycle.resolveForFlowStart(end + 6 * 60_000L))
    }

    @Test
    fun `restarting after Reset cannot extend the previous Flow deadline`() = runBlocking {
        val store = FakeStore(active = finalArc())
        val lifecycle = ArcContinuationLifecycle(store)
        val deadline = end + ArcRules.GRACE_WINDOW_MS
        val started = lifecycle.resolveForFlowStart(deadline - 30_000L)!!
        assertEquals(end, started.lastSessionEndTimeMs)
        assertNull(lifecycle.resolveForFlowStart(deadline + 1L))
        assertNull(store.active)
    }

    @Test
    fun `Soft completion can be followed by regular continuation from reset state`() = runBlocking {
        val store = FakeStore(active = finalArc())
        val lifecycle = ArcContinuationLifecycle(store)
        lifecycle.completeArc(store.active!!, end)
        val softStarted = lifecycle.resolveForFlowStart(end + 60_000L)!!
        val softCompleted = softStarted.afterCompletedSoftFlow(end + 2 * 60_000L)
        store.active = softCompleted

        lifecycle.completeArc(softCompleted, end + 2 * 60_000L)
        val regular = lifecycle.resolveForFlowStart(end + 3 * 60_000L)!!

        assertEquals(123L, regular.arcId)
        assertEquals(6, regular.sessionCountInArc)
        assertEquals(ArcRuntimeState.BASE_MULTIPLIER, regular.multiplier, 0.0)
    }

    @Test
    fun `completion persists final candidate before clearing active state`() = runBlocking {
        val store = FakeStore(active = finalArc())
        ArcContinuationLifecycle(store).completeArc(store.active!!, end)

        assertEquals(listOf("saveRecent", "clearActive"), store.operations)
        assertEquals(5, store.recent?.sessionCountInArc)
        assertEquals(end, store.recent?.lastSessionEndTimeMs)
    }

    @Test
    fun `duplicate Start resolution keeps one active Arc identity`() = runBlocking {
        val store = FakeStore(active = finalArc())
        val lifecycle = ArcContinuationLifecycle(store)
        lifecycle.completeArc(store.active!!, end)

        val first = lifecycle.resolveForFlowStart(end + 1L)
        val second = lifecycle.resolveForFlowStart(end + 1L)

        assertEquals(first, second)
        assertEquals(123L, store.active?.arcId)
        assertNull(store.recent)
    }

    private fun finalArc() = ArcRuntimeState(
        arcId = 123L,
        isPending = false,
        multiplier = 1.6,
        progressMs = 0L,
        lastSessionEndTimeMs = end,
        sessionCountInArc = 5
    )

    private class FakeStore(
        var active: ArcRuntimeState? = null,
        var recent: ArcRuntimeState? = null
    ) : ArcContinuationStore {
        val operations = mutableListOf<String>()

        override suspend fun loadActive() = active
        override suspend fun saveActive(state: ArcRuntimeState) {
            operations += "saveActive"
            active = state
        }
        override suspend fun clearActive() {
            operations += "clearActive"
            active = null
        }
        override suspend fun loadRecentlyEnded() = recent
        override suspend fun saveRecentlyEnded(state: ArcRuntimeState, completedAtMs: Long) {
            operations += "saveRecent"
            recent = state
        }
        override suspend fun clearRecentlyEnded() {
            operations += "clearRecent"
            recent = null
        }
    }
}
