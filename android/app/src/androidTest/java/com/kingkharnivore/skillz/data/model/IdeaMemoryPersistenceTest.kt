package com.kingkharnivore.skillz.data.model

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kingkharnivore.skillz.data.model.entity.*
import com.kingkharnivore.skillz.data.repository.*
import com.kingkharnivore.skillz.data.repository.shell.IdeaGroveRepository
import com.kingkharnivore.skillz.model.state.flow.*
import com.kingkharnivore.skillz.model.state.paths.memoryTimeline
import com.kingkharnivore.skillz.model.state.ideagrove.IdeaGroveItemType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.*
import androidx.lifecycle.ViewModelStore
import com.kingkharnivore.skillz.viewmodel.IdeaGroveViewModel
import org.junit.Assert.*
import org.junit.Test

class IdeaMemoryPersistenceTest {
    private fun grove(db: SkillzDatabase): IdeaGroveRepository {
        val chronicle = ChronicleRepository(db, db.chronicleDao())
        val pulses = PulseRepository(db.pulseDao(), db.sessionDao(), db.tagDao(), db, db.chronicleDao(), chronicle)
        return IdeaGroveRepository(db, db.ideaGroveDao(), db.pulseDao(), pulses, db.sessionDao(), db.tagDao(), db.chronicleDao())
    }
    private fun flows(db: SkillzDatabase) = FlowRepository(db.sessionDao(), db.tagDao(), db.pulseDao(),
        db.arcMetadataDao(), db, db.chronicleDao(), ChronicleRepository(db, db.chronicleDao()))
    private fun session(tag: Long, title: String = "Design") = SessionEntity(title = title, description = "", tagId = tag,
        startTime = 1, endTime = 60_001, durationMs = 60_000)

