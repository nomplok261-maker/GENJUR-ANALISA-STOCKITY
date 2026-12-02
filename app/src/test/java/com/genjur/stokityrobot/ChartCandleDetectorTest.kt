package com.genjur.stokityrobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartCandleDetectorTest {
    @Test fun classifiesBullishAndBearishCandlePixels() {
        assertTrue(ChartCandleDetector.isBullishPixel(0xff20cc70.toInt()))
        assertTrue(ChartCandleDetector.isBearishPixel(0xffe04444.toInt()))
        assertFalse(ChartCandleDetector.isBullishPixel(0xffe04444.toInt()))
        assertFalse(ChartCandleDetector.isBearishPixel(0xff20cc70.toInt()))
    }

    @Test fun detectsSeparatedBullishAndBearishBars() {
        val width = 120
        val height = 120
        val pixels = IntArray(width * height) { 0xff101820.toInt() }
        for (x in 20..24) for (y in 35..70) pixels[y * width + x] = 0xff20cc70.toInt()
        for (x in 55..59) for (y in 30..65) pixels[y * width + x] = 0xffe04444.toInt()
        val result = ChartCandleDetector.detect(pixels, width, height)
        assertEquals(2, result.bars.size)
        assertTrue(result.bars[0].bullish)
        assertFalse(result.bars[1].bullish)
        assertEquals(70, result.bars[0].openY)
        assertEquals(35, result.bars[0].closeY)
        assertEquals(30, result.bars[1].openY)
        assertEquals(65, result.bars[1].closeY)
        assertTrue(result.bars.all { it.confidence >= 0.70 })
    }

    @Test fun separatesCloselySpacedSameColorCandlesAndIncludesLeftEdge() {
        val width = 120
        val height = 120
        val pixels = IntArray(width * height) { 0xff101820.toInt() }
        for (start in listOf(1, 9, 17, 25)) {
            for (x in start..start + 4) for (y in 35..70) {
                pixels[y * width + x] = 0xff20cc70.toInt()
            }
        }
        val result = ChartCandleDetector.detect(pixels, width, height)
        assertEquals("four nearby green candles must remain separate", 4, result.bars.size)
        assertEquals(3, result.bars.first().centerX)
    }

    @Test fun separatesThinWicksFromDenseCandleBody() {
        val width = 120
        val height = 120
        val pixels = IntArray(width * height) { 0xff101820.toInt() }
        for (y in 28..76) pixels[y * width + 32] = 0xff20cc70.toInt()
        for (x in 30..34) for (y in 42..58) pixels[y * width + x] = 0xff20cc70.toInt()
        val bar = ChartCandleDetector.detect(pixels, width, height).bars.single()
        assertEquals(28, bar.topY)
        assertEquals(76, bar.bottomY)
        assertEquals(42, bar.bodyTopY)
        assertEquals(58, bar.bodyBottomY)
        assertEquals(58, bar.openY)
        assertEquals(42, bar.closeY)
    }

    @Test fun scansPortraitChartAreaWithoutIncludingLowerTradeControls() {
        val width = 120
        val height = 160
        val pixels = IntArray(width * height) { 0xff101820.toInt() }
        // Candle near the upper edge of the chart viewport (16% of screen height).
        for (x in 20..24) for (y in 28..60) pixels[y * width + x] = 0xff20cc70.toInt()
        // Bright controls below the chart must not be counted as candles.
        for (x in 40..44) for (y in 120..150) pixels[y * width + x] = 0xffe04444.toInt()
        val result = ChartCandleDetector.detect(pixels, width, height)
        assertEquals(1, result.bars.size)
        assertTrue(result.bars.single().bullish)
    }

    @Test fun rejectsEmptyMalformedAndMixedColorFrames() {
        assertTrue(ChartCandleDetector.detect(intArrayOf(), 0, 0).bars.isEmpty())
        assertTrue(ChartCandleDetector.detect(intArrayOf(0), 10, 10).bars.isEmpty())
        val mixed = IntArray(120 * 120) { 0xff101820.toInt() }
        for (x in 20..24) for (y in 35..70) {
            mixed[y * 120 + x] = if (x % 2 == 0) 0xff20cc70.toInt() else 0xffe04444.toInt()
        }
        assertTrue(ChartCandleDetector.detect(mixed, 120, 120).bars.isEmpty())
    }

    @Test fun separatesTouchingSameColorCandlesAtDifferentVerticalLevels() {
        val width = 120
        val height = 120
        val pixels = IntArray(width * height) { 0xff101820.toInt() }
        for (x in 20..24) for (y in 35..50) pixels[y * width + x] = 0xff20cc70.toInt()
        for (x in 25..29) for (y in 58..75) pixels[y * width + x] = 0xff20cc70.toInt()
        val result = ChartCandleDetector.detect(pixels, width, height)
        assertEquals("touching candles at different vertical levels must split", 2, result.bars.size)
    }

    @Test fun splitsOverlappingSameColorCandlesAtNarrowColumnValley() {
        val width = 120
        val height = 120
        val pixels = IntArray(width * height) { 0xff101820.toInt() }
        // Two adjacent green bodies overlap in price range, connected only by
        // a thin wick-like bridge. The x-projection valley should split them.
        for (x in 20..22) for (y in 35..55) pixels[y * width + x] = 0xff20cc70.toInt()
        for (x in 23..24) for (y in 45..50) pixels[y * width + x] = 0xff20cc70.toInt()
        for (x in 25..28) for (y in 45..70) pixels[y * width + x] = 0xff20cc70.toInt()

        val result = ChartCandleDetector.detect(pixels, width, height)
        assertEquals("overlapping same-color candles should be split", 2, result.bars.size)
    }

    @Test fun recoversTwoCandlesFromWideMergedSameColorRun() {
        val width = 120
        val height = 120
        val pixels = IntArray(width * height) { 0xff101820.toInt() }
        for (x in 20..25) for (y in 35..58) pixels[y * width + x] = 0xff20cc70.toInt()
        // Thin wick-like bridge between two adjacent candle silhouettes.
        for (y in 45..47) pixels[ y * width + 26 ] = 0xff20cc70.toInt()
        for (x in 27..33) for (y in 43..70) pixels[y * width + x] = 0xff20cc70.toInt()

        val result = ChartCandleDetector.detect(pixels, width, height)
        assertEquals("wide merged run should recover both candles", 2, result.bars.size)
    }

    @Test fun doesNotDropOneWideContinuousCandleWhenNoSeparatingValleyExists() {
        val width = 120
        val height = 120
        val pixels = IntArray(width * height) { 0xff101820.toInt() }
        for (x in 20..34) for (y in 35..65) pixels[y * width + x] = 0xff20cc70.toInt()

        val result = ChartCandleDetector.detect(pixels, width, height)
        assertEquals("continuous wide shape should not be discarded", 1, result.bars.size)
    }

    @Test fun detectsNarrowTwoPixelCandleBody() {
        val width = 120
        val height = 120
        val pixels = IntArray(width * height) { 0xff101820.toInt() }
        for (x in 31..32) for (y in 38..64) pixels[y * width + x] = 0xff20cc70.toInt()
        val result = ChartCandleDetector.detect(pixels, width, height)
        assertEquals("narrow candle body must not be discarded", 1, result.bars.size)
    }
}
