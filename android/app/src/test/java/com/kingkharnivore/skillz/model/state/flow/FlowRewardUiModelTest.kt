package com.kingkharnivore.skillz.model.state.flow

import org.junit.Assert.assertTrue
import org.junit.Test

class FlowRewardUiModelTest {
    @Test
    fun softRewardRemainsSelfDescribingWhenDraftModeChanges() {
        val completedReward = FlowRewardUiModel(
            score = com.kingkharnivore.skillz.utils.score.ScoreCalculator.complete(
                12 * 60_000L, com.kingkharnivore.skillz.model.FlowMode.SOFT)

        )

        // Reward rendering reads this immutable completion metadata, not FlowUiState.
        assertTrue(completedReward.isSoftSession)
    }
}
