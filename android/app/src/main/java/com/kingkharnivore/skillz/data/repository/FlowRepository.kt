package com.kingkharnivore.skillz.data.repository

import com.kingkharnivore.skillz.data.model.dao.PulseDao
import com.kingkharnivore.skillz.data.model.dao.SessionDao
import com.kingkharnivore.skillz.data.model.dao.TagDao
import com.kingkharnivore.skillz.data.model.dao.ArcMetadataDao
import com.kingkharnivore.skillz.data.model.SkillzDatabase
import com.kingkharnivore.skillz.data.model.entity.health.toStoredBreakdown
import com.kingkharnivore.skillz.data.model.entity.health.FlowHealthSnapshotEntity
import com.kingkharnivore.skillz.utils.score.FlowScore
import androidx.room.withTransaction
import com.kingkharnivore.skillz.data.repository.shell.LifetimePointsBadgeRecorder
import com.kingkharnivore.skillz.data.model.entity.SessionEntity
import com.kingkharnivore.skillz.data.model.entity.FlowPlanEntity
import com.kingkharnivore.skillz.data.model.entity.HorizonKind
import com.kingkharnivore.skillz.data.model.dao.ChronicleDao
import com.kingkharnivore.skillz.data.model.entity.ChronicleOwnerType
import com.kingkharnivore.skillz.data.model.entity.SessionCreationEntity
import com.kingkharnivore.skillz.data.model.entity.PulseEntity
import com.kingkharnivore.skillz.data.model.entity.PulseFlowLinkEntity
import com.kingkharnivore.skillz.data.model.entity.PulseGroveStatusValues
import com.kingkharnivore.skillz.model.state.flow.QueuedFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

