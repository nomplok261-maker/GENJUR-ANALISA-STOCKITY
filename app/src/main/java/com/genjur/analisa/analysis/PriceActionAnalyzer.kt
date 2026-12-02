package com.genjur.analisa.analysis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** OHLC candle read from the currently visible chart only. */
data class VisibleCandle(val open: Double, val high: Double, val low: Double, val close: Double)

/** Edge handling is explicit because OHLC alone cannot identify clipped/forming candles. */
data class PriceActionOptions(
    val swingLookback: Int = 10,
    val breakoutLookback: Int = 5,
    val excludeFirstVisibleCandle: Boolean = false,
    val excludeLastVisibleCandle: Boolean = false,
    val lastCandleIsForming: Boolean = true,
    val minimumCandles: Int = 15
)

data class PriceActionResult(
    val buy: Double,
    val sell: Double,
    val label: String,
    val detail: String,
    val factorResult: FactorResult
)

/**
 * Pure scorer: it never fetches history and never changes/scrolls/pans the chart.
 * The caller must supply only candles actually visible on screen.
 */
class PriceActionAnalyzer(private val options: PriceActionOptions = PriceActionOptions()) {
    fun analyze(visibleCandles: List<VisibleCandle>): PriceActionResult {
        val from = if (options.excludeFirstVisibleCandle) 1 else 0
        val removeRightEdge = options.lastCandleIsForming || options.excludeLastVisibleCandle
        val to = visibleCandles.size - if (removeRightEdge) 1 else 0
        val candles = if (to > from) visibleCandles.subList(from, to) else emptyList()

        if (candles.size < options.minimumCandles) {
            return result(50.0, 50.0, "Data candle kurang",
                "Candle tersedia ${candles.size}; minimum ${options.minimumCandles}.", false)
        }

        // Invalid OCR rows are discarded; never infer or repair uncertain OHLC values.
        val valid = candles.filter {
            listOf(it.open, it.high, it.low, it.close).all(Double::isFinite) &&
                it.high >= max(it.open, it.close) &&
                it.low <= min(it.open, it.close) &&
                it.high >= it.low
        }
        if (valid.size < options.minimumCandles) {
            return result(50.0, 50.0, "Data candle tidak valid",
                "Candle OHLC valid ${valid.size}; minimum ${options.minimumCandles}.", false)
        }

        val last = valid.last()
        val lastRange = last.high - last.low
        if (lastRange <= 0.0) {
            return result(50.0, 50.0, "Belum ada arah jelas", "Range candle terakhir nol.", false)
        }

        // 1. Confirmed swing pivots: two bars left and two bars right.
        val swingBars = min(options.swingLookback.coerceAtLeast(5), valid.size - 5)
        val swingStart = (valid.size - swingBars).coerceAtLeast(0)
        val pivots = findPivots(valid, swingStart)
        val highs = pivots.filter { it.second == Pivot.HIGH }.takeLast(2).map { valid[it.first].high }
        val lows = pivots.filter { it.second == Pivot.LOW }.takeLast(2).map { valid[it.first].low }

        var swing = 0.0
        var swingLabel = "Swing campuran"
        if (highs.size == 2 && lows.size == 2) {
            val hh = highs[1] > highs[0]
            val hl = lows[1] > lows[0]
            val lh = highs[1] < highs[0]
            val ll = lows[1] < lows[0]
            swing = when {
                hh && hl -> 1.0
                lh && ll -> -1.0
                hh || hl -> 0.45
                lh || ll -> -0.45
                else -> 0.0
            }
            swingLabel = when {
                swing > 0 -> "Higher-high & higher-low"
                swing < 0 -> "Lower-high & lower-low"
                else -> "Swing campuran"
            }
        } else {
            val pair = if (highs.size == 2) highs else if (lows.size == 2) lows else emptyList()
            if (pair.size == 2) {
                swing = if (pair[1] > pair[0]) 0.35 else if (pair[1] < pair[0]) -0.35 else 0.0
                swingLabel = if (swing > 0) "Swing cenderung naik" else if (swing < 0) "Swing cenderung turun" else "Swing datar"
            }
        }

        // 2. Close breakout beyond the preceding N candles (excluding current candle).
        val breakoutN = min(options.breakoutLookback.coerceAtLeast(1), valid.size - 1)
        val previous = valid.subList(valid.size - 1 - breakoutN, valid.size - 1)
        val previousHigh = previous.maxOf { it.high }
        val previousLow = previous.minOf { it.low }
        val breakout = when {
            last.close > previousHigh -> 1.0
            last.close < previousLow -> -1.0
            else -> 0.0
        }

        // 3. Close location is continuous: -1 near low, +1 near high.
        val closePosition = (((last.close - last.low) / lastRange) * 2.0 - 1.0).coerceIn(-1.0, 1.0)

        // 4. Large body adds directional momentum; longer lower/upper wick signals rejection.
        val bodyRatio = abs(last.close - last.open) / lastRange
        val upperWick = (last.high - max(last.open, last.close)) / lastRange
        val lowerWick = (min(last.open, last.close) - last.low) / lastRange
        val bodyDirection = when {
            last.close > last.open -> 1.0
            last.close < last.open -> -1.0
            else -> 0.0
        }
        val bodyWick = (bodyDirection * bodyRatio + (lowerWick - upperWick) * (1.0 - bodyRatio))
            .coerceIn(-1.0, 1.0)

        // Weighted blend gives gradual scores rather than only 0/50/100.
        val weighted = swing * 0.35 + breakout * 0.25 + closePosition * 0.20 + bodyWick * 0.20
        val hasInformation = abs(weighted) >= 0.01 || valid.any { it.high > it.low }
        if (!hasInformation) {
            return result(50.0, 50.0, "Belum ada arah jelas", "Tidak ditemukan informasi arah yang cukup.", false)
        }

        val buy = (50.0 + weighted * 35.0).coerceIn(15.0, 85.0)
        val sell = 100.0 - buy
        val direction = when {
            buy >= 56.0 -> "bullish"
            sell >= 56.0 -> "bearish"
            else -> "campuran"
        }
        val supporting = when {
            weighted > 0.08 -> listOf(swingLabel, if (breakout > 0) "breakout" else null)
            weighted < -0.08 -> listOf(swingLabel, if (breakout < 0) "breakdown" else null)
            else -> listOf(swingLabel, "sinyal campuran")
        }.filterNotNull().distinct().joinToString(" & ")
        val label = "$supporting • $direction"
        val detail = "Swing ${fmt(swing)} | Breakout ${fmt(breakout)} | Posisi close ${fmt(closePosition)} | Body/wick ${fmt(bodyWick)} | BUY ${fmt(buy)} / SELL ${fmt(sell)}"
        return result(buy, sell, label, detail, true)
    }

    private enum class Pivot { HIGH, LOW }

    private fun findPivots(candles: List<VisibleCandle>, start: Int): List<Pair<Int, Pivot>> {
        val found = mutableListOf<Pair<Int, Pivot>>()
        // The final two bars cannot be confirmed pivots because two right-side bars are required.
        for (i in max(2, start)..(candles.size - 3)) {
            val current = candles[i]
            val left = candles.subList(i - 2, i)
            val right = candles.subList(i + 1, i + 3)
            if (left.all { current.high > it.high } && right.all { current.high >= it.high }) found += i to Pivot.HIGH
            if (left.all { current.low < it.low } && right.all { current.low <= it.low }) found += i to Pivot.LOW
        }
        return found.sortedBy { it.first }
    }

    private fun fmt(value: Double) = "%.1f".format(java.util.Locale.US, value)

    private fun result(buy: Double, sell: Double, label: String, detail: String, reliable: Boolean): PriceActionResult {
        val factor = FactorResult(
            category = FactorCategory.PRICE_ACTION,
            buyScore = buy,
            sellScore = sell,
            explanation = "$label — $detail",
            isReliable = reliable
        )
        return PriceActionResult(buy, sell, label, detail, factor)
    }
}
