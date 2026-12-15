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
) : java.io.Serializable {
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

internal fun FlowUiState.toQueuedFlow(id: String = UUID.randomUUID().toString()) = QueuedFlow(
    id = id, title = title.trim(), journey = tagName.trim(), mode = mode,
    activityId = originPlanId ?: originPulseId,
    activityKind = originPlanKind ?: HorizonKind.IDEA.takeIf { originPulseId != null }
)

internal data class FlowQueue(
    val items: List<QueuedFlow> = emptyList(),
    val launched: QueuedFlow? = null,
    val launchedFlowId: String? = null,
    val nextId: String? = null
) {
    fun add(item: QueuedFlow, atTop: Boolean = false) =
        copy(items = if (atTop) listOf(item) + items else items + item)

    fun addDeck(entries: List<QueuedFlow>, atTop: Boolean): FlowQueue {
        val copies = entries.map { it.copy(id = UUID.randomUUID().toString()) }
        return copy(items = if (atTop) copies + items else items + copies)
    }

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
