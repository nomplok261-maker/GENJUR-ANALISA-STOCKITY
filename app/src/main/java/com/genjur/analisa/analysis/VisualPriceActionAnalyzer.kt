package com.genjur.analisa.analysis

import kotlin.math.max
import kotlin.math.min

/** Visual-only chart reader. It scores candle pixels and never creates OHLC values. */
data class VisualFrame(val width: Int, val height: Int, val argb: IntArray) {
    init { require(width > 0 && height > 0 && argb.size == width * height) }
    fun pixel(x: Int, y: Int): Int = argb[y * width + x]
}

data class VisualBar(val x: Int, val top: Int, val bottom: Int, val bullish: Boolean)

data class VisualPriceActionResult(
    val buy: Double, val sell: Double, val label: String, val detail: String,
    val detectedBars: Int, val reliable: Boolean
) {
    fun asFactorResult() = FactorResult(FactorCategory.PRICE_ACTION, buy, sell, "$label — $detail", reliable)
}

class VisualPriceActionAnalyzer(
    private val minimumBars: Int = 6,
    private val minimumPixelsPerColumn: Int = 2,
    private val maxColumnGap: Int = 2
) {
    fun analyze(frame: VisualFrame): VisualPriceActionResult {
        if (frame.width < 30 || frame.height < 30) return neutral("Area chart terlalu kecil", 0)
        val bars = detectBars(frame)
        if (bars.size < minimumBars) return neutral("Candle visual belum cukup jelas", bars.size)
        val confirmed = bars.dropLast(1) // candle paling kanan mungkin masih berjalan
        if (confirmed.size < minimumBars - 1) return neutral("Menunggu candle terkonfirmasi", bars.size)

        val up = confirmed.count { it.bullish }
        val down = confirmed.size - up
        val colorBias = (up - down).toDouble() / confirmed.size
        val recent = confirmed.takeLast(min(8, confirmed.size))
        val first = recent.first()
        val last = recent.last()
        val topMove = first.top - last.top
        val bottomMove = first.bottom - last.bottom
        val structure = when {
            topMove > frame.height * 0.025 && bottomMove > frame.height * 0.015 -> 0.65
            topMove < -frame.height * 0.025 && bottomMove < -frame.height * 0.015 -> -0.65
            else -> 0.0
        }
        val recentColors = confirmed.takeLast(3).map { if (it.bullish) 1 else -1 }
        val previousColors = confirmed.dropLast(3).takeLast(3).map { if (it.bullish) 1 else -1 }
        val reversal = if (recentColors.isNotEmpty() && previousColors.isNotEmpty()) {
            ((recentColors.average() - previousColors.average()) / 2.0).coerceIn(-1.0, 1.0) * 0.25
        } else 0.0
        val weighted = (colorBias * 0.45 + structure * 0.40 + reversal * 0.15).coerceIn(-1.0, 1.0)
        val buy = (50.0 + weighted * 30.0).coerceIn(20.0, 80.0)
        val sell = 100.0 - buy
        val direction = when {
            buy >= 56.0 -> "bullish"
            sell >= 56.0 -> "bearish"
            else -> "sideways / campuran"
        }
        val detail = "Terbaca $up candle hijau / $down merah; struktur " +
            (if (structure > 0) "naik" else if (structure < 0) "turun" else "belum tegas") +
            "; BUY ${buy.toInt()} / SELL ${sell.toInt()}"
        return VisualPriceActionResult(buy, sell, "Visual $direction", detail, bars.size, true)
    }

    private fun detectBars(frame: VisualFrame): List<VisualBar> {
        val columns = mutableListOf<Column>()
        for (x in 0 until frame.width) {
            var green = 0
            var red = 0
            var top = frame.height
            var bottom = -1
            for (y in 0 until frame.height) {
                val c = frame.pixel(x, y)
                val r = c shr 16 and 0xff
                val g = c shr 8 and 0xff
                val b = c and 0xff
                val isGreen = g > 105 && g > r * 1.22 && g > b * 1.12
                val isRed = r > 165 && r > g * 1.28 && g > b * 1.12
                if (isGreen || isRed) {
                    if (isGreen) green++ else red++
                    top = min(top, y)
                    bottom = max(bottom, y)
                }
            }
            if (green + red >= minimumPixelsPerColumn) columns += Column(x, top, bottom, green, red)
        }
        val groups = mutableListOf<MutableList<Column>>()
        for (column in columns) {
            val group = groups.lastOrNull()
            if (group == null || column.x - group.last().x > maxColumnGap + 1) groups += mutableListOf(column)
            else group += column
        }
        return groups.mapNotNull { group ->
            val green = group.sumOf { it.green }
            val red = group.sumOf { it.red }
            if (green + red < minimumPixelsPerColumn * 2) null
            else VisualBar(group.map { it.x }.average().toInt(), group.minOf { it.top },
                group.maxOf { it.bottom }, green >= red)
        }
    }

    private fun neutral(reason: String, count: Int) =
        VisualPriceActionResult(50.0, 50.0, "WAIT", "$reason ($count candle)", count, false)

    private data class Column(val x: Int, val top: Int, val bottom: Int, val green: Int, val red: Int)
}
