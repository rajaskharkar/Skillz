package com.kingkharnivore.skillz.model.state.flow

import com.kingkharnivore.skillz.model.FlowMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowUiStateTest {
    @Test fun switchingFromSoftBackToRegularBeforeStartingPreservesArcMultiplier() {
        val original = FlowUiState(isInArc = true, arcMultiplier = 1.8, arcNextIndex = 6)
        var draft = original
        repeat(3) {
            val soft = draft.withMode(FlowMode.SOFT)
            assertEquals(1.0, soft.displayedArcMultiplier!!, 0.0)
            assertEquals(1.8, soft.arcMultiplier!!, 0.0)

            draft = soft.withMode(FlowMode.FLOW)
            assertEquals(original, draft)
            assertEquals(1.8, draft.displayedArcMultiplier!!, 0.0)
            assertTrue(draft.requiresSoftArcConfirmation())
        }
    }
}
