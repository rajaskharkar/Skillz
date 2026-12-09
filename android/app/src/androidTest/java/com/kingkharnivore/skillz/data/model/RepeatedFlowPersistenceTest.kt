package com.kingkharnivore.skillz.data.model

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kingkharnivore.skillz.data.model.entity.FlowPlanEntity
import com.kingkharnivore.skillz.data.model.entity.HorizonKind
import com.kingkharnivore.skillz.data.model.entity.PulseEntity
import com.kingkharnivore.skillz.data.model.entity.PulseFlowLinkEntity
import com.kingkharnivore.skillz.data.model.entity.SessionCreationEntity
import com.kingkharnivore.skillz.data.model.entity.SessionEntity
import com.kingkharnivore.skillz.data.model.entity.TagEntity
import com.kingkharnivore.skillz.data.repository.ChronicleRepository
import com.kingkharnivore.skillz.data.repository.FlowRepository
import com.kingkharnivore.skillz.model.FlowMode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class RepeatedFlowPersistenceTest {
    private lateinit var db: SkillzDatabase
    private lateinit var flows: FlowRepository

    @Before fun open() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), SkillzDatabase::class.java).build()
        flows = FlowRepository(db.sessionDao(), db.tagDao(), db.pulseDao(), db.arcMetadataDao(), db,
            db.chronicleDao(), ChronicleRepository(db, db.chronicleDao()))
        db.tagDao().insertTag(TagEntity(id = 1, name = "Work"))
        db.tagDao().insertTag(TagEntity(id = 2, name = "Home"))
        Unit
    }

    @After fun close() { db.close() }

    private suspend fun save(
        title: String = "Read", tag: Long = 1, duration: Long = 60_000,
        mode: FlowMode = FlowMode.FLOW, receipt: Boolean = true
    ): Long {
        val id = db.sessionDao().insertSession(SessionEntity(
            title = title, description = "", tagId = tag, startTime = 100,
            endTime = 100 + duration, durationMs = duration, mode = mode,
            surgePlannedMs = 300_000, surgePoints = 4, scyraPoints = 12,
            arcId = 7, arcIndex = 2, arcMultiplierUsed = 1.5, arcBonusPoints = 3
        ))
        if (receipt) db.sessionDao().insertCreation(SessionCreationEntity("flow-$id", id, 100))
        return id
    }

    @Test fun thirdCompletionAndEveryLaterCompletionQualifiesAfterSkip() = runBlocking {
        assertFalse(flows.shouldOfferRepeatedFlow(save()))
        assertFalse(flows.shouldOfferRepeatedFlow(save()))
        val third = save()
        assertTrue(flows.shouldOfferRepeatedFlow(third))
        // Skip performs no activity mutation; a later completion remains eligible.
        assertTrue(db.flowPlanDao().observeAll().first().isEmpty())
        assertTrue(db.horizonMemoryDao().observeAll().first().isEmpty())
        assertTrue(flows.shouldOfferRepeatedFlow(save()))
    }

    @Test fun identityUsesFinalTitleAndJourneyAndOnlyRealCompletions() = runBlocking {
        save(title = "Different")
        save(tag = 2)
        save(duration = 0)
        val first = save(title = "  READ  ")
        assertFalse(flows.shouldOfferRepeatedFlow(first))
        save(mode = FlowMode.SOFT)
        assertTrue(flows.shouldOfferRepeatedFlow(save(mode = FlowMode.POWER)))
        assertFalse(flows.shouldOfferRepeatedFlow(save(duration = 0)))
        assertFalse(flows.shouldOfferRepeatedFlow(Long.MAX_VALUE))
    }

    @Test fun habitAndPlanIncludeAllHistoryWithOriginalSnapshotsAndLegacyReceipts() = runBlocking {
        for (kind in listOf(HorizonKind.HABIT, HorizonKind.PLAN)) {
            val title = "Read $kind"
            val ids = listOf(save(title, receipt = false), save(title), save(" $title "))
            val before = ids.map { db.sessionDao().getSessionById(it)!! }
            val planId = flows.createActivityFromRepeatedFlow(ids.last(), kind)
            val plan = db.flowPlanDao().getFlowPlanById(planId)!!
            assertEquals(title, plan.title)
            assertEquals(kind, plan.kind)
            assertEquals(1L, plan.tagId)
            assertEquals(5, plan.targetMinutes)
            assertTrue(plan.launchWithSurge)
            assertNull(plan.completedAt)
            for (session in before) {
                assertEquals(session.copy(originPlanId = planId), db.sessionDao().getSessionById(session.id))
                val memory = db.horizonMemoryDao().getBySessionId(session.id)!!
                assertEquals(planId, memory.sourcePlanId)
                assertEquals(kind, memory.kind)
                assertEquals(session.title, memory.title)
                assertEquals("Work", memory.tagName)
                assertEquals(session.durationMs, memory.durationMs)
                assertEquals(session.mode, memory.mode)
                assertEquals(session.scyraPoints, memory.score)
                assertEquals(session.surgePoints, memory.surgePoints)
                assertEquals(session.surgePlannedMs, memory.surgePlannedMs)
                assertEquals(session.arcId, memory.arcId)
                assertEquals(session.arcMultiplierUsed, memory.arcMultiplier)
                assertEquals(session.endTime, memory.completedAt)
            }
            assertFalse(flows.shouldOfferRepeatedFlow(ids.last()))
            assertFalse(flows.shouldOfferRepeatedFlow(save(title)))
        }
    }

    @Test fun concurrentAnswersAndRetriesCreateOnlyOneActivity() = runBlocking {
        save(); save()
        val id = save()
        val results = listOf(HorizonKind.HABIT, HorizonKind.PLAN).map { kind ->
            async { flows.createActivityFromRepeatedFlow(id, kind) }
        }.awaitAll()
        assertEquals(results.first(), results.last())
        assertEquals(results.first(), flows.createActivityFromRepeatedFlow(id, HorizonKind.HABIT))
        assertEquals(1, db.flowPlanDao().observeAll().first().size)
        assertEquals(3, db.horizonMemoryDao().observeAll().first().size)
    }

    @Test fun existingActivitiesAndIdeaLinksArePreserved() = runBlocking {
        val first = save()
        val second = save()
        val third = save()
        val ideaId = db.pulseDao().insertPulse(PulseEntity(title = "Read", description = "", tagId = 1))
        db.ideaGroveDao().insertPulseFlowLink(PulseFlowLinkEntity(pulseId = ideaId, sessionId = first, linkedAt = 1))
        assertFalse(flows.shouldOfferRepeatedFlow(first))
        val oldPlan = db.flowPlanDao().insertFlowPlan(FlowPlanEntity(title = "Old", tagId = 1))
        db.sessionDao().attachToPlan(second, oldPlan)
        val newPlan = flows.createActivityFromRepeatedFlow(third, HorizonKind.HABIT)
        assertEquals(ideaId, flows.ideaForSession(first)?.id)
        assertNull(db.horizonMemoryDao().getBySessionId(first))
        assertEquals(oldPlan, db.sessionDao().getSessionById(second)?.originPlanId)
        assertNull(db.horizonMemoryDao().getBySessionId(second))
        assertEquals(newPlan, db.horizonMemoryDao().getBySessionId(third)?.sourcePlanId)
    }

    @Test fun failedBackfillRollsBackActivityAndEveryMemoryThenRetrySucceeds() = runBlocking {
        val ids = listOf(save(), save(), save())
        db.openHelper.writableDatabase.execSQL("""
            CREATE TRIGGER fail_memory BEFORE INSERT ON horizon_memories
            WHEN NEW.sessionId = ${ids[1]} BEGIN SELECT RAISE(ABORT, 'test failure'); END
        """.trimIndent())
        try {
            flows.createActivityFromRepeatedFlow(ids.last(), HorizonKind.PLAN)
            fail("Expected a failed backfill")
        } catch (_: android.database.sqlite.SQLiteException) { }
        assertTrue(db.flowPlanDao().observeAll().first().isEmpty())
        assertTrue(db.horizonMemoryDao().observeAll().first().isEmpty())
        ids.forEach { assertNull(db.sessionDao().getSessionById(it)!!.originPlanId) }
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_memory")
        flows.createActivityFromRepeatedFlow(ids.last(), HorizonKind.PLAN)
        assertEquals(3, db.horizonMemoryDao().observeAll().first().size)
    }

    @Test fun fewerThanThreeCannotCreateAnActivity() = runBlocking {
        val id = save()
        try {
            flows.createActivityFromRepeatedFlow(id, HorizonKind.HABIT)
            fail("Expected threshold validation")
        } catch (_: IllegalStateException) { }
        assertTrue(db.flowPlanDao().observeAll().first().isEmpty())
    }
}
