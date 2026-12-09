package com.kingkharnivore.skillz.data.model

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kingkharnivore.skillz.data.model.entity.FlowPlanEntity
import com.kingkharnivore.skillz.data.model.entity.HorizonKind
import com.kingkharnivore.skillz.data.model.entity.PulseEntity
import com.kingkharnivore.skillz.data.model.entity.TagEntity
import com.kingkharnivore.skillz.data.repository.ChronicleRepository
import com.kingkharnivore.skillz.data.repository.FlowRepository
import com.kingkharnivore.skillz.model.FlowMode
import com.kingkharnivore.skillz.model.state.flow.FlowUiState
import com.kingkharnivore.skillz.model.state.flow.QueuedFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class QueuedActivityPreloadTest {
    private lateinit var db: SkillzDatabase
    private lateinit var flows: FlowRepository

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), SkillzDatabase::class.java).build()
        flows = FlowRepository(db.sessionDao(), db.tagDao(), db.pulseDao(), db.arcMetadataDao(), db,
            db.chronicleDao(), ChronicleRepository(db, db.chronicleDao()))
        runBlocking { db.tagDao().insertTag(TagEntity(id = 1, name = "Music")) }
    }
    @After fun close() = db.close()

    @Test fun exactTitleAndJourneyPreloadAllThreeKindsAndKeepTheQueuedMode() = runBlocking {
        for (kind in listOf(HorizonKind.HABIT, HorizonKind.PLAN, HorizonKind.IDEA)) {
            val title = "Practice $kind"
            val id = if (kind == HorizonKind.IDEA) {
                db.pulseDao().insertPulse(PulseEntity(title = title, description = "", tagId = 1))
            } else db.flowPlanDao().insertFlowPlan(FlowPlanEntity(title = title, tagId = 1, kind = kind))
            val queued = QueuedFlow(title = title, journey = "Music", mode = FlowMode.POWER)
            val next = flows.resolveQueuedActivity(queued).applyTo(FlowUiState())
            assertEquals(id, if (kind == HorizonKind.IDEA) next.originPulseId else next.originPlanId)
            assertEquals(if (kind == HorizonKind.IDEA) null else kind, next.originPlanKind)
            assertEquals(title, next.title)
            assertEquals("Music", next.tagName)
            assertEquals(FlowMode.POWER, next.mode)
        }
    }

    @Test fun duplicateTitlesRequireTheSelectedActivityAndAnUnmatchedJourneyClearsTheLink() = runBlocking {
        val title = "Practice"
        val habit = db.flowPlanDao().insertFlowPlan(FlowPlanEntity(title = title, tagId = 1))
        val idea = db.pulseDao().insertPulse(PulseEntity(title = title, description = "", tagId = 1))
        val item = QueuedFlow(title = title, journey = "Music", mode = FlowMode.FLOW)
        assertNull(flows.resolveQueuedActivity(item).activityId)
        for ((kind, id) in listOf(HorizonKind.HABIT to habit, HorizonKind.IDEA to idea)) {
            val selected = item.copy(activityKind = kind, activityId = id)
            assertEquals(selected, flows.resolveQueuedActivity(selected))
            assertNull(flows.resolveQueuedActivity(selected.copy(journey = "Other")).activityId)
        }
    }
}