class FlowRepository @Inject constructor(
    private val sessionDao: SessionDao,
    private val tagDao: TagDao,
    private val pulseDao: PulseDao,
    private val arcMetadataDao: ArcMetadataDao,
    private val database: SkillzDatabase,
    private val chronicleDao: ChronicleDao,
    private val chronicleRepository: ChronicleRepository
) {
    fun observeCompletionReward(id: Long) = database.flowHealthDao().observeCompletionReward(id)

    suspend fun findCreatedSession(flowInstanceId: String): Long? =
        sessionDao.findCreatedSession(flowInstanceId)

    fun getAllSessions(): Flow<List<SessionEntity>> =
        withObjectivePoints(sessionDao.getAllSessions())

    fun getSessionsForTag(tagId: Long): Flow<List<SessionEntity>> =
        withObjectivePoints(sessionDao.getSessionsForTag(tagId))

    private fun withObjectivePoints(sessions: Flow<List<SessionEntity>>): Flow<List<SessionEntity>> =
        combine(sessions, database.objectiveCompletionDao().observeCompletions()) { rows, completions ->
            val points = completions.filter { it.pearlsClaimed && it.sourceSessionId != null }
                .groupBy { it.sourceSessionId }.mapValues { (_, rewards) -> rewards.sumOf { it.finalRewardPoints } }
            rows.map { it.copy(scyraPoints = it.scyraPoints + (points[it.id] ?: 0)) }
        }

    suspend fun addSessionAndPromoteChronicle(
        flowInstanceId: String,
        session: SessionEntity,
        originPulseId: Long? = null,
        score: FlowScore? = null,
        healthSnapshot: FlowHealthSnapshotEntity? = null
    ): Long =
        chronicleRepository.finalizeOwner(ChronicleOwnerType.ACTIVE_FLOW, flowInstanceId) {
          database.withTransaction {
            sessionDao.findCreatedSession(flowInstanceId)?.let { return@withTransaction it }
            // Resolve using final values, including restored drafts with stale launch IDs.
            // Keep this read and all resulting writes in the same transaction.
            val association = if (session.durationMs > 0) {
                resolveActivity(session.title, session.tagId, session.originPlanId, originPulseId)
            } else null
            val id = sessionDao.insertSession(session.copy(originPlanId = association?.plan?.id))
            score?.let { database.flowHealthDao().upsertRewardBreakdown(it.toStoredBreakdown(id)) }
            healthSnapshot?.let { database.flowHealthDao().upsertSnapshot(it.copy(sessionId = id)) }
            // Commit the Idea journey with the Flow and its creation receipt. Retrying is idempotent.
            association?.pulse?.let { pulse ->
                val grove = database.ideaGroveDao()
                val now = System.currentTimeMillis()
                val shouldRevive = pulse.groveStatus == PulseGroveStatusValues.INSIGHT ||
                    (pulse.groveStatus == PulseGroveStatusValues.COMPLETED && grove.getLinkedFlowCount(pulse.id) == 0)
                grove.insertPulseFlowLink(PulseFlowLinkEntity(pulseId = pulse.id, sessionId = id, linkedAt = now))
                if (shouldRevive) {
                    grove.updatePulseGroveStatus(pulse.id, PulseGroveStatusValues.ALIVE, now)
                }
            }
            LifetimePointsBadgeRecorder.reconcile(database)
            database.powerRewardDao().enqueue(com.kingkharnivore.skillz.data.model.entity.shell.SessionShellRewardEntity(sessionId = id, queuedAt = System.currentTimeMillis()))
            session.arcId?.let { com.kingkharnivore.skillz.utils.arc.ArcLandRewardJournal.record(database, it) }
            pulseDao.attachLivePulsesToSession(flowInstanceId, id, session.arcId)
            chronicleDao.promote(ChronicleOwnerType.ACTIVE_FLOW, flowInstanceId,
                ChronicleOwnerType.SESSION, id.toString(), System.currentTimeMillis())
            association?.plan?.let { plan ->
                val tagName = tagDao.getAllTagsSnapshot().firstOrNull { it.id == session.tagId }?.name.orEmpty()
                database.horizonMemoryDao().insert(com.kingkharnivore.skillz.data.model.entity.HorizonMemoryEntity(
                    flowInstanceId = flowInstanceId, sourcePlanId = plan.id, kind = plan.kind,
                    activityTitle = plan.title, sessionId = id, title = session.title, tagName = tagName,
                    mode = session.mode, durationMs = session.durationMs, score = session.scyraPoints,
                    surgePoints = session.surgePoints, surgePlannedMs = session.surgePlannedMs,
                    arcId = session.arcId, arcMultiplier = session.arcMultiplierUsed, completedAt = session.endTime
                ))
            }
            sessionDao.insertCreation(SessionCreationEntity(flowInstanceId, id, System.currentTimeMillis()))
            id
          }
        }

    private data class ActivityAssociation(val plan: FlowPlanEntity? = null, val pulse: PulseEntity? = null)

    /** Resolve against the current catalog when the queued item becomes the active draft. */
    internal suspend fun resolveQueuedActivity(item: QueuedFlow): QueuedFlow = database.withTransaction {
        val tag = tagDao.getTagByName(item.journey.trim())
        val isIdea = item.activityKind == HorizonKind.IDEA
        val match = tag?.let {
            resolveActivity(item.title, it.id, item.activityId.takeUnless { isIdea }, item.activityId.takeIf { isIdea })
        }
        item.copy(
            activityId = match?.plan?.id ?: match?.pulse?.id,
            activityKind = match?.plan?.kind ?: match?.pulse?.let { HorizonKind.IDEA }
        )
    }

    /** A selected ID only breaks ties when its current title AND journey still match. */
    private suspend fun resolveActivity(
        title: String, tagId: Long, selectedPlanId: Long?, selectedPulseId: Long?
    ): ActivityAssociation? {
        fun matches(candidate: String) = candidate.trim().equals(title.trim(), ignoreCase = true)
        val plans = database.flowPlanDao().getCompletionCandidates(tagId).filter { matches(it.title) }
        val grove = database.ideaGroveDao()
        val ideas = grove.getCompletionCandidates(tagId).filter { pulse ->
            matches(pulse.title) && when (pulse.groveStatus) {
                PulseGroveStatusValues.ALIVE -> true
                PulseGroveStatusValues.COMPLETED -> grove.getLinkedFlowCount(pulse.id) == 0
                // A selected Idea may have become an Insight while its Flow was running.
                PulseGroveStatusValues.INSIGHT -> pulse.id == selectedPulseId || grove.getLinkedFlowCount(pulse.id) > 0
                else -> false
            }
        }
        val candidates = plans.map { ActivityAssociation(plan = it) } + ideas.map { ActivityAssociation(pulse = it) }
        val selected = candidates.filter {
            (it.plan != null && it.plan.id == selectedPlanId) ||
                (it.pulse != null && it.pulse.id == selectedPulseId)
        }
        // Never guess between duplicate titles/tags or attach one Flow to multiple activities.
        return selected.singleOrNull() ?: candidates.singleOrNull()
    }

    suspend fun ideaForSession(sessionId: Long): PulseEntity? =
        database.ideaGroveDao().getIdeasForSession(sessionId).singleOrNull()

    /** Count real completions, including the Flow just saved. Existing activities need no offer. */
    suspend fun shouldOfferRepeatedFlow(sessionId: Long): Boolean = database.withTransaction {
        repeatedFlowSessions(sessionId) != null
    }

    private suspend fun repeatedFlowSessions(sessionId: Long): List<SessionEntity>? {
        val current = sessionDao.getSessionById(sessionId) ?: return null
        if (current.durationMs <= 0 || current.title.isBlank() || current.originPlanId != null ||
            database.horizonMemoryDao().getBySessionId(sessionId) != null ||
            database.ideaGroveDao().getIdeasForSession(sessionId).isNotEmpty()) return null
        // Do not create another activity when a matching active Habit or Plan already exists,
        // including ambiguous duplicate titles that the normal completion resolver cannot choose.
        if (database.flowPlanDao().getCompletionCandidates(current.tagId).any {
                it.title.trim().equals(current.title.trim(), ignoreCase = true)
            }) return null
        return sessionDao.completedSessionsForTag(current.tagId).filter {
            it.title.trim().equals(current.title.trim(), ignoreCase = true)
        }.takeIf { it.size >= 3 }
    }

    /** Creation and historical Memories commit together. A retried answer cannot create duplicates. */
    suspend fun createActivityFromRepeatedFlow(sessionId: Long, kind: String): Long = database.withTransaction {
        require(kind == HorizonKind.HABIT || kind == HorizonKind.PLAN)
        val memories = database.horizonMemoryDao()
        memories.getBySessionId(sessionId)?.let { return@withTransaction it.sourcePlanId }
        val sessions = checkNotNull(repeatedFlowSessions(sessionId)) { "This Flow is no longer eligible." }
        val current = sessions.single { it.id == sessionId }
        val targetMinutes = current.surgePlannedMs?.div(60_000L)?.toInt()?.takeIf { it > 0 }
        val planId = database.flowPlanDao().insertFlowPlan(FlowPlanEntity(
            title = current.title.trim(), tagId = current.tagId, kind = kind,
            mode = current.mode, isSoftMode = current.isSoftMode,
            targetMinutes = targetMinutes,
            launchWithSurge = !current.isSoftMode && targetMinutes != null
        ))
        val tagName = tagDao.getAllTagsSnapshot().firstOrNull { it.id == current.tagId }?.name.orEmpty()
        for (session in sessions) {
            // Preserve explicit links (including memories of removed activities) and Idea history.
            if (session.originPlanId != null || memories.getBySessionId(session.id) != null ||
                database.ideaGroveDao().getIdeasForSession(session.id).isNotEmpty()) continue
            val flowInstanceId = sessionDao.flowInstanceIdForSession(session.id)
                ?: "repeated-flow:session:${session.id}" // Older Flows predate creation receipts.
            memories.insert(com.kingkharnivore.skillz.data.model.entity.HorizonMemoryEntity(
                flowInstanceId = flowInstanceId, sourcePlanId = planId, kind = kind,
                activityTitle = current.title.trim(), sessionId = session.id, title = session.title,
                tagName = tagName, mode = session.mode, durationMs = session.durationMs,
                score = session.scyraPoints, surgePoints = session.surgePoints,
                surgePlannedMs = session.surgePlannedMs, arcId = session.arcId,
                arcMultiplier = session.arcMultiplierUsed, completedAt = session.endTime
            ))
            sessionDao.attachToPlan(session.id, planId)
        }
        planId
    }

    suspend fun planAwaitingCompletion(sessionId: Long): FlowPlanEntity? {
        val memory = database.horizonMemoryDao().getBySessionId(sessionId) ?: return null
        if (memory.kind != HorizonKind.PLAN) return null
        return database.flowPlanDao().getFlowPlanById(memory.sourcePlanId)?.takeIf {
            it.kind == HorizonKind.PLAN && it.completedAt == null
        }
    }

    /** Only an explicit Yes completes a Plan; both answers retain the Flow and its memory. */
    suspend fun resolvePlanCompletion(sessionId: Long, completed: Boolean) = database.withTransaction {
        if (!completed) return@withTransaction
        val plan = planAwaitingCompletion(sessionId) ?: return@withTransaction
        val memory = database.horizonMemoryDao().getBySessionId(sessionId) ?: return@withTransaction
        database.flowPlanDao().markCompleted(plan.id, memory.completedAt)
    }

    suspend fun updateSessionDetails(sessionId: Long, title: String, tagId: Long): Long? =
        database.withTransaction {
            val existing = checkNotNull(sessionDao.getSessionById(sessionId))
            sessionDao.updateDetails(sessionId, title, tagId)
            val tagName = tagDao.getAllTagsSnapshot().firstOrNull { it.id == tagId }?.name.orEmpty()
            database.horizonMemoryDao().updateDetails(sessionId, title, tagName)
            val oldTagId = existing.tagId
            if (oldTagId != tagId && sessionDao.getSessionCountForTag(oldTagId) == 0 &&
                pulseDao.getPulseCountForTag(oldTagId) == 0 && database.flowPlanDao().countForTag(oldTagId) == 0) {
                tagDao.deleteTagById(oldTagId)
                oldTagId
            } else null
        }

    suspend fun deleteSessionAndCleanupTag(sessionId: Long): Long? {
        val session = sessionDao.getSessionById(sessionId) ?: return null
        val tagId = session.tagId

        deleteSessionTransactionally(sessionId)

        val remainingSessions = sessionDao.getSessionCountForTag(tagId)
        val remainingPulses = pulseDao.getPulseCountForTag(tagId)

        return if (remainingSessions == 0 && remainingPulses == 0 && database.flowPlanDao().countForTag(tagId) == 0) {
            tagDao.deleteTagById(tagId)
            tagId
        } else {
            null
        }
    }

    suspend fun deleteSession(sessionId: Long) {
        deleteSessionTransactionally(sessionId)
    }

    /** Removing an activity memory must never delete the saved Flow or its historical evidence. */
    suspend fun removeMemoryFromActivity(flowInstanceId: String, sourcePlanId: Long) {
        database.horizonMemoryDao().removeFromActivity(flowInstanceId, sourcePlanId)
    }

    private suspend fun deleteSessionTransactionally(sessionId: Long) {
        val chronicleId = database.withTransaction { deleteSessionRecords(sessionId) }
        if (chronicleId != null) chronicleRepository.cleanupDeletedChronicle(chronicleId)
    }

    // Call inside a transaction; clean up media only after that transaction commits.
    private suspend fun deleteSessionRecords(sessionId: Long): String? {
        val chronicleId = chronicleDao.find(ChronicleOwnerType.SESSION, sessionId.toString())?.id
        val arcId = sessionDao.getSessionById(sessionId)?.arcId
        chronicleDao.delete(ChronicleOwnerType.SESSION, sessionId.toString())
        pulseDao.detachPulsesFromSession(sessionId)
        sessionDao.deleteSessionById(sessionId)
        if (arcId != null && sessionDao.getSessionCountForArc(arcId) == 0) {
            arcMetadataDao.delete(arcId)
        }
        return chronicleId
    }

    suspend fun updateArcFields(
        sessionId: Long,
        arcId: Long,
        arcIndex: Int,
        arcMultiplierUsed: Double,
        arcBonusPoints: Int,
        finalScyraPoints: Int
    ) = database.withTransaction {
        sessionDao.updateArcFields(
            sessionId = sessionId,
            arcId = arcId,
            arcIndex = arcIndex,
            arcMultiplierUsed = arcMultiplierUsed,
            arcBonusPoints = arcBonusPoints,
            finalScyraPoints = finalScyraPoints
        )
        LifetimePointsBadgeRecorder.reconcile(database)
        database.horizonMemoryDao().updateArc(sessionId, arcId, arcMultiplierUsed, finalScyraPoints)
        com.kingkharnivore.skillz.utils.arc.ArcLandRewardJournal.record(database, arcId)
    }

    suspend fun getSessionsForArc(arcId: Long): List<SessionEntity> =
        sessionDao.getSessionsForArc(arcId)

    suspend fun getLastSessionInArc(arcId: Long): SessionEntity? =
        sessionDao.getLastSessionInArc(arcId)

    suspend fun getMaxArcIndex(arcId: Long): Int =
        sessionDao.getMaxArcIndex(arcId) ?: 0

    suspend fun getSessionById(sessionId: Long): SessionEntity? =
        sessionDao.getSessionById(sessionId)
}
