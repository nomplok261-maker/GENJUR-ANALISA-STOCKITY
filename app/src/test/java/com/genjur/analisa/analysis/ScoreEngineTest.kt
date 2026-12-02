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
}
