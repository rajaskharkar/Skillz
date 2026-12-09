package com.kingkharnivore.skillz.ui.screen.flow

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.kingkharnivore.skillz.data.model.entity.HorizonKind
import com.kingkharnivore.skillz.ui.theme.SkillzTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RepeatedFlowDialogUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun allChoicesAreDisabledDuringSaveAndReturnTheSelectedOutcome() {
        val saving = mutableStateOf(true)
        val answers = mutableListOf<String?>()
        compose.setContent { SkillzTheme {
            RepeatedFlowDialog(saving.value, hasError = false, onAnswer = { answers += it })
        } }
        compose.onNodeWithText("You have been doing this Flow multiple times, would you like to add this as a Habit or a Plan?")
            .assertIsDisplayed()
        listOf("Yes, add a new Habit", "Yes, add a new Plan", "Skip").forEach {
            compose.onNodeWithText(it).assertIsNotEnabled()
        }
        compose.runOnIdle { saving.value = false }
        compose.onNodeWithText("Yes, add a new Habit").performClick()
        compose.onNodeWithText("Yes, add a new Plan").performClick()
        compose.onNodeWithText("Skip").performClick()
        compose.runOnIdle { assertEquals(listOf(HorizonKind.HABIT, HorizonKind.PLAN, null), answers) }
    }

    @Test fun failureExplainsThatFlowIsSavedAndAllowsRetryOrSkip() {
        compose.setContent { SkillzTheme {
            RepeatedFlowDialog(saving = false, hasError = true, onAnswer = {})
        } }
        compose.onNodeWithText("Unable to create this activity. Your Flow is saved. Please try again or skip.")
            .assertIsDisplayed()
        compose.onNodeWithText("Yes, add a new Habit").assertIsEnabled()
        compose.onNodeWithText("Yes, add a new Plan").assertIsEnabled()
        compose.onNodeWithText("Skip").assertIsEnabled()
    }

    @Test fun choicesRemainReachableWithLargeText() {
        compose.setContent { SkillzTheme {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                RepeatedFlowDialog(saving = false, hasError = true, onAnswer = {})
            }
        } }
        compose.onNodeWithText("Yes, add a new Habit").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Yes, add a new Plan").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Skip").assertIsDisplayed()
    }

    @Test fun backSkipsOnlyWhenNoSaveIsInProgress() {
        val saving = mutableStateOf(true)
        val answers = mutableListOf<String?>()
        compose.setContent { SkillzTheme {
            RepeatedFlowDialog(saving.value, hasError = false, onAnswer = { answers += it })
        } }
        compose.onNodeWithText("Skip").assertIsDisplayed()
        pressBackInDialog()
        compose.runOnIdle {
            assertEquals(emptyList<String?>(), answers)
            saving.value = false
        }
        compose.waitForIdle()
        pressBackInDialog()
        compose.runOnIdle { assertEquals(listOf<String?>(null), answers) }
    }

    private fun pressBackInDialog() {
        androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.isRoot())
            .inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog())
            .perform(androidx.test.espresso.action.ViewActions.pressBack())
    }
}
