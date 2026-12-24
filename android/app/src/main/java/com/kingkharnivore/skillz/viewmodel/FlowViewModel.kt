package com.kingkharnivore.skillz.viewmodel

import com.kingkharnivore.skillz.model.FlowMode

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kingkharnivore.skillz.data.model.entity.OngoingSessionEntity
import com.kingkharnivore.skillz.data.model.entity.SessionEntity
import com.kingkharnivore.skillz.data.model.entity.TagEntity
import com.kingkharnivore.skillz.data.repository.ActiveArcRunRepository
import com.kingkharnivore.skillz.data.repository.AliveFlowRepository
import com.kingkharnivore.skillz.data.repository.ArcPlanRepository
import com.kingkharnivore.skillz.data.repository.FlowRepository
import com.kingkharnivore.skillz.data.repository.FlowPlanRepository
import java.time.Instant
import com.kingkharnivore.skillz.utils.health.MovementBonusEligibilityPolicy
import com.kingkharnivore.skillz.utils.health.MovementBonusEligibilityInput
import com.kingkharnivore.skillz.utils.health.MovementBonusCalculator
import com.kingkharnivore.skillz.utils.health.FlowActiveIntervalNormalizer
import com.kingkharnivore.skillz.utils.health.FlowActiveIntervalCodec
import com.kingkharnivore.skillz.utils.health.FlowActiveInterval
import com.kingkharnivore.skillz.utils.score.FlowScore
import com.kingkharnivore.skillz.data.model.entity.health.FlowHealthSyncStatus
import com.kingkharnivore.skillz.data.model.entity.health.FlowHealthSnapshotEntity
import com.kingkharnivore.skillz.data.health.MovementReadResult
import com.kingkharnivore.skillz.data.health.HealthConnectMovementDataSource
import com.kingkharnivore.skillz.data.repository.health.FlowHealthRepository
import com.kingkharnivore.skillz.data.repository.health.HealthSettingsRepository
import com.kingkharnivore.skillz.data.repository.health.HealthPermissionRepository
import com.kingkharnivore.skillz.data.repository.shell.IdeaGroveRepository
import com.kingkharnivore.skillz.data.repository.JourneyRepository
import com.kingkharnivore.skillz.data.repository.PulseRepository
import com.kingkharnivore.skillz.data.repository.ChronicleRepository
import com.kingkharnivore.skillz.data.model.entity.ChronicleOwnerType
import com.kingkharnivore.skillz.ui.screen.chronicle.ChronicleStateHolder
import com.kingkharnivore.skillz.utils.shell.ShellRewardEventRecorder
import com.kingkharnivore.skillz.utils.shell.ShellRewardOrchestrator
import com.kingkharnivore.skillz.model.state.flow.ArcSummaryUiModel
import com.kingkharnivore.skillz.model.state.flow.FlowRewardUiModel
import com.kingkharnivore.skillz.model.state.flow.FlowQueue
import com.kingkharnivore.skillz.model.state.flow.toQueuedFlow
import com.kingkharnivore.skillz.model.state.flow.QueuedFlow
import com.kingkharnivore.skillz.model.state.flow.FlowUiState
import com.kingkharnivore.skillz.model.state.flow.ActivityTitleSuggestion
import com.kingkharnivore.skillz.model.state.flow.shouldApplyLaunchToDraft
import com.kingkharnivore.skillz.model.state.flow.activityTitleSuggestions
import com.kingkharnivore.skillz.model.state.flow.withActivityTitle
import com.kingkharnivore.skillz.model.state.flow.withEditedTitle
import com.kingkharnivore.skillz.model.state.flow.withEditedTagName
import com.kingkharnivore.skillz.model.state.flow.withResetStopwatch
import com.kingkharnivore.skillz.model.state.flow.StopwatchState
import com.kingkharnivore.skillz.ui.model.ArcRuntimeState
import com.kingkharnivore.skillz.ui.navigation.SkillzDestinations
import com.kingkharnivore.skillz.ui.service.AliveFlowServiceController
import com.kingkharnivore.skillz.ui.service.SurgeHapticsManager
import com.kingkharnivore.skillz.utils.arc.ArcPauseTiming
import com.kingkharnivore.skillz.utils.arc.ArcPrefs
import com.kingkharnivore.skillz.utils.arc.ArcContinuationLifecycle
import com.kingkharnivore.skillz.utils.arc.ArcContinuationResolver
import com.kingkharnivore.skillz.utils.arc.ArcFlowStartCoordinator
import com.kingkharnivore.skillz.utils.arc.ArcRules
import com.kingkharnivore.skillz.utils.score.ScoreCalculator
import com.kingkharnivore.skillz.utils.user.UserPrefs
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import com.kingkharnivore.skillz.data.model.entity.FlowPlanEntity
import com.kingkharnivore.skillz.data.model.entity.HorizonKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

private fun FlowHealthSyncStatus?.awaitsMovement() =
    this == FlowHealthSyncStatus.PENDING || this == FlowHealthSyncStatus.ERROR_RETRYABLE

enum class FlowEndAction {
    SAVE_FLOW,
    CONTINUE_ARC,
    COMPLETE_ARC
}

// Only process restoration can skip a reward that is no longer available.
internal enum class FlowExit { None, AfterReward, Restored }

sealed interface FlowCompletionState {
    data object Idle : FlowCompletionState
    data object Preparing : FlowCompletionState
    data object PreCommitFailure : FlowCompletionState
    data class CoreCommitted(val sessionId: Long) : FlowCompletionState
    data class Completed(val sessionId: Long) : FlowCompletionState
}

internal enum class PlannedArcAdvanceResult { Advanced, Completed, NotPlannedArc }

internal fun plannedArcAdvanceResult(currentStepIndex: Int, totalSteps: Int): PlannedArcAdvanceResult =
    if (currentStepIndex + 1 >= totalSteps) {
        PlannedArcAdvanceResult.Completed
    } else {
        PlannedArcAdvanceResult.Advanced
    }

internal fun isPlannedRunAlreadyAdvanced(
    activeStepIndex: Int,
    displayedStepIndex: Int?,
    plannedHandoff: ArcPrefs.PlannedFlowHandoff?
): Boolean = plannedHandoff == ArcPrefs.PlannedFlowHandoff.NEXT_PLANNED_STEP ||
        plannedHandoff?.isDetour == true ||
        (displayedStepIndex != null && activeStepIndex > displayedStepIndex)

internal fun shouldRestoreNextPlannedStep(
    activeStepIndex: Int?,
    launchStepIndex: Int?,
    plannedHandoff: ArcPrefs.PlannedFlowHandoff?,
    reminderAccepted: Boolean
): Boolean = activeStepIndex != null && !reminderAccepted &&
        plannedHandoff?.isDetour != true &&
        (plannedHandoff == ArcPrefs.PlannedFlowHandoff.NEXT_PLANNED_STEP ||
            (launchStepIndex != null && activeStepIndex > launchStepIndex))

internal fun resolveFlowEndMode(
    requested: FlowEndAction,
    isSoftMode: Boolean,
    isInArc: Boolean
): FlowEndAction {
    return if (isSoftMode && !isInArc) FlowEndAction.SAVE_FLOW else requested
}

internal fun usesBaseArcReward(isSoftMode: Boolean, completedArcSessionCount: Int): Boolean =
    isSoftMode || completedArcSessionCount == 0

/** Launch source and the requested handoff do not change a completed session's award. */
internal fun FlowUiState.completedScore(arc: ArcRuntimeState?, movementPoints: Long): FlowScore {
    val duration = stopwatch.elapsedMs.coerceAtLeast(0L)
    val multiplier = arc?.takeUnless { usesBaseArcReward(isSoftMode, it.sessionCountInArc) }
        ?.let { ScoreCalculator.resolvedArcMultiplier(it.multiplier, duration) } ?: 1.0
    return ScoreCalculator.complete(duration, mode, surgePlannedMs.takeIf { isSurgeOn }, movementPoints, multiplier)
}

data class PendingArcIdeaContinuation(
    val pulseId: Long,
    val pulseTitle: String?,
    val pulseJourneyName: String?
)

