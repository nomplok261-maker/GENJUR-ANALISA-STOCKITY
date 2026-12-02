package com.genjur.analisa.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualSupportResistanceAnalyzerTest {
    @Test fun fewerThanFifteenClosedVisibleCandlesReturnsNeutral() {
        val frame = frameWithCandles(180, 100, 12)
        val result = VisualSupportResistanceAnalyzer().analyze(frame)
        assertEquals(50.0, result.buy, 0.0)
        assertEquals(50.0, result.sell, 0.0)
        assertEquals("Data candle kurang", result.label)
        assertTrue(!result.reliable)
    }

    @Test fun usesOnlyVisibleClosedCandlesAndAdaptsLookback() {
        val frame = frameWithCandles(260, 120, 20)
        val result = VisualSupportResistanceAnalyzer().analyze(frame)
        assertTrue(result.visibleCandleCount >= 15)
        assertTrue(result.reliable)
        assertEquals(100.0, result.buy + result.sell, 0.0001)
        assertTrue(result.detail.contains("lookback"))
    }

    private fun frameWithCandles(width: Int, height: Int, count: Int): VisualFrame {
        val pixels = IntArray(width * height) { 0xff20272b.toInt() }
        for (i in 0 until count) {
            val x = 8 + i * 10
            val top = 35 + (i % 4) * 2
            val bottom = top + 24
            val color = if (i % 2 == 0) 0xff4caf50.toInt() else 0xfff06b50.toInt()
            for (dx in 0 until 3) for (y in top until bottom) {
                pixels[y * width + x + dx] = color
            }
        }
        return VisualFrame(width, height, pixels)
    }
}
