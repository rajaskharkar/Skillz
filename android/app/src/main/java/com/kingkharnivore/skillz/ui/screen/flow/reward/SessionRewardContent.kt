package com.kingkharnivore.skillz.ui.screen.flow.reward

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.kingkharnivore.skillz.data.model.shell.ShellContentCatalog
import com.kingkharnivore.skillz.model.state.flow.FlowRewardUiModel
import com.kingkharnivore.skillz.ui.screen.shell.inventory.resolveBadgePresentation

@Composable
fun SessionRewardContent(
    r: FlowRewardUiModel,
    calmMode: Boolean
) {
    val text = rememberRewardRevealTextProvider(r.shellBadgeIds)
    val findTitles = ShellContentCatalog.finds.associate { it.findId to stringResource(it.titleRes) }
    val badgeTitles = r.shellBadgeIds.distinct().associateWith { resolveBadgePresentation(it).title }
    val discoveryTitles = ShellContentCatalog.discoveries.associate { it.discoveryId to stringResource(it.titleRes) }
    val cards = buildSessionRewardCards(
        reward = r,
        calmMode = calmMode,
        text = text,
        findTitle = { findId -> findTitles[findId] },
        badgeTitle = { badgeId -> badgeTitles[badgeId] },
        discoveryTitle = { discoveryId -> discoveryTitles[discoveryId] }
    )
    RewardRevealDeck(cards = cards)
}
