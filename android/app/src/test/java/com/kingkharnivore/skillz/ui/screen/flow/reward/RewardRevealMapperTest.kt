package com.kingkharnivore.skillz.ui.screen.flow.reward

import com.kingkharnivore.skillz.data.model.shell.ShellContentCatalog
import com.kingkharnivore.skillz.model.state.flow.ArcShellRewardCountUiModel
import com.kingkharnivore.skillz.model.state.flow.ArcShellRewardSummaryUiModel
import com.kingkharnivore.skillz.model.state.flow.ArcSummaryUiModel
import com.kingkharnivore.skillz.model.state.flow.FlowRewardUiModel
import com.kingkharnivore.skillz.model.state.flow.RewardRevealAnimationStyle
import com.kingkharnivore.skillz.model.state.flow.RewardRevealCardType
import com.kingkharnivore.skillz.utils.score.ScoreCalculator
import com.kingkharnivore.skillz.model.FlowMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RewardRevealMapperTest {
    private val text = FakeRewardRevealTextProvider()

    @Test
    fun powerShowsItsOwnTimeAndMovementAwards() {
        val score = ScoreCalculator.complete(40 * 60_000L, FlowMode.POWER, movementPoints = 7, arcMultiplier = 1.2)
        val reward = FlowRewardUiModel(score, shellPearlsEarned = 133, shellPebblesEarned = 133)
        val cards = buildSessionRewardCards(reward, false, text, ::findTitle, ::badgeTitle, ::discoveryTitle)
        assertEquals("133 Scyra Points", cards.first().title)
        assertEquals(30, score.milestones.milestonePoints)
        assertEquals(35L, score.powerBonusPoints)
        assertEquals(21L, score.reward.arcBonusPoints)
        assertEquals(7L, score.reward.movementPoints)
        assertEquals(score, cards.first().sessionBreakdown?.score)
        assertEquals("pebbles", cards.single { it.id == "session-pebbles" }.iconKey)
    }

    @Test
    fun mixedArcShowsKnownPebbleCurrencyWithoutClaimingAllPearlsAreMirrored() {
        val arc=ArcSummaryUiModel(3,60*60_000L,100,12,1.2,
            ArcShellRewardSummaryUiModel(pearlsCarried=100,pebblesCarried=72))
        val cards=buildArcSummaryRewardCards(arc,false,text,"60 min")
        val pebbles=cards.single { it.id=="arc-pebbles" }
        assertEquals("pebbles",pebbles.iconKey)
        assertFalse(cards.any { it.id.startsWith("arc-unknown") })
        assertFalse(pebbles.contentDescription.contains("100"))
    }

    @Test
    fun scoreCardReceivesTheAwardedComponentsAndActualCurrencyReceipt() {
        val score = ScoreCalculator.complete(580_000, surgeTargetMs = 600_000, arcMultiplier = 1.8)
        val reward = FlowRewardUiModel(score, shellPearlsEarned = 32)
        val card = scoreCard(reward)
        assertEquals(score, card.sessionBreakdown?.score)
        assertEquals("32 Scyra Points", card.title)
        assertEquals("32 Pearls credited", card.subtitle)
        assertEquals("Pending", scoreCard(reward.copy(shellPearlsEarned = 0, shellCreditPending = true)).subtitle)
    }

    @Test
    fun calmModeOmitsTheScoredModelCurrencyAmountsAndPowerPebbleCard() {
        val score = ScoreCalculator.complete(600_000, FlowMode.POWER, 600_000, 7, 1.8)
        val cards = buildSessionRewardCards(FlowRewardUiModel(score, shellPearlsEarned = score.finalPoints,
            shellPebblesEarned = score.finalPoints), true, text, ::findTitle, ::badgeTitle, ::discoveryTitle)
        assertEquals(null, cards.first().sessionBreakdown)
        assertFalse(cards.any { it.contentDescription.contains(score.finalPoints.toString()) || it.id == "session-pebbles" })
    }

    private fun scoreCard(reward: FlowRewardUiModel) = buildSessionRewardCards(
        reward = reward,
        calmMode = false,
        text = text,
        findTitle = ::findTitle,
        badgeTitle = ::badgeTitle,
        discoveryTitle = ::discoveryTitle
    ).first()

    @Test
    fun regularFlowUnifiesScyraPointsAndPearls() {
        val cards = buildSessionRewardCards(
            reward = reward(shellPearlsEarned = 55),
            calmMode = false,
            text = text,
            findTitle = ::findTitle,
            badgeTitle = ::badgeTitle,
            discoveryTitle = ::discoveryTitle
        )

        assertEquals("55 Scyra Points", cards.first().title)
        assertEquals("55 Pearls credited", cards.first().subtitle)
        assertEquals("Shape The Shell with Pearls.", cards.first { it.type == RewardRevealCardType.SHELL_BRIDGE }.destinationHint)
        assertFalse(cards.drop(1).any { it.amountText?.contains("482") == true && it.title.contains("Pearl") })
    }

    @Test
    fun nonAnimalFallbackCardsDoNotUseTheBlueDestination() {
        val shellBridgeCards = buildSessionRewardCards(
            reward = reward(shellPearlsEarned = 482),
            calmMode = false,
            text = text,
            findTitle = ::findTitle,
            badgeTitle = ::badgeTitle,
            discoveryTitle = ::discoveryTitle
        )
        val unknownCards = buildSessionRewardCards(
            reward = reward(shellPearlsEarned = 0, shellGrantedFindIds = listOf("missing")),
            calmMode = false,
            text = text,
            findTitle = ::findTitle,
            badgeTitle = ::badgeTitle,
            discoveryTitle = ::discoveryTitle
        )

        assertEquals("Shape The Shell with Pearls.", shellBridgeCards.first { it.type == RewardRevealCardType.SHELL_BRIDGE }.destinationHint)
        assertEquals("View inside The Shell.", unknownCards.first { it.type == RewardRevealCardType.EMPTY_SHELL_MEANING }.destinationHint)
        assertFalse((shellBridgeCards + unknownCards).filter { it.type != RewardRevealCardType.ANIMAL }.any { it.destinationHint == "View later in The Blue." })
    }

    @Test
    fun animalCardsMapMinnowAndWhaleDepths() {
        val cards = buildSessionRewardCards(
            reward = reward(shellGrantedFindIds = listOf(ShellContentCatalog.FOCUS_MINNOW, ShellContentCatalog.FOCUS_WHALE)),
            calmMode = false,
            text = text,
            findTitle = ::findTitle,
            badgeTitle = ::badgeTitle,
            discoveryTitle = ::discoveryTitle
        )

        val minnow = cards.first { it.id.startsWith("animal-${ShellContentCatalog.FOCUS_MINNOW}") }
        val whale = cards.first { it.id.startsWith("animal-${ShellContentCatalog.FOCUS_WHALE}") }
        assertEquals(RewardRevealCardType.ANIMAL, minnow.type)
        assertEquals("Animal · Sunlit Reef", minnow.subtitle)
        assertEquals("View later in The Blue.", minnow.destinationHint)
        assertEquals("Animal · Great Blue", whale.subtitle)
    }

    @Test
    fun landAndDinosaurCardsShowTheirRegionsAndDestinations() {
        val ids = listOf("creature_chicken", "creature_deer", "creature_camel", "creature_moose", "creature_tiger",
            "triassic_saturnalia", "jurassic_stegosaurus", "cretaceous_triceratops")
        val regions = listOf("Golden Fields", "Ancient Woods", "Open Sands", "High Peaks", "Great Wild",
            "Triassic", "Jurassic", "Cretaceous")
        val cards = buildSessionRewardCards(
            reward = reward(shellGrantedFindIds = ids), calmMode = false, text = text,
            findTitle = { it }, badgeTitle = ::badgeTitle, discoveryTitle = ::discoveryTitle
        ).filter { it.type == RewardRevealCardType.ANIMAL }
        assertEquals(ids.size, cards.size)
        cards.forEachIndexed { index, card ->
            assertEquals("Animal · ${regions[index]}", card.subtitle)
            val destination = if (index < 5) "View later in The Blue." else "View later in The Red."
            assertEquals(destination, card.destinationHint)
            assertTrue(card.contentDescription.contains(destination))
        }
    }

    @Test
    fun softFlowEmitsStillwaterWithoutScoreOrPearls() {
        val cards = buildSoftRewardCards(reward(minutes = 22, shellStillwaterUnits = 220), text)

        assertEquals(RewardRevealCardType.STILLWATER_RESULT, cards[0].type)
        assertEquals("Soft Flow complete", cards[0].title)
        assertEquals("+220 Drops", cards[0].amountText)
        assertEquals("Added to Stillwater.", cards[0].subtitle)
        assertEquals("View in Stillwater Room.", cards[0].destinationHint)
        assertEquals("Spend Drops in Stillwater to draw exclusive creatures from quiet vessels.", cards[0].body)
        assertFalse(cards.any { it.destinationHint == "View later in The Blue." })
        assertFalse(cards.any { it.title.contains("Scyra") || it.title.contains("Pearl") })
    }

    @Test
    fun legacyNonCreatureRewardsAreHiddenWhileBadgesAreGrouped() {
        val cards = buildSessionRewardCards(
            reward = reward(
                shellGrantedFindIds = listOf(
                    ShellContentCatalog.TRINKET_SEA_GLASS_SHARD,
                    ShellContentCatalog.TRINKET_SEA_GLASS_SHARD,
                    ShellContentCatalog.TRINKET_GLIMMER
                ),
                shellBadgeIds = listOf("badge_flow_10_min", "badge_flow_30_min")
            ),
            calmMode = false,
            text = text,
            findTitle = ::findTitle,
            badgeTitle = ::badgeTitle,
            discoveryTitle = ::discoveryTitle
        )

        assertFalse(cards.any { it.type == RewardRevealCardType.TRINKET })
        assertTrue(cards.any { it.type == RewardRevealCardType.BADGE && it.title == "Badges updated" })
    }

    @Test
    fun unknownIdsDoNotCrash() {
        val cards = buildSessionRewardCards(
            reward = reward(shellGrantedFindIds = listOf("missing"), shellDiscoveryIds = listOf("missing"), shellBadgeIds = listOf("missing")),
            calmMode = false,
            text = text,
            findTitle = ::findTitle,
            badgeTitle = ::badgeTitle,
            discoveryTitle = ::discoveryTitle
        )

        assertTrue(cards.size >= 2)
        assertTrue(cards.any { it.title.contains("Shell reward recorded") || it.body?.contains("Recorded inside The Shell.") == true })
        assertTrue(cards.filter { it.type != RewardRevealCardType.ANIMAL }.all { it.destinationHint != "View later in The Blue." })
    }

    @Test
    fun arcSummaryUsesDeckWithUserFriendlyPlaceholder() {
        val cards = buildArcSummaryRewardCards(
            arc = ArcSummaryUiModel(
                totalSessions = 3,
                totalDurationMs = 5_100_000L,
                totalFinalPoints = 1240,
                totalArcBonusPoints = 220,
                peakMultiplier = 1.4
            ),
            calmMode = false,
            text = text,
            durationText = "1h 25m"
        )

        assertEquals(RewardRevealCardType.ARC_SCORE, cards.first().type)
        assertTrue(cards.first().body.orEmpty().contains("1240 Scyra Points"))
        assertFalse(cards.first().body.orEmpty().contains("Pearls"))
        assertEquals(RewardRevealCardType.ARC_STORY_PLACEHOLDER, cards[1].type)
    }


    @Test
    fun arcSummaryGroupsAnimalsAndKeepsAnimalDestinationAtTheBlue() {
        val cards = buildArcSummaryRewardCards(
            arc = arcSummary(
                shellSummary = ArcShellRewardSummaryUiModel(
                    animals = listOf(
                        ArcShellRewardCountUiModel(ShellContentCatalog.FOCUS_MINNOW, 2),
                        ArcShellRewardCountUiModel(ShellContentCatalog.FOCUS_SEAHORSE, 1)
                    )
                )
            ),
            calmMode = false,
            text = text,
            durationText = "1h 25m",
            findTitle = ::findTitle,
            badgeTitle = ::badgeTitle,
            discoveryTitle = ::discoveryTitle
        )

        val animalCard = cards.first { it.type == RewardRevealCardType.ARC_ANIMALS }
        assertEquals("View later in The Blue.", animalCard.destinationHint)
        assertTrue(animalCard.body.orEmpty().contains("Minnow ×2"))
        assertTrue(animalCard.body.orEmpty().contains("Seahorse ×1"))
    }

    @Test
    fun arcSummaryUsesCorrectDestinationsForNonAnimalAggregates() {
        val cards = buildArcSummaryRewardCards(
            arc = arcSummary(
                shellSummary = ArcShellRewardSummaryUiModel(
                    objects = listOf(ArcShellRewardCountUiModel(ShellContentCatalog.FOCUS_PEBBLE, 1)),
                    trinkets = listOf(
                        ArcShellRewardCountUiModel(ShellContentCatalog.TRINKET_SEA_GLASS_SHARD, 2),
                        ArcShellRewardCountUiModel(ShellContentCatalog.TRINKET_GLIMMER, 1)
                    ),
                    badges = listOf(ArcShellRewardCountUiModel("badge_flow_10_min", 3)),
                    discoveries = listOf(ArcShellRewardCountUiModel("discovery_octopus", 1)),
                    stillwaterAdded = 42L
                )
            ),
            calmMode = false,
            text = text,
            durationText = "1h 25m",
            findTitle = ::findTitle,
            badgeTitle = ::badgeTitle,
            discoveryTitle = ::discoveryTitle
        )

        assertFalse(cards.any { it.type == RewardRevealCardType.ARC_OBJECTS })
        assertFalse(cards.any { it.type == RewardRevealCardType.ARC_TRINKETS })
        assertFalse(cards.any { it.type == RewardRevealCardType.ARC_DISCOVERIES })
        assertEquals("Recorded in Badges.", cards.first { it.type == RewardRevealCardType.ARC_BADGES }.destinationHint)
        assertEquals("View in Stillwater Room.", cards.first { it.type == RewardRevealCardType.ARC_STILLWATER }.destinationHint)
        assertTrue(cards.filter { it.type != RewardRevealCardType.ARC_ANIMALS }.all { it.destinationHint != "View later in The Blue." })
        assertTrue(cards.first { it.type == RewardRevealCardType.ARC_BADGES }.body.orEmpty().contains("10-minute Flow ×3"))
    }

    @Test
    fun arcSummaryWithOnlyPearlsShowsShellShapedCardWithoutPearlDuplicate() {
        val cards = buildArcSummaryRewardCards(
            arc = arcSummary(shellSummary = ArcShellRewardSummaryUiModel(pearlsCarried = 482)),
            calmMode = false,
            text = text,
            durationText = "30m",
            findTitle = ::findTitle,
            badgeTitle = ::badgeTitle,
            discoveryTitle = ::discoveryTitle
        )

        assertEquals(2, cards.size)
        assertEquals(RewardRevealCardType.SHELL_BRIDGE, cards[1].type)
        assertEquals("Shape The Shell with Pearls.", cards[1].destinationHint)
        assertEquals(1, cards.count { it.animationStyle == RewardRevealAnimationStyle.PEARL_GLOW && it.type != RewardRevealCardType.ARC_SCORE })
    }

    @Test
    fun arcSummaryUnknownRewardUsesShellFallbackWithoutCrashing() {
        val cards = buildArcSummaryRewardCards(
            arc = arcSummary(shellSummary = ArcShellRewardSummaryUiModel(unknownRewards = listOf(ArcShellRewardCountUiModel("missing", 1)))),
            calmMode = false,
            text = text,
            durationText = "30m"
        )

        assertTrue(cards.any { it.title == "Shell reward recorded" && it.destinationHint == "View inside The Shell." })
    }

    private fun reward(
        minutes: Int = 30,
        shellPearlsEarned: Int = 482,
        shellStillwaterUnits: Long = 0L,
        shellGrantedFindIds: List<String> = emptyList(),
        shellDiscoveryIds: List<String> = emptyList(),
        shellBadgeIds: List<String> = emptyList()
    ) = FlowRewardUiModel(
        score = ScoreCalculator.complete(minutes * 60_000L),
        shellPearlsEarned = shellPearlsEarned,
        shellStillwaterUnits = shellStillwaterUnits,
        shellGrantedFindIds = shellGrantedFindIds,
        shellDiscoveryIds = shellDiscoveryIds,
        shellBadgeIds = shellBadgeIds
    )

    private fun arcSummary(shellSummary: ArcShellRewardSummaryUiModel = ArcShellRewardSummaryUiModel()) = ArcSummaryUiModel(
        totalSessions = 3,
        totalDurationMs = 5_100_000L,
        totalFinalPoints = 1240,
        totalArcBonusPoints = 220,
        peakMultiplier = 1.4,
        shellSummary = shellSummary
    )

    private fun findTitle(id: String): String? = when (id) {
        ShellContentCatalog.FOCUS_MINNOW -> "Minnow"
        ShellContentCatalog.FOCUS_SEAHORSE -> "Seahorse"
        ShellContentCatalog.FOCUS_WHALE -> "Whale"
        ShellContentCatalog.FOCUS_PEBBLE -> "Pebble"
        ShellContentCatalog.TRINKET_SEA_GLASS_SHARD -> "Seaglass"
        ShellContentCatalog.TRINKET_GLIMMER -> "Glimmers"
        else -> null
    }

    private fun badgeTitle(id: String): String? = when (id) {
        "badge_flow_10_min" -> "10-minute Flow"
        "badge_flow_30_min" -> "30-minute Flow"
        else -> null
    }

    private fun discoveryTitle(id: String): String? = when (id) {
        "discovery_octopus" -> "Octopus"
        else -> null
    }
}

