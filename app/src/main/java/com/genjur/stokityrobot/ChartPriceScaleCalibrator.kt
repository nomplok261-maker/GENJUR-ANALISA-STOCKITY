package com.genjur.stokityrobot

import kotlin.math.abs
import kotlin.math.max

/**
 * Converts chart Y coordinates to prices only when the visible price axis provides
 * a consistent, sufficiently separated set of OCR price ticks.
 *
 * This class deliberately does not assign candle timestamps. Price calibration alone
 * is not enough to create a SignalEngine.Candle: the chart timeframe and candle-close
 * times must also be independently verified.
 */
object ChartPriceScaleCalibrator {
    data class PriceTick(val centerY: Double, val price: Double)

    data class PriceOhlc(
        val open: Double,
        val high: Double,
        val low: Double,
        val close: Double,
        val sourceConfidence: Double
    ) {
        fun isValid(): Boolean =
            listOf(open, high, low, close).all { it.isFinite() && it > 0.0 } &&
                high >= max(open, close) && low <= minOf(open, close) &&
                high >= low && sourceConfidence in 0.0..1.0
    }

    data class Calibration internal constructor(
        private val intercept: Double,
        private val pricePerPixel: Double,
        val rSquared: Double,
        val tickCount: Int
    ) {
        fun priceAt(centerY: Double): Double? {
            if (!centerY.isFinite()) return null
            return (intercept + pricePerPixel * centerY)
                .takeIf { it.isFinite() && it > 0.0 }
        }

        fun candleFrom(bar: ChartCandleDetector.VisualBar): PriceOhlc? {
            if (bar.confidence < MIN_CANDLE_CONFIDENCE) return null
            val open = priceAt(bar.openY.toDouble()) ?: return null
            val close = priceAt(bar.closeY.toDouble()) ?: return null
            val high = priceAt(bar.topY.toDouble()) ?: return null
            val low = priceAt(bar.bottomY.toDouble()) ?: return null
            val result = PriceOhlc(open, max(high, low), minOf(high, low), close, bar.confidence)
            return result.takeIf { it.isValid() }
        }
    }

    private const val MIN_TICKS = 2
    private const val MIN_VERTICAL_SPAN = 30.0
    private const val MIN_R_SQUARED = 0.985
    private const val MAX_STEP_DEVIATION = 0.18
    private const val MIN_CANDLE_CONFIDENCE = 0.72

    /**
     * Fits a linear price axis to OCR tick labels and their bounding-box center Y.
     * Tick labels must already be parsed as numeric prices by the caller.
     */
    fun calibrate(ticks: List<PriceTick>): Calibration? {
        val sorted = ticks.filter { it.centerY.isFinite() && it.price.isFinite() && it.price > 0.0 }
            .sortedBy { it.centerY }
        // Collapse overlapping OCR boxes; a label within 15 px is not a separate scale tick.
        val valid = sorted.fold(mutableListOf<PriceTick>()) { acc, tick ->
            if (acc.isEmpty() || tick.centerY - acc.last().centerY >= 15.0) acc.add(tick)
            acc
        }
        if (valid.size < MIN_TICKS) return null
        if (valid.last().centerY - valid.first().centerY < MIN_VERTICAL_SPAN) return null

        val priceSteps = valid.zipWithNext().map { (a, b) -> b.price - a.price }
        if (priceSteps.any { it == 0.0 }) return null
        val absoluteSteps = priceSteps.map { abs(it) }.sorted()
        val medianStep = absoluteSteps[absoluteSteps.size / 2]
        if (medianStep <= 0.0 || absoluteSteps.any { abs(it - medianStep) / medianStep > MAX_STEP_DEVIATION }) return null
        val allIncreasing = priceSteps.all { it > 0.0 }
        val allDecreasing = priceSteps.all { it < 0.0 }
        if (!allIncreasing && !allDecreasing) return null

        val meanY = valid.map { it.centerY }.average()
        val meanPrice = valid.map { it.price }.average()
        val denominator = valid.sumOf { (it.centerY - meanY) * (it.centerY - meanY) }
        if (denominator <= 0.0) return null

        val slope = valid.sumOf { (it.centerY - meanY) * (it.price - meanPrice) } / denominator
        if (!slope.isFinite() || abs(slope) < 1e-12) return null
        val intercept = meanPrice - slope * meanY
        val total = valid.sumOf { (it.price - meanPrice) * (it.price - meanPrice) }
        if (total <= 0.0) return null
        val residual = valid.sumOf {
            val error = it.price - (intercept + slope * it.centerY)
            error * error
        }
        val rSquared = 1.0 - residual / total
        if (!rSquared.isFinite() || rSquared < MIN_R_SQUARED) return null

        return Calibration(intercept, slope, rSquared, valid.size)
    }
}
