package com.genjur.analisa.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceActionAnalyzerTest {
    private fun sample(count: Int = 35): List<VisibleCandle> =
        (0 until count).map { i ->
            val base = 100.0 + i * 0.15
            VisibleCandle(base, base + 0.35, base - 0.20, base + 0.20)
        }

    @Test fun fewerThanFifteenCandlesReturnsNeutralAndUnreliable() {
        val result = PriceActionAnalyzer().analyze(sample(14))
        assertEquals(50.0, result.buy, 0.0)
        assertEquals(50.0, result.sell, 0.0)
        assertEquals("Data candle kurang", result.label)
        assertTrue(!result.factorResult.isReliable)
    }

    @Test fun buyAndSellAlwaysSumToOneHundred() {
        val result = PriceActionAnalyzer(PriceActionOptions(lastCandleIsForming = false)).analyze(sample())
        assertEquals(100.0, result.buy + result.sell, 0.0001)
    }

    @Test fun strongBullishCloseMovesScoreAboveFifty() {
        val bars = sample().toMutableList()
        val prior = bars.last()
        bars[bars.lastIndex] = VisibleCandle(prior.open, prior.open + 1.0, prior.open - 0.05, prior.open + 0.9)
        val result = PriceActionAnalyzer(PriceActionOptions(lastCandleIsForming = false)).analyze(bars)
        assertTrue(result.buy > 50.0)
        assertTrue(result.buy in 15.0..85.0)
    }

    @Test fun formingLastCandleCanBeExcluded() {
        val result = PriceActionAnalyzer(PriceActionOptions(lastCandleIsForming = true)).analyze(sample(15))
        assertEquals("Data candle kurang", result.label)
    }
}
