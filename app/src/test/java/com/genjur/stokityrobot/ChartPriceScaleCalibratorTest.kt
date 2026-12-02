package com.genjur.stokityrobot

import org.junit.Assert.*
import org.junit.Test

class ChartPriceScaleCalibratorTest {
    @Test fun mapsYCoordinatesUsingIncreasingPriceAxis() {
        val calibration = ChartPriceScaleCalibrator.calibrate(
            listOf(
                ChartPriceScaleCalibrator.PriceTick(100.0, 1.20),
                ChartPriceScaleCalibrator.PriceTick(200.0, 1.10),
                ChartPriceScaleCalibrator.PriceTick(300.0, 1.00)
            )
        )
        assertNotNull(calibration)
        assertEquals(1.15, calibration!!.priceAt(150.0)!!, 1e-9)
    }

    @Test fun mapsYCoordinatesWhenPriceIncreasesDownward() {
        val calibration = ChartPriceScaleCalibrator.calibrate(
            listOf(
                ChartPriceScaleCalibrator.PriceTick(100.0, 100.0),
                ChartPriceScaleCalibrator.PriceTick(200.0, 110.0),
                ChartPriceScaleCalibrator.PriceTick(300.0, 120.0)
            )
        )
        assertNotNull(calibration)
        assertEquals(115.0, calibration!!.priceAt(250.0)!!, 1e-9)
    }

    @Test fun rejectsInsufficientOrTooCloselySpacedTicks() {
        assertNull(ChartPriceScaleCalibrator.calibrate(
            listOf(ChartPriceScaleCalibrator.PriceTick(100.0, 1.2))
        ))
        assertNull(ChartPriceScaleCalibrator.calibrate(
            listOf(
                ChartPriceScaleCalibrator.PriceTick(100.0, 1.2),
                ChartPriceScaleCalibrator.PriceTick(120.0, 1.1)
            )
        ))
    }

    @Test fun rejectsNonMonotonicAndInconsistentAxisLabels() {
        assertNull(ChartPriceScaleCalibrator.calibrate(
            listOf(
                ChartPriceScaleCalibrator.PriceTick(100.0, 1.2),
                ChartPriceScaleCalibrator.PriceTick(200.0, 1.1),
                ChartPriceScaleCalibrator.PriceTick(300.0, 1.15)
            )
        ))
        assertNull(ChartPriceScaleCalibrator.calibrate(
            listOf(
                ChartPriceScaleCalibrator.PriceTick(100.0, 1.2),
                ChartPriceScaleCalibrator.PriceTick(200.0, 1.0),
                ChartPriceScaleCalibrator.PriceTick(300.0, 0.7)
            )
        ))
    }

    @Test fun rejectsInvalidTickValues() {
        assertNull(ChartPriceScaleCalibrator.calibrate(
            listOf(
                ChartPriceScaleCalibrator.PriceTick(100.0, Double.NaN),
                ChartPriceScaleCalibrator.PriceTick(200.0, 1.1)
            )
        ))
    }
}
