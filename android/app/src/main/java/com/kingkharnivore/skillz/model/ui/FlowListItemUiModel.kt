package com.kingkharnivore.skillz.model.ui

import androidx.compose.ui.graphics.Color

data class FlowListItemUiModel(
    val sessionId: Long,
    val title: String,
    val description: String,
    val chronicleTexts: List<String> = emptyList(),
    val tagId: Long,
    val tagName: String,
    val journeyColor: Color,
    val durationMs: Long,
    val createdAt: Long,
    val score: Int,
    val isSoftMode: Boolean = false,
    val mode: com.kingkharnivore.skillz.model.FlowMode = com.kingkharnivore.skillz.model.FlowMode.fromSoft(isSoftMode),
    val isSurge: Boolean,
    val surgePoints: Int,
    val arcId: Long? = null,
    val arcIndex: Int? = null,
    val arcMultiplierUsed: Double? = null,
    val arcBonusPoints: Int = 0,
    val movementSteps: Long? = null,
    val movementPoints: Long = 0L,
    val movementBonusUpdatedAfterSync: Boolean = false,
    val compositeSurgePoints: Int = 0
)
