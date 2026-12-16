package com.kingkharnivore.skillz.ui.screen.flow.reward

import android.graphics.Bitmap
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.kingkharnivore.skillz.model.state.flow.FlowRewardUiModel
import com.kingkharnivore.skillz.ui.theme.SkillzTheme
import com.kingkharnivore.skillz.utils.score.ScoreCalculator
import com.kingkharnivore.skillz.model.FlowMode
import java.io.File
import org.junit.Rule
import org.junit.Test

class FlowRewardBreakdownUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun softFlowShowsEarnedDrops() {
        showSoftReward(drops = 125L)

        compose.onNodeWithText("+125 Drops").assertIsDisplayed()
    }

    @Test fun softFlowShowsZeroDrops() {
        showSoftReward(drops = 0L)

        compose.onNodeWithText("+0 Drops").assertIsDisplayed()
    }

    private fun showSoftReward(drops: Long) {
        compose.setContent {
            SkillzTheme(darkTheme = false, dynamicColor = false) {
                Surface(Modifier.width(360.dp).padding(16.dp)) {
                    SoftSessionRewardContent(
                        r = FlowRewardUiModel(
                            score = ScoreCalculator.complete(120_000, FlowMode.SOFT),
                            shellStillwaterUnits = drops
                        )
                    )
                }
            }
        }
    }

    @Test fun surgeAndArcDisplayTheAwardedComponents() {
        show(FlowRewardUiModel(ScoreCalculator.complete(580_000, surgeTargetMs = 600_000, arcMultiplier = 1.8),
            journey = "Piano", shellPearlsEarned = 32))
        compose.onNodeWithText("32 Pearls carried into The Shell.").assertIsDisplayed()
        screenshot("surge-arc")
        compose.onNodeWithText("Surge · 1.85×").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Arc · 1.8×").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("+14").assertIsDisplayed()
        compose.onNodeWithText("How you earned this").performScrollTo().performClick()
        compose.onNodeWithText("Arc boosts the subtotal", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Hide details").performScrollTo().performClick()
        compose.onNodeWithText("Arc boosts the subtotal", substring = true).assertDoesNotExist()
    }

    @Test fun milestonesCanBeInspectedAndDiscoveryCanBeSwiped() {
        show(FlowRewardUiModel(ScoreCalculator.complete(1_800_000), shellPearlsEarned = 55))
        compose.onNodeWithText("Base Flow").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("+25").assertExists()
        compose.onNodeWithText("How you earned this").performScrollTo().performClick()
        compose.onNodeWithText("30-minute milestone").performScrollTo().assertIsDisplayed()
        screenshot("milestones")
        compose.onNode(hasScrollToIndexAction()).performTouchInput { swipeLeft() }
        compose.onNodeWithText("2 of 2", substring = true).assertExists()
    }

    @Test fun pendingAndCalmModeTellDifferentStories() {
        show(FlowRewardUiModel(ScoreCalculator.complete(580_000, surgeTargetMs = 600_000),
            shellCreditPending = true, movementPending = true))
        compose.onNodeWithText("Shell rewards pending.").assertIsDisplayed()
        compose.onNodeWithText("Waiting for movement data.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Pearls carried", substring = true).assertDoesNotExist()
    }

    @Test fun powerShowsMilestonesBeforePowerAndArcAndExplainsTheUnroundedSubtotal() {
        val score = ScoreCalculator.complete(3_600_000, FlowMode.POWER, arcMultiplier = 1.8)
        show(FlowRewardUiModel(score, shellPearlsEarned = 392, shellPebblesEarned = 392))
        val rows = listOf("Base Flow" to "60", "Time milestones" to "+85", "Power · 1.5×" to "+73",
            "Before Arc (unrounded)" to "217.5", "Arc · 1.8×" to "+174", "Total earned" to "392")
        val positions = rows.map { (label, value) ->
            compose.onNode(hasText(label) and hasText(value)).fetchSemanticsNode().positionInRoot.y
        }
        check(positions.zipWithNext().all { (first, next) -> first < next })
        compose.onNodeWithText("Total earned").performScrollTo().assertIsDisplayed()
        screenshot("power-milestones")
        compose.onNodeWithText("How you earned this").performScrollTo().performClick()
        for ((minute, points) in listOf(10 to 5, 30 to 15, 60 to 50)) {
            compose.onNode(hasText("$minute-minute milestone") and hasText("+$points"))
                .performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun calmPowerHidesScoreAndMultipliersFromSemantics() {
        val score = ScoreCalculator.complete(600_000, FlowMode.POWER, 600_000, 7, 1.8)
        show(FlowRewardUiModel(score, shellPearlsEarned = score.finalPoints, shellPebblesEarned = score.finalPoints), calm = true)
        compose.onNodeWithText("Scyra Points", substring = true, ignoreCase = true).assertDoesNotExist()
        compose.onNodeWithContentDescription(score.finalPoints.toString(), substring = true).assertDoesNotExist()
        compose.onNodeWithText("Power ·", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Time milestones").assertDoesNotExist()
        compose.onNodeWithText("Arc ·", substring = true).assertDoesNotExist()
        screenshot("calm-power")
    }

    @Test fun largePowerScoreAndJourneyRemainReachableOnANarrowDarkCard() {
        val score = ScoreCalculator.complete(37 * 60_000L, FlowMode.POWER, 37 * 60_000L,
            movementPoints = 123_456_700, arcMultiplier = 1.1)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                SkillzTheme(darkTheme = true, dynamicColor = false) {
                    Surface(Modifier.width(300.dp)) {
                        SessionRewardContent(FlowRewardUiModel(score, journey = "Practice for the winter performance",
                            shellPearlsEarned = score.finalPoints, shellPebblesEarned = score.finalPoints), calmMode = false)
                    }
                }
            }
        }
        compose.onAllNodesWithText("123,456,843").onFirst().performScrollTo().assertIsDisplayed()
        screenshot("power-large-type")
        compose.onNodeWithText("Practice for the winter performance").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Total earned").performScrollTo().assertIsDisplayed()
    }

    private fun show(reward: FlowRewardUiModel, calm: Boolean = false) {
        compose.setContent {
            SkillzTheme(darkTheme = false, dynamicColor = false) {
                Surface(Modifier.width(360.dp).padding(8.dp)) { SessionRewardContent(reward, calm) }
            }
        }
    }

    private fun screenshot(name: String) {
        val folder = InstrumentationRegistry.getInstrumentation().targetContext
            .getExternalFilesDir("flow-rewards")!!.apply { mkdirs() }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(folder, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
