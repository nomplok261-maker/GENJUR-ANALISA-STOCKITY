package com.genjur.analisa.analysis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Support/resistance estimated only from fully visible, closed candle pixels.
 * No chart scrolling, OCR, OHLC, or off-screen history is used.
 */
data class VisualSupportResistanceResult(
    val buy: Double,
    val sell: Double,
    val label: String,
    val detail: String,
    val visibleCandleCount: Int,
    val reliable: Boolean
) {
    fun asFactorResult() = FactorResult(
        FactorCategory.SUPPORT_RESISTANCE, buy, sell, "$label — $detail", reliable
    )
}

class VisualSupportResistanceAnalyzer(
    private val minimumCandles: Int = 15,
    private val edgeMarginRatio: Double = 0.02
) {
    fun analyze(frame: VisualFrame): VisualSupportResistanceResult {
        if (frame.width < 30 || frame.height < 30) return insufficient(0)

        val detected = detectBars(frame)
        // Exclude any bar touching the chart crop edges, then exclude the live rightmost bar.
        val edgeMargin = (frame.width * edgeMarginRatio).toInt()
        val fullyVisible = detected.filter { it.x > edgeMargin && it.x < frame.width - edgeMargin }
        val closed = fullyVisible.dropLast(1)
        if (closed.size < minimumCandles) return insufficient(closed.size)

        val count = closed.size
        val lookback = min(10, count - 5).coerceAtLeast(1)
        val recent = closed.takeLast(lookback)
        val prior = closed.dropLast(1).takeLast(lookback)
        val resistanceY = recent.minOf { it.top }
        val supportY = recent.maxOf { it.bottom }
        val last = closed.last()
        val previousResistance = prior.minOfOrNull { it.top } ?: resistanceY
        val previousSupport = prior.maxOfOrNull { it.bottom } ?: supportY

        // Screen coordinates grow downward: a smaller y is a higher chart level.
        val breakoutUp = last.top < previousResistance - frame.height * 0.012
        val breakoutDown = last.bottom > previousSupport + frame.height * 0.012
        val tolerance = max(2, (frame.height * 0.018).toInt())
        val nearResistance = abs(last.top - resistanceY) <= tolerance
        val nearSupport = abs(last.bottom - supportY) <= tolerance

        val bias = when {
            breakoutUp && !breakoutDown -> 0.75
            breakoutDown && !breakoutUp -> -0.75
            nearSupport && !nearResistance -> 0.35
            nearResistance && !nearSupport -> -0.35
            else -> 0.0
        }
        val buy = (50.0 + bias * 30.0).coerceIn(20.0, 80.0)
        val sell = 100.0 - buy
        val label = when {
            breakoutUp -> "Breakout resistance"
            breakoutDown -> "Breakdown support"
            nearSupport -> "Dekat support"
            nearResistance -> "Dekat resistance"
            else -> "Support/Resistance netral"
        }
        val detail = "Candle valid $count; lookback $lookback; BUY ${buy.toInt()} / SELL ${sell.toInt()}"
        return VisualSupportResistanceResult(buy, sell, label, detail, count, true)
    }

    private fun detectBars(frame: VisualFrame): List<VisualBar> {
        val result = mutableListOf<VisualBar>()
        var x = 0
        while (x < frame.width) {
            var top = frame.height
            var bottom = -1
            var green = 0
            var red = 0
            var y = 0
            while (y < frame.height) {
                val c = frame.pixel(x, y)
                val r = c ushr 16 and 0xff
                val g = c ushr 8 and 0xff
                val b = c and 0xff
                val isGreen = g > 105 && g > r * 1.22 && g > b * 1.12
                val isRed = r > 165 && r > g * 1.28 && g > b * 1.12
                if (isGreen || isRed) {
                    top = min(top, y)
                    bottom = max(bottom, y)
                    if (isGreen) green++ else red++
                }
                y++
            }
            if (green + red >= 2) {
                result += VisualBar(x, top, bottom, green >= red)
            }
            x++
        }
        // Merge adjacent colored columns belonging to one candle.
        val merged = mutableListOf<VisualBar>()
        for (bar in result) {
            val prev = merged.lastOrNull()
            if (prev != null && bar.x - prev.x <= 3) {
                merged[merged.lastIndex] = VisualBar(
                    (prev.x + bar.x) / 2,
                    min(prev.top, bar.top),
                    max(prev.bottom, bar.bottom),
                    prev.bullish
                )
            } else merged += bar
        }
        return merged
    }

    private fun insufficient(count: Int) = VisualSupportResistanceResult(
        50.0, 50.0, "Data candle kurang",
        "Diperlukan minimal 15 candle utuh yang sudah close; terbaca $count",
        count, false
    )
}