    @Test fun directSaveAutocompleteAndCompletedJourneySurviveReopenWithoutDuplicateFlows() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val name = "idea-memory-${java.util.UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, SkillzDatabase::class.java, name).build()
        var db = open()
        try {
            val repository = grove(db)
            val ideaId = repository.createIdea("  Design lamp  ", "  Workshop  ", "idea-editor")
            val raw = repository.observeIdeaGroveItems().first().single()
            assertEquals("Design lamp", raw.title)
            assertEquals("Workshop", raw.journeyName)
            assertEquals(IdeaGroveItemType.RAW_PULSE, raw.type)
            assertTrue(db.flowPlanDao().observeAll().first().isEmpty())
            assertTrue(memoryTimeline(emptyList(), listOf(raw)).isEmpty())
            val typed = FlowUiState(title = "lamp")
            val selected = typed.withActivityTitle(activityTitleSuggestions(emptyList(), emptyList(), typed, listOf(raw)).single())
            db.ongoingSessionDao().upsert(OngoingSessionEntity(flowInstanceId = "lamp-flow", title = selected.title,
                description = "", tagName = selected.tagName, originPulseId = selected.originPulseId,
                originPulseTitleSnapshot = selected.originPulseTitle, originPulseJourneyNameSnapshot = selected.originPulseJourneyName,
                isInFlowMode = false, isRunning = false, baseStartTimeMs = null, accumulatedBeforeStartMs = 0))
            db.close()
            db = open()
            assertEquals(ideaId, grove(db).createIdea("Design lamp", "Another tag", "idea-editor"))
            assertEquals(1, db.pulseDao().getAllPulses().first().size)
            assertEquals(1, db.tagDao().getAllTagsSnapshot().size)
            val draft = db.ongoingSessionDao().getOngoingSession().first()!!
            assertEquals(ideaId, draft.originPulseId)
            val tag = db.tagDao().getTagByName("Workshop")!!.id
            ChronicleRepository(db, db.chronicleDao()).addText("ACTIVE_FLOW", "lamp-flow", "Prototype notes")
            val first = flows(db).addSessionAndPromoteChronicle("lamp-flow", session(tag, "Design lamp"), draft.originPulseId)
            assertEquals(first, flows(db).addSessionAndPromoteChronicle("lamp-flow", session(tag, "Design lamp"), draft.originPulseId))
            flows(db).addSessionAndPromoteChronicle("lamp-flow-2", session(tag, "Design lamp").copy( startTime = 70_000, endTime = 130_000), ideaId)
            grove(db).markPulseCompleted(ideaId)
            db.close()
            db = open()
            val idea = grove(db).observeIdeaGroveItems().first().single()
            assertEquals(IdeaGroveItemType.COMPLETED_IDEA, idea.type)
            assertEquals(listOf("Design lamp", "Design lamp"), idea.flows.map { it.title })
            assertEquals("Prototype notes", idea.flows.last().description)
            assertEquals(120_000L, idea.totalFlowDurationMs)
            assertEquals(1, memoryTimeline(emptyList(), listOf(idea)).size)
            assertEquals(2, db.ideaGroveDao().getLinksForPulse(ideaId).size)
            assertTrue(db.horizonMemoryDao().observeAll().first().isEmpty())
            assertTrue(activityTitleSuggestions(emptyList(), emptyList(), typed, listOf(idea)).isEmpty())
            grove(db).revivePulse(ideaId)
            assertEquals(1, activityTitleSuggestions(emptyList(), emptyList(), typed, grove(db).observeIdeaGroveItems().first()).size)
        } finally { db.close(); context.deleteDatabase(name) }
    }

    @Test fun linkFailureRollsBackFlowAndRetryCommitsExactlyOnce() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), SkillzDatabase::class.java).build()
        try {
            val id = grove(db).createIdea("Design", "Workshop")
            val tag = db.tagDao().getTagByName("Workshop")!!.id
            db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_idea_link BEFORE INSERT ON pulse_flow_links BEGIN SELECT RAISE(ABORT, 'link failed'); END")
            try {
                flows(db).addSessionAndPromoteChronicle("retry", session(tag), id)
                fail("A failed link must fail the transaction")
            } catch (_: android.database.sqlite.SQLiteException) { }
            assertTrue(db.sessionDao().getAllSessions().first().isEmpty())
            assertNull(db.sessionDao().findCreatedSession("retry"))
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_idea_link")
            val saved = flows(db).addSessionAndPromoteChronicle("retry", session(tag), id)
            assertEquals(saved, flows(db).addSessionAndPromoteChronicle("retry", session(tag), id))
            assertEquals(1, db.ideaGroveDao().getLinkedFlowCount(id))
        } finally { db.close() }
    }

    @Test fun zeroTimeDoesNotGrowIdeaAndDeletedIdeaDoesNotPreventFlowSave() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), SkillzDatabase::class.java).build()
        try {
            val id = grove(db).createIdea("Design", "Workshop")
            val tag = db.tagDao().getTagByName("Workshop")!!.id
            flows(db).addSessionAndPromoteChronicle("zero", session(tag).copy(durationMs = 0), id)
            assertEquals(0, db.ideaGroveDao().getLinkedFlowCount(id))
            assertTrue(memoryTimeline(emptyList(), grove(db).observeIdeaGroveItems().first()).isEmpty())
            db.pulseDao().deletePulseById(id)
            val saved = flows(db).addSessionAndPromoteChronicle("deleted-idea", session(tag), id)
            assertNotNull(db.sessionDao().getSessionById(saved))
            assertTrue(db.ideaGroveDao().observePulseFlowLinks().first().isEmpty())
        } finally { db.close() }
    }
    @Test fun groveViewModelNeverDeletesAnIdleIdeaDraftOrItsChronicle() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), SkillzDatabase::class.java).build()
        val store = ViewModelStore()
        try {
            val repository = grove(db)
            val id = repository.createIdea("Design", "Workshop")
            val chronicle = ChronicleRepository(db, db.chronicleDao())
            val draft = OngoingSessionEntity(flowInstanceId = "idle-idea", title = "Sketch", description = "",
                tagName = "Workshop", originPulseId = id, originPulseTitleSnapshot = "Design",
                isInFlowMode = false, isRunning = false, baseStartTimeMs = null, accumulatedBeforeStartMs = 0)
            db.ongoingSessionDao().upsert(draft)
            chronicle.addText("ACTIVE_FLOW", draft.flowInstanceId, "Notes before starting the timer")
            val vm = withContext(Dispatchers.Main) {
                IdeaGroveViewModel(repository, AliveFlowRepository(db.ongoingSessionDao()), chronicle)
                    .also { store.put("grove", it) }
            }
            withTimeout(5_000) { vm.uiState.first { !it.isLoading } }
            // Exercise the retained Grove VM while a Flow draft is edited elsewhere.
            val edited = draft.copy(title = "Refined sketch")
            db.ongoingSessionDao().upsert(edited)
            repository.createIdea("Another idea", "Workshop")
            withTimeout(5_000) { vm.uiState.first { it.aliveItems.size == 2 } }
            assertEquals(edited, db.ongoingSessionDao().getOngoingSession().first())
            assertNotNull(db.chronicleDao().find("ACTIVE_FLOW", draft.flowInstanceId))
        } finally {
            withContext(Dispatchers.Main) { store.clear() }
            db.close()
        }
    }

    @Test fun concurrentInsightAndFlowSaveCannotHideWorkAndLegacyDescriptionsRemainVisible() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), SkillzDatabase::class.java).build()
        try {
            val repository = grove(db)
            repeat(5) { index ->
                val id = repository.createIdea("Idea $index", "Workshop")
                val tag = db.tagDao().getTagByName("Workshop")!!.id
                coroutineScope {
                    val status = async(Dispatchers.Default) { repository.markPulseAsInsight(id) }
                    val save = async(Dispatchers.Default) {
                        flows(db).addSessionAndPromoteChronicle("racing-$index", session(tag, "Idea $index"), id)
                    }
                    status.await()
                    save.await()
                }
                assertEquals(PulseGroveStatusValues.ALIVE, db.pulseDao().getPulseById(id)!!.groveStatus)
            }
            val legacy = db.pulseDao().getAllPulses().first().first()
            db.pulseDao().updatePulse(legacy.copy(description = "Original legacy notes", groveStatus = PulseGroveStatusValues.INSIGHT))
            val flowId = db.ideaGroveDao().getLinksForPulse(legacy.id).single().sessionId
            db.openHelper.writableDatabase.execSQL("UPDATE sessions SET description='Legacy Flow notes' WHERE id=?", arrayOf(flowId))
            val item = repository.observeIdeaGroveItems().first().first { it.pulseId == legacy.id }
            assertEquals(IdeaGroveItemType.IDEA, item.type)
            assertEquals(PulseGroveStatusValues.ALIVE, item.groveStatus)
            assertEquals("Original legacy notes", item.description)
            assertEquals("Legacy Flow notes", item.flows.single().description)
            assertEquals(1, memoryTimeline(emptyList(), listOf(item)).size)
        } finally { db.close() }
    }

    @Test fun failedCreationReceiptRollsBackIdeaAndTagAndAllowsSafeRetry() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), SkillzDatabase::class.java).build()
        try {
            db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_idea_creation BEFORE INSERT ON pulse_creations BEGIN SELECT RAISE(ABORT, 'receipt failed'); END")
            try {
                grove(db).createIdea("Design", "Workshop", "retry-editor")
                fail("Creation must be atomic")
            } catch (_: android.database.sqlite.SQLiteException) { }
            assertTrue(db.pulseDao().getAllPulses().first().isEmpty())
            assertTrue(db.tagDao().getAllTagsSnapshot().isEmpty())
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_idea_creation")
            val id = grove(db).createIdea("Design", "Workshop", "retry-editor")
            assertEquals(id, grove(db).createIdea("Design", "Workshop", "retry-editor"))
            assertNotEquals(id, grove(db).createIdea("Design", "Workshop", "new-editor"))
            assertEquals(2, db.pulseDao().getAllPulses().first().size)
        } finally { db.close() }
    }

    @Test fun workingOnIdeaAfterItsLastFlowWasDeletedKeepsItAliveWithoutOpeningGrove() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), SkillzDatabase::class.java).build()
        try {
            val repository = grove(db)
            val id = repository.createIdea("Design", "Workshop")
            val tag = db.tagDao().getTagByName("Workshop")!!.id
            val oldFlow = flows(db).addSessionAndPromoteChronicle("old", session(tag), id)
            repository.markPulseCompleted(id)
            db.sessionDao().deleteSessionById(oldFlow)
            val raw = repository.observeIdeaGroveItems().first().single()
            assertEquals(IdeaGroveItemType.RAW_PULSE, raw.type)
            val typed = FlowUiState(title = "Design")
            val selected = typed.withActivityTitle(activityTitleSuggestions(emptyList(), emptyList(), typed, listOf(raw)).single())
            flows(db).addSessionAndPromoteChronicle("new", session(tag), selected.originPulseId)
            val worked = repository.observeIdeaGroveItems().first().single()
            assertEquals(IdeaGroveItemType.IDEA, worked.type)
            assertEquals(PulseGroveStatusValues.ALIVE, db.pulseDao().getPulseById(id)!!.groveStatus)
            assertEquals(1, memoryTimeline(emptyList(), listOf(worked)).size)
        } finally { db.close() }
    }

}
