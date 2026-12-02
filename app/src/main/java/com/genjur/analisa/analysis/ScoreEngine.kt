package com.genjur.analisa.analysis

/** Eight categories; Price Action contributes 15%, the other seven share 85%. */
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

        val otherWeight = 0.85 / 7.0
        val buy = results.sumOf { factor ->
            val weight = if (factor.category == FactorCategory.PRICE_ACTION) 0.15 else otherWeight
            factor.buyScore!! * weight
        }
        val sell = results.sumOf { factor ->
            val weight = if (factor.category == FactorCategory.PRICE_ACTION) 0.15 else otherWeight
            factor.sellScore!! * weight
        }
        val decision = when {
            buy >= minimumSignalScore && buy - sell >= minimumDirectionalGap -> Decision.BUY
            sell >= minimumSignalScore && sell - buy >= minimumDirectionalGap -> Decision.SELL
            else -> Decision.WAIT
        }
        return SignalScore(buy, sell, decision, 8)
    }
}
