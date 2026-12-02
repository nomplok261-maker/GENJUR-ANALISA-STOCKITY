package com.genjur.stokityrobot

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Test

class ChartReadinessGateTest {
    private fun input(
        market: String? = "EUR/GBP OTC",
        visual: Int = 40,
        calibrated: Int = 40,
        price: Boolean = true,
        time: Boolean = true,
        timeframe: Int? = 1,
        cadence: Double? = 1.0
    ) = ChartReadinessGate.Inputs(market, visual, calibrated, price, time,
        timeframe?.let { ChartTimeframeOcrParser.Timeframe("${it}m", it) }, cadence)

    @Test fun rejectsMissingMarketAndInsufficientBars() {
        assertFalse(ChartReadinessGate.evaluate(input(market = null)).readyForOneMinuteOhlc)
        assertFalse(ChartReadinessGate.evaluate(input(visual = 5)).readyForOneMinuteOhlc)
    }
    @Test fun rejectsUnconfirmedAxesAndTimeframe() {
        assertFalse(ChartReadinessGate.evaluate(input(price = false)).readyForOneMinuteOhlc)
        assertFalse(ChartReadinessGate.evaluate(input(time = false)).readyForOneMinuteOhlc)
        assertFalse(ChartReadinessGate.evaluate(input(timeframe = 5)).readyForOneMinuteOhlc)
        assertFalse(ChartReadinessGate.evaluate(input(cadence = 5.0)).readyForOneMinuteOhlc)
    }
    @Test fun evenPassingDiagnosticsDoesNotClaimLiveOhlcReady() {
        val result = ChartReadinessGate.evaluate(input())
        assertFalse(result.readyForOneMinuteOhlc)
        assertEquals("Kalibrasi visual lolos awal; penetapan OHLC dan waktu penutupan belum divalidasi", result.reason)
    }
}
