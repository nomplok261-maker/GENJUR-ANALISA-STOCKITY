package com.genjur.stokityrobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualPriceActionTest {
    private fun bars(high1: Int, high2: Int, low1: Int, low2: Int): List<ChartCandleDetector.VisualBar> {
        val tops = MutableList(16) { 110 }
        val bottoms = MutableList(16) { 160 }
        tops[3] = high1
        tops[9] = high2
        bottoms[6] = low1
        bottoms[12] = low2
        return tops.indices.map { i ->
            val top = tops[i]
            val bottom = bottoms[i]
            val bodyTop = top + (bottom - top) / 3
            val bodyBottom = top + (bottom - top) * 2 / 3
            ChartCandleDetector.VisualBar(
                centerX = i * 10,
                topY = top,
                bottomY = bottom,
                bullish = i % 2 == 0,
                bodyTopY = bodyTop,
                bodyBottomY = bodyBottom,
                openY = if (i % 2 == 0) bodyBottom else bodyTop,
                closeY = if (i % 2 == 0) bodyTop else bodyBottom,
                confidence = 0.95
            )
        }
    }

    @Test fun higherHighAndHigherLowAreBullish() {
        val result = VisualSignalEngine.detectPriceActionStructure(bars(90, 80, 180, 170), 30.0)
        assertEquals(0.8, result.first, 0.0001)
        assertTrue(result.second.contains("HH + HL"))
    }

    @Test fun lowerHighAndLowerLowAreBearish() {
        val result = VisualSignalEngine.detectPriceActionStructure(bars(90, 100, 180, 190), 30.0)
        assertEquals(-0.8, result.first, 0.0001)
        assertTrue(result.second.contains("LH + LL"))
    }

    @Test fun mixedStructureDoesNotForceDirection() {
        val result = VisualSignalEngine.detectPriceActionStructure(bars(90, 80, 180, 190), 30.0)
        assertEquals(0.0, result.first, 0.0001)
        assertTrue(result.second.contains("campuran"))
    }

    @Test fun insufficientVisibleBarsRemainNeutral() {
        val result = VisualSignalEngine.detectPriceActionStructure(bars(90, 80, 180, 170).take(8), 30.0)
        assertEquals(0.0, result.first, 0.0001)
        assertTrue(result.second.contains("cukup"))
    }
}
