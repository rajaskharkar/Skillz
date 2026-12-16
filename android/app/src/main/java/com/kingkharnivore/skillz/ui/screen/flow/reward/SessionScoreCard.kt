package com.kingkharnivore.skillz.ui.screen.flow.reward

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kingkharnivore.skillz.R
import com.kingkharnivore.skillz.model.FlowMode
import com.kingkharnivore.skillz.model.state.flow.FlowRewardUiModel
import java.text.NumberFormat
import kotlin.math.abs

@Composable
internal fun SessionScoreCard(session: FlowRewardUiModel, currency: String?) {
    val score = requireNotNull(session.score)
    val award = score.reward
    val surge = score.surge
    val power = score.mode == FlowMode.POWER
    val locale = LocalConfiguration.current.locales[0]
    val number = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val decimal = remember(locale) { NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 2 } }
    val percent = remember(locale) { NumberFormat.getPercentInstance(locale).apply { maximumFractionDigits = 1 } }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val heading = when {
        power -> R.string.reward_power_complete
        surge?.multiplier != null -> R.string.session_reward_title_surge_completed
        else -> R.string.session_reward_title_flow_completed
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(heading), style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() })
        Text(stringResource(when {
            power -> R.string.reward_power_intention
            surge?.multiplier != null -> R.string.reward_surge_intention
            else -> R.string.session_reward_subtitle_logged_story
        }), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(number.format(score.finalPoints), style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.reward_points_label), style = MaterialTheme.typography.titleSmall)
        currency?.let { Text(it, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center) }
    }
    HorizontalDivider()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        RewardRow(stringResource(R.string.flow_screen_duration_label), durationText(score.durationMs))
        if (session.journey.isNotBlank()) RewardRow(stringResource(R.string.paths_journey_label), session.journey)
        surge?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Bolt, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.tertiary)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.reward_surge_target, durationText(it.targetMs)), style = MaterialTheme.typography.labelLarge)
            }
            LinearProgressIndicator(progress = { (score.durationMs.toDouble() / it.targetMs).coerceIn(0.0, 1.0).toFloat() },
                modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.tertiary)
            val timing = when {
                it.differenceMs == 0L -> stringResource(R.string.reward_on_target)
                it.differenceMs < 0 -> stringResource(R.string.reward_early, durationText(abs(it.differenceMs)))
                else -> stringResource(R.string.reward_overtime, durationText(it.differenceMs))
            }
            Text(stringResource(R.string.reward_accuracy, timing, percent.format(it.accuracy)), style = MaterialTheme.typography.bodySmall)
        }
    }
    HorizontalDivider()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RewardRow(stringResource(R.string.reward_base), number.format(score.basePoints))
        if (score.milestones.milestonePoints > 0) RewardRow(stringResource(R.string.reward_milestones), "+" + number.format(score.milestones.milestonePoints))
        if (power) {
            RewardRow(stringResource(R.string.reward_power_factor, decimal.format(score.mode.timeMultiplier)),
                "+" + number.format(score.powerBonusPoints))
        }
        surge?.multiplier?.let {
            RewardRow(stringResource(R.string.reward_surge_factor, decimal.format(it)), "+" + number.format(surge.bonusPoints))
        }
        if (!power && award.movementPoints > 0) RewardRow(stringResource(R.string.reward_movement), "+" + number.format(award.movementPoints))
        if (award.arcMultiplier > 1.0) {
            val exact = score.unroundedPowerSubtotal
            if (exact != null && exact != award.preMultiplierTotal.toDouble()) {
                RewardRow(stringResource(R.string.reward_unrounded_subtotal), decimal.format(exact))
            } else {
                RewardRow(stringResource(R.string.reward_subtotal), number.format(award.preMultiplierTotal))
            }
            RewardRow(stringResource(R.string.reward_arc_factor, decimal.format(award.arcMultiplier)), "+" + number.format(award.arcBonusPoints))
        }
        if (power && award.movementPoints > 0) RewardRow(stringResource(R.string.reward_movement), "+" + number.format(award.movementPoints))
        if (session.movementPending) Text(stringResource(R.string.reward_movement_pending), style = MaterialTheme.typography.bodySmall)
        HorizontalDivider()
        RewardRow(stringResource(R.string.reward_total), number.format(score.finalPoints), emphasized = true)
    }
    val hasDetails = power || surge != null || score.milestones.milestonePoints > 0 || session.arcNextMultiplier != null ||
        session.movementSteps != null || award.arcMultiplier > 1
    if (hasDetails) {
        TextButton(onClick = { expanded = !expanded }) {
            Text(stringResource(if (expanded) R.string.reward_hide_details else R.string.reward_show_details))
        }
        if (expanded) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (surge != null) Text(stringResource(R.string.reward_surge_explanation))
            if (power) Text(stringResource(R.string.reward_power_explanation))
            if (award.arcMultiplier > 1) Text(stringResource(if (power) R.string.reward_power_arc_explanation else R.string.reward_arc_explanation))
            // Group exceptionally long sessions by tier to keep this scrollable card bounded.
            val milestones = score.milestones
            if (milestones.minutes <= 240) {
                for (minute in 10..milestones.minutes step 10) RewardRow(
                    stringResource(R.string.reward_milestone, minute), "+" + number.format(milestones.pointsAt(minute)))
            } else {
                for ((tier, count) in listOf(10 to milestones.tenMinuteBonuses, 30 to milestones.thirtyMinuteBonuses, 60 to milestones.sixtyMinuteBonuses)) {
                    if (count > 0) RewardRow(stringResource(R.string.reward_milestone, tier),
                        stringResource(R.string.reward_repeated, count, milestones.pointsAt(tier)))
                }
            }
            session.movementSteps?.let { RewardRow(stringResource(R.string.reward_steps), number.format(it)) }
            session.arcNextMultiplier?.let { RewardRow(stringResource(R.string.reward_next_arc), decimal.format(it) + "×") }
        }
    }
    Text(stringResource(R.string.reward_card_swipe_flow_hint), style = MaterialTheme.typography.labelSmall)
}

@Composable
private fun RewardRow(label: String, value: String, emphasized: Boolean = false) {
    val style = if (emphasized) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f), style = style)
        Text(value, Modifier.weight(0.8f), style = style, textAlign = TextAlign.End, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun durationText(ms: Long): String {
    val seconds = ms / 1_000
    return when {
        seconds >= 3600 -> stringResource(R.string.countdown_hours_minutes_seconds, seconds / 3600, seconds / 60 % 60, seconds % 60)
        seconds < 60 -> stringResource(R.string.countdown_seconds, seconds)
        seconds % 60 == 0L -> stringResource(R.string.arc_summary_duration_minutes, seconds / 60)
        else -> stringResource(R.string.countdown_minutes_seconds, seconds / 60, seconds % 60)
    }
}
