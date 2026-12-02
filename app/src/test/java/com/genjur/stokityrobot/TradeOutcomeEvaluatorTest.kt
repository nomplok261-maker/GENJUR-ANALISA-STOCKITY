package com.genjur.stokityrobot

import org.junit.Assert.assertEquals
import org.junit.Test

class TradeOutcomeEvaluatorTest {
    @Test fun buyWinsOnBullishExpiryCandle() {
        assertEquals("WIN", TradeOutcomeEvaluator.evaluate("BUY", 120, 100))
    }

    @Test fun buyLosesOnBearishExpiryCandle() {
        assertEquals("LOSS", TradeOutcomeEvaluator.evaluate("BUY", 100, 120))
    }

    @Test fun sellWinsOnBearishExpiryCandle() {
        assertEquals("WIN", TradeOutcomeEvaluator.evaluate("SELL", 100, 120))
    }

    @Test fun sellLosesOnBullishExpiryCandle() {
        assertEquals("LOSS", TradeOutcomeEvaluator.evaluate("SELL", 120, 100))
    }

    @Test fun dojiIsDrawForBothDirections() {
        assertEquals("DRAW", TradeOutcomeEvaluator.evaluate("BUY", 100, 100))
        assertEquals("DRAW", TradeOutcomeEvaluator.evaluate("SELL", 100, 100))
    }

    @Test fun invalidDirectionIsNotCounted() {
        assertEquals("TIDAK VALID", TradeOutcomeEvaluator.evaluate("WAIT", 100, 120))
    }
}
