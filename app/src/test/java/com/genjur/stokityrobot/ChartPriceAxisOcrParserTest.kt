package com.genjur.stokityrobot

import org.junit.Assert.*
import org.junit.Test

class ChartPriceAxisOcrParserTest {
    @Test fun acceptsStockityLongPrecisionCommaDecimal() {
        val ticks = ChartPriceAxisOcrParser.parse(listOf(
            ChartPriceAxisOcrParser.OcrLine("641,8673023000", 900, 250, 1000, 275)
        ), 1000, 1000)
        assertEquals(1, ticks.size)
        assertEquals(641.8673023000, ticks.single().price, 1e-10)
    }

    @Test fun acceptsOnlyThreeDigitIntegerAndLongDecimalLabels() {
        val ticks = ChartPriceAxisOcrParser.parse(listOf(
            ChartPriceAxisOcrParser.OcrLine("641,8672980000", 760, 200, 1000, 225),
            ChartPriceAxisOcrParser.OcrLine("641,8672970000", 760, 300, 1000, 325),
            ChartPriceAxisOcrParser.OcrLine("64,8672970000", 760, 400, 1000, 425),
            ChartPriceAxisOcrParser.OcrLine("641,867", 760, 500, 1000, 525)
        ), 1000, 1000)
        assertEquals(2, ticks.size)
    }

    @Test fun acceptsChfJpyOtcAxisPrecision() {
        val ticks = ChartPriceAxisOcrParser.parse(listOf(
            ChartPriceAxisOcrParser.OcrLine("194,39000000", 900, 250, 1000, 275),
            ChartPriceAxisOcrParser.OcrLine("194,32000000", 900, 350, 1000, 375),
            ChartPriceAxisOcrParser.OcrLine("194,25000000", 900, 450, 1000, 475),
            ChartPriceAxisOcrParser.OcrLine("194,18000000", 900, 550, 1000, 575)
        ), 1000, 1000)
        assertEquals(4, ticks.size)
        assertEquals(194.39, ticks.first().price, 1e-8)
    }

    @Test fun rejectsPanelTextClockAndPayout() {
        val ticks = ChartPriceAxisOcrParser.parse(listOf(
            ChartPriceAxisOcrParser.OcrLine("19:30", 900, 200, 970, 225),
            ChartPriceAxisOcrParser.OcrLine("82%", 900, 300, 970, 325),
            ChartPriceAxisOcrParser.OcrLine("HISTORY SINYAL", 900, 400, 970, 425)
        ), 1000, 1000)
        assertTrue(ticks.isEmpty())
    }

    @Test fun rejectsTextOutsideRightAxisAndChartHeight() {
        val ticks = ChartPriceAxisOcrParser.parse(listOf(
            ChartPriceAxisOcrParser.OcrLine("641,8672980000", 500, 200, 570, 225),
            ChartPriceAxisOcrParser.OcrLine("641,8672970000", 900, 80, 970, 95),
            ChartPriceAxisOcrParser.OcrLine("641,8672960000", 900, 790, 970, 815),
            ChartPriceAxisOcrParser.OcrLine("641,8672950000", 900, 200, 1001, 225)
        ), 1000, 1000)
        assertTrue(ticks.isEmpty())
    }

    @Test fun repairsOcrDigitConfusionsInStockityFormat() {
        assertEquals(641.8673000000, ChartPriceAxisOcrParser.normalizePrice("64I,8673000000")!!, 1e-9)
        assertNull(ChartPriceAxisOcrParser.normalizePrice("PAYOUT 82%"))
        assertNull(ChartPriceAxisOcrParser.normalizePrice("641.867"))
    }
}
