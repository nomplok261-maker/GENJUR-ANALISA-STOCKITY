package com.genjur.stokityrobot

/** Strict readiness gate: chart diagnostics alone are not live OHLC candles. */
object ChartReadinessGate {
    data class Inputs(
        val market: String?,
        val visualBars: Int,
        val calibratedBars: Int,
        val priceAxisConfirmed: Boolean,
        val timeAxisConfirmed: Boolean,
        val timeframe: ChartTimeframeOcrParser.Timeframe?,
        val cadenceMinutes: Double?
    )
    data class Result(val readyForOneMinuteOhlc: Boolean, val reason: String)

    fun evaluate(input: Inputs): Result {
        if (input.market.isNullOrBlank()) return Result(false, "Market belum teridentifikasi")
        if (input.visualBars < 12) return Result(false, "Candle visual belum cukup")
        if (!input.priceAxisConfirmed) return Result(false, "Kalibrasi sumbu harga belum valid")
        if (!input.timeAxisConfirmed) return Result(false, "Kalibrasi sumbu waktu belum valid")
        if (input.timeframe?.intervalMinutes != 1) return Result(false, "Timeframe chart belum terkonfirmasi 1m")
        val cadence = input.cadenceMinutes
        if (cadence == null || !cadence.isFinite() || kotlin.math.abs(cadence - 1.0) > 0.2)
            return Result(false, "Jarak candle belum cocok dengan 1m")
        if (input.calibratedBars < 35) return Result(false, "Candle harga terkalibrasi kurang dari 35")
        return Result(false, "Kalibrasi visual lolos awal; penetapan OHLC dan waktu penutupan belum divalidasi")
    }
}
