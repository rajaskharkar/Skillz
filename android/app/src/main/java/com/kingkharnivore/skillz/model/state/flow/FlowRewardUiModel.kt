package com.kingkharnivore.skillz.model.state.flow

import com.kingkharnivore.skillz.model.FlowMode
import com.kingkharnivore.skillz.utils.score.FlowScore

data class FlowRewardUiModel(
    val score: FlowScore? = null, // An Arc-only summary has no session.
    val sessionId: Long? = null,
    val journey: String = "",
    val movementSteps: Long? = null,
    val movementPending: Boolean = false,
    val arcNextMultiplier: Double? = null,
    val shellCreditPending: Boolean = false,
    val shellPearlsEarned: Int = 0,
    val shellPebblesEarned: Int = 0,
    val shellStillwaterUnits: Long = 0L,
    val shellGrantedFindIds: List<String> = emptyList(),
    val shellDiscoveryIds: List<String> = emptyList(),
    val shellBadgeIds: List<String> = emptyList(),
    val arcSummary: ArcSummaryUiModel? = null,
    val isArcOnlySummary: Boolean = false
) {
    val isSoftSession get() = score?.mode == FlowMode.SOFT
    val minutes get() = ((score?.durationMs ?: 0L) / 60_000L).toInt()
}
