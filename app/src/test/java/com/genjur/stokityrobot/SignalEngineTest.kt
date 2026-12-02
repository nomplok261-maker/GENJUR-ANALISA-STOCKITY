package com.genjur.stokityrobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalEngineTest {
    private fun sampleCandles(): List<SignalEngine.Candle> =
        (0 until 60).map { i ->
            val close = 1.1000 + i * 0.00012 + kotlin.math.sin(i / 2.0) * 0.00004
            val open = close - 0.00005
            SignalEngine.Candle(
                timeMillis = (i + 1L) * 60_000L,
                open = open,
                high = close + 0.00008,
                low = open - 0.00004,
                close = close
            )
        }

    @Test fun insufficientCandlesMustWaitWithoutScores() {
        val result = SignalEngine.analyze("EURUSD", sampleCandles().take(20),
            SignalEngine.Mode.EVERY_MINUTE, 3_600_000L)
        assertFalse(result.ready)
        assertEquals("WAIT", result.direction)
        assertEquals(null, result.buyScore)
        assertTrue(result.factors.isEmpty())
    }

    @Test fun invalidMarketOrCandleMustWait() {
        val noMarket = SignalEngine.analyze(" ", sampleCandles(),
            SignalEngine.Mode.EVERY_MINUTE, 3_600_000L)
        assertFalse(noMarket.ready)
        val bad = sampleCandles().toMutableList()
        bad[10] = bad[10].copy(high = 0.0)
        val invalid = SignalEngine.analyze("EURUSD", bad,
            SignalEngine.Mode.EVERY_MINUTE, 3_600_000L)
        assertFalse(invalid.ready)
        assertEquals("WAIT", invalid.direction)
    }

    @Test fun analysisReturnsEightWeightedFactorsAndBoundedScores() {
        val result = SignalEngine.analyze("EURUSD", sampleCandles(),
            SignalEngine.Mode.EVERY_MINUTE, 3_600_000L)
        assertTrue(result.ready)
        assertEquals(8, result.factors.size)
        assertEquals(100, result.factors.sumOf { it.weight })
        assertNotNull(result.buyScore)
        assertNotNull(result.sellScore)
        assertTrue(result.buyScore!! in 0..100)
        assertTrue(result.sellScore!! in 0..100)
        assertNotNull(result.entryAt)
        assertNotNull(result.expiryAt)
    }

    @Test fun fiveMinuteModeWaitsOutsideFiveMinuteBoundary() {
        val now = 3_660_000L // 01:01
        val result = SignalEngine.analyze("EURUSD", sampleCandles(),
            SignalEngine.Mode.EVERY_FIVE_MINUTES, now)
        assertTrue(result.ready)
        assertEquals("WAIT", result.direction)
        assertEquals(null, result.entryAt)
        assertTrue(result.reason.contains("Menunggu jadwal"))
    }
}


class VisualFactorEngineTest {
    @org.junit.Test fun visualReadoutsUseClearlyLabeledPixelBasedIndicators() {
        val bars = (0 until 40).map { index ->
            val center = 300 - index * 2
            ChartCandleDetector.VisualBar(index * 8, center - 8, center + 8, index % 3 != 0,
                center - 4, center + 4, center + 4, center - 4, 0.9)
        }
        val result = VisualFactorEngine.analyze(bars)
        org.junit.Assert.assertEquals(8, result.size)
        org.junit.Assert.assertTrue(result[0].contains("naik"))
        org.junit.Assert.assertTrue(result[2].contains("Visual RSI"))
        org.junit.Assert.assertTrue(result[3].contains("Visual MACD"))
    }

    @org.junit.Test fun tooFewVisualBarsDoNotProduceFalseTechnicalReadouts() {
        val result = VisualFactorEngine.analyze(emptyList())
        org.junit.Assert.assertEquals(8, result.size)
        org.junit.Assert.assertTrue(result.all { it.contains("Menunggu") || it.contains("Butuh") })
    }
}
