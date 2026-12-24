package com.kingkharnivore.skillz.model.state.flow

import com.kingkharnivore.skillz.BuildConfig
import com.kingkharnivore.skillz.model.FlowMode
import com.kingkharnivore.skillz.ui.model.ArcRuntimeState

data class FlowUiState(
    val title: String = "",
    val description: String = "",
    val tagName: String = "",
    val stopwatch: StopwatchState = StopwatchState(),
    val isInFlowMode: Boolean = false,
    val mode: FlowMode = FlowMode.FLOW,
    val isSurgeOn: Boolean = false,
    val surgePlannedMs: Long? = null,
    val showScoreUi: Boolean = BuildConfig.SHOW_SCORE,
    val calmMode: Boolean = false,
    val isInArc: Boolean = false,
    val arcIsPending: Boolean = false,
    val arcMultiplier: Double? = null,
    val arcProgressMs: Long = 0L,
    val arcNextIndex: Int? = null,
    val arcGraceRemainingMs: Long? = null,
    val arcPauseRemainingMs: Long? = null,
    val recentlyResumedArcMessage: String? = null,
    val plannedArcTitle: String? = null,
    val plannedArcStepIndex: Int? = null,
    val plannedArcTotalSteps: Int? = null,
    val originPulseId: Long? = null,
    val originPulseTitle: String? = null,
    val originPulseJourneyName: String? = null,
    val healthEnabledAtStart: Boolean = false,
    val healthPermissionGrantedAtStart: Boolean = false,
    val movementBonusEligibleAtStart: Boolean = false,
    val originPlanId: Long? = null,
    // Derived from the linked activity when restoring a draft; no database column is needed.
    val originPlanKind: String? = null
) {
    val isSoftMode: Boolean get() = mode == FlowMode.SOFT
    val displayedArcMultiplier: Double?
        get() = arcMultiplier?.let { if (isSoftMode) ArcRuntimeState.BASE_MULTIPLIER else it }
    val isModeLocked: Boolean get() = isInFlowMode || stopwatch.isRunning || stopwatch.elapsedMs > 0L

    internal fun withMode(selected: FlowMode): FlowUiState =
        if (selected == FlowMode.SOFT) copy(mode = selected, isSurgeOn = false, surgePlannedMs = null)
        else copy(mode = selected)
}
