package com.kingkharnivore.skillz.data.model

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kingkharnivore.skillz.data.model.entity.*
import com.kingkharnivore.skillz.data.repository.ChronicleRepository
import com.kingkharnivore.skillz.data.repository.FlowRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*

class FlowActivityResolutionTest {
    private lateinit var db: SkillzDatabase
    private lateinit var flows: FlowRepository
    private data class Activity(val plan: Long? = null, val idea: Long? = null)

    @Before fun open() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), SkillzDatabase::class.java).build()
        flows = FlowRepository(db.sessionDao(), db.tagDao(), db.pulseDao(), db.arcMetadataDao(), db,
            db.chronicleDao(), ChronicleRepository(db, db.chronicleDao()))
        db.tagDao().insertTag(TagEntity(id = 1, name = "Work"))
        db.tagDao().insertTag(TagEntity(id = 2, name = "Home"))
        Unit
    }
    @After fun close() { db.close() }

    private suspend fun activity(kind: String, title: String, tag: Long = 1): Activity =
        if (kind == HorizonKind.IDEA) Activity(idea = db.pulseDao().insertPulse(PulseEntity(title = title, description = "", tagId = tag)))
        else Activity(plan = db.flowPlanDao().insertFlowPlan(FlowPlanEntity(title = title, tagId = tag, kind = kind)))

    private suspend fun save(key: String, title: String, tag: Long, selected: Activity = Activity(), duration: Long = 60_000): Long =
        flows.addSessionAndPromoteChronicle(key, SessionEntity(title = title, description = "", tagId = tag,
            originPlanId = selected.plan, startTime = 1, endTime = 60_001, durationMs = duration), selected.idea)

    private suspend fun assertAssociation(id: Long, expected: Activity = Activity(), kind: String? = null) {
        assertEquals(expected.idea, flows.ideaForSession(id)?.id)
        assertEquals(expected.plan, db.sessionDao().getSessionById(id)!!.originPlanId)
        assertEquals(expected.plan, db.horizonMemoryDao().getBySessionId(id)?.sourcePlanId)
        assertEquals(expected.idea?.let { listOf(it) }.orEmpty(),
            db.ideaGroveDao().observePulseFlowLinks().first().filter { it.sessionId == id }.map { it.pulseId })
        assertEquals(if (kind == HorizonKind.PLAN) expected.plan else null, flows.planAwaitingCompletion(id)?.id)
    }

    @Test fun finalTitleAndTagReplaceStaleOriginsAcrossEveryActivityKind() = runBlocking {
        val kinds = listOf(HorizonKind.HABIT, HorizonKind.PLAN, HorizonKind.IDEA)
        for (sourceKind in kinds) for (targetKind in kinds) {
            val key = "$sourceKind-$targetKind"
            val source = activity(sourceKind, "Original $key")
            val target = activity(targetKind, "Final $key", 2)
            val saved = save(key, "Final $key", 2, source)
            assertAssociation(saved, target, targetKind)
            // The completion receipt, association and prompt remain stable on retry.
            assertEquals(saved, save(key, "Original $key", 1, source))
            assertAssociation(saved, target, targetKind)
            flows.resolvePlanCompletion(saved, false)
            source.plan?.let { assertNull(db.flowPlanDao().getFlowPlanById(it)!!.completedAt) }
        }
    }

    @Test fun changingEitherFieldDetachesEveryKindAndNoAnswerCannotAttachItBack() = runBlocking {
        for (kind in listOf(HorizonKind.HABIT, HorizonKind.PLAN, HorizonKind.IDEA)) {
            val source = activity(kind, "Original $kind")
            for ((index, fields) in listOf("Other $kind" to 1L, "Original $kind" to 2L).withIndex()) {
                val id = save("$kind-$index", fields.first, fields.second, source)
                assertAssociation(id)
                flows.resolvePlanCompletion(id, false)
                flows.resolvePlanCompletion(id, true)
                assertAssociation(id)
                source.plan?.let { assertNull(db.flowPlanDao().getFlowPlanById(it)!!.completedAt) }
            }
        }
    }

    @Test fun manuallyEnteredFinalValuesMatchAndWhitespaceOrCaseDoNotChangeIdentity() = runBlocking {
        for (kind in listOf(HorizonKind.HABIT, HorizonKind.PLAN, HorizonKind.IDEA)) {
            val target = activity(kind, "Focus $kind")
            val saved = save(kind, "  focus ${kind.lowercase()}  ", 1)
            assertAssociation(saved, target, kind)
            assertEquals("  focus ${kind.lowercase()}  ", db.sessionDao().getSessionById(saved)!!.title)
        }
    }

    @Test fun changingOnlyTagOrOnlyTitleCanSelectADifferentActivity() = runBlocking {
        val original = activity(HorizonKind.PLAN, "Read", 1)
        val habit = activity(HorizonKind.HABIT, "Read", 2)
        assertAssociation(save("tag-only", "Read", 2, original), habit, HorizonKind.HABIT)
        val idea = activity(HorizonKind.IDEA, "Write", 2)
        assertAssociation(save("title-only", "Write", 2, habit), idea, HorizonKind.IDEA)
    }

    @Test fun duplicatesRequireAMatchingSelectionAndJourneyTagsAreNotWildcards() = runBlocking {
        val plan = activity(HorizonKind.PLAN, "Same")
        activity(HorizonKind.HABIT, "Same")
        val idea = activity(HorizonKind.IDEA, "Same")
        assertAssociation(save("ambiguous", "Same", 1))
        assertAssociation(save("selected-plan", "Same", 1, plan), plan, HorizonKind.PLAN)
        assertAssociation(save("selected-idea", "Same", 1, idea), idea, HorizonKind.IDEA)
        val untagged = Activity(plan = db.flowPlanDao().insertFlowPlan(FlowPlanEntity(title = "Untagged", kind = HorizonKind.PLAN)))
        assertAssociation(save("untagged", "Untagged", 1, untagged))
        assertAssociation(save("wrong-tag", "Same", 2, plan))
        assertAssociation(save("zero", "Same", 1, plan, duration = 0))
    }

    @Test fun archivedCompletedAndDeletedActivitiesDoNotReceiveNewFlows() = runBlocking {
        val archived = activity(HorizonKind.HABIT, "Archived")
        db.flowPlanDao().setArchived(archived.plan!!, true)
        assertAssociation(save("archived", "Archived", 1, archived))
        val completed = activity(HorizonKind.PLAN, "Done")
        db.flowPlanDao().markCompleted(completed.plan!!, 10)
        assertAssociation(save("completed", "Done", 1, completed))
        val deleted = activity(HorizonKind.IDEA, "Deleted")
        db.pulseDao().deletePulseById(deleted.idea!!)
        assertAssociation(save("deleted", "Deleted", 1, deleted))
    }
}
