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
}
