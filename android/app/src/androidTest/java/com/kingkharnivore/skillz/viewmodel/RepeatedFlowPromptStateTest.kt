package com.kingkharnivore.skillz.viewmodel

import android.os.Parcel
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kingkharnivore.skillz.data.model.SkillzDatabase
import com.kingkharnivore.skillz.data.model.entity.FlowPlanEntity
import com.kingkharnivore.skillz.data.model.entity.HorizonKind
import com.kingkharnivore.skillz.data.model.entity.SessionEntity
import com.kingkharnivore.skillz.data.model.entity.TagEntity
import com.kingkharnivore.skillz.data.repository.ChronicleRepository
import com.kingkharnivore.skillz.data.repository.FlowRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class RepeatedFlowPromptStateTest {
    private lateinit var db: SkillzDatabase
    private lateinit var flows: FlowRepository
    private lateinit var scope: CoroutineScope
    private var sessionId = 0L

    @Before fun open() = runBlocking {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), SkillzDatabase::class.java).build()
        flows = FlowRepository(db.sessionDao(), db.tagDao(), db.pulseDao(), db.arcMetadataDao(), db,
            db.chronicleDao(), ChronicleRepository(db, db.chronicleDao()))
        db.tagDao().insertTag(TagEntity(id = 1, name = "Work"))
        repeat(3) {
            sessionId = db.sessionDao().insertSession(SessionEntity(title = "Read", description = "",
                tagId = 1, startTime = 1, endTime = 60_001, durationMs = 60_000))
        }
    }

    @After fun close() { scope.cancel(); db.close() }

    // Exercise real Bundle/Parcel persistence, not just reusing the same in-memory handle.
    private fun recreate(state: SavedStateHandle): SavedStateHandle {
        val parcel = Parcel.obtain()
        return try {
            parcel.writeBundle(state.savedStateProvider().saveState())
            parcel.setDataPosition(0)
            SavedStateHandle.createHandle(parcel.readBundle(javaClass.classLoader), null)
        } finally { parcel.recycle() }
    }

    private suspend fun awaitAnswer() { scope.coroutineContext[Job]!!.children.toList().joinAll() }

    @Test fun processRecreationRetainsTheDestinationForAllCompletionActions() = runBlocking(Dispatchers.Main) {
        for (action in FlowEndAction.entries) {
            val saved = SavedStateHandle()
            RepeatedFlowPromptState(saved, flows, scope).queue(sessionId, action == FlowEndAction.CONTINUE_ARC)
            val restored = RepeatedFlowPromptState(recreate(saved), flows, scope)
            assertTrue(restored.isWorking.value)
            var destination: Pair<Long, Boolean>? = null
            assertTrue(restored.restoreIfNeeded { id, continueArc -> destination = id to continueArc })
            assertEquals(sessionId to (action == FlowEndAction.CONTINUE_ARC), destination)
            assertEquals(sessionId, restored.pendingSession.value)
            assertFalse(restored.isWorking.value)
            assertFalse(restored.hasError.value)
        }
    }

    @Test fun skipClearsPersistedQuestionAndLaterFlowRemainsEligible() = runBlocking(Dispatchers.Main) {
        val saved = SavedStateHandle()
        val prompt = RepeatedFlowPromptState(saved, flows, scope)
        prompt.queue(sessionId, true)
        prompt.answer(null) { _, _ -> fail("Live completion must not be restored") }
        awaitAnswer()
        assertNull(prompt.pendingSession.value)
        val restored = RepeatedFlowPromptState(recreate(saved), flows, scope)
        assertFalse(restored.restoreIfNeeded { _, _ -> fail("Skipped question must not return") })
        assertTrue(db.flowPlanDao().observeAll().first().isEmpty())
        assertTrue(flows.shouldOfferRepeatedFlow(sessionId))
    }

    @Test fun answersCannotRaceInitializationOrEachOther() = runBlocking(Dispatchers.Main) {
        val saved = SavedStateHandle()
        RepeatedFlowPromptState(saved, flows, scope).queue(sessionId, true)
        val restored = RepeatedFlowPromptState(recreate(saved), flows, scope)
        restored.answer(HorizonKind.HABIT) { _, _ -> fail("Initialization owns restoration") }
        assertTrue(db.flowPlanDao().observeAll().first().isEmpty())
        restored.restoreIfNeeded { _, _ -> }
        restored.answer(HorizonKind.PLAN) { _, _ -> fail("Already restored") }
        restored.answer(HorizonKind.HABIT) { _, _ -> fail("Duplicate answer") }
        awaitAnswer()
        assertNull(restored.pendingSession.value)
        assertEquals(HorizonKind.PLAN, db.flowPlanDao().observeAll().first().single().kind)
        assertEquals(3, db.horizonMemoryDao().observeAll().first().size)
    }

    @Test fun committedCreationBeforeProcessDeathDoesNotOfferAgain() = runBlocking(Dispatchers.Main) {
        val saved = SavedStateHandle()
        RepeatedFlowPromptState(saved, flows, scope).queue(sessionId, false)
        val snapshot = recreate(saved)
        flows.createActivityFromRepeatedFlow(sessionId, HorizonKind.HABIT)
        val restored = RepeatedFlowPromptState(snapshot, flows, scope)
        var recoveredExit = false
        restored.restoreIfNeeded { _, continueArc -> recoveredExit = !continueArc }
        assertTrue(recoveredExit)
        assertNull(restored.pendingSession.value)
        assertEquals(1, db.flowPlanDao().observeAll().first().size)
    }

    @Test fun failedRecoveryRetainsQuestionAndRetryRecoversBeforeCreating() = runBlocking(Dispatchers.Main) {
        val saved = SavedStateHandle()
        RepeatedFlowPromptState(saved, flows, scope).queue(sessionId, true)
        val restored = RepeatedFlowPromptState(recreate(saved), flows, scope)
        restored.restoreIfNeeded { _, _ -> error("Temporary recovery failure") }
        assertTrue(restored.hasError.value)
        assertFalse(restored.isWorking.value)
        assertEquals(sessionId, restored.pendingSession.value)
        var recovered = false
        restored.answer(HorizonKind.HABIT) { _, continueArc ->
            assertTrue(continueArc)
            assertTrue(db.flowPlanDao().observeAll().first().isEmpty())
            recovered = true
        }
        awaitAnswer()
        assertTrue(recovered)
        assertFalse(restored.hasError.value)
        assertNull(restored.pendingSession.value)
        assertEquals(1, db.flowPlanDao().observeAll().first().size)
    }

    @Test fun obsoleteQuestionClosesWhenMatchingActivityAppearsElsewhere() = runBlocking(Dispatchers.Main) {
        val prompt = RepeatedFlowPromptState(SavedStateHandle(), flows, scope)
        prompt.queue(sessionId, false)
        db.flowPlanDao().insertFlowPlan(FlowPlanEntity(title = "Read", tagId = 1))
        prompt.answer(HorizonKind.PLAN) { _, _ -> fail("Live completion must not be restored") }
        awaitAnswer()
        assertNull(prompt.pendingSession.value)
        assertFalse(prompt.hasError.value)
        assertEquals(1, db.flowPlanDao().observeAll().first().size)
    }

    @Test fun deletedSessionDoesNotRestoreAnUnanswerableQuestion() = runBlocking(Dispatchers.Main) {
        val saved = SavedStateHandle()
        RepeatedFlowPromptState(saved, flows, scope).queue(sessionId, false)
        db.sessionDao().deleteSessionById(sessionId)
        val restored = RepeatedFlowPromptState(recreate(saved), flows, scope)
        restored.restoreIfNeeded { id, _ -> assertEquals(sessionId, id) }
        assertNull(restored.pendingSession.value)
        assertFalse(restored.hasError.value)
    }
}
