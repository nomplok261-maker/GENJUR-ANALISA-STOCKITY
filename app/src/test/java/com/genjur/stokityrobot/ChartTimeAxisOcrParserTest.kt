package com.genjur.stokityrobot

import org.junit.Assert.*
import org.junit.Test

class ChartTimeAxisOcrParserTest {
    @Test fun parsesStockityDottedAxisClockLabels() {
        assertEquals(0, ChartTimeAxisOcrParser.parseClock("00.00"))
        assertEquals(20, ChartTimeAxisOcrParser.parseClock("00.20"))
        assertEquals(20, ChartTimeAxisOcrParser.parseClock("OO.2O"))
        assertEquals(40, ChartTimeAxisOcrParser.parseClock("00 . 40"))
        assertEquals(20, ChartTimeAxisOcrParser.parseClock("label 00.20 |"))
    }

    @Test fun readsTicksAtStockityBottomPlotBoundary() {
        val ticks = ChartTimeAxisOcrParser.parse(listOf(
            ChartTimeAxisOcrParser.OcrLine("00.50", 20, 635, 65, 655),
            ChartTimeAxisOcrParser.OcrLine("01.00", 140, 635, 185, 655),
            ChartTimeAxisOcrParser.OcrLine("01.10", 250, 635, 295, 655),
            ChartTimeAxisOcrParser.OcrLine("01.20", 380, 635, 425, 655)
        ), 500, 1000)
        assertEquals(4, ticks.size)
    }

    @Test fun keepsClockSearchSeparateFromBottomToolbar() {
        val ticks = ChartTimeAxisOcrParser.parse(listOf(
            ChartTimeAxisOcrParser.OcrLine("14:00", 100, 760, 150, 785),
            ChartTimeAxisOcrParser.OcrLine("14:05", 400, 760, 450, 785),
            ChartTimeAxisOcrParser.OcrLine("14:10", 700, 760, 750, 785),
            ChartTimeAxisOcrParser.OcrLine("14:15", 900, 760, 950, 785)
        ), 1000, 1000)
        assertTrue(ticks.isEmpty())
    }

    @Test fun rejectsTextOutsideAxisAndInvalidTimes() {
        val ticks = ChartTimeAxisOcrParser.parse(listOf(
            ChartTimeAxisOcrParser.OcrLine("14:00", 100, 500, 150, 525),
            ChartTimeAxisOcrParser.OcrLine("25:90", 400, 635, 450, 655),
            ChartTimeAxisOcrParser.OcrLine("82%", 600, 635, 650, 655)
        ), 1000, 1000)
        assertTrue(ticks.isEmpty())
    }
}
