package com.kingkharnivore.skillz.model.state.flow

import com.kingkharnivore.skillz.data.model.entity.HorizonKind
import com.kingkharnivore.skillz.model.FlowMode
import java.util.UUID

internal data class QueuedFlow(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val journey: String,
    val mode: FlowMode,
    val activityId: Long? = null,
    val activityKind: String? = null
) {
    fun canImportInto(state: FlowUiState) =
        mode == state.mode || (!state.stopwatch.isRunning && state.stopwatch.elapsedMs == 0L)

    fun applyTo(state: FlowUiState): FlowUiState {
        val idea = activityKind == HorizonKind.IDEA && activityId != null
        return state.copy(
            title = title, tagName = journey, mode = mode,
            originPlanId = activityId.takeUnless { idea }, originPlanKind = activityKind.takeUnless { idea },
            originPulseId = activityId.takeIf { idea },
            originPulseTitle = title.takeIf { idea }, originPulseJourneyName = journey.takeIf { idea },
            isSurgeOn = mode != FlowMode.SOFT && state.isSurgeOn,
            surgePlannedMs = state.surgePlannedMs.takeUnless { mode == FlowMode.SOFT }
        )
    }
}

internal data class FlowQueue(
    val items: List<QueuedFlow> = emptyList(),
    val launched: QueuedFlow? = null,
    val launchedFlowId: String? = null,
    val nextId: String? = null
) {
    fun add(item: QueuedFlow, atTop: Boolean = false) =
        copy(items = if (atTop) listOf(item) + items else items + item)

    fun move(id: String, index: Int): FlowQueue {
        val from = items.indexOfFirst { it.id == id }
        if (from < 0 || index !in items.indices || from == index) return this
        return copy(items = items.toMutableList().apply { add(index, removeAt(from)) })
    }

    fun consume(item: QueuedFlow, flowId: String) = copy(
        items = items.filterNot { it.id == item.id }, launched = item, launchedFlowId = flowId, nextId = null
    )

    fun afterEdit(flowId: String, state: FlowUiState): FlowQueue {
        val original = launched ?: return this
        if (flowId != launchedFlowId || (original.title == state.title && original.journey == state.tagName)) return this
        return copy(items = listOf(original) + items, launched = null, launchedFlowId = null)
    }
}