private class FakeRewardRevealTextProvider : RewardRevealTextProvider {
    override fun creditedPearls(points: Int) = "$points Pearls credited"
    override fun powerCurrencies(pearls: Int, pebbles: Int) = "$pearls Pearls · $pebbles Pebbles"
    override fun pebbles(points: Int) = "$points Pebbles"
    override fun pendingCredit() = "Pending"
    override fun redHint() = "View later in The Red."
    override fun redCreatureHint() = "View later in The Red."
    override fun scyraPoints(points: Int) = "$points Scyra Points"
    override fun minutes(minutes: Int) = "$minutes min"
    override fun quietMinutes(minutes: Int) = "$minutes quiet minutes carried into Stillwater."
    override fun swipeArcHint() = "Swipe to see what this Arc brought back."
    override fun loggedStory() = "Logged into your story."
    override fun timeLoggedTitle() = "Time logged"
    override fun shellWasShapedTitle() = "The Shell was shaped"
    override fun shellWasShapedBody() = "Your Scyra Points were carried into The Shell as Pearls."
    override fun animalTitle(name: String) = "$name encountered"
    override fun badgeTitle(name: String) = "$name badge updated"
    override fun animalChip(depth: String) = "Animal · $depth"
    override fun badgeChip() = "Badge"
    override fun reef() = "Sunlit Reef"
    override fun deeperReef() = "Deeper Reef"
    override fun openBlue() = "Open Blue"
    override fun deepOcean() = "Great Blue"
    override fun animalReason(findId: String) = "From a regular Flow lasting 10 minutes or more."
    override fun badgeReason(badgeId: String) = "Earned each time a regular Flow lasts 30 minutes or more."
    override fun landArcRewardReason() = "land-depth-reason"
    override fun mixedArcRewardReason() = "mixed-depth-reason"
    override fun theBlueHint() = "View later in The Blue."
    override fun stillwaterHint() = "View in Stillwater Room."
    override fun shellHint() = "View inside The Shell."
    override fun pearlBasinHint() = "Shape The Shell with Pearls."
    override fun shellChestHint() = "Added to The Chest."
    override fun badgesHint() = "Recorded in Badges."
    override fun shellRewardRecordedTitle() = "Shell reward recorded"
    override fun shellRewardRecordedBody() = "Recorded inside The Shell."
    override fun stillwaterAddedTitle() = "Soft Flow complete"
    override fun softDropsGained(drops: Long) = "+$drops Drops"
    override fun softAddedToStillwater() = "Added to Stillwater."
    override fun softExplainer() = "Spend Drops in Stillwater to draw exclusive creatures from quiet vessels."
    override fun arcCompleteTitle() = "Arc complete"
    override fun arcFlows(count: Int) = "$count Flows"
    override fun totalDuration(duration: String) = "$duration total"
    override fun peakMultiplier(multiplier: Double) = "Peak multiplier: ${multiplier}×"
    override fun arcBonusLine(points: Int) = "Arc bonus: +$points"
    override fun arcStoryPlaceholderTitle() = "This Arc became part of your story"
    override fun arcStoryPlaceholderBody() = "Voyage Hall will gather Arc journeys in a future Shell update."
    override fun groupedBadgesTitle() = "Badges updated"
    override fun itemCount(name: String, count: Int) = "$name ×$count"
    override fun recordsUpdatedFromFlow() = "Records updated from this Flow."
    override fun flowMilestonesAcrossArc() = "From Flow milestones across this Arc."
    override fun recordsUpdatedAcrossArc() = "Records updated across this Arc."
    override fun arcAnimalsTitle() = "Animals encountered"
    override fun arcBadgesTitle() = "Badges updated"
    override fun arcShellShapedBody() = "Scyra Points from this Arc were carried into The Shell as Pearls."
}
