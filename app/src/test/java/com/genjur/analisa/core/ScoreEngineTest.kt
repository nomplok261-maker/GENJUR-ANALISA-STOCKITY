package com.genjur.analisa.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScoreEngineTest {
    private fun factors() = FactorCategory.values().map {
        FactorResult(it, 84.0, 16.0, "test", true)
    }

    @Test fun rejectsMissingCategory() {
        val error = runCatching { ScoreEngine().evaluate(factors().dropLast(1)) }.exceptionOrNull()
        assertEquals(true, error is IllegalArgumentException)
    }

    @Test fun computesBuyWhenThresholdAndGapAreMet() {
        val result = ScoreEngine().evaluate(factors())
        assertEquals(Decision.BUY, result.decision)
        assertEquals(84.0, result.buy!!, 0.001)
    }

    @Test fun unreliableInputBlocksSignalAndScores() {
        val items = factors().toMutableList()
        items[0] = items[0].copy(buyScore = null, isReliable = false)
        val result = ScoreEngine().evaluate(items)
        assertEquals(Decision.WAIT, result.decision)
        assertNull(result.buy)
        assertNull(result.sell)
    }
}
