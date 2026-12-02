package com.genjur.stokityrobot

import org.junit.Assert.assertTrue
import org.junit.Test

class ChartOcrRawDiagnosticsTest {
    @Test fun includesRawTextAndNormalizedCoordinatesForAllChartRegions() {
        val output = ChartOcrRawDiagnostics.format(listOf(
            ChartOcrRawDiagnostics.Line("641,8673079000", 900, 300, 990, 320),
            ChartOcrRawDiagnostics.Line("08.10", 300, 840, 350, 860),
            ChartOcrRawDiagnostics.Line("1m", 420, 850, 455, 875)
        ), 1000, 1200)
        assertTrue(output.contains("641,8673079000@90,25"))
        assertTrue(output.contains("08.10@30,70"))
        assertTrue(output.contains("1m@42,70"))
    }

    @Test fun boundsOutputToThreeLinesPerRegion() {
        val lines = (0..8).map { i ->
            ChartOcrRawDiagnostics.Line("text" + i, 900, 300 + i, 990, 320 + i)
        }
        val output = ChartOcrRawDiagnostics.format(lines, 1000, 1200)
        assertTrue(output.contains("P[9]:"))
        assertTrue(!output.contains("text3"))
    }
}
