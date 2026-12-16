package com.kingkharnivore.skillz.utils.health

import com.kingkharnivore.skillz.data.health.HealthConnectMovementDataSource
import com.kingkharnivore.skillz.data.health.MovementReadResult
import com.kingkharnivore.skillz.data.model.entity.health.FlowHealthSnapshotEntity
import com.kingkharnivore.skillz.data.model.entity.health.FlowHealthSyncStatus
import com.kingkharnivore.skillz.data.repository.health.FlowHealthRepository
import com.kingkharnivore.skillz.data.repository.health.HealthPermissionRepository
import com.kingkharnivore.skillz.data.repository.health.HealthSettingsRepository
import kotlinx.coroutines.flow.first
import java.time.Instant
import com.kingkharnivore.skillz.data.model.entity.health.hasPostArcMovement
import javax.inject.Inject

class HealthRefreshUseCase @Inject constructor(
    private val settingsRepository: HealthSettingsRepository,
    private val permissionRepository: HealthPermissionRepository,
    private val movementDataSource: HealthConnectMovementDataSource,
    private val flowHealthRepository: FlowHealthRepository,
    private val calculator: MovementBonusCalculator
) {
    suspend fun refreshForeground(nowMs: Long = System.currentTimeMillis()) {
        if (!settingsRepository.settings.first().movementBonusEnabled) return
        flowHealthRepository.expireOldSnapshots(nowMs)
        if (!permissionRepository.isHealthConnectAvailable()) return
        if (!permissionRepository.isReadStepsGranted()) return

        flowHealthRepository.getRefreshableSnapshots(nowMs).forEach { snapshot ->
            refreshSnapshot(snapshot, nowMs)
        }
    }

    private suspend fun refreshSnapshot(snapshot: FlowHealthSnapshotEntity, nowMs: Long) {
        when (val result = readStepsForSnapshot(snapshot)) {
            MovementReadResult.HealthConnectUnavailable -> updateSnapshotOnly(snapshot, FlowHealthSyncStatus.ERROR_RETRYABLE, nowMs)
            MovementReadResult.PermissionMissing -> updateSnapshotOnly(snapshot, FlowHealthSyncStatus.PERMISSION_REVOKED, nowMs)
            MovementReadResult.NoData -> updateSnapshotOnly(snapshot, FlowHealthSyncStatus.PENDING, nowMs)
            is MovementReadResult.Error -> updateSnapshotOnly(snapshot, FlowHealthSyncStatus.ERROR_RETRYABLE, nowMs)
            is MovementReadResult.Success -> applySteps(snapshot, result.steps, nowMs)
        }
    }

    private suspend fun readStepsForSnapshot(snapshot: FlowHealthSnapshotEntity): MovementReadResult {
        val intervals = FlowActiveIntervalCodec.decode(snapshot.activeIntervalJson).ifEmpty {
            listOf(FlowActiveInterval(snapshot.flowStartTimeMs, snapshot.flowEndTimeMs))
        }
        return MovementStepAggregator().readStepsAcrossActiveIntervals(intervals) { interval ->
            movementDataSource.readStepsBetween(
                Instant.ofEpochMilli(interval.startTimeMs),
                Instant.ofEpochMilli(interval.endTimeMs)
            )
        }
    }

    private suspend fun applySteps(snapshot: FlowHealthSnapshotEntity, steps: Long, nowMs: Long) {
        val currentBreakdown = flowHealthRepository.getRewardBreakdown(snapshot.sessionId) ?: return
        val delayedReward = DelayedMovementRewardPolicy.calculate(
            steps = steps,
            context = StoredMovementRewardContext(
                nonMovementPreMultiplierPoints = currentBreakdown.nonMovementPreMultiplierPoints,
                pulseBonusPoints = currentBreakdown.pulseBonusPoints,
                surgeBonusPoints = currentBreakdown.surgeBonusPoints,
                otherPreMultiplierBonusPoints = currentBreakdown.otherPreMultiplierBonusPoints,
                fixedPowerArcBonus = currentBreakdown.arcBonusPoints.takeIf { currentBreakdown.hasPostArcMovement },
                existingMovementPoints = currentBreakdown.movementPoints,
                oldFinalScyraPoints = currentBreakdown.finalScyraPoints,
                arcMultiplier = currentBreakdown.arcMultiplier,
                streakMultiplier = currentBreakdown.streakMultiplier,
                otherMultiplier = currentBreakdown.otherMultiplier,
                pearlEligible = currentBreakdown.pearlEligible
            ),
            calculator = calculator
        )
        val newRawMovement = delayedReward.newRawMovementPoints
        val delta = delayedReward.deltaScyraPoints
        val status = if (newRawMovement > 0L) FlowHealthSyncStatus.CAPTURED else FlowHealthSyncStatus.NO_REWARD
        val movementContribution = if (currentBreakdown.hasPostArcMovement) newRawMovement else {
            val nonMovement = currentBreakdown.preMultiplierTotal - currentBreakdown.movementPoints
            val multiplier = currentBreakdown.arcMultiplier * currentBreakdown.streakMultiplier * currentBreakdown.otherMultiplier
            delayedReward.newFinalScyraPoints - MovementRewardRecalculator.boostedPoints(nonMovement, multiplier)
        }
        val updatedSnapshot = snapshot.copy(
            status = status,
            steps = maxOf(snapshot.steps ?: 0L, steps),
            rawMovementPoints = newRawMovement,
            finalMovementScyraContribution = movementContribution,
            finalMovementPearlContribution = if (currentBreakdown.pearlEligible) movementContribution else 0L,
            firstCheckedAtMs = snapshot.firstCheckedAtMs ?: nowMs,
            lastCheckedAtMs = nowMs,
            capturedAtMs = if (newRawMovement > 0L) nowMs else snapshot.capturedAtMs,
            checkCount = snapshot.checkCount + 1,
            updatedAfterSync = delta > 0L || snapshot.updatedAfterSync
        )
        val updatedBreakdown = currentBreakdown.copy(
            movementPoints = delayedReward.newRawMovementPoints,
            preMultiplierTotal = delayedReward.newPreMultiplierTotal,
            arcBonusPoints = delayedReward.newArcBonusPoints,
            finalScyraPoints = delayedReward.newFinalScyraPoints,
            pearlsEarned = delayedReward.pearlsEarned
        )
        val stablePearlReason = if (delta > 0L && currentBreakdown.pearlEligible) {
            MovementPearlDeltaKey.reason(snapshot.sessionId, newRawMovement, delayedReward.newFinalScyraPoints)
        } else {
            null
        }
        flowHealthRepository.applyDelayedMovementUpdateTransactionally(
            snapshot = updatedSnapshot,
            breakdown = updatedBreakdown,
            finalScyraPoints = Math.toIntExact(delayedReward.newFinalScyraPoints),
            arcBonusPoints = delayedReward.newArcBonusPoints.toInt(),
            stablePearlReason = stablePearlReason
        )
    }

    private suspend fun updateSnapshotOnly(snapshot: FlowHealthSnapshotEntity, status: FlowHealthSyncStatus, nowMs: Long) {
        flowHealthRepository.updateIfSnapshotUnchanged(snapshot,
            snapshot.copy(
                status = status,
                firstCheckedAtMs = snapshot.firstCheckedAtMs ?: nowMs,
                lastCheckedAtMs = nowMs,
                checkCount = snapshot.checkCount + 1
            )
        )
    }
}
