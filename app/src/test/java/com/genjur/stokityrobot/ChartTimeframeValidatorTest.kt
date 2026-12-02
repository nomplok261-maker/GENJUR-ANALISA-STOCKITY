package com.genjur.stokityrobot

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartTimeframeValidatorTest {
    private val fiveMinutes = ChartTimeframeOcrParser.Timeframe("5m", 5)

    @Test fun confirmsOnlyWhenLabelAndCadenceAgree() {
        assertTrue(ChartTimeframeValidator.validate(fiveMinutes, 5.4).confirmed)
        assertFalse(ChartTimeframeValidator.validate(fiveMinutes, 1.0).confirmed)
    }

    @Test fun missingInputsNeverConfirm() {
        assertFalse(ChartTimeframeValidator.validate(null, 5.0).confirmed)
        assertFalse(ChartTimeframeValidator.validate(fiveMinutes, null).confirmed)
        assertFalse(ChartTimeframeValidator.validate(fiveMinutes, Double.NaN).confirmed)
    }
}
