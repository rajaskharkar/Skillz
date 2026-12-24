package com.kingkharnivore.skillz.ui.screen.flow

import com.kingkharnivore.skillz.viewmodel.FlowExit
import org.junit.Assert.assertEquals
import org.junit.Test

class FlowCompletionControlsTest {
    @Test fun standaloneSoftHasOnlySaveControl() {
        assertEquals(
            FlowCompletionControls.StandaloneSoft,
            flowCompletionControls(isSoftMode = true, isArcLinked = false)
        )
    }

    @Test fun arcLinkedSoftHasArcActions() {
        assertEquals(
            FlowCompletionControls.ArcActions,
            flowCompletionControls(isSoftMode = true, isArcLinked = true)
        )
    }

    @Test fun regularArcFlowStillHasArcActions() {
        assertEquals(
            FlowCompletionControls.ArcActions,
            flowCompletionControls(isSoftMode = false, isArcLinked = true)
        )
    }

    @Test fun standaloneRegularKeepsRegularActions() {
        assertEquals(
            FlowCompletionControls.RegularActions,
            flowCompletionControls(isSoftMode = false, isArcLinked = false)
        )
    }

    @Test fun completingArcWaitsForRewardEvenWhenExitArrivesBeforeDatabaseResult() {
        assertEquals(false, shouldRecoverTerminalExit(FlowExit.AfterReward, hasReward = false))
        assertEquals(false, shouldRecoverTerminalExit(FlowExit.AfterReward, hasReward = true))
    }

    @Test fun restoredTerminalWithoutRewardSelectsRecoveredExit() {
        assertEquals(true, shouldRecoverTerminalExit(exit = FlowExit.Restored, hasReward = false))
    }

    @Test fun terminalWithLiveRewardDoesNotAutoExit() {
        assertEquals(false, shouldRecoverTerminalExit(exit = FlowExit.Restored, hasReward = true))
    }

    @Test fun acceptedReminderKeepsRecoveredTerminalFlowOpenForHandoff() {
        assertEquals(false, shouldRecoverTerminalExit(
            exit = FlowExit.Restored, hasReward = false, reminderAccepted = true))
    }

    @Test fun terminalShellEntryConsumesExit() {
        assertEquals(
            RewardShellEntry.ConsumeTerminalExit,
            rewardShellEntry(exitAfterReward = true)
        )
    }

    @Test fun continuationShellEntryPreservesHandoff() {
        assertEquals(
            RewardShellEntry.PreserveContinuation,
            rewardShellEntry(exitAfterReward = false)
        )
    }

    @Test fun terminalShellEntryRemovesCompletedFlowDestination() {
        assertEquals(
            ShellNavigationMode.RemoveCompletedFlow,
            shellNavigationMode(RewardShellEntry.ConsumeTerminalExit)
        )
    }

    @Test fun continuationShellEntryPreservesPreparedFlowDestination() {
        assertEquals(
            ShellNavigationMode.PreservePreparedFlow,
            shellNavigationMode(RewardShellEntry.PreserveContinuation)
        )
    }

    @Test fun continueArcDependsOnlyOnTitleJourneyAndSavingState() {
        assertEquals(true, canContinueArc("Flow", "Journey", isSaving = false))
        assertEquals(false, canContinueArc("", "Journey", isSaving = false))
        assertEquals(false, canContinueArc("Flow", "", isSaving = false))
        assertEquals(false, canContinueArc("Flow", "Journey", isSaving = true))
    }
}
