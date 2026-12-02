package com.genjur.analisa.analysis

/** Exactly eight categories. Provisional equal weighting; calibrate after backtesting. */
class ScoreEngine(
    private val minimumSignalScore: Double = 80.0,
    private val minimumDirectionalGap: Double = 10.0
) {
    fun evaluate(results: List<FactorResult>): SignalScore {
        val expected = FactorCategory.values().toSet()
        require(results.size == 8 && results.map { it.category }.toSet() == expected) {
            "Supply each of the eight approved categories exactly once."
        }
        val reliable = results.all { it.isReliable && it.buyScore != null && it.sellScore != null }
        if (!reliable) return SignalScore(null, null, Decision.WAIT, results.count { it.isReliable })
        val buy = results.mapNotNull { it.buyScore }.average()
        val sell = results.mapNotNull { it.sellScore }.average()
        val decision = when {
            buy >= minimumSignalScore && buy - sell >= minimumDirectionalGap -> Decision.BUY
            sell >= minimumSignalScore && sell - buy >= minimumDirectionalGap -> Decision.SELL
            else -> Decision.WAIT
        }
        return SignalScore(buy, sell, decision, 8)
    }
}
