package com.genjur.stokityrobot

import kotlin.math.abs

/** Confirms a visible timeframe label against the candle spacing estimated from chart pixels. */
object ChartTimeframeValidator {
    data class Result(val confirmed: Boolean, val message: String)

    fun validate(
        timeframe: ChartTimeframeOcrParser.Timeframe?,
        estimatedCadenceMinutes: Double?
    ): Result {
        if (timeframe == null) return Result(false, "label timeframe chart belum terbaca jelas")
        val cadence = estimatedCadenceMinutes
            ?: return Result(false, "jarak candle belum cukup untuk memeriksa timeframe")
        if (!cadence.isFinite() || cadence <= 0.0) {
            return Result(false, "estimasi jarak candle tidak valid")
        }
        val expected = timeframe.intervalMinutes.toDouble()
        val tolerance = maxOf(0.20, expected * 0.20)
        return if (abs(cadence - expected) <= tolerance) {
            Result(true, "label ${timeframe.label} cocok dengan jarak candle (estimasi)")
        } else {
            Result(false, "label ${timeframe.label} tidak cocok dengan jarak candle • WAIT")
        }
    }
}
