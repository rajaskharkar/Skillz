package com.kingkharnivore.skillz.data.model.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import com.kingkharnivore.skillz.model.FlowMode

@Entity(tableName = "decks")
data class DeckEntity(@PrimaryKey val id: String, val name: String)

@Entity(
    tableName = "deck_flows",
    primaryKeys = ["deckId", "position"],
    foreignKeys = [ForeignKey(
        entity = DeckEntity::class, parentColumns = ["id"], childColumns = ["deckId"],
        onDelete = ForeignKey.CASCADE
    )]
)
data class DeckFlowEntity(
    val deckId: String,
    val position: Int,
    val id: String,
    val title: String,
    val journey: String,
    val mode: FlowMode,
    val activityId: Long?,
    val activityKind: String?
)
