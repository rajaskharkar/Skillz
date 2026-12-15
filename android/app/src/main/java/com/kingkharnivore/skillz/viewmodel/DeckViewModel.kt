package com.kingkharnivore.skillz.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kingkharnivore.skillz.data.model.dao.SavedDeckRow
import com.kingkharnivore.skillz.data.model.dao.DeckDao
import com.kingkharnivore.skillz.data.model.entity.DeckEntity
import com.kingkharnivore.skillz.data.model.entity.DeckFlowEntity
import com.kingkharnivore.skillz.data.repository.FlowPlanRepository
import com.kingkharnivore.skillz.data.repository.JourneyRepository
import com.kingkharnivore.skillz.data.repository.shell.IdeaGroveRepository
import com.kingkharnivore.skillz.model.state.flow.QueuedFlow
import dagger.hilt.android.lifecycle.HiltViewModel
import com.kingkharnivore.skillz.model.state.flow.Deck
import com.kingkharnivore.skillz.data.model.entity.FlowPlanEntity
import com.kingkharnivore.skillz.data.model.entity.TagEntity
import com.kingkharnivore.skillz.model.state.ideagrove.IdeaGroveItemUiModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

internal data class DeckActivityCatalog(
    val plans: List<FlowPlanEntity>,
    val tags: List<TagEntity>,
    val ideas: List<IdeaGroveItemUiModel>
)

@HiltViewModel
internal class DeckViewModel @Inject constructor(
    private val dao: DeckDao,
    plans: FlowPlanRepository,
    journeys: JourneyRepository,
    ideas: IdeaGroveRepository
) : ViewModel() {
    val decks = dao.observeRows().map { rows ->
        rows.groupBy { it.deckId }.map { (id, entries) ->
            Deck(id, entries.first().name, entries.map {
                QueuedFlow(it.id, it.title, it.journey, it.mode, it.activityId, it.activityKind)
            })
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val catalog = combine(
        plans.getActiveFlowPlans(), journeys.getAllTags(), ideas.observeIdeaGroveItems(), ::DeckActivityCatalog
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun Deck.savedRows() = flows.map {
        SavedDeckRow(id, name, it.id, it.title, it.journey, it.mode, it.activityId, it.activityKind)
    }

    suspend fun isCurrent(deck: Deck) = dao.rowsForDeck(deck.id) == deck.savedRows()

    suspend fun delete(deck: Deck) = dao.delete(deck.id, deck.savedRows())

    suspend fun save(original: Deck, deck: Deck): Boolean {
        return dao.save(DeckEntity(deck.id, deck.name.trim()), deck.flows.mapIndexed { index, flow ->
            DeckFlowEntity(deck.id, index, flow.id, flow.title, flow.journey, flow.mode, flow.activityId, flow.activityKind)
        }, original.savedRows())
    }
}
