package com.genjur.stokityrobot

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Maps chart X coordinates to clock minutes using visible bottom-axis OCR labels.
 * This is a diagnostic estimate only: it has no calendar date and cannot prove
 * the selected broker timeframe or candle-close semantics.
 */
object ChartTimeScaleCalibrator {
    data class Calibration internal constructor(
        private val intercept: Double,
        private val minutesPerPixel: Double,
        val rSquared: Double,
        val tickCount: Int
    ) {
        fun minuteAt(x: Double): Double? =
            (intercept + minutesPerPixel * x).takeIf { x.isFinite() && it.isFinite() }

        fun estimateCadenceMinutes(candleCentersX: List<Int>): Double? {
            if (candleCentersX.size < MIN_CANDLES_FOR_CADENCE) return null
            val centers = candleCentersX.distinct().sorted()
            if (centers.size < MIN_CANDLES_FOR_CADENCE) return null
            val intervals = centers.zipWithNext().map { (a, b) ->
                (b - a) * abs(minutesPerPixel)
            }
            if (intervals.any { !it.isFinite() || it <= 0.0 }) return null
            val sorted = intervals.sorted()
            val median = sorted[sorted.size / 2]
            if (median !in MIN_CADENCE_MINUTES..MAX_CADENCE_MINUTES) return null
            val mean = intervals.average()
            val variance = intervals.map { (it - mean) * (it - mean) }.average()
            val coefficientOfVariation = sqrt(variance) / median
            return median.takeIf { coefficientOfVariation <= MAX_CADENCE_VARIATION }
        }
    }

    private const val MIN_TICKS = 3
    private const val MIN_X_SPAN = 120.0
    private const val MIN_R_SQUARED = 0.995
    private const val MAX_LABEL_GAP_MINUTES = 360
    private const val MIN_CANDLES_FOR_CADENCE = 8
    private const val MIN_CADENCE_MINUTES = 0.25
    private const val MAX_CADENCE_MINUTES = 120.0
    private const val MAX_CADENCE_VARIATION = 0.25

    fun calibrate(ticks: List<ChartTimeAxisOcrParser.TimeTick>): Calibration? {
        val ordered = ticks.filter { it.centerX.isFinite() && it.minuteOfDay in 0..1439 }
            .distinctBy { it.centerX to it.minuteOfDay }
            .sortedBy { it.centerX }
        if (ordered.size < MIN_TICKS) return null
        if (ordered.last().centerX - ordered.first().centerX < MIN_X_SPAN) return null

        var dayOffset = 0
        var previous = ordered.first().minuteOfDay
        val points = mutableListOf<Pair<Double, Double>>()
        points += ordered.first().centerX to previous.toDouble()
        for (tick in ordered.drop(1)) {
            var current = tick.minuteOfDay + dayOffset
            if (current <= previous) {
                if (previous - current > 720) {
                    dayOffset += 1440
                    current = tick.minuteOfDay + dayOffset
                } else return null
            }
            val gap = current - previous
            if (gap !in 1..MAX_LABEL_GAP_MINUTES) return null
            points += tick.centerX to current.toDouble()
            previous = current
        }

        val meanX = points.map { it.first }.average()
        val meanTime = points.map { it.second }.average()
        val denominator = points.sumOf { (it.first - meanX) * (it.first - meanX) }
        if (denominator <= 0.0) return null
        val slope = points.sumOf { (it.first - meanX) * (it.second - meanTime) } / denominator
        if (!slope.isFinite() || slope <= 0.0) return null
        val intercept = meanTime - slope * meanX
        val total = points.sumOf { (it.second - meanTime) * (it.second - meanTime) }
        if (total <= 0.0) return null
        val residual = points.sumOf {
            val error = it.second - (intercept + slope * it.first)
            error * error
        }
        val rSquared = 1.0 - residual / total
        if (!rSquared.isFinite() || rSquared < MIN_R_SQUARED) return null
        return Calibration(intercept, slope, rSquared, points.size)
    }
}
