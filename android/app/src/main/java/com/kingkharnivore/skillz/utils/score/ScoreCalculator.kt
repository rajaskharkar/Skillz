package com.kingkharnivore.skillz.utils.score

import com.kingkharnivore.skillz.model.FlowMode
import com.kingkharnivore.skillz.utils.health.FlowRewardBreakdown
import com.kingkharnivore.skillz.utils.health.MovementRewardRecalculator
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class SurgeScore(
    val targetMs: Long,
    val differenceMs: Long,
    val accuracy: Double,
    val multiplier: Double?,
    val compositePoints: Int,
    val bonusPoints: Int
)

data class FlowScore(
    val mode: FlowMode,
    val durationMs: Long,
    val milestones: ScoreBreakdown,
    val surge: SurgeScore?,
    val reward: FlowRewardBreakdown,
    val movementContribution: Long,
    val unroundedPowerSubtotal: Double?
) {
    val basePoints: Int get() = milestones.minutes
    val powerBonusPoints: Long get() = if (mode == FlowMode.POWER) {
        reward.nonMovementPreMultiplierPoints - milestones.totalPoints
    } else 0L

    // SessionEntity and the Shell ledger store Int amounts. Reject an unrepresentable
    // award before committing anything instead of wrapping it to a negative score.
    val finalPoints: Int = Math.toIntExact(reward.finalScyraPoints)
}

object ScoreCalculator {
    private const val MINUTE = 60_000L

    fun timeScore(durationMs: Long, mode: FlowMode, arcMultiplier: Double = 1.0): Int =
        if (mode == FlowMode.POWER) complete(durationMs, mode, arcMultiplier = arcMultiplier).finalPoints
        else ((durationMs.coerceAtLeast(0L) / MINUTE) * mode.timeMultiplier * arcMultiplier).roundToInt()

    fun breakdownFromDuration(durationMs: Long): ScoreBreakdown {
        val minutes = Math.toIntExact(durationMs.coerceAtLeast(0L) / MINUTE)
        return ScoreBreakdown(minutes, minutes / 10 - minutes / 30, minutes / 30 - minutes / 60, minutes / 60)
    }

    private fun surge(targetMs: Long, actualMs: Long, minutes: Int): SurgeScore {
        val planned = (targetMs.toDouble() / MINUTE).coerceAtLeast(1.0)
        val actual = (actualMs.toDouble() / MINUTE).coerceAtLeast(1.0)
        val curve = 1.0 + exp(-5.0 * abs(actual - planned) / planned)
        val composite = if (actual <= planned) (actual * curve).roundToInt()
            else (actual * curve).roundToInt().coerceAtMost(planned.toInt())
        val difference = actualMs - targetMs
        val accuracy = (1.0 - abs(difference.toDouble()) / targetMs).coerceIn(0.0, 1.0)
        return SurgeScore(targetMs, difference, accuracy, curve.takeIf { difference <= 0 },
            composite, if (difference <= 0) (composite - minutes).coerceAtLeast(0) else 0)
    }

    fun resolvedArcMultiplier(chainBase: Double, durationMs: Long): Double = chainBase + when {
        durationMs < 20 * MINUTE -> 0.0
        durationMs < 40 * MINUTE -> 0.1
        durationMs < 60 * MINUTE -> 0.2
        durationMs < 90 * MINUTE -> 0.3
        else -> 0.4
    }

    fun complete(
        durationMs: Long,
        mode: FlowMode = FlowMode.FLOW,
        surgeTargetMs: Long? = null,
        movementPoints: Long = 0L,
        arcMultiplier: Double = 1.0
    ): FlowScore {
        val duration = durationMs.coerceAtLeast(0)
        val milestones = breakdownFromDuration(if (mode == FlowMode.SOFT) 0 else duration)
        val surge = surgeTargetMs?.takeIf { it > 0 && duration > 0 && mode != FlowMode.SOFT }
            ?.let { surge(it, duration, milestones.minutes) }
        val bonus = surge?.bonusPoints?.toLong() ?: 0L
        val movement = if (mode == FlowMode.SOFT) 0L else movementPoints.coerceAtLeast(0)
        require(movement <= Int.MAX_VALUE && arcMultiplier.isFinite() && arcMultiplier >= 1)
        val unroundedPowerSubtotal: Double?
        val reward: FlowRewardBreakdown
        val movementContribution: Long
        if (mode == FlowMode.POWER) {
            val powerTime = milestones.totalPoints * mode.timeMultiplier
            unroundedPowerSubtotal = powerTime + bonus
            // Arc uses the exact Power subtotal. Whole-point rows only attribute the final award.
            val boosted = (unroundedPowerSubtotal * arcMultiplier).roundToLong()
            val subtotal = powerTime.roundToLong() + bonus
            val total = Math.addExact(boosted, movement)
            reward = FlowRewardBreakdown(powerTime.roundToLong(), surgeBonusPoints = bonus, movementPoints = movement,
                preMultiplierTotal = subtotal, arcMultiplier = arcMultiplier, arcBonusPoints = boosted - subtotal,
                finalScyraPoints = total, pearlsEarned = total)
            movementContribution = movement
        } else {
            unroundedPowerSubtotal = null
            val eligible = mode != FlowMode.SOFT
            reward = MovementRewardRecalculator.withMovementPoints(
                nonMovementPreMultiplierPoints = milestones.totalPoints.toLong(), surgeBonusPoints = bonus,
                movementPoints = movement, arcMultiplier = if (eligible) arcMultiplier else 1.0, pearlEligible = eligible
            )
            movementContribution = reward.finalScyraPoints -
                MovementRewardRecalculator.boostedPoints(reward.preMultiplierTotal - movement, reward.arcMultiplier)
        }
        return FlowScore(mode, duration, milestones, surge, reward, movementContribution, unroundedPowerSubtotal)
    }
}
