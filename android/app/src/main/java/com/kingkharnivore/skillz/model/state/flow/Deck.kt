package com.kingkharnivore.skillz.model.state.flow

import java.util.UUID

internal data class Deck(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val flows: List<QueuedFlow> = emptyList()
) : java.io.Serializable

internal fun List<Deck>.matchingDecks(query: String): List<Deck> {
    val term = query.trim()
    return filter { it.name.contains(term, ignoreCase = true) }
        .sortedByDescending { it.name.startsWith(term, ignoreCase = true) }
}
