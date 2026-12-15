package com.kingkharnivore.skillz.ui.screen.flow

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import com.kingkharnivore.skillz.R
import com.kingkharnivore.skillz.model.FlowMode
import com.kingkharnivore.skillz.model.state.flow.FlowQueue
import com.kingkharnivore.skillz.model.state.flow.QueuedFlow
import com.kingkharnivore.skillz.ui.theme.SkillzTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FlowQueueRowsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun beginAndRemoveSitBesideTheFlowAndTargetThatItem() {
        val item = QueuedFlow(title = "Warm up", journey = "Music", mode = FlowMode.POWER)
        var begun: QueuedFlow? = null
        var removed: String? = null
        compose.setContent {
            SkillzTheme {
                FlowQueueRows(listOf(item), enabled = true, canBegin = true, onMove = { _, _ -> },
                    onDelete = { removed = it }, onBegin = { begun = it })
            }
        }

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val begin = compose.onNodeWithContentDescription(context.getString(R.string.flow_queue_begin_item, item.title))
        val remove = compose.onNodeWithContentDescription(context.getString(R.string.flow_queue_delete_item, item.title))
        val title = compose.onNodeWithText(item.title).fetchSemanticsNode().boundsInRoot
        for (button in listOf(begin, remove)) {
            val bounds = button.fetchSemanticsNode().boundsInRoot
            assertTrue(title.center.y in bounds.top..bounds.bottom)
        }
        begin.performClick()
        remove.performClick()
        compose.runOnIdle {
            assertEquals(item, begun)
            assertEquals(item.id, removed)
        }
    }

    @Test fun holdingFirstRowAndDraggingBelowThirdCommitsNewOrder() {
        val items = listOf("Warm up", "Write", "Practice").map {
            QueuedFlow(title = it, journey = "Music", mode = FlowMode.FLOW)
        }
        val queue = mutableStateOf(FlowQueue(items))
        compose.setContent {
            SkillzTheme {
                FlowQueueRows(queue.value.items, enabled = true, canBegin = true,
                    onMove = { id, index -> queue.value = queue.value.move(id, index) },
                    onDelete = {}, onBegin = {})
            }
        }

        val start = compose.onNodeWithText("Warm up").fetchSemanticsNode().boundsInRoot.center
        val end = compose.onNodeWithText("Practice").fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput {
            down(start)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveTo(start + Offset(0f, 1f))
            repeat(16) { i ->
                moveTo(Offset(start.x, start.y + (end.y - start.y + 8f) * (i + 1) / 16f), delayMillis = 35)
            }
            up()
        }
        compose.runOnIdle { assertEquals(listOf(items[1], items[2], items[0]), queue.value.items) }
    }
}
