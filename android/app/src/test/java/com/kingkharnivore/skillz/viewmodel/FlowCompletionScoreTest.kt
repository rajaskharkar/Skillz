package com.kingkharnivore.skillz.viewmodel

import com.kingkharnivore.skillz.model.FlowMode
import com.kingkharnivore.skillz.model.state.flow.FlowUiState
import com.kingkharnivore.skillz.model.state.flow.StopwatchState
import com.kingkharnivore.skillz.ui.model.ArcRuntimeState
import org.junit.Assert.assertEquals
import org.junit.Test

class FlowCompletionScoreTest {
    @Test fun standalonePlannedAndQueuedDraftsUseOnlyActiveSurgeAndCompletedArcHistory() {
        val flow = FlowUiState(stopwatch = StopwatchState(elapsedMs = 580_000), surgePlannedMs = 600_000)
        val previous = ArcRuntimeState.afterFirstFlow(42, 1, 2, false).copy(multiplier = 1.8)
        for (draft in listOf(flow, flow.copy(originPlanId = 3), flow.copy(plannedArcStepIndex = 0),
            flow.copy(plannedArcStepIndex = 1, plannedArcTotalSteps = 2), flow.copy(originPulseId = 5))) {
            for (first in listOf(null, previous.copy(sessionCountInArc = 0))) {
                assertEquals(9, draft.completedScore(first, 0).finalPoints)
                assertEquals(18, draft.copy(isSurgeOn = true).completedScore(first, 0).finalPoints)
            }
            assertEquals(16, draft.completedScore(previous, 0).finalPoints)
            val surge = draft.copy(isSurgeOn = true)
            assertEquals(32, surge.completedScore(previous, 0).finalPoints)
            assertEquals(0, surge.copy(mode = FlowMode.SOFT).completedScore(previous, 7).finalPoints)
            assertEquals(48, surge.copy(mode = FlowMode.POWER).completedScore(previous, 7).finalPoints)
        }
    }
}
