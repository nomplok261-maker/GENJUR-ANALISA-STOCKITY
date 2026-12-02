package com.genjur.stokityrobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChartTimeframeOcrParserTest {
    @Test fun readsOneMinuteSelectorAtItsActualBottomToolbarPosition() {
        val result = ChartTimeframeOcrParser.parse(
            listOf(ChartTimeframeOcrParser.OcrLine("1m", 190, 825, 225, 855)), 500, 1200
        )
        assertEquals(1, result?.intervalMinutes)
    }

    @Test fun toolbarSearchDoesNotDependOnCandleHigh() {
        val bounds = ChartPlotBounds(100, 760, 350, 620)
        val result = ChartTimeframeOcrParser.parse(listOf(
            ChartTimeframeOcrParser.OcrLine("5m", 350, 650, 390, 680)
        ), 1000, 1000, bounds)
        assertEquals(5, result?.intervalMinutes)
    }

    @Test fun parsesExplicitToolbarMinuteAndHourLabels() {
        val minute = ChartTimeframeOcrParser.parse(
            listOf(ChartTimeframeOcrParser.OcrLine("5m", 140, 520, 165, 545)), 400, 800
        )
        assertEquals(5, minute?.intervalMinutes)
        val hour = ChartTimeframeOcrParser.parse(
            listOf(ChartTimeframeOcrParser.OcrLine("H1", 140, 520, 165, 545)), 400, 800
        )
        assertEquals(60, hour?.intervalMinutes)
    }

    @Test fun rejectsLabelsOutsideToolbarBand() {
        val result = ChartTimeframeOcrParser.parse(
            listOf(ChartTimeframeOcrParser.OcrLine("5m", 40, 200, 65, 220)), 400, 800
        )
        assertNull(result)
    }

    @Test fun acceptsSplitAndExpandedOcrTokens() {
        assertEquals(1, ChartTimeframeOcrParser.parseTokens("M 1").single().intervalMinutes)
        assertEquals(5, ChartTimeframeOcrParser.parseTokens("5 min").single().intervalMinutes)
        assertEquals(15, ChartTimeframeOcrParser.parseTokens("15 minutes").single().intervalMinutes)
    }

    @Test fun rejectsUnknownAndAmbiguousLabelsIncludingSameLine() {
        val unknown = ChartTimeframeOcrParser.parse(
            listOf(ChartTimeframeOcrParser.OcrLine("MODE 1", 40, 20, 100, 42)), 400, 800
        )
        assertNull(unknown)
        val ambiguous = ChartTimeframeOcrParser.parse(listOf(
            ChartTimeframeOcrParser.OcrLine("1m", 140, 520, 165, 545),
            ChartTimeframeOcrParser.OcrLine("5m", 180, 520, 205, 545)
        ), 400, 800)
        assertNull(ambiguous)
        assertEquals(2, ChartTimeframeOcrParser.parseTokens("1m 5m").size)
    }
}
