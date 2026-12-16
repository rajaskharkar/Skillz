package com.kingkharnivore.skillz.utils.score

data class ScoreBreakdown(
    val minutes: Int,
    val tenMinuteBonuses: Int,
    val thirtyMinuteBonuses: Int,
    val sixtyMinuteBonuses: Int
) {
    private companion object {
        const val TEN_MINUTE_POINTS = 5
        const val THIRTY_MINUTE_POINTS = 15
        const val SIXTY_MINUTE_POINTS = 50
    }

    val milestonePoints = Math.toIntExact(tenMinuteBonuses.toLong() * TEN_MINUTE_POINTS +
        thirtyMinuteBonuses.toLong() * THIRTY_MINUTE_POINTS + sixtyMinuteBonuses.toLong() * SIXTY_MINUTE_POINTS)
    val totalPoints = Math.addExact(minutes, milestonePoints)

    /** Each elapsed 10-minute boundary has exactly one award, including overlapping tiers. */
    fun pointsAt(minute: Int): Int = when {
        minute <= 0 || minute > minutes || minute % 10 != 0 -> 0
        minute % 60 == 0 -> SIXTY_MINUTE_POINTS
        minute % 30 == 0 -> THIRTY_MINUTE_POINTS
        else -> TEN_MINUTE_POINTS
    }
}
