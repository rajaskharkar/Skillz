package com.kingkharnivore.skillz.data.model.entity.health

import com.kingkharnivore.skillz.model.FlowMode
import com.kingkharnivore.skillz.utils.score.FlowScore
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.kingkharnivore.skillz.data.model.entity.SessionEntity

@Entity(
    tableName = "flow_reward_breakdowns",
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId")]
)
data class FlowRewardBreakdownEntity(
    @PrimaryKey val sessionId: Long,
    val nonMovementPreMultiplierPoints: Long,
    val pulseBonusPoints: Long,
    val surgeBonusPoints: Long,
    val otherPreMultiplierBonusPoints: Long,
    val movementPoints: Long,
    val preMultiplierTotal: Long,
    val arcMultiplier: Double,
    val streakMultiplier: Double,
    val otherMultiplier: Double,
    val arcBonusPoints: Long,
    val finalScyraPoints: Long,
    val pearlsEarned: Long,
    val pearlEligible: Boolean,
    val roundingMode: String = "KOTLIN_ROUND_TO_INT_COMPAT",
    @ColumnInfo(defaultValue = "'LEGACY'")
    val scoringPolicy: String = "LEGACY"
)

// Older Power rows store already-boosted time as their base and a multiplier of 1.
// This marker distinguishes the single-rounding Power policy when movement arrives later.
const val POWER_TIME_THEN_MOVEMENT = "POWER_TIME_THEN_MOVEMENT"
const val SURGE_V2 = "SURGE_V2"

val FlowRewardBreakdownEntity.hasPostArcMovement: Boolean
    get() = scoringPolicy == POWER_TIME_THEN_MOVEMENT || roundingMode == POWER_TIME_THEN_MOVEMENT

fun FlowScore.toStoredBreakdown(sessionId: Long) = with(reward) {
    FlowRewardBreakdownEntity(sessionId, nonMovementPreMultiplierPoints, pulseBonusPoints,
        surgeBonusPoints, otherPreMultiplierBonusPoints, movementPoints, preMultiplierTotal,
        arcMultiplier, streakMultiplier, otherMultiplier, arcBonusPoints, finalScyraPoints,
        pearlsEarned, mode != FlowMode.SOFT,
        scoringPolicy = if (mode == FlowMode.POWER) POWER_TIME_THEN_MOVEMENT else SURGE_V2)
}
