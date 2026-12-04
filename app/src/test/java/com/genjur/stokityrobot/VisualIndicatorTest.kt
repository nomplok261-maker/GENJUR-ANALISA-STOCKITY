package com.genjur.stokityrobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualIndicatorTest {
    @Test fun risingVisualCandlesShowPixelBasedIndicatorProxies() {
        val factors = VisualFactorEngine.analyze(bars(rising = true))
        assertTrue(factors[2].contains("Visual RSI"))
        assertTrue(factors[3].contains("Visual MACD"))
    }

    @Test fun visualSignalExposesEightWeightedFactorScores() {
        val result = VisualSignalEngine.analyze(bars(rising = true))!!
        assertEquals(8, result.factors.size)
        assertTrue(result.factors.all {
            it.contains("BUY ") && it.contains("SELL ") &&
                it.contains("Dampak: BUY ") && it.contains("poin") && it.contains("Bobot ")
        })
        assertTrue(result.factors[0].contains("Bobot 20%"))
        assertTrue(result.factors[0].contains("Dampak: BUY "))
        assertTrue(result.factors[7].contains("Bobot 5%"))
        assertTrue(result.factors[6].contains("Bobot 15%"))
        assertTrue(result.factors[7].contains("Bobot 5%"))
        assertTrue(result.buy in 0..100)
        assertTrue(result.sell in 0..100)
    }

    @Test fun priceActionExcludesTheRightmostFormingCandle() {
        val result = VisualSignalEngine.detectPriceActionStructure(bars(rising = true).take(16))
        assertTrue(result.second.contains("bullish") || result.second.contains("netral"))
    }

    @Test fun priceActionReturnsNeutralBelowFifteenClosedCandles() {
        val result = VisualSignalEngine.detectPriceActionStructure(bars(rising = true).take(15))
        assertEquals(0.0, result.first, 0.0)
        assertTrue(result.second.contains("Data candle kurang"))
    }

    @Test fun weightedFactorImpactsReconcileWithFinalScoreMovement() {
        val result = VisualSignalEngine.analyze(bars(rising = true))!!
        val impacts = result.factors.map { factor ->
            factor.substringAfter("Dampak: BUY ")
                .substringBefore(" | SELL")
                .toDouble()
        }
        val expected = result.buy - 50
        assertTrue(kotlin.math.abs(impacts.sum() - expected) < 1.0)
    }

    @Test fun fallingVisualCandlesShowPixelBasedIndicatorProxies() {
        val factors = VisualFactorEngine.analyze(bars(rising = false))
        assertTrue(factors[2].contains("Visual RSI"))
        assertTrue(factors[3].contains("Visual MACD"))
    }

    @Test fun twentyVisualCandlesStillWaitForEnoughBars() {
        // Visual geometry is not OHLC data, even when enough bars are visible.
        val factors = VisualFactorEngine.analyze(bars(rising = true).take(20))
        assertTrue(factors[2].contains("minimal 35"))
        assertTrue(factors[3].contains("minimal 35"))
    }

    @Test fun fewerThanTwelveVisibleCandlesRemainInWaitingState() {
        val factors = VisualFactorEngine.analyze(bars(rising = true).take(8))
        assertTrue(factors[0].contains("minimal 12"))
        assertTrue(factors[1].contains("Menunggu"))
        assertTrue(factors[2].contains("minimal 35"))
        assertTrue(factors[3].contains("minimal 35"))
    }

    @Test fun fallingPriceHasNegativeTrendRsiAndMacd() {
        val values = (0 until 60).map { 200.0 - it * 0.8 }
        val result = VisualSignalEngine.indicatorsForTest(values)
        assertTrue(result.trend < 0.0)
        assertTrue(result.rsi < 50.0)
        assertTrue(result.macdHistogram < 0.0)
    }

    @Test fun risingPriceHasPositiveTrendAndMacdAndHighRsi() {
        val values = (0 until 60).map { 150.0 + it * 0.8 }
        val result = VisualSignalEngine.indicatorsForTest(values)
        assertTrue(result.trend > 0.0)
        assertTrue(result.rsi > 50.0)
        assertTrue(result.macdHistogram > 0.0)
    }

    @Test fun reversingPixelYAxisReversesIndicatorDirection() {
        val falling = (0 until 60).map { 200.0 - it * 0.8 }
        val inverted = falling.map { -it }
        val a = VisualSignalEngine.indicatorsForTest(falling)
        val b = VisualSignalEngine.indicatorsForTest(inverted)
        assertTrue(a.trend * b.trend < 0.0)
        assertTrue(a.macdHistogram * b.macdHistogram < 0.0)
    }

    private fun factorBuy(value: String): Int = value.substringAfter("BUY ").substringBefore(" |").toInt()
    private fun factorSell(value: String): Int = value.substringAfter("SELL ").substringBefore("Bobot").trim().toInt()

    private fun bars(rising: Boolean): List<ChartCandleDetector.VisualBar> =
        (0 until 40).map { index ->
            val closeY = if (rising) 100 - index else 60 + index
            val openY = if (rising) closeY + 5 else closeY - 5
            ChartCandleDetector.VisualBar(
                centerX = index * 8,
                topY = minOf(openY, closeY) - 2,
                bottomY = maxOf(openY, closeY) + 2,
                bullish = rising,
                bodyTopY = minOf(openY, closeY),
                bodyBottomY = maxOf(openY, closeY),
                openY = openY,
                closeY = closeY,
                confidence = 0.95
            )
        }
}
