package com.genjur.analisa.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualPriceActionAnalyzerTest {
    @Test fun emptyChartReturnsNeutralWait() {
        val frame = VisualFrame(100, 100, IntArray(10_000) { 0xff20272b.toInt() })
        val result = VisualPriceActionAnalyzer().analyze(frame)
        assertEquals(50.0, result.buy, 0.0)
        assertEquals(50.0, result.sell, 0.0)
        assertEquals("WAIT", result.label)
        assertTrue(!result.reliable)
    }

    @Test fun coloredCandlePixelsAreDetectedWithoutOhlc() {
        val width = 120
        val height = 100
        val pixels = IntArray(width * height) { 0xff20272b.toInt() }
        for (i in 0 until 8) {
            val center = 8 + i * 13
            val top = 55 - i * 3
            val bottom = top + 18
            val color = if (i % 2 == 0) 0xff4caf50.toInt() else 0xfff06b50.toInt()
            for (x in center until center + 4) {
                for (y in top until bottom) pixels[y * width + x] = color
            }
        }
        val result = VisualPriceActionAnalyzer().analyze(VisualFrame(width, height, pixels))
        assertTrue(result.detectedBars >= 6)
        assertTrue(result.reliable)
        assertEquals(100.0, result.buy + result.sell, 0.0001)
    }
}
