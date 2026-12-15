package com.kingkharnivore.skillz.data.model.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.kingkharnivore.skillz.data.model.entity.DeckEntity
import com.kingkharnivore.skillz.data.model.entity.DeckFlowEntity
import com.kingkharnivore.skillz.model.FlowMode
import kotlinx.coroutines.flow.Flow

data class SavedDeckRow(
    val deckId: String, val name: String, val id: String, val title: String,
    val journey: String, val mode: FlowMode, val activityId: Long?, val activityKind: String?
)

// Resolve live source links while preserving the saved title, Journey and Flow type.
private const val DECK_ROWS = """
        SELECT d.id AS deckId, d.name, f.id, f.title, f.journey, f.mode,
               COALESCE(p.id, i.id) AS activityId,
               CASE WHEN p.id IS NOT NULL OR i.id IS NOT NULL THEN f.activityKind END AS activityKind
        FROM decks d JOIN deck_flows f ON d.id = f.deckId
        LEFT JOIN flow_plans p ON p.id = f.activityId AND p.kind = f.activityKind
            AND p.archived = 0 AND p.completedAt IS NULL
        LEFT JOIN pulses i ON i.id = f.activityId AND f.activityKind = 'IDEA'
            AND (i.groveStatus = 'ALIVE'
              OR (i.groveStatus = 'COMPLETED' AND NOT EXISTS (SELECT 1 FROM pulse_flow_links WHERE pulseId = i.id))
              OR (i.groveStatus = 'INSIGHT' AND EXISTS (SELECT 1 FROM pulse_flow_links WHERE pulseId = i.id)))
"""

@Dao
abstract class DeckDao {
    @Query(DECK_ROWS + " ORDER BY d.name COLLATE NOCASE, d.id, f.position")
    abstract fun observeRows(): Flow<List<SavedDeckRow>>

    @Query(DECK_ROWS + " WHERE d.id = :id ORDER BY f.position")
    abstract suspend fun rowsForDeck(id: String): List<SavedDeckRow>

    @Query("DELETE FROM decks WHERE id = :id")
    protected abstract suspend fun deleteDeck(id: String)

    @Transaction
    open suspend fun delete(id: String, expected: List<SavedDeckRow>): Boolean {
        if (rowsForDeck(id) != expected) return false
        deleteDeck(id)
        return true
    }

    @Upsert protected abstract suspend fun upsert(deck: DeckEntity)
    @Query("DELETE FROM deck_flows WHERE deckId = :id")
    protected abstract suspend fun clearEntries(id: String)
    @Insert protected abstract suspend fun insert(entries: List<DeckFlowEntity>)

    @Transaction
    open suspend fun save(deck: DeckEntity, entries: List<DeckFlowEntity>, expected: List<SavedDeckRow>): Boolean {
        require(deck.name.isNotBlank() && entries.isNotEmpty())
        require(entries.all { it.deckId == deck.id && it.title.isNotBlank() && it.journey.isNotBlank() })
        if (rowsForDeck(deck.id) != expected) return false
        upsert(deck)
        clearEntries(deck.id)
        insert(entries)
        return true
    }
}