@HiltViewModel
class FlowViewModel @Inject constructor(
    private val tagRepository: JourneyRepository,
    private val sessionRepository: FlowRepository,
    private val flowPlanRepository: FlowPlanRepository,
    private val pulseRepository: PulseRepository,
    private val ideaGroveRepository: IdeaGroveRepository,
    private val focusSessionRepository: AliveFlowRepository,
    private val activeArcRunRepository: ActiveArcRunRepository,
    private val arcPlanRepository: ArcPlanRepository,
    private val aliveFlowServiceController: AliveFlowServiceController,
    private val arcPrefs: ArcPrefs,
    private val landArcFinalizer: com.kingkharnivore.skillz.utils.arc.ArcLandRewardFinalizer,
    private val userPrefs: UserPrefs,
    private val surgeHapticsManager: SurgeHapticsManager,
    private val shellRewardOrchestrator: ShellRewardOrchestrator,
    private val shellRewardEventRecorder: ShellRewardEventRecorder,
    private val healthSettingsRepository: HealthSettingsRepository,
    private val healthPermissionRepository: HealthPermissionRepository,
    private val healthMovementDataSource: HealthConnectMovementDataSource,
    private val movementBonusCalculator: MovementBonusCalculator,
    private val movementBonusEligibilityPolicy: MovementBonusEligibilityPolicy,
    private val chronicleRepository: ChronicleRepository,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val flowStartMutex = Mutex()
    private val arcContinuationLifecycle = ArcContinuationLifecycle(arcPrefs) { arcId ->
        sessionRepository.getSessionsForArc(arcId).minOfOrNull { it.startTime }
    }
    private val arcFlowStartCoordinator = ArcFlowStartCoordinator(arcContinuationLifecycle, serializeStart = { landArcFinalizer.startFlow(it) })

    private val plannedArcTitleOverride: String? =
        savedStateHandle
            .get<String>(SkillzDestinations.ADD_SKILL_ARG_PLANNED_ARC_TITLE)
            ?.takeIf { it.isNotBlank() }

    private val plannedArcStepIndexOverride: Int? =
        savedStateHandle
            .get<Int>(SkillzDestinations.ADD_SKILL_ARG_PLANNED_ARC_STEP_INDEX)
            ?.takeIf { it >= 0 }

    private val plannedArcTotalStepsOverride: Int? =
        savedStateHandle
            .get<Int>(SkillzDestinations.ADD_SKILL_ARG_PLANNED_ARC_TOTAL_STEPS)
            ?.takeIf { it > 0 }

    private val prefillSurgeMinutesOverride: Int? =
        savedStateHandle
            .get<Int>(SkillzDestinations.ADD_SKILL_ARG_PREFILL_SURGE_MINUTES)
            ?.takeIf { it > 0 }

    private val atlasJourneyOverride: String? =
        savedStateHandle
            .get<String>(SkillzDestinations.ADD_SKILL_ARG_PREFILL_JOURNEY)
            ?.takeIf { it.isNotBlank() }

    private val initialized = CompletableDeferred<Unit>()
    private val _queueReady = MutableStateFlow(false)
    internal val queueReady = _queueReady.asStateFlow()
    private val reminderRequest = ReminderFlowRequest(savedStateHandle)
    val pendingReminderId = reminderRequest.activityId
    val reminderAccepted = reminderRequest.accepted
    private val _reminderPrompt = MutableStateFlow<ReminderFlowPrompt?>(null)
    val reminderPrompt = _reminderPrompt.asStateFlow()
    private val _reminderUnavailable = MutableStateFlow(false)
    val reminderUnavailable = _reminderUnavailable.asStateFlow()
    private val reminderMutex = Mutex()
    private val _reminderLaunchFailed = MutableStateFlow(false)
    val reminderLaunchFailed = _reminderLaunchFailed.asStateFlow()

    suspend fun retryReminderLaunch() {
        _reminderLaunchFailed.value = false
        if (reminderRequest.accepted.value && _awaitingNextFlowAfterContinue.value) beginNextFlowAfterContinue()
        else openReminder()
    }

    private fun hasActiveReminderFlow(): Boolean = _uiState.value.let {
        it.stopwatch.isRunning || it.stopwatch.elapsedMs > 0 || it.isInFlowMode
    }

    private suspend fun availableReminderActivity(id: Long): FlowPlanEntity? =
        flowPlanRepository.getFlowPlanById(id)?.takeIf {
            !it.archived && it.completedAt == null && it.kind in listOf(HorizonKind.HABIT, HorizonKind.PLAN)
        }

    fun openReminder(id: Long? = null) {
        // Save delivery before the Activity acknowledges it. Processing belongs to the
        // ViewModel so a new Intent or screen recreation cannot cancel persistence midway.
        if (id != null) {
            if (reminderRequest.accepted.value) return
            if (reminderRequest.request(id)) _reminderPrompt.value = null
        }
        viewModelScope.launch { processReminder() }
    }

    private suspend fun processReminder() {
        try {
            initialized.await()
            reminderMutex.withLock {
                val targetId = reminderRequest.activityId.value ?: return
                if (reminderRequest.accepted.value) {
                    val source = reminderRequest.sourceFlowId
                    if (_uiState.value.originPlanId == targetId && currentFlowInstanceId != source) {
                        reminderRequest.clear()
                        return
                    }
                    val completed = source?.let { sessionRepository.findCreatedSession(it) }
                    if (completed != null && _lastReward.value == null && !_isSaving.value) {
                        // Recovery after process recreation: never save the source Flow twice.
                        queueCompletionQuestions(completed, continueArc = true)
                        _completionState.value = FlowCompletionState.Completed(completed)
                        _awaitingNextFlowAfterContinue.value = true
                        _flowExit.value = FlowExit.None
                    } else if (completed == null && !_isSaving.value) {
                        showReminderPrompt(targetId)
                    }
                    return
                }
                if (_uiState.value.originPlanId == targetId) {
                    reminderRequest.clear()
                    return
                }
                val plan = availableReminderActivity(targetId)
                if (reminderRequest.activityId.value != targetId) return
                if (plan == null) {
                    reminderRequest.clear()
                    _reminderUnavailable.value = true
                    return
                }
                val chronicle = chronicleRepository.observe(ChronicleOwnerType.ACTIVE_FLOW, currentFlowInstanceId).first()
                if (reminderRequest.activityId.value != targetId) return
                val state = _uiState.value
                val hasChronicle = chronicle.moments.isNotEmpty() || !chronicle.chronicle?.draftText.isNullOrBlank()
                if (_lastReward.value != null || _awaitingNextFlowAfterContinue.value || hasChronicle || hasActiveReminderFlow() || state.title.isNotBlank() || state.tagName.isNotBlank() ||
                    state.description.isNotBlank() || state.originPulseId != null || state.plannedArcStepIndex != null) {
                    showReminderPrompt(targetId)
                } else {
                    prepareReminderFlow(plan)
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            _error.value = e.message ?: "Unable to open reminder. Please try again."
            _reminderLaunchFailed.value = true
        }
    }

    private suspend fun showReminderPrompt(id: Long) {
        val plan = availableReminderActivity(id)
        if (reminderRequest.activityId.value != id) return
        if (plan == null) {
            cancelReminder()
            _reminderUnavailable.value = true
        } else {
            _reminderPrompt.value = ReminderFlowPrompt(id, currentFlowInstanceId,
                plan.title, plan.kind, _uiState.value.title, hasActiveReminderFlow())
        }
    }

    fun dismissReminderUnavailable() { _reminderUnavailable.value = false }

    fun cancelReminder(prompt: ReminderFlowPrompt? = null) {
        if (prompt != null && _reminderPrompt.value !== prompt) return
        if (_isSaving.value) return
        reminderRequest.clear()
        _reminderPrompt.value = null
    }

    /** Returns true only when the screen should run its normal Chronicle-aware Continue Arc action. */
    suspend fun confirmReminder(prompt: ReminderFlowPrompt): Boolean = try { reminderMutex.withLock {
        if (_reminderPrompt.value !== prompt) return false
        val id = reminderRequest.activityId.value ?: return false
        if (id != prompt.activityId) return false
        val plan = availableReminderActivity(id)
        if (_isSaving.value || reminderRequest.activityId.value != id || _reminderPrompt.value !== prompt) return false
        if (plan == null) {
            cancelReminder()
            _reminderUnavailable.value = true
            return false
        }
        if (currentFlowInstanceId != prompt.sourceFlowId || hasActiveReminderFlow() != prompt.hasActiveFlow ||
            _uiState.value.title != prompt.currentTitle || plan.title != prompt.title || plan.kind != prompt.kind) {
            showReminderPrompt(id)
            return false
        }
        _reminderPrompt.value = null
        if (hasActiveReminderFlow()) {
            reminderRequest.accept(currentFlowInstanceId)
            true
        } else {
            prepareReminderFlow(plan)
            false
        }
    } } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        _error.value = e.message ?: "Unable to prepare reminder. Please try again."
        _reminderLaunchFailed.value = true
        false
    }

    private suspend fun prepareReminderFlow(plan: FlowPlanEntity) {
        val tagName = tagRepository.getAllTags().first().firstOrNull { it.id == plan.tagId }?.name.orEmpty()
        val previousState = _uiState.value
        val previousCompletion = _completionState.value
        val previousInstance = currentFlowInstanceId
        val previousCreatedAt = ongoingCreatedAtMs
        val previousHandoff = arcPrefs.loadPlannedFlowHandoff()
        // A newer notification can replace an unaccepted request while these reads suspend.
        if (reminderRequest.activityId.value != plan.id) return
        if (!reminderRequest.accepted.value) reminderRequest.accept(currentFlowInstanceId)
        // The planned run already points at the next uncompleted step. The reminder is a detour.
        if (activeArcRunRepository.getActiveArcRunOnce() != null) {
            arcPrefs.savePlannedFlowHandoff(ArcPrefs.PlannedFlowHandoff.REMINDER_DETOUR)
        } else {
            arcPrefs.clearPlannedFlowHandoff()
        }
        currentFlowInstanceId = UUID.randomUUID().toString()
        ongoingCreatedAtMs = System.currentTimeMillis()
        baseStartTimeMs = null
        accumulatedBeforeStartMs = 0L
        activeIntervals.clear()
        activeIntervalStartMs = null
        stopTicker()
        aliveFlowServiceController.stop()
        _completionState.value = FlowCompletionState.Idle
        _uiState.value = FlowUiState(
            title = plan.title, tagName = tagName, mode = plan.mode,
            originPlanId = plan.id, originPlanKind = plan.kind,
            isSurgeOn = plan.mode != FlowMode.SOFT && plan.launchWithSurge,
            surgePlannedMs = plan.targetMinutes?.takeIf { plan.mode != FlowMode.SOFT && plan.launchWithSurge }?.times(60_000L),
            showScoreUi = _uiState.value.showScoreUi, calmMode = _uiState.value.calmMode
        )
        try {
            syncArcUi()
            if (plan.mode == FlowMode.SOFT) enterSoftModePreservingArc()
            else saveOngoingNow()
        } catch (e: Exception) {
            _uiState.value = previousState
            _completionState.value = previousCompletion
            currentFlowInstanceId = previousInstance
            ongoingCreatedAtMs = previousCreatedAt
            if (previousHandoff == null) arcPrefs.clearPlannedFlowHandoff()
            else arcPrefs.savePlannedFlowHandoff(previousHandoff)
            throw e
        }
        _pendingArcIdeaContinuation.value = null
        _lastReward.value = null
        _awaitingNextFlowAfterContinue.value = false
        _flowExit.value = FlowExit.None
        if (_queue.value != FlowQueue()) {
            // The reminder can replace an idle draft before its first Arc exists.
            val previous = _queue.value.afterEdit(previousInstance, _uiState.value)
            _queue.value = previous.copy(nextId = null)
            persistQueue()
        }
        reminderRequest.clear()
        _reminderPrompt.value = null
    }

    private val prefillTitleOverride: String? =
        savedStateHandle
            .get<String>(SkillzDestinations.ADD_SKILL_ARG_PREFILL_TITLE)
            ?.takeIf { it.isNotBlank() }

    private val prefillSoftModeOverride: Boolean =
        savedStateHandle.get<Boolean>(
            SkillzDestinations.ADD_SKILL_ARG_PREFILL_SOFT_MODE
        ) ?: false

    private val prefillModeOverride = savedStateHandle.get<String>(SkillzDestinations.ADD_SKILL_ARG_PREFILL_MODE)
        ?.let { runCatching { FlowMode.valueOf(it) }.getOrNull() }
        ?: if (prefillSoftModeOverride) FlowMode.SOFT else null

    private val originPlanIdOverride = savedStateHandle.get<Long>(SkillzDestinations.ADD_SKILL_ARG_ORIGIN_PLAN_ID)
        ?.takeIf { it > 0L }
    private var originPlanKindOverride: String? = null

    private val originPulseIdOverride: Long? =
        savedStateHandle.get<Long>(SkillzDestinations.ADD_SKILL_ARG_ORIGIN_PULSE_ID)
            ?.takeIf { it > 0L }

    private val hasLaunchOverrides: Boolean =
        !atlasJourneyOverride.isNullOrBlank() ||
                !prefillTitleOverride.isNullOrBlank() ||
                prefillModeOverride != null ||
                originPulseIdOverride != null ||
                originPlanIdOverride != null ||
                !plannedArcTitleOverride.isNullOrBlank() ||
                plannedArcStepIndexOverride != null ||
                plannedArcTotalStepsOverride != null ||
                prefillSurgeMinutesOverride != null

    private fun applyLaunchOverrides(state: FlowUiState): FlowUiState {
        val isPulseLaunch = originPulseIdOverride != null
        return state.copy(
            title = prefillTitleOverride ?: state.title,
            tagName = atlasJourneyOverride ?: state.tagName,
            mode = prefillModeOverride ?: state.mode,
            isSurgeOn = when {
                (prefillModeOverride == FlowMode.SOFT) -> false
                prefillSurgeMinutesOverride != null -> true
                else -> state.isSurgeOn
            },
            surgePlannedMs = when {
                (prefillModeOverride == FlowMode.SOFT) -> null
                prefillSurgeMinutesOverride != null -> prefillSurgeMinutesOverride * 60_000L
                else -> state.surgePlannedMs
            },
            plannedArcTitle = plannedArcTitleOverride ?: state.plannedArcTitle,
            plannedArcStepIndex = plannedArcStepIndexOverride ?: state.plannedArcStepIndex,
            plannedArcTotalSteps = plannedArcTotalStepsOverride ?: state.plannedArcTotalSteps,
            originPlanId = originPlanIdOverride,
            originPlanKind = originPlanKindOverride,
            originPulseId = if (isPulseLaunch) originPulseIdOverride else null,
            originPulseTitle = if (isPulseLaunch) prefillTitleOverride else null,
            originPulseJourneyName = if (isPulseLaunch) atlasJourneyOverride else null
        )
    }

    val ongoingSession: StateFlow<OngoingSessionEntity?> =
        focusSessionRepository.getOngoingSession()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _uiState = MutableStateFlow(FlowUiState())
    val uiState: StateFlow<FlowUiState> = _uiState.asStateFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()
    private val _completionState = MutableStateFlow<FlowCompletionState>(FlowCompletionState.Idle)
    val completionState: StateFlow<FlowCompletionState> = _completionState.asStateFlow()

    private val _lastReward = MutableStateFlow<FlowRewardUiModel?>(null)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val lastReward: StateFlow<FlowRewardUiModel?> = _lastReward.flatMapLatest { initial ->
        val score = initial?.score
        val id = initial?.sessionId
        if (id == null || score == null) return@flatMapLatest flowOf(initial)
        sessionRepository.observeCompletionReward(id).distinctUntilChanged().map { stored ->
            if (stored == null) return@map initial
            val row = stored.breakdown
            val updatedScore = score.copy(reward = score.reward.copy(
                movementPoints = row.movementPoints, preMultiplierTotal = row.preMultiplierTotal,
                arcBonusPoints = row.arcBonusPoints, finalScyraPoints = row.finalScyraPoints,
                pearlsEarned = row.pearlsEarned
            ), movementContribution = stored.movementContribution ?: 0L)
            val receipt = if (initial.shellCreditPending && stored.credited) shellRewardOrchestrator.creditedReward(id) else null
            initial.copy(score = updatedScore, movementSteps = stored.steps, movementPending = stored.status.awaitsMovement(),
                shellCreditPending = !stored.credited, shellPearlsEarned = stored.pearls, shellPebblesEarned = stored.pebbles,
                shellStillwaterUnits = receipt?.stillwaterUnits ?: initial.shellStillwaterUnits,
                shellGrantedFindIds = receipt?.grantedFindIds ?: initial.shellGrantedFindIds,
                shellDiscoveryIds = receipt?.discoveryIds ?: initial.shellDiscoveryIds,
                shellBadgeIds = receipt?.badgeIds ?: initial.shellBadgeIds)
        }.onStart {
            // The saved session and Arc summary are ready before Room emits its first update.
            emit(initial)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val pendingPlanCompletion = savedStateHandle.getStateFlow<Long?>("pendingPlanCompletionSession", null)
    private val _isAnsweringPlanCompletion = MutableStateFlow(false)
    val isAnsweringPlanCompletion = _isAnsweringPlanCompletion.asStateFlow()
    private val _planCompletionError = MutableStateFlow<String?>(null)
    val planCompletionError = _planCompletionError.asStateFlow()

    private val repeatedFlowPrompt = RepeatedFlowPromptState(savedStateHandle, sessionRepository, viewModelScope)
    val pendingRepeatedFlow = repeatedFlowPrompt.pendingSession
    val isAnsweringRepeatedFlow = repeatedFlowPrompt.isWorking
    val repeatedFlowError = repeatedFlowPrompt.hasError

    private suspend fun queueCompletionQuestions(sessionId: Long, continueArc: Boolean) {
        if (sessionRepository.planAwaitingCompletion(sessionId) != null) {
            savedStateHandle["pendingPlanCompletionSession"] = sessionId
        } else if (sessionRepository.shouldOfferRepeatedFlow(sessionId)) {
            repeatedFlowPrompt.queue(sessionId, continueArc)
        }
    }

    fun answerRepeatedFlow(kind: String?) {
        if (_isSaving.value) return
        repeatedFlowPrompt.answer(kind, ::restoreRepeatedFlowCompletion)
    }

    private suspend fun restoreRepeatedFlowCompletion(sessionId: Long, continueArc: Boolean) {
        val session = sessionRepository.getSessionById(sessionId)
        val draft = focusSessionRepository.getOngoingSession().firstOrNull()
        val nextDraft = draft?.takeIf { sessionRepository.findCreatedSession(it.flowInstanceId) == null }
        // A restoration retry may already have prepared the next draft. Keep it, especially
        // after a planned step was advanced, rather than advancing the Arc a second time.
        if (draft != null && nextDraft == null) clearOngoing()

        if (reminderRequest.accepted.value) {
            _completionState.value = FlowCompletionState.Completed(sessionId)
            _flowExit.value = FlowExit.None
            _awaitingNextFlowAfterContinue.value = true
            return
        }
        if (!continueArc || session == null) {
            _completionState.value = FlowCompletionState.Completed(sessionId)
            _flowExit.value = FlowExit.Restored
            syncArcUi()
            return
        }

        _completionState.value = FlowCompletionState.Idle
        if (_queue.value.nextId != null && prepareQueuedFlow()) {
            syncArcUi()
            return
        }
        val handoff = arcPrefs.loadPlannedFlowHandoff()
        if (handoff == ArcPrefs.PlannedFlowHandoff.BLANK_ARC_CONTINUATION) activeArcRunRepository.clear()
        val run = activeArcRunRepository.getActiveArcRunOnce()
        if (nextDraft != null) {
            restoreOngoingDraft(nextDraft, run.takeUnless { handoff?.isDetour == true })
        } else if (run != null && handoff == ArcPrefs.PlannedFlowHandoff.NEXT_PLANNED_STEP) {
            advancePlannedArcAfterCompletedSession(continuationOrigin = null)
        } else {
            currentFlowInstanceId = UUID.randomUUID().toString()
            ongoingCreatedAtMs = System.currentTimeMillis()
            _uiState.value = FlowUiState(
                showScoreUi = _uiState.value.showScoreUi, calmMode = _uiState.value.calmMode,
                tagName = tagRepository.getAllTags().first().firstOrNull { it.id == session.tagId }?.name.orEmpty()
            )
            saveOngoingNow()
        }
        if (handoff?.isDetour != true) arcPrefs.clearPlannedFlowHandoff()
        syncArcUi()
    }

    fun answerPlanCompletion(completed: Boolean) {
        val sessionId = pendingPlanCompletion.value ?: return
        if (_isAnsweringPlanCompletion.value || _isSaving.value) return
        _isAnsweringPlanCompletion.value = true
        _planCompletionError.value = null
        viewModelScope.launch {
            try {
                sessionRepository.resolvePlanCompletion(sessionId, completed)
                savedStateHandle["pendingPlanCompletionSession"] = null
            } catch (e: Exception) {
                _planCompletionError.value = e.message ?: "Unable to update Plan. Please try again."
            } finally {
                _isAnsweringPlanCompletion.value = false
            }
        }
    }

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _awaitingNextFlowAfterContinue = MutableStateFlow(false)
    val awaitingNextFlowAfterContinue: StateFlow<Boolean> =
        _awaitingNextFlowAfterContinue.asStateFlow()

    private val _pendingArcIdeaContinuation = MutableStateFlow<PendingArcIdeaContinuation?>(null)
    val pendingArcIdeaContinuation: StateFlow<PendingArcIdeaContinuation?> =
        _pendingArcIdeaContinuation.asStateFlow()

    val tags: StateFlow<List<TagEntity>> =
        tagRepository.getAllTags()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun titleSuggestions(draft: StateFlow<FlowUiState>) = combine(
        flowPlanRepository.getActiveFlowPlans(), tagRepository.getAllTags(), draft,
        ideaGroveRepository.observeIdeaGroveItems(), ::activityTitleSuggestions
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val suggestedActivities = titleSuggestions(uiState)
    private val _queueDraft = MutableStateFlow(FlowUiState())
    internal val queueDraft = _queueDraft.asStateFlow()
    internal val queueSuggestions = titleSuggestions(queueDraft)

    private val _queue = MutableStateFlow(FlowQueue())
    internal val queue = _queue.asStateFlow()
    private val queueWrites = Mutex()

    private fun queueOwner() = arcState?.let { "arc/${it.arcId}" } ?: currentFlowInstanceId

    private suspend fun persistQueue(owner: String = queueOwner(), state: FlowQueue = _queue.value) {
        queueWrites.withLock { arcPrefs.flowQueue.save(owner, state) }
    }

    private fun updateQueue(state: FlowQueue): Deferred<Boolean>? {
        val previous = _queue.value
        if (state == previous) return null
        _queue.value = state
        val owner = queueOwner()
        return viewModelScope.async {
            try {
                persistQueue(owner, state)
                true
            } catch (e: java.io.IOException) {
                if (queueOwner() == owner && _queue.value == state) _queue.value = previous
                _error.value = e.message ?: "Unable to save the Flow queue"
                false
            }
        }
    }

    internal fun resetQueueDraft() { _queueDraft.value = FlowUiState() }
    internal fun editQueueTitle(title: String) { _queueDraft.update { it.withEditedTitle(title) } }
    internal fun editQueueJourney(name: String) { _queueDraft.update { it.withEditedTagName(name) } }
    internal fun selectQueueActivity(activity: ActivityTitleSuggestion) {
        _queueDraft.update { it.withActivityTitle(activity) }
    }
    internal fun setQueueMode(mode: FlowMode) {
        _queueDraft.update { it.copy(mode = mode) }
    }

    internal fun addToQueue(atTop: Boolean = false) {
        val draft = queueDraft.value
        if (draft.title.isBlank() || draft.tagName.isBlank() || _isSaving.value) return
        val item = draft.toQueuedFlow()
        updateQueue(_queue.value.add(item, atTop))
        // An otherwise untouched first Flow now owns a plan worth restoring.
        if (arcState == null) saveOngoing()
        resetQueueDraft()
    }

    internal suspend fun addDeckToQueue(entries: List<QueuedFlow>, atTop: Boolean): Boolean {
        if (!_queueReady.value || _isSaving.value || _lastReward.value != null || entries.isEmpty()) return false
        val owner = queueOwner()
        // The draft supplies the owner ID used to restore a standalone Queue after restart.
        if (arcState == null) saveOngoingNow()
        if (queueOwner() != owner || _isSaving.value || _lastReward.value != null) return false
        return updateQueue(_queue.value.addDeck(entries, atTop))?.await() == true
    }

    internal fun removeQueued(id: String) {
        if (!_isSaving.value) updateQueue(_queue.value.copy(items = _queue.value.items.filterNot { it.id == id }))
    }
    internal fun moveQueued(id: String, index: Int) {
        if (!_isSaving.value) updateQueue(_queue.value.move(id, index))
    }

    private fun applyCurrentEdit(edited: FlowUiState) {
        updateQueue(_queue.value.afterEdit(currentFlowInstanceId, edited))
        _uiState.value = edited
    }

    val suggestedTags = combine(
        tagRepository.getAllTags(),
        sessionRepository.getAllSessions()
    ) { tags, sessions ->
        val lastUsedByTagId: Map<Long, Long> = sessions
            .groupBy { it.tagId }
            .mapValues { (_, tagSessions) ->
                tagSessions.maxOf { session ->
                    maxOf(session.endTime, session.startTime, session.createdAt)
                }
            }

        tags
            .filter { tag -> tag.id in lastUsedByTagId }
            .sortedWith(
                compareByDescending<TagEntity> { tag ->
                    lastUsedByTagId[tag.id] ?: Long.MIN_VALUE
                }
                    .thenByDescending { tag -> tag.createdAt }
                    .thenBy { tag -> tag.name.lowercase(Locale.ROOT) }
            )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    private var baseStartTimeMs: Long? = null
    private var accumulatedBeforeStartMs: Long = 0L
    private val activeIntervals = mutableListOf<FlowActiveInterval>()
    private var activeIntervalStartMs: Long? = null
    private var tickerJob: Job? = null
    private var ongoingCreatedAtMs: Long = System.currentTimeMillis()
    private val _chronicleOwnerKey = MutableStateFlow(UUID.randomUUID().toString())
    val chronicleOwnerKey: StateFlow<String> = _chronicleOwnerKey.asStateFlow()
    private var currentFlowInstanceId: String = _chronicleOwnerKey.value
        set(value) { field = value; _chronicleOwnerKey.value = value }

    fun createChronicleStateHolder(ownerKey: String) = ChronicleStateHolder(
        ChronicleOwnerType.ACTIVE_FLOW, ownerKey, chronicleRepository, viewModelScope
    )

    private var arcState: ArcRuntimeState? = null

    private val _flowExit = MutableStateFlow(FlowExit.None)
    internal val flowExit = _flowExit.asStateFlow()
    private var isConsumingExitAfterReward = false
    private var isPreparingShellContinuation = false
    private var hasPreparedShellContinuation = false

    private var arcCountdownJob: Job? = null

    internal fun consumeExitAfterReward(expected: FlowExit = FlowExit.AfterReward, onConsumed: () -> Unit) {
        if (expected == FlowExit.None || _flowExit.value != expected || isConsumingExitAfterReward) return
        isConsumingExitAfterReward = true

        viewModelScope.launch {
            try {
                // Navigation may destroy this ViewModel, so the durable terminal marker
                // must be removed before invoking the navigation callback.
                arcPrefs.clearPlannedFlowHandoff()
                _flowExit.value = FlowExit.None
                onConsumed()
            } catch (e: Exception) {
                _error.value = e.message ?: "Failed to finish Flow"
            } finally {
                isConsumingExitAfterReward = false
            }
        }
    }

    fun isModeLocked(): Boolean = _uiState.value.isModeLocked

    fun setPowerMode() {
        if (isModeLocked()) return
        _uiState.update { it.withMode(FlowMode.POWER) }
        saveOngoing()
    }

    fun setSoftMode(enabled: Boolean) {
        if (isModeLocked()) return

        if (enabled) {
            viewModelScope.launch { enterSoftModePreservingArc() }
            return
        }

        _uiState.update { it.withMode(FlowMode.FLOW) }
        saveOngoing()
    }

    /** The single entry point for manual, restored, prefilled, and planned Soft Flows. */
    private suspend fun enterSoftModePreservingArc() {
        _uiState.update { it.withMode(FlowMode.SOFT) }
        syncArcUi()

        saveOngoingNow()
    }

    private fun isArcExpired(nowMs: Long, state: ArcRuntimeState): Boolean {
        if (state.sessionCountInArc == 0) return false
        return !ArcContinuationResolver.isWithinContinuationWindow(state, nowMs)
    }

    private fun isZeroDuration(durationMs: Long): Boolean = durationMs <= 0L

    private fun nextArcMultiplier(chainBase: Double, realDurationMs: Long): Double =
        if (realDurationMs >= ArcRules.PROGRESS_STEP_MS) chainBase + ArcRules.STEP else chainBase

    private fun syncArcUi() {
        val s = arcState
        val now = System.currentTimeMillis()

        val isRunning = _uiState.value.stopwatch.isRunning
        val elapsed = _uiState.value.stopwatch.elapsedMs

        val isBetweenFlows = !isRunning && elapsed == 0L
        val isPausedMidFlow = !isRunning && elapsed > 0L

        _uiState.update { old ->
            if (s == null) {
                old.copy(
                    isInArc = false,
                    arcIsPending = false,
                    arcMultiplier = null,
                    arcProgressMs = 0L,
                    arcNextIndex = null,
                    arcGraceRemainingMs = null,
                    arcPauseRemainingMs = null
                )
            } else {
                val graceLeft = if (isBetweenFlows) computeGraceRemainingMs(now, s) else null
                val pauseLeft = if (isPausedMidFlow) computePauseRemainingMs(now, s) else null

                old.copy(
                    isInArc = true,
                    arcIsPending = s.isPending,
                    arcMultiplier = s.multiplier,
                    arcProgressMs = s.progressMs,
                    arcNextIndex = s.sessionCountInArc + 1,
                    arcGraceRemainingMs = graceLeft,
                    arcPauseRemainingMs = pauseLeft
                )
            }
        }
        ensureArcCountdownRunningIfNeeded()
    }

    private fun computeGraceRemainingMs(
        now: Long,
        s: ArcRuntimeState
    ): Long {
        if (s.sessionCountInArc == 0) return ArcRules.GRACE_WINDOW_MS
        return ArcContinuationResolver.remainingMs(s, now)
    }

    private fun computePauseRemainingMs(
        now: Long,
        s: ArcRuntimeState
    ): Long {
        return ArcPauseTiming.remainingMs(s, now)
    }

    init {
        viewModelScope.launch {
            userPrefs.showScoreUi.collect { enabled ->
                _uiState.update { it.copy(showScoreUi = enabled) }
            }
        }

        viewModelScope.launch {
            userPrefs.calmMode.collect { enabled ->
                _uiState.update { it.copy(calmMode = enabled) }
            }
        }

        viewModelScope.launch {
            originPlanKindOverride = originPlanIdOverride?.let { flowPlanRepository.getFlowPlanById(it)?.kind }
            // An idle Idea draft may contain a deliberate selection and Chronicle work.
            // Only an explicit discard or a new launch may replace it.
            val ongoing = focusSessionRepository.getOngoingSession().firstOrNull()
            val activePlannedRun = activeArcRunRepository.getActiveArcRunOnce()
            val plannedHandoff = arcPrefs.loadPlannedFlowHandoff()

            if (ongoing?.arcId != null) {
                val savedArc = arcPrefs.load()
                val firstFlowStartedAt = if (savedArc?.arcId == ongoing.arcId && savedArc.startedAtMs != null) {
                    savedArc.startedAtMs
                } else {
                    sessionRepository.getSessionsForArc(ongoing.arcId).minOfOrNull { it.startTime }
                }
                arcState = ArcPauseTiming.restore(savedArc, ongoing, firstFlowStartedAt)
                arcPrefs.save(arcState!!)
            } else if (activePlannedRun != null && isPlannedArcLaunch()) {
                arcState = arcContinuationLifecycle.restoreStartTime(arcPrefs.load())
            } else {
                arcState = loadActiveArc(ongoing)
            }

            if (arcState == null && activePlannedRun != null) {
                arcState = ArcRuntimeState(
                    arcId = System.currentTimeMillis(),
                    isPending = true,
                    multiplier = ArcRuntimeState.BASE_MULTIPLIER,
                    progressMs = 0L,
                    lastSessionEndTimeMs = System.currentTimeMillis(),
                    sessionCountInArc = 0
                )
                arcPrefs.save(arcState!!)
            }

            _queue.value = arcPrefs.flowQueue.load(arcState?.let { "arc/${it.arcId}" },
                ongoing?.flowInstanceId ?: "between-flows")
            if (repeatedFlowPrompt.restoreIfNeeded(::restoreRepeatedFlowCompletion)) return@launch

            if (_queue.value.nextId != null && !reminderRequest.accepted.value &&
                plannedHandoff != ArcPrefs.PlannedFlowHandoff.COMPLETED_ARC_EXIT && prepareQueuedFlow()) {
                syncArcUi()
                return@launch
            }

            // Restore the stopwatch before starting Arc countdown/expiry checks.

            if (plannedHandoff == ArcPrefs.PlannedFlowHandoff.BLANK_ARC_CONTINUATION) {
                activeArcRunRepository.clear()
                clearOngoing()
                ongoingCreatedAtMs = System.currentTimeMillis()
                currentFlowInstanceId = UUID.randomUUID().toString()
                _uiState.value = FlowUiState(
                    showScoreUi = _uiState.value.showScoreUi,
                    calmMode = _uiState.value.calmMode
                )
                syncArcUi()
                saveOngoingNow()
                arcPrefs.clearPlannedFlowHandoff()
                return@launch
            }

            if (plannedHandoff == ArcPrefs.PlannedFlowHandoff.COMPLETED_ARC_EXIT) {
                activeArcRunRepository.clear()
                clearOngoing()
                arcPrefs.clear()
                arcState = null
                _uiState.value = FlowUiState(
                    showScoreUi = _uiState.value.showScoreUi,
                    calmMode = _uiState.value.calmMode
                )
                syncArcUi()
                _flowExit.value = FlowExit.Restored
                return@launch
            }

            ongoing?.let { entity ->
                if (sessionRepository.findCreatedSession(entity.flowInstanceId) != null) {
                    clearOngoing()
                    currentFlowInstanceId = UUID.randomUUID().toString()
                    ongoingCreatedAtMs = System.currentTimeMillis()
                    _uiState.value = FlowUiState(
                        showScoreUi = _uiState.value.showScoreUi,
                        calmMode = _uiState.value.calmMode
                    )
                    syncArcUi()
                    if (
                        activePlannedRun != null &&
                        plannedHandoff == ArcPrefs.PlannedFlowHandoff.NEXT_PLANNED_STEP &&
                        !reminderRequest.accepted.value
                    ) {
                        advancePlannedArcAfterCompletedSession(continuationOrigin = null)
                        arcPrefs.clearPlannedFlowHandoff()
                    }
                    return@launch
                }
                val shouldOverrideDraft = shouldApplyLaunchToDraft(entity, hasLaunchOverrides,
                    launchAlreadyApplied = savedStateHandle.get<Boolean>("flowLaunchOverridesApplied") == true)

                if (shouldOverrideDraft) {
                    currentFlowInstanceId = UUID.randomUUID().toString()
                    ongoingCreatedAtMs = System.currentTimeMillis()
                    baseStartTimeMs = null
                    accumulatedBeforeStartMs = 0L
                    activeIntervals.clear()
                    activeIntervalStartMs = null

                    _uiState.update { old ->
                        applyLaunchOverrides(
                            old.copy(
                                title = "",
                                description = "",
                                tagName = "",
                                isInFlowMode = false,
                                mode = FlowMode.FLOW,
                                isSurgeOn = false,
                                surgePlannedMs = null,
                                stopwatch = StopwatchState(
                                    isRunning = false,
                                    elapsedMs = 0L
                                ),
                                plannedArcTitle = null,
                                plannedArcStepIndex = null,
                                plannedArcTotalSteps = null,
                                originPlanId = null,
                                originPlanKind = null,
                                originPulseId = null,
                                originPulseTitle = null,
                                originPulseJourneyName = null
                            )
                        )
                    }

                    clearOngoing()
                    saveOngoingNow()
                } else {
                    val restoredPlannedRun = activePlannedRun.takeIf {
                        plannedHandoff?.isDetour != true &&
                            (isPlannedArcLaunch() || entity.arcId != null)
                    }
                    restoreOngoingDraft(entity, restoredPlannedRun)
                }
            } ?: run {
                currentFlowInstanceId = UUID.randomUUID().toString()
                activeIntervals.clear()
                activeIntervalStartMs = null

                _uiState.update { old ->
                    val cleared = old.copy(
                        plannedArcTitle = null,
                        plannedArcStepIndex = null,
                        plannedArcTotalSteps = null,
                        originPlanId = null,
                        originPlanKind = null,
                        originPulseId = null,
                        originPulseTitle = null,
                        originPulseJourneyName = null
                    )

                    if (hasLaunchOverrides) {
                        applyLaunchOverrides(cleared)
                    } else {
                        cleared
                    }
                }
                if (hasLaunchOverrides && !_uiState.value.isSoftMode) saveOngoingNow()
            }

            if (shouldRestoreNextPlannedStep(activePlannedRun?.currentStepIndex, plannedArcStepIndexOverride,
                    plannedHandoff, reminderRequest.accepted.value)) {
                advancePlannedArcAfterCompletedSession(continuationOrigin = null)
                arcPrefs.clearPlannedFlowHandoff()
            }

            savedStateHandle["flowLaunchOverridesApplied"] = true
            if (_uiState.value.isSoftMode) enterSoftModePreservingArc()
            expirePausedArcIfNeeded(System.currentTimeMillis())
            syncArcUi()
        }.invokeOnCompletion { failure ->
            if (failure == null) {
                _queueReady.value = true
                initialized.complete(Unit)
            } else initialized.completeExceptionally(failure)
        }
    }

    private suspend fun restoreOngoingDraft(
        entity: OngoingSessionEntity,
        restoredPlannedRun: com.kingkharnivore.skillz.data.model.entity.ActiveArcRunEntity?
    ) {
        currentFlowInstanceId = entity.flowInstanceId
        ongoingCreatedAtMs = entity.createdAt
        baseStartTimeMs = entity.baseStartTimeMs
        accumulatedBeforeStartMs = entity.accumulatedBeforeStartMs
        activeIntervals.clear()
        activeIntervals += FlowActiveIntervalCodec.decode(entity.activeIntervalJson)
        activeIntervalStartMs = if (entity.isRunning) entity.baseStartTimeMs else null

        val elapsed = if (entity.isRunning && baseStartTimeMs != null) {
            accumulatedBeforeStartMs +
                    (System.currentTimeMillis() - baseStartTimeMs!!).coerceAtLeast(0L)
        } else {
            accumulatedBeforeStartMs
        }

        val restoredOriginKind = entity.originPlanId?.let { flowPlanRepository.getFlowPlanById(it)?.kind }
        _uiState.update { old ->
            old.copy(
                title = entity.title,
                description = "",
                tagName = entity.tagName,
                isInFlowMode = entity.isInFlowMode,
                mode = entity.mode,
                isSurgeOn = entity.isSurgeOn,
                surgePlannedMs = entity.surgePlannedMs,
                plannedArcTitle = restoredPlannedRun?.arcTitle
                    ?: old.plannedArcTitle,
                plannedArcStepIndex = restoredPlannedRun?.currentStepIndex
                    ?: old.plannedArcStepIndex,
                plannedArcTotalSteps = restoredPlannedRun?.totalSteps
                    ?: old.plannedArcTotalSteps,
                originPlanId = entity.originPlanId,
                originPlanKind = restoredOriginKind,
                originPulseId = entity.originPulseId,
                originPulseTitle = entity.originPulseTitleSnapshot,
                originPulseJourneyName = entity.originPulseJourneyNameSnapshot,
                healthEnabledAtStart = entity.healthEnabledAtStart,
                healthPermissionGrantedAtStart = entity.healthPermissionGrantedAtStart,
                movementBonusEligibleAtStart = entity.movementBonusEligibleAtStart,
                stopwatch = StopwatchState(
                    isRunning = entity.isRunning,
                    elapsedMs = elapsed
                )
            )
        }

        if (entity.isRunning) startTicker()
    }

    fun clearLastReward() {
        _lastReward.value = null
    }

    private data class TitleEdit(val owner: String, val original: FlowUiState, val launched: QueuedFlow?)
    private var titleEdit: TitleEdit? = null

    internal fun beginTitleEdit() {
        val queue = _queue.value
        titleEdit = TitleEdit(currentFlowInstanceId, _uiState.value,
            queue.launched.takeIf { queue.launchedFlowId == currentFlowInstanceId })
    }

    // A Deck suggestion uses the typed text as a search, while ordinary title edits still save live.
    internal fun selectDeckSuggestion() {
        val edit = titleEdit ?: return
        titleEdit = null
        if (edit.owner != currentFlowInstanceId) return
        val state = _uiState.value
        val original = edit.original
        if (state.tagName != original.tagName || state.mode != original.mode) return
        _uiState.value = state.copy(title = original.title, originPlanId = original.originPlanId,
            originPlanKind = original.originPlanKind, originPulseId = original.originPulseId,
            originPulseTitle = original.originPulseTitle, originPulseJourneyName = original.originPulseJourneyName)
        // Typing over a launched item's title restores it to the Queue. Undo just that change.
        val queue = _queue.value
        val launched = edit.launched
        if (launched != null && queue.launched == null && launched in queue.items) {
            updateQueue(queue.copy(items = queue.items.filterNot { it.id == launched.id },
                launched = launched, launchedFlowId = edit.owner))
        }
        saveOngoing()
    }

    fun onTitleChange(newTitle: String) {
        applyCurrentEdit(_uiState.value.withEditedTitle(newTitle))
        saveOngoing()
    }

    fun onActivityTitleSelected(activity: ActivityTitleSuggestion) {
        if (_isSaving.value) return
        val current = suggestedActivities.value.firstOrNull { it.key == activity.key } ?: return
        applyCurrentEdit(_uiState.value.withActivityTitle(current))
        viewModelScope.launch {
            if (_uiState.value.isSoftMode) enterSoftModePreservingArc()
            else saveOngoingNow()
        }
    }

    fun onTagNameChange(newTagName: String) {
        applyCurrentEdit(_uiState.value.withEditedTagName(newTagName))
        saveOngoing()
    }

    fun discardDraftIfIdle() {
        val state = _uiState.value
        val isIdle = state.stopwatch.elapsedMs == 0L &&
                !state.stopwatch.isRunning &&
                !state.isInFlowMode
        val isAbandonedPulseOriginDraft = state.originPulseId != null && isIdle
        val hasNoArc = arcState == null

        if (_queue.value.items.isNotEmpty() || _queue.value.launchedFlowId == currentFlowInstanceId) return
        if (isIdle && (hasNoArc || isAbandonedPulseOriginDraft)) {
            viewModelScope.launch {
                clearOngoing()
            }

            currentFlowInstanceId = UUID.randomUUID().toString()
            ongoingCreatedAtMs = System.currentTimeMillis()
            baseStartTimeMs = null
            accumulatedBeforeStartMs = 0L
            activeIntervals.clear()
            activeIntervalStartMs = null

            val keepArc = arcState
            val resetState = FlowUiState(
                showScoreUi = state.showScoreUi,
                calmMode = state.calmMode,
                plannedArcTitle = null,
                plannedArcStepIndex = null,
                plannedArcTotalSteps = null,
                isInArc = keepArc != null,
                arcIsPending = keepArc?.isPending ?: false,
                arcMultiplier = keepArc?.multiplier,
                arcProgressMs = keepArc?.progressMs ?: 0L,
                arcNextIndex = keepArc?.let { it.sessionCountInArc + 1 },
                originPlanId = null,
                originPlanKind = null,
                originPulseId = null,
                originPulseTitle = null,
                originPulseJourneyName = null
            )

            _uiState.value = if (isAbandonedPulseOriginDraft) {
                resetState
            } else {
                applyLaunchOverrides(resetState)
            }
        }
    }

    private suspend fun captureMovementEligibilityAtFlowStart(): FlowUiState {
        val settings = healthSettingsRepository.settings.first()
        val available = healthPermissionRepository.isHealthConnectAvailable()
        val granted = if (available) healthPermissionRepository.isReadStepsGranted() else false
        val current = _uiState.value
        val eligible = movementBonusEligibilityPolicy.isEligible(
            MovementBonusEligibilityInput(
                movementBonusEnabled = settings.movementBonusEnabled,
                healthConnectAvailable = available,
                readStepsPermissionGranted = granted,
                isRegularPointEligibleFlow = !current.isSoftMode,
                isSoftFlow = current.isSoftMode
            )
        )
        val updated = current.copy(
            healthEnabledAtStart = settings.movementBonusEnabled,
            healthPermissionGrantedAtStart = granted,
            movementBonusEligibleAtStart = eligible
        )
        _uiState.value = updated
        return updated
    }

    private fun currentActiveIntervals(nowMs: Long): List<FlowActiveInterval> {
        val openInterval = activeIntervalStartMs
            ?.takeIf { _uiState.value.stopwatch.isRunning }
            ?.let { FlowActiveInterval(it, nowMs) }
        return FlowActiveIntervalNormalizer.normalize(activeIntervals + listOfNotNull(openInterval))
    }

    fun startOrResumeStopwatch() {
        viewModelScope.launch { startOrResumeStopwatchInternal() }
    }

    private suspend fun startOrResumeStopwatchInternal() {
        flowStartMutex.withLock {
            if (_uiState.value.stopwatch.isRunning) return@withLock
            val isResumingSameFlow = accumulatedBeforeStartMs > 0L || activeIntervals.isNotEmpty()
            var flowStartTimeMs: Long? = null

            if (!isResumingSameFlow) {
                // Start has already happened. Stop the between-Flow countdown before
                // any suspending persistence or health work can cross the boundary.
                arcCountdownJob?.cancel()
                arcCountdownJob = null
                val start = arcFlowStartCoordinator.start { resolvedArc ->
                    val resumedRecentlyEndedArc = arcState == null && resolvedArc != null
                    if (arcState != null && arcState?.arcId != resolvedArc?.arcId) updateQueue(FlowQueue())
                    arcState = resolvedArc
                    if (resumedRecentlyEndedArc) {
                        _uiState.update {
                            it.copy(recentlyResumedArcMessage = "Arc resumed. Momentum preserved.")
                        }
                    }
                    _uiState.update {
                        it.copy(
                            healthEnabledAtStart = false,
                            healthPermissionGrantedAtStart = false,
                            movementBonusEligibleAtStart = false
                        )
                    }
                    activeIntervals.clear()
                    activeIntervalStartMs = null
                    captureMovementEligibilityAtFlowStart()
                }
                flowStartTimeMs = start.startedAtMs
            }

            val now = flowStartTimeMs ?: System.currentTimeMillis()
            baseStartTimeMs = now
            activeIntervalStartMs = now
            _uiState.update { it.copy(stopwatch = it.stopwatch.copy(isRunning = true)) }
            syncArcUi()
            applyArcPauseAccountingOnResume(now)
            arcCountdownJob?.cancel()
            arcCountdownJob = null

            startTicker()
            saveOngoing()

            if (!isResumingSameFlow && _uiState.value.isSurgeOn) {
                surgeHapticsManager.playStarted()
            }
        }
    }

    private var landSummaryJob: Job? = null

    private fun observeFinalLandSummary(arcId: Long) {
        landSummaryJob?.cancel()
        landSummaryJob = viewModelScope.launch {
            landArcFinalizer.observeReward(arcId).first { it?.finalizedAt != null }
            val shellSummary = shellRewardEventRecorder.summaryForArc(arcId)
            _lastReward.update { reward ->
                val summary = reward?.arcSummary
                if (summary?.arcId == arcId) reward.copy(arcSummary = summary.copy(
                    shellSummary = shellSummary, landRewardsPending = false
                )) else reward
            }
        }
    }

    private fun concludeArc(reason: String) {
        val s = arcState ?: return
        val arcId = s.arcId
        updateQueue(FlowQueue())
        arcState = null
        syncArcUi()

        viewModelScope.launch {
            arcPrefs.clear()
            saveOngoingNow()
            val arcSessions = sessionRepository.getSessionsForArc(arcId)
            val summary = if (arcSessions.isNotEmpty()) {
                ArcSummaryUiModel(
                    totalSessions = arcSessions.size,
                    totalDurationMs = arcSessions.sumOf { it.durationMs },
                    totalFinalPoints = arcSessions.sumOf { it.scyraPoints },
                    totalArcBonusPoints = arcSessions.sumOf { it.arcBonusPoints },
                    peakMultiplier = arcSessions.mapNotNull { it.arcMultiplierUsed }.maxOrNull()
                        ?: 1.0,
                    shellSummary = shellRewardEventRecorder.summaryForArc(arcId),
                                landRewardsPending = landArcFinalizer.isPending(arcId),
                                arcId = arcId
                )
            } else {
                null
            }

            if (summary != null) {
                // A late expiry query must not replace an unacknowledged Flow reward.
                val published = _lastReward.compareAndSet(null, FlowRewardUiModel(
                    arcSummary = summary,
                    isArcOnlySummary = true
                ))
                if (published && summary.landRewardsPending) observeFinalLandSummary(arcId)
            }
        }
    }

    private fun expirePausedArcIfNeeded(now: Long) {
        val state = arcState ?: return
        if (!_uiState.value.stopwatch.isRunning && state.pauseStartedAtMs != null &&
            computePauseRemainingMs(now, state) == 0L) {
            concludeArc("pause_limit")
        }
    }

    private suspend fun clearArcPersisted() = arcPrefs.clear()

    fun pauseStopwatch() {
        if (!_uiState.value.stopwatch.isRunning) return
        val now = System.currentTimeMillis()

        baseStartTimeMs?.let { base ->
            accumulatedBeforeStartMs += (now - base).coerceAtLeast(0L)
        }
        activeIntervalStartMs?.let { start ->
            if (now > start) activeIntervals += FlowActiveInterval(start, now)
        }
        activeIntervalStartMs = null
        baseStartTimeMs = null

        arcState = arcState?.let { ArcPauseTiming.beginPause(it, now) }

        arcState?.let { s ->
            viewModelScope.launch { arcPrefs.save(s) }
        }
        _uiState.update {
            it.copy(
                stopwatch = it.stopwatch.copy(
                    isRunning = false,
                    elapsedMs = accumulatedBeforeStartMs
                )
            )
        }
        stopTicker()
        syncArcUi()
        saveOngoing()
    }

    private fun startArcCountdown() {
        if (arcCountdownJob?.isActive == true) return

        arcCountdownJob = viewModelScope.launch {
            while (isActive) {
                delay(1000L)

                if (arcState == null) {
                    arcCountdownJob?.cancel()
                    arcCountdownJob = null
                    return@launch
                }

                // Keep the original deadline, but defer the expiry dialog until rewards are dismissed.
                if (_isSaving.value || _lastReward.value != null) continue
                val running = _uiState.value.stopwatch.isRunning
                val now = System.currentTimeMillis()

                if (!running) {
                    syncArcUi()
                    val s = arcState ?: continue
                    val elapsed = accumulatedBeforeStartMs

                    val isBetweenFlows = elapsed == 0L
                    val isPausedMidFlow = elapsed > 0L

                    if (isBetweenFlows && isArcExpired(now, s)) {
                        concludeArc("expired")
                        continue
                    }

                    if (isPausedMidFlow && s.pauseStartedAtMs != null) {
                        val pauseLeft = computePauseRemainingMs(now, s)
                        if (pauseLeft <= 0L) {
                            concludeArc("pause_limit")
                            continue
                        }
                    }
                }
            }
        }
    }

    private fun ensureArcCountdownRunningIfNeeded() {
        arcState ?: return
        if (_uiState.value.stopwatch.isRunning) return
        startArcCountdown()
    }

    private suspend fun applyArcPauseAccountingOnResume(now: Long) {
        val s = arcState ?: return
        if (s.pauseStartedAtMs == null) return

        if (ArcPauseTiming.remainingMs(s, now) == 0L) {
            concludeArc(reason = "pause_limit")
            return
        }

        arcState = ArcPauseTiming.endPause(s, now)
        arcPrefs.save(arcState!!)
        syncArcUi()
    }

    fun resetStopwatch() {
        baseStartTimeMs = null
        accumulatedBeforeStartMs = 0L
        activeIntervals.clear()
        activeIntervalStartMs = null
        _uiState.update { it.withResetStopwatch() }
        stopTicker()
        syncArcUi()
        saveOngoing()
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                val now = System.currentTimeMillis()
                val base = baseStartTimeMs
                val elapsed = if (_uiState.value.stopwatch.isRunning && base != null) {
                    accumulatedBeforeStartMs + (now - base).coerceAtLeast(0L)
                } else {
                    accumulatedBeforeStartMs
                }
                _uiState.update {
                    it.copy(
                        stopwatch = it.stopwatch.copy(elapsedMs = elapsed)
                    )
                }
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    fun enterFocusMode() {
        viewModelScope.launch {
            if (!_uiState.value.stopwatch.isRunning) startOrResumeStopwatchInternal()
            _uiState.update { it.copy(isInFlowMode = true) }
            saveOngoing()
            aliveFlowServiceController.start()
        }
    }

    fun exitFocusMode() {
        if (uiState.value.stopwatch.isRunning) pauseStopwatch()
        _uiState.update { it.copy(isInFlowMode = false) }
        saveOngoing()
        aliveFlowServiceController.stop()
    }

    private fun saveOngoing() {
        viewModelScope.launch { saveOngoingNow() }
    }

    private suspend fun saveOngoingNow() {
        val state = _uiState.value
        val arc = arcState

        val entity = OngoingSessionEntity(
            id = 1,
            flowInstanceId = currentFlowInstanceId,
            title = state.title,
            description = "",
            tagName = state.tagName,
            isInFlowMode = state.isInFlowMode,
            isRunning = state.stopwatch.isRunning,
            mode = state.mode,
            baseStartTimeMs = baseStartTimeMs,
            accumulatedBeforeStartMs = accumulatedBeforeStartMs,
            isSurgeOn = state.isSurgeOn,
            surgePlannedMs = state.surgePlannedMs,
            createdAt = ongoingCreatedAtMs,
            arcId = arc?.arcId,
            arcChainBase = arc?.multiplier,
            arcSessionCountInArc = arc?.sessionCountInArc,
            arcLastSessionEndTimeMs = arc?.lastSessionEndTimeMs,
            originPlanId = state.originPlanId,
            originPulseId = state.originPulseId,
            originPulseTitleSnapshot = state.originPulseTitle,
            originPulseJourneyNameSnapshot = state.originPulseJourneyName,
            healthEnabledAtStart = state.healthEnabledAtStart,
            healthPermissionGrantedAtStart = state.healthPermissionGrantedAtStart,
            movementBonusEligibleAtStart = state.movementBonusEligibleAtStart,
            activeIntervalJson = FlowActiveIntervalCodec.encode(
                currentActiveIntervals(System.currentTimeMillis())
            )
        )
        focusSessionRepository.saveOngoingSession(entity)
    }

    private suspend fun clearOngoing() {
        focusSessionRepository.clearOngoingSession()
        landArcFinalizer.flowEnded()
    }

    fun setSurgePlannedMinutes(minutes: Int) {
        if (_uiState.value.isSoftMode) return

        val mins = minutes.coerceAtLeast(1)
        val plannedMs = mins * 60_000L

        _uiState.update {
            it.copy(
                isSurgeOn = true,
                surgePlannedMs = plannedMs
            )
        }

        surgeHapticsManager.playArmed()
        saveOngoing()
    }

    fun clearSurgeIfAllowed() {
        if (_uiState.value.stopwatch.elapsedMs > 0L) return
        _uiState.update {
            it.copy(
                isSurgeOn = false,
                surgePlannedMs = null
            )
        }
        saveOngoing()
    }

    fun isSurgeLocked(): Boolean = _uiState.value.stopwatch.elapsedMs > 0L

    private suspend fun clearQueueAfterCompletion() {
        if (_queue.value != FlowQueue()) {
            persistQueue(state = FlowQueue())
            _queue.value = FlowQueue()
        }
    }

    /** Mark the destination after saving the source, leaving the item in place through rewards. */
    private suspend fun stageQueueContinuation(selectedId: String?) {
        val state = _queue.value
        val next = when {
            reminderRequest.accepted.value -> null
            selectedId == null -> state.items.firstOrNull()
            else -> state.items.firstOrNull { it.id == selectedId }
        }
        if (state == FlowQueue()) return
        _queue.value = state.copy(launched = null, launchedFlowId = null, nextId = next?.id)
        persistQueue(arcState?.let { "arc/${it.arcId}" } ?: "between-flows")
    }

    private suspend fun prepareQueuedFlow(): Boolean {
        val state = _queue.value
        val queued = state.items.firstOrNull { it.id == state.nextId } ?: return false
        val next = sessionRepository.resolveQueuedActivity(queued)
        if (activeArcRunRepository.getActiveArcRunOnce() != null) {
            arcPrefs.savePlannedFlowHandoff(ArcPrefs.PlannedFlowHandoff.QUEUE_DETOUR)
        } else arcPrefs.clearPlannedFlowHandoff()
        ongoingCreatedAtMs = System.currentTimeMillis()
        currentFlowInstanceId = UUID.randomUUID().toString()
        baseStartTimeMs = null
        accumulatedBeforeStartMs = 0L
        activeIntervals.clear()
        activeIntervalStartMs = null
        stopTicker()
        _uiState.value = next.applyTo(FlowUiState(
            showScoreUi = _uiState.value.showScoreUi, calmMode = _uiState.value.calmMode
        ))
        syncArcUi()
        saveOngoingNow()
        val consumed = state.consume(next, currentFlowInstanceId)
        persistQueue(state = consumed)
        _queue.value = consumed
        return true
    }

    internal fun resumeRestoredReminder() {
        // The UI's observed reward may still be loading when it sees the continuation flag.
        if (!reminderRequest.accepted.value || _isSaving.value || _lastReward.value != null) return
        beginNextFlowAfterContinue()
    }

    fun beginNextFlowAfterContinue() {
        if (_pendingArcIdeaContinuation.value != null) return
        beginNextFlowAfterContinueInternal(continuationOrigin = null)
    }

    fun prepareContinuationAndEnterShell(onPrepared: () -> Unit) {
        _pendingArcIdeaContinuation.value = null
        beginNextFlowAfterContinueInternal(
            continuationOrigin = null,
            isShellEntry = true,
            onPrepared = onPrepared
        )
    }

    fun continueArcOnlyAfterIdeaPrompt() {
        _pendingArcIdeaContinuation.value = null
        beginNextFlowAfterContinueInternal(continuationOrigin = null)
    }

    fun continueArcAndIdeaAfterIdeaPrompt() {
        val pending = _pendingArcIdeaContinuation.value ?: return
        _pendingArcIdeaContinuation.value = null
        beginNextFlowAfterContinueInternal(continuationOrigin = pending)
    }

    private fun beginNextFlowAfterContinueInternal(
        continuationOrigin: PendingArcIdeaContinuation?,
        isShellEntry: Boolean = false,
        onPrepared: () -> Unit = {}
    ) {
        if (!_awaitingNextFlowAfterContinue.value || isPreparingShellContinuation) return
        isPreparingShellContinuation = true

        viewModelScope.launch {
            try {
                if (reminderRequest.accepted.value) {
                    if (pendingPlanCompletion.value != null || pendingRepeatedFlow.value != null) return@launch
                    val target = reminderRequest.activityId.value?.let { availableReminderActivity(it) }
                    if (target != null) {
                        prepareReminderFlow(target)
                        onPrepared()
                        return@launch
                    }
                    cancelReminder()
                    _reminderUnavailable.value = true
                }
                // The previous owner is complete, but the next owner must start mutable.
                // Leaving this as Completed caused the new Chronicle holder to close as
                // soon as Compose observed its new owner key.
                _completionState.value = FlowCompletionState.Idle
                if (prepareQueuedFlow()) {
                    _lastReward.value = null
                    _awaitingNextFlowAfterContinue.value = false
                    onPrepared()
                    return@launch
                }
                if (!hasPreparedShellContinuation) {
                    val advanceResult = advancePlannedArcAfterCompletedSession(continuationOrigin)
                    if (advanceResult != PlannedArcAdvanceResult.Advanced) {
                        val keepTag = _uiState.value.tagName
                        val keepArc = arcState

                        ongoingCreatedAtMs = System.currentTimeMillis()
                        currentFlowInstanceId = UUID.randomUUID().toString()

                        baseStartTimeMs = null
                        accumulatedBeforeStartMs = 0L
                        activeIntervals.clear()
                        activeIntervalStartMs = null
                        stopTicker()
                        aliveFlowServiceController.stop()

                        _uiState.update { old ->
                            old.copy(
                                title = "",
                                description = "",
                                tagName = keepTag,
                                stopwatch = StopwatchState(isRunning = false, elapsedMs = 0L),
                                isInFlowMode = false,
                                mode = FlowMode.FLOW,
                                isSurgeOn = false,
                                surgePlannedMs = null,
                                isInArc = keepArc != null,
                                arcIsPending = keepArc?.isPending ?: false,
                                arcMultiplier = keepArc?.multiplier,
                                arcProgressMs = keepArc?.progressMs ?: 0L,
                                arcNextIndex = keepArc?.let { it.sessionCountInArc + 1 },
                                arcGraceRemainingMs = null,
                                arcPauseRemainingMs = null,
                                plannedArcTitle = null,
                                plannedArcStepIndex = null,
                                plannedArcTotalSteps = null,
                                originPlanId = null,
                                originPlanKind = null,
                                originPulseId = continuationOrigin?.pulseId,
                                originPulseTitle = continuationOrigin?.pulseTitle,
                                originPulseJourneyName = continuationOrigin?.pulseJourneyName
                            )
                        }

                        saveOngoingNow()
                    }
                    hasPreparedShellContinuation = isShellEntry
                }
                arcPrefs.clearPlannedFlowHandoff()
                hasPreparedShellContinuation = false
                _lastReward.value = null
                _awaitingNextFlowAfterContinue.value = false
                onPrepared()
            } catch (e: Exception) {
                _error.value = e.message ?: "Failed to prepare Arc continuation"
                if (reminderRequest.accepted.value) _reminderLaunchFailed.value = true
            } finally {
                isPreparingShellContinuation = false
            }
        }
    }

    private suspend fun queueArcIdeaContinuationPromptIfNeeded(sessionId: Long, state: FlowUiState) {
        if (reminderRequest.accepted.value || _queue.value.nextId != null) {
            _pendingArcIdeaContinuation.value = null
            return
        }
        _pendingArcIdeaContinuation.value = sessionRepository.ideaForSession(sessionId)?.let { idea ->
            PendingArcIdeaContinuation(
                pulseId = idea.id,
                pulseTitle = idea.title,
                pulseJourneyName = state.tagName.trim()
            )
        }
    }

    fun onEndFlowClicked(action: FlowEndAction, queuedId: String? = null) {
        if (queuedId != null && _queue.value.items.none { it.id == queuedId }) return
        if (_isSaving.value || _lastReward.value != null || _completionState.value is FlowCompletionState.Completed ||
            pendingRepeatedFlow.value != null || pendingPlanCompletion.value != null) return
        // Reserve completion before the first suspend (including Arc expiry reads).
        _isSaving.value = true
        _completionState.value = FlowCompletionState.Preparing
        viewModelScope.launch {
            try {
                saveWithArcBehavior(endMode = action, queuedId = queuedId)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = e.message ?: "Failed to prepare Flow completion"
                _completionState.value = FlowCompletionState.PreCommitFailure
            } finally {
                _isSaving.value = false
            }
        }
    }

    private data class CompletionMovementRead(
        val steps: Long?,
        val movementPoints: Long,
        val status: FlowHealthSyncStatus,
        val checkedAtMs: Long?
    )

    private suspend fun readMovementForCompletionIfEligible(
        state: FlowUiState,
        activeIntervals: List<FlowActiveInterval>
    ): CompletionMovementRead {
        if (!state.movementBonusEligibleAtStart || state.isSoftMode || activeIntervals.isEmpty()) {
            return CompletionMovementRead(null, 0L, FlowHealthSyncStatus.NOT_ELIGIBLE, null)
        }
        val checkedAt = System.currentTimeMillis()
        var totalSteps = 0L
        var sawSuccess = false
        var sawNoData = false
        activeIntervals.forEach { interval ->
            when (val result = healthMovementDataSource.readStepsBetween(
                Instant.ofEpochMilli(interval.startTimeMs),
                Instant.ofEpochMilli(interval.endTimeMs)
            )) {
                MovementReadResult.HealthConnectUnavailable -> return CompletionMovementRead(null, 0L, FlowHealthSyncStatus.ERROR_RETRYABLE, checkedAt)
                MovementReadResult.PermissionMissing -> return CompletionMovementRead(null, 0L, FlowHealthSyncStatus.PERMISSION_REVOKED, checkedAt)
                MovementReadResult.NoData -> sawNoData = true
                is MovementReadResult.Error -> return CompletionMovementRead(null, 0L, FlowHealthSyncStatus.ERROR_RETRYABLE, checkedAt)
                is MovementReadResult.Success -> {
                    sawSuccess = true
                    totalSteps += result.steps
                }
            }
        }
        if (!sawSuccess) {
            return CompletionMovementRead(null, 0L, if (sawNoData) FlowHealthSyncStatus.PENDING else FlowHealthSyncStatus.NO_REWARD, checkedAt)
        }
        val points = movementBonusCalculator.calculateMovementPoints(totalSteps)
        return CompletionMovementRead(
            steps = totalSteps,
            movementPoints = points,
            status = when {
                sawNoData -> FlowHealthSyncStatus.PENDING
                points > 0L -> FlowHealthSyncStatus.CAPTURED
                else -> FlowHealthSyncStatus.NO_REWARD
            },
            checkedAtMs = checkedAt
        )
    }

    private fun completionSnapshot(
        state: FlowUiState,
        movementRead: CompletionMovementRead,
        sessionStart: Long,
        sessionEnd: Long,
        activeIntervalJson: String,
        score: FlowScore
    ): FlowHealthSnapshotEntity? {
        if (!state.healthEnabledAtStart && !state.movementBonusEligibleAtStart) return null
        val now = System.currentTimeMillis()
        return FlowHealthSnapshotEntity(
            sessionId = 0,
            healthEnabledAtStart = state.healthEnabledAtStart,
            permissionGrantedAtStart = state.healthPermissionGrantedAtStart,
            status = if (state.movementBonusEligibleAtStart) movementRead.status else FlowHealthSyncStatus.NOT_ELIGIBLE,
            steps = movementRead.steps,
            rawMovementPoints = movementRead.movementPoints,
            finalMovementScyraContribution = score.movementContribution,
            finalMovementPearlContribution = if (!state.isSoftMode) score.movementContribution else 0L,
            firstCheckedAtMs = movementRead.checkedAtMs,
            lastCheckedAtMs = movementRead.checkedAtMs,
            capturedAtMs = if (movementRead.movementPoints > 0L) now else null,
            expiresAtMs = sessionEnd + FlowHealthRepository.REFRESH_WINDOW_MS,
            checkCount = if (movementRead.checkedAtMs != null) 1 else 0,
            flowStartTimeMs = sessionStart,
            flowEndTimeMs = sessionEnd,
            activeIntervalJson = activeIntervalJson
        )
    }

    private suspend fun saveWithArcBehavior(endMode: FlowEndAction, queuedId: String?) {
        expirePausedArcIfNeeded(System.currentTimeMillis())
        val completingFlowInstanceId = currentFlowInstanceId
        var committedSessionId: Long? = null
        val state = _uiState.value
        val title = state.title.trim()
        val tagName = state.tagName.trim()
        val description = ""

        if (title.isBlank() || tagName.isBlank()) {
            _error.value = "Title and Skill are required"
            _completionState.value = FlowCompletionState.PreCommitFailure
            return
        }

        val realDurationMs = state.stopwatch.elapsedMs.coerceAtLeast(0L)
        if ((endMode != FlowEndAction.CONTINUE_ARC || state.originPlanId != null) && isZeroDuration(realDurationMs)) {
            _error.value = "Start the timer before saving."
            _completionState.value = FlowCompletionState.PreCommitFailure
            return
        }

        _error.value = null
        if (endMode != FlowEndAction.CONTINUE_ARC) {
            _pendingArcIdeaContinuation.value = null
        }

        try {
            val sessionEnd = System.currentTimeMillis()
            val completionActiveIntervals = currentActiveIntervals(sessionEnd)
            val activeIntervalJson = FlowActiveIntervalCodec.encode(completionActiveIntervals)
            val sessionStart = completionActiveIntervals.firstOrNull()?.startTimeMs
                ?: (sessionEnd - realDurationMs).coerceAtLeast(0L)

            val tagId = tagRepository.getOrCreateTagId(tagName)
            val isSoft = state.isSoftMode

            val movementRead = readMovementForCompletionIfEligible(state, completionActiveIntervals)

            var localArc = arcState
            if (localArc != null && isArcExpired(sessionStart, localArc)) {
                updateQueue(FlowQueue())
                clearArcPersisted()
                localArc = null
                arcState = null
                syncArcUi()
            }

            val arcIdForSummary: Long? = localArc?.arcId
            val isInExistingArc = localArc != null

            val chain = localArc?.takeUnless { usesBaseArcReward(isSoft, it.sessionCountInArc) }
            val score = state.completedScore(localArc, movementRead.movementPoints)
            val surgeSucceeded = state.surgePlannedMs?.let { realDurationMs <= it } == true
            val nextMultiplier = chain?.let { nextArcMultiplier(it.multiplier, realDurationMs) }
                ?: ArcRuntimeState.BASE_MULTIPLIER
            val arcId = localArc?.arcId ?: System.currentTimeMillis()
            val session = SessionEntity(
                title = title, description = description, tagId = tagId, originPlanId = state.originPlanId,
                startTime = sessionStart, endTime = sessionEnd, durationMs = realDurationMs,
                activeIntervalJson = activeIntervalJson, surgePlannedMs = state.surgePlannedMs.takeIf { state.isSurgeOn && !isSoft },
                surgePoints = score.surge?.compositePoints ?: 0, scyraPoints = score.finalPoints, mode = state.mode,
                arcId = arcId, arcIndex = (localArc?.sessionCountInArc ?: 0) + 1,
                arcMultiplierUsed = score.reward.arcMultiplier, arcBonusPoints = score.reward.arcBonusPoints.toInt()
            )
            val insertedId = sessionRepository.addSessionAndPromoteChronicle(
                completingFlowInstanceId, session, state.originPulseId, score,
                completionSnapshot(state, movementRead, sessionStart, sessionEnd, activeIntervalJson, score)
            )
            committedSessionId = insertedId
            _completionState.value = FlowCompletionState.CoreCommitted(insertedId)

            val startingArc = localArc == null && !isSoft && endMode == FlowEndAction.CONTINUE_ARC
            if (localArc == null) {
                val first = ArcRuntimeState.afterFirstFlow(arcId, sessionStart, sessionEnd, isSoft)
                if (startingArc) {
                    arcPrefs.clearRecentlyEnded()
                    arcState = first
                    arcPrefs.save(first)
                    syncArcUi()
                } else {
                    arcContinuationLifecycle.completeArc(first, sessionEnd)
                }
            } else {
                val previous = ArcPauseTiming.endPause(localArc, sessionEnd)
                val count = previous.sessionCountInArc + 1
                val next = if (isSoft) previous.afterCompletedSoftFlow(sessionEnd) else previous.copy(
                    isPending = count < 2, multiplier = nextMultiplier, progressMs = 0L,
                    lastSessionEndTimeMs = sessionEnd, sessionCountInArc = count
                )
                arcState = next
                arcPrefs.save(next)
                syncArcUi()
            }

            if (isInExistingArc && endMode == FlowEndAction.CONTINUE_ARC) {
                when (persistPlannedStepAdvanceAfterSave()) {
                    PlannedArcAdvanceResult.Advanced -> arcPrefs.savePlannedFlowHandoff(
                        ArcPrefs.PlannedFlowHandoff.NEXT_PLANNED_STEP
                    )
                    PlannedArcAdvanceResult.Completed -> arcPrefs.savePlannedFlowHandoff(
                        ArcPrefs.PlannedFlowHandoff.BLANK_ARC_CONTINUATION
                    )
                    PlannedArcAdvanceResult.NotPlannedArc -> Unit
                }
            }

            val shellReward = try {
                shellRewardOrchestrator.onSessionCompleted(session.copy(id = insertedId))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // Objectives run after the currency transaction. Recover a committed receipt
                // if that later operation failed, otherwise the durable retry remains pending.
                shellRewardOrchestrator.creditedReward(insertedId)
            }
            val baseReward = FlowRewardUiModel(
                score = score, sessionId = insertedId, journey = tagName, movementSteps = movementRead.steps,
                movementPending = movementRead.status.awaitsMovement(),
                arcNextMultiplier = arcState?.multiplier?.takeIf { endMode == FlowEndAction.CONTINUE_ARC },
                shellCreditPending = shellReward == null,
                shellPearlsEarned = shellReward?.pearlsEarned ?: 0,
                shellPebblesEarned = shellReward?.pebblesEarned ?: 0,
                shellStillwaterUnits = shellReward?.stillwaterUnits ?: 0,
                shellGrantedFindIds = shellReward?.grantedFindIds.orEmpty(),
                shellDiscoveryIds = shellReward?.discoveryIds.orEmpty(),
                shellBadgeIds = shellReward?.badgeIds.orEmpty()
            )

            val resolvedEndMode = resolveFlowEndMode(
                requested = endMode,
                isSoftMode = state.isSoftMode,
                isInArc = isInExistingArc
            )

            when (resolvedEndMode) {
                FlowEndAction.COMPLETE_ARC -> {
                    clearQueueAfterCompletion()
                    if (activeArcRunRepository.getActiveArcRunOnce() != null) {
                        arcPrefs.savePlannedFlowHandoff(
                            ArcPrefs.PlannedFlowHandoff.COMPLETED_ARC_EXIT
                        )
                    }
                    if (!state.isSoftMode && state.isSurgeOn && state.surgePlannedMs != null) {
                        if (surgeSucceeded) {
                            surgeHapticsManager.playCompletedSuccess()
                        } else {
                            surgeHapticsManager.playCompletedFail()
                        }
                    }

                    val arcId = arcIdForSummary
                    val summary = if (arcId != null) {
                        val arcSessions = sessionRepository.getSessionsForArc(arcId)
                        if (arcSessions.isNotEmpty()) {
                            ArcSummaryUiModel(
                                totalSessions = arcSessions.size,
                                totalDurationMs = arcSessions.sumOf { it.durationMs },
                                totalFinalPoints = arcSessions.sumOf { it.scyraPoints },
                                totalArcBonusPoints = arcSessions.sumOf { it.arcBonusPoints },
                                peakMultiplier = arcSessions.mapNotNull { it.arcMultiplierUsed }
                                    .maxOrNull() ?: 1.0,
                                shellSummary = shellRewardEventRecorder.summaryForArc(arcId),
                                landRewardsPending = landArcFinalizer.isPending(arcId),
                                arcId = arcId
                            )
                        } else {
                            null
                        }
                    } else {
                        null
                    }

                    _lastReward.value = baseReward.copy(arcSummary = summary)
                    if (summary?.landRewardsPending == true && arcId != null) observeFinalLandSummary(arcId)
                    _flowExit.value = FlowExit.AfterReward
                    _awaitingNextFlowAfterContinue.value = false

                    arcState?.let { completedArc ->
                        arcContinuationLifecycle.completeArc(completedArc, sessionEnd)
                    } ?: clearArcPersisted()
                    arcState = null

                    baseStartTimeMs = null
                    accumulatedBeforeStartMs = 0L
                    activeIntervals.clear()
                    activeIntervalStartMs = null
                    _uiState.update {
                        it.copy(
                            stopwatch = StopwatchState(
                                isRunning = false,
                                elapsedMs = 0L
                            ),
                            plannedArcTitle = null,
                            plannedArcStepIndex = null,
                            plannedArcTotalSteps = null
                        )
                    }

                    stopTicker()
                    syncArcUi()

                    aliveFlowServiceController.stop()
                    clearOngoing()
                    activeArcRunRepository.clear()
                    ongoingCreatedAtMs = System.currentTimeMillis()
                    currentFlowInstanceId = UUID.randomUUID().toString()
                }

                FlowEndAction.SAVE_FLOW -> {
                    if (!state.isSoftMode && state.isSurgeOn && state.surgePlannedMs != null) {
                        if (surgeSucceeded) {
                            surgeHapticsManager.playCompletedSuccess()
                        } else {
                            surgeHapticsManager.playCompletedFail()
                        }
                    }

                    _lastReward.value = baseReward
                    if (endMode == FlowEndAction.CONTINUE_ARC) stageQueueContinuation(queuedId)
                    else clearQueueAfterCompletion()
                    val hasNext = reminderRequest.accepted.value || _queue.value.nextId != null
                    _flowExit.value = if (hasNext) FlowExit.None else FlowExit.AfterReward
                    _awaitingNextFlowAfterContinue.value = hasNext

                    if (!state.isSoftMode && arcState != null) {
                        saveRecentlyEndedArcSnapshot(
                            state = arcState,
                            endedAtMs = sessionEnd
                        )

                        clearArcPersisted()
                        arcState = null
                    }

                    baseStartTimeMs = null
                    accumulatedBeforeStartMs = 0L
                    activeIntervals.clear()
                    activeIntervalStartMs = null
                    _uiState.update {
                        it.copy(
                            stopwatch = StopwatchState(
                                isRunning = false,
                                elapsedMs = 0L
                            ),
                            plannedArcTitle = null,
                            plannedArcStepIndex = null,
                            plannedArcTotalSteps = null
                        )
                    }

                    stopTicker()
                    syncArcUi()

                    aliveFlowServiceController.stop()
                    clearOngoing()
                    if (!state.isSoftMode) {
                        activeArcRunRepository.clear()
                    }
                    ongoingCreatedAtMs = System.currentTimeMillis()
                    currentFlowInstanceId = UUID.randomUUID().toString()
                }

                FlowEndAction.CONTINUE_ARC -> {
                    if (!startingArc && !state.isSoftMode && state.isSurgeOn && state.surgePlannedMs != null) {
                        if (surgeSucceeded) {
                            surgeHapticsManager.playCompletedSuccess()
                        } else {
                            surgeHapticsManager.playCompletedFail()
                        }
                    }

                    _lastReward.value = baseReward
                    _awaitingNextFlowAfterContinue.value = true
                    _flowExit.value = FlowExit.None
                    stageQueueContinuation(queuedId)
                    queueArcIdeaContinuationPromptIfNeeded(insertedId, state)

                    baseStartTimeMs = null
                    accumulatedBeforeStartMs = 0L
                    activeIntervals.clear()
                    activeIntervalStartMs = null
                    if (!startingArc) _uiState.update {
                        it.copy(
                            stopwatch = StopwatchState(
                                isRunning = false,
                                elapsedMs = 0L
                            )
                        )
                    }

                    stopTicker()
                    syncArcUi()

                    aliveFlowServiceController.stop()
                    clearOngoing()
                }
            }
            queueCompletionQuestions(insertedId,
                continueArc = _queue.value.nextId != null || reminderRequest.accepted.value || resolvedEndMode == FlowEndAction.CONTINUE_ARC)
            _completionState.value = FlowCompletionState.Completed(insertedId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            _error.value = e.message ?: "Failed to save session"
            val durableSessionId = committedSessionId
                ?: sessionRepository.findCreatedSession(completingFlowInstanceId)
            _completionState.value = durableSessionId?.let(FlowCompletionState::CoreCommitted)
                ?: FlowCompletionState.PreCommitFailure
        }
    }

    private suspend fun advancePlannedArcAfterCompletedSession(
        continuationOrigin: PendingArcIdeaContinuation?
    ): PlannedArcAdvanceResult {
        val activeRun = activeArcRunRepository.getActiveArcRunOnce()
            ?: return PlannedArcAdvanceResult.NotPlannedArc
        val displayedStepIndex = _uiState.value.plannedArcStepIndex
        val persistedAlreadyAdvanced = isPlannedRunAlreadyAdvanced(
            activeStepIndex = activeRun.currentStepIndex,
            displayedStepIndex = displayedStepIndex,
            plannedHandoff = arcPrefs.loadPlannedFlowHandoff()
        )
        val nextIndex = if (persistedAlreadyAdvanced) {
            activeRun.currentStepIndex
        } else {
            activeRun.currentStepIndex + 1
        }

        if (!persistedAlreadyAdvanced && plannedArcAdvanceResult(
                activeRun.currentStepIndex,
                activeRun.totalSteps
            ) ==
            PlannedArcAdvanceResult.Completed
        ) {
            activeArcRunRepository.clear()
            return PlannedArcAdvanceResult.Completed
        }

        val nextStep = arcPlanRepository
            .getStepsForArcPlanOnce(activeRun.arcPlanId)
            .sortedBy { it.orderIndex }
            .getOrNull(nextIndex)
            ?: run {
                // A malformed or edited plan must not leave a completed step resumable.
                activeArcRunRepository.clear()
                return PlannedArcAdvanceResult.Completed
            }

        val tagNameById = tagRepository.getAllTags()
            .firstOrNull()
            .orEmpty()
            .associate { it.id to it.name }
        val nextTagName = nextStep.tagIdSnapshot
            ?.let { tagId -> tagNameById[tagId] }
            .orEmpty()

        if (!persistedAlreadyAdvanced) {
            activeArcRunRepository.updateCurrentStep(
                currentStepIndex = nextIndex,
                currentStepTitle = nextStep.titleSnapshot,
                currentTagName = nextTagName,
                currentIsSoftMode = nextStep.isSoftModeSnapshot
            )
        }

        ongoingCreatedAtMs = System.currentTimeMillis()
        currentFlowInstanceId = UUID.randomUUID().toString()

        baseStartTimeMs = null
        accumulatedBeforeStartMs = 0L
        activeIntervals.clear()
        activeIntervalStartMs = null
        stopTicker()
        aliveFlowServiceController.stop()

        _uiState.update { old ->
            old.copy(
                title = nextStep.titleSnapshot,
                description = "",
                tagName = nextTagName,
                stopwatch = StopwatchState(isRunning = false, elapsedMs = 0L),
                isInFlowMode = false,
                mode = nextStep.mode,
                isSurgeOn = !nextStep.isSoftModeSnapshot && nextStep.launchWithSurgeSnapshot,
                surgePlannedMs = if (
                    !nextStep.isSoftModeSnapshot &&
                    nextStep.launchWithSurgeSnapshot &&
                    nextStep.targetMinutesSnapshot != null
                ) {
                    nextStep.targetMinutesSnapshot * 60_000L
                } else {
                    null
                },
                plannedArcTitle = activeRun.arcTitle,
                plannedArcStepIndex = nextIndex,
                plannedArcTotalSteps = activeRun.totalSteps,
                isInArc = arcState != null,
                arcIsPending = arcState?.isPending ?: false,
                arcMultiplier = arcState?.multiplier,
                arcProgressMs = arcState?.progressMs ?: 0L,
                arcNextIndex = arcState?.let { it.sessionCountInArc + 1 },
                arcGraceRemainingMs = null,
                arcPauseRemainingMs = null,
                originPlanId = null,
                originPlanKind = null,
                originPulseId = continuationOrigin?.pulseId,
                originPulseTitle = continuationOrigin?.pulseTitle,
                originPulseJourneyName = continuationOrigin?.pulseJourneyName
            )
        }

        if (nextStep.isSoftModeSnapshot) {
            enterSoftModePreservingArc()
        } else {
            saveOngoingNow()
        }
        return PlannedArcAdvanceResult.Advanced
    }

    /**
     * Durably marks a planned step complete before its reward is dismissed. UI hydration
     * is intentionally deferred; process recreation therefore resumes the next step,
     * while the live process continues to show the completed session's reward.
     */
    private suspend fun persistPlannedStepAdvanceAfterSave(): PlannedArcAdvanceResult {
        val activeRun = activeArcRunRepository.getActiveArcRunOnce()
            ?: return PlannedArcAdvanceResult.NotPlannedArc
        if (arcPrefs.loadPlannedFlowHandoff()?.isDetour == true) {
            return PlannedArcAdvanceResult.Advanced
        }
        val nextIndex = activeRun.currentStepIndex + 1
        if (nextIndex >= activeRun.totalSteps) {
            activeArcRunRepository.clear()
            return PlannedArcAdvanceResult.Completed
        }

        val nextStep = arcPlanRepository.getStepsForArcPlanOnce(activeRun.arcPlanId)
            .sortedBy { it.orderIndex }
            .getOrNull(nextIndex)
            ?: run {
                activeArcRunRepository.clear()
                return PlannedArcAdvanceResult.Completed
            }
        val tagNameById = tagRepository.getAllTags().firstOrNull().orEmpty()
            .associate { it.id to it.name }

        activeArcRunRepository.updateCurrentStep(
            currentStepIndex = nextIndex,
            currentStepTitle = nextStep.titleSnapshot,
            currentTagName = nextStep.tagIdSnapshot?.let(tagNameById::get).orEmpty(),
            currentIsSoftMode = nextStep.isSoftModeSnapshot
        )
        return PlannedArcAdvanceResult.Advanced
    }

    private fun isPlannedArcLaunch(): Boolean {
        return !plannedArcTitleOverride.isNullOrBlank() ||
                plannedArcStepIndexOverride != null ||
                plannedArcTotalStepsOverride != null
    }

    private suspend fun loadActiveArc(
        ongoing: OngoingSessionEntity?
    ): ArcRuntimeState? {
        val now = System.currentTimeMillis()

        val active = arcContinuationLifecycle.restoreStartTime(arcPrefs.load())
        if (active != null) {
            if (ongoing == null && isArcExpired(now, active)) {
                arcPrefs.clear()
                return null
            }

            return active
        }

        // Preview the saved candidate and its deadline before Start. Resolution at
        // Start still uses persisted timestamps and never renews the grace period.
        return arcContinuationLifecycle.restoreStartTime(arcPrefs.loadRecentlyEnded())
            ?.takeIf { !isArcExpired(now, it) }
    }

    private suspend fun saveRecentlyEndedArcSnapshot(
        state: ArcRuntimeState?,
        endedAtMs: Long
    ) {
        if (state == null) return

        arcPrefs.saveRecentlyEnded(
            state = state.copy(
                lastSessionEndTimeMs = endedAtMs,
                progressMs = 0L
            ),
            completedAtMs = endedAtMs
        )
    }

    fun consumeRecentlyResumedArcMessage() {
        _uiState.update {
            it.copy(recentlyResumedArcMessage = null)
        }
    }
}
