package com.genjur.analisa.analysis

import org.junit.Assert.assertEquals
import org.junit.Test

class ScoreEngineTest {
    @Test fun missingFactorBlocksSignal() {
        val factors = FactorCategory.values().map {
            FactorResult(it, 90.0, 20.0, "test", it != FactorCategory.MACD)
        }
        assertEquals(Decision.WAIT, ScoreEngine().evaluate(factors).decision)
    }

    @Test fun strongBuyWithDirectionalGapProducesBuy() {
        val factors = FactorCategory.values().map { FactorResult(it, 90.0, 20.0, "test", true) }
        assertEquals(Decision.BUY, ScoreEngine().evaluate(factors).decision)
    }

    @Test fun priceActionHasExactlyFifteenPercentWeight() {
        val factors = FactorCategory.values().map {
            if (it == FactorCategory.PRICE_ACTION) FactorResult(it, 100.0, 0.0, "PA", true)
            else FactorResult(it, 50.0, 50.0, "other", true)
        }
        val score = ScoreEngine().evaluate(factors)
        assertEquals(57.5, score.buy!!, 0.0001)
        assertEquals(42.5, score.sell!!, 0.0001)
    }
}
