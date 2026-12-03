package com.genjur.stokityrobot

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Deterministic analysis core. Input must be real, closed, one-minute OHLC candles. */
object SignalEngine {
    enum class Mode(val intervalMinutes: Int) { EVERY_MINUTE(1), EVERY_FIVE_MINUTES(5) }

    data class Candle(val timeMillis: Long, val open: Double, val high: Double, val low: Double, val close: Double) {
        fun isValid(): Boolean = timeMillis > 0L &&
            open.isFinite() && high.isFinite() && low.isFinite() && close.isFinite() &&
            open > 0.0 && high > 0.0 && low > 0.0 && close > 0.0 &&
            high >= max(open, close) && low <= min(open, close) && high >= low
    }

    data class Factor(val name: String, val weight: Int, val buy: Int, val sell: Int)
    data class Result(
        val ready: Boolean, val reason: String, val market: String?,
        val buyScore: Int?, val sellScore: Int?, val difference: Int?, val direction: String,
        val factors: List<Factor>, val signalAt: Long?, val entryAt: Long?, val expiryAt: Long?
    )

    private const val MIN_CANDLES = 35
    private val weights = listOf(20, 15, 10, 15, 15, 10, 10, 5)

    fun analyze(market: String?, candles: List<Candle>, mode: Mode, nowMillis: Long): Result {
        val symbol = market?.trim()?.takeIf { it.isNotEmpty() } ?: return waiting("Nama market belum terbaca")
        if (candles.size < MIN_CANDLES) return waiting("Data candle belum cukup (minimal $MIN_CANDLES)")
        if (candles.any { !it.isValid() }) return waiting("Data candle tidak valid")
        if (candles.zipWithNext().any { (a, b) -> b.timeMillis <= a.timeMillis }) return waiting("Urutan waktu candle tidak valid")

        val bars = candles.takeLast(120)
        val closes = bars.map { it.close }
        val last = bars.last()
        val averageTrueRange = atr(bars, 14)
        if (!averageTrueRange.isFinite() || averageTrueRange <= 0.0) return waiting("Volatilitas belum dapat dihitung")

        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
        val trend = ((ema9 - ema21) / averageTrueRange * 1.8).coerceIn(-1.0, 1.0)

        val roc3 = (last.close - closes[closes.lastIndex - 3]) / closes[closes.lastIndex - 3]
        val roc8 = (last.close - closes[closes.lastIndex - 8]) / closes[closes.lastIndex - 8]
        val momentum = ((roc3 * 0.65 + roc8 * 0.35) * 180.0 /
            (averageTrueRange / last.close * 100.0 + 0.0001)).coerceIn(-1.0, 1.0)

        val rsiValue = rsi(closes, 14)
        val rsiStrength = when {
            rsiValue >= 75.0 -> (70.0 - rsiValue) / 35.0
            rsiValue >= 55.0 -> (rsiValue - 50.0) / 25.0
            rsiValue <= 25.0 -> (30.0 - rsiValue) / 35.0
            rsiValue <= 45.0 -> (rsiValue - 50.0) / 25.0
            else -> 0.0
        }.coerceIn(-1.0, 1.0)

        val macdLine = ema(closes, 12) - ema(closes, 26)
        val macdSignalLine = macdSignal(closes)
        val macd = ((macdLine - macdSignalLine) / averageTrueRange * 3.0).coerceIn(-1.0, 1.0)

        val raw = listOf(
            "Trend" to trend,
            "Momentum" to momentum,
            "RSI" to rsiStrength,
            "MACD" to macd,
            "Candlestick" to candleStrength(bars.takeLast(3)),
            "Support / Resistance" to supportResistanceStrength(bars, last.close, averageTrueRange),
            "Price Action" to priceActionStrength(bars),
            "Bollinger Bands" to bollingerStrength(bars)
        )
        val factors = raw.mapIndexed { index, item ->
            Factor(item.first, weights[index], score(item.second), score(-item.second))
        }
        val buy = factors.sumOf { it.buy * it.weight } / 100
        val sell = factors.sumOf { it.sell * it.weight } / 100
        val difference = abs(buy - sell)
        val direction = when {
            difference <= 10 -> "WAIT"
            buy > sell -> "BUY"
            else -> "SELL"
        }

        val signalAt = (nowMillis / 60_000L) * 60_000L
        val minuteOfHour = ((signalAt / 60_000L) % 60L).toInt()
        if (minuteOfHour % mode.intervalMinutes != 0) {
            return Result(true, "Menunggu jadwal sinyal ${mode.intervalMinutes} menit", symbol,
                buy, sell, difference, "WAIT", factors, null, null, null)
        }
        val entryAt = signalAt + 60_000L
        val expiryAt = entryAt + 60_000L
        return Result(true, if (direction == "WAIT") "Selisih skor tidak lebih dari 10 poin" else "Analisa selesai",
            symbol, buy, sell, difference, direction, factors, signalAt, entryAt, expiryAt)
    }

    private fun waiting(reason: String) = Result(false, reason, null, null, null, null, "WAIT", emptyList(), null, null, null)
    private fun score(strength: Double) = (50.0 + strength.coerceIn(-1.0, 1.0) * 50.0).toInt().coerceIn(0, 100)

    private fun ema(values: List<Double>, period: Int): Double {
        val alpha = 2.0 / (period + 1.0)
        var value = values.take(period).average()
        for (i in period until values.size) value += alpha * (values[i] - value)
        return value
    }

    private fun rsi(values: List<Double>, period: Int): Double {
        var gains = 0.0
        var losses = 0.0
        for (i in values.size - period until values.size) {
            val change = values[i] - values[i - 1]
            if (change > 0) gains += change else losses -= change
        }
        if (losses == 0.0) return if (gains == 0.0) 50.0 else 100.0
        val relativeStrength = (gains / period) / (losses / period)
        return 100.0 - 100.0 / (1.0 + relativeStrength)
    }

    private fun macdSignal(values: List<Double>): Double {
        val series = (25 until values.size).map { index ->
            val prefix = values.take(index + 1)
            ema(prefix, 12) - ema(prefix, 26)
        }
        return ema(series, min(9, series.size))
    }

    private fun atr(bars: List<Candle>, period: Int): Double {
        val ranges = (1 until bars.size).map { i ->
            val c = bars[i]
            val previous = bars[i - 1].close
            max(c.high - c.low, max(abs(c.high - previous), abs(c.low - previous)))
        }
        return ranges.takeLast(period).average()
    }

    private fun candleStrength(recent: List<Candle>): Double {
        val weighted = recent.mapIndexed { index, c ->
            val range = (c.high - c.low).coerceAtLeast(0.0000001)
            val body = (c.close - c.open) / range
            val closeLocation = ((c.close - c.low) / range - 0.5) * 2.0
            (body * 0.65 + closeLocation * 0.35) * (index + 1)
        }
        return (weighted.sum() / (recent.size * (recent.size + 1) / 2.0)).coerceIn(-1.0, 1.0)
    }

    private fun supportResistanceStrength(bars: List<Candle>, price: Double, atr: Double): Double {
        val window = bars.takeLast(30)
        val support = window.minOf { it.low }
        val resistance = window.maxOf { it.high }
        val nearSupport = (1.0 - (price - support) / atr / 2.5).coerceIn(0.0, 1.0)
        val nearResistance = (1.0 - (resistance - price) / atr / 2.5).coerceIn(0.0, 1.0)
        return (nearSupport - nearResistance).coerceIn(-1.0, 1.0)
    }

    private fun priceActionStrength(bars: List<Candle>): Double {
        val window = bars.takeLast(8)
        var bullish = 0
        var bearish = 0
        for (i in 1 until window.size) {
            if (window[i].high > window[i - 1].high) bullish++
            if (window[i].low > window[i - 1].low) bullish++
            if (window[i].high < window[i - 1].high) bearish++
            if (window[i].low < window[i - 1].low) bearish++
        }
        return ((bullish - bearish) / 14.0).coerceIn(-1.0, 1.0)
    }

    private fun bollingerStrength(bars: List<Candle>): Double {
        val closes = bars.takeLast(20).map { it.close }
        if (closes.size < 20) return 0.0
        val middle = closes.average()
        val variance = closes.map { (it - middle) * (it - middle) }.average()
        val deviation = kotlin.math.sqrt(variance)
        val upper = middle + 2.0 * deviation
        val lower = middle - 2.0 * deviation
        if (upper <= lower) return 0.0
        val percentB = (closes.last() - lower) / (upper - lower)
        return ((percentB - 0.5) * 2.0).coerceIn(-1.0, 1.0)
    }
}


/**
 * Visual-only indicators reconstructed from candle pixel geometry.
 * Values are scale-invariant proxies, not broker OHLC or executable signals.
 */
object VisualFactorEngine {
    private const val MIN_BARS = 12
    private const val MIN_INDICATOR_BARS = 35

    fun analyze(bars: List<ChartCandleDetector.VisualBar>): List<String> {
        if (bars.size < MIN_BARS) return listOf(
            "Menunggu candle visual (minimal 12)", "Menunggu candle visual",
            "Butuh minimal 35 candle visual untuk RSI", "Butuh minimal 35 candle visual untuk MACD",
            "Menunggu candle visual", "Menunggu candle visual", "Menunggu candle visual", "Menunggu candle visual"
        )
        val ordered = bars.sortedBy { it.centerX }
        val recent = ordered.takeLast(20)
        val closes = ordered.map { -it.closeY.toDouble() }
        val rsi = if (ordered.size >= MIN_INDICATOR_BARS) calculateRsi(closes, 14) else null
        val macd = if (ordered.size >= MIN_INDICATOR_BARS) calculateMacdHistogram(closes) else null

        val closeSeries = recent.map { -it.closeY.toDouble() }
        val meanX = (closeSeries.size - 1) / 2.0
        val meanY = closeSeries.average()
        val denominator = closeSeries.indices.sumOf { (it - meanX) * (it - meanX) }
        val slope = if (denominator == 0.0) 0.0 else closeSeries.indices.sumOf {
            (it - meanX) * (closeSeries[it] - meanY)
        } / denominator
        val visualSpan = (closeSeries.maxOrNull()!! - closeSeries.minOrNull()!!).coerceAtLeast(1.0)
        val regressionBias = (slope * 19.0 / visualSpan).coerceIn(-1.0, 1.0)
        val sma20 = closes.takeLast(20).average()
        val smaBias = ((closes.last() - sma20) / visualSpan * 5.0).coerceIn(-1.0, 1.0)
        val trendStrength = (regressionBias * 0.65 + smaBias * 0.35).coerceIn(-1.0, 1.0)
        val trend = (when {
            trendStrength > 0.12 -> "Visual cenderung naik"
            trendStrength < -0.12 -> "Visual cenderung turun"
            else -> "Visual sideways"
        }) + " • " + percent(kotlin.math.abs(trendStrength))

        val prior = ordered.dropLast(5).takeLast(5)
        val latest = ordered.takeLast(5)
        val momentumDelta = latest.count { it.bullish } - prior.count { it.bullish }
        val momentum = when {
            momentumDelta >= 2 -> "Dorongan bullish meningkat"
            momentumDelta <= -2 -> "Dorongan bearish meningkat"
            else -> "Dorongan visual campuran"
        }
        val rsiText = rsi?.let { "Visual RSI(14) ≈ ${format(it)}" } ?: "Butuh minimal 35 candle visual"
        val macdText = macd?.let {
            "Visual MACD hist ${if (it >= 0) "+" else ""}${format(it)}"
        } ?: "Butuh minimal 35 candle visual"

        val lastThree = latest.takeLast(3)
        val bullishCount = lastThree.count { it.bullish }
        val candle = (when (bullishCount) {
            3 -> "3 candle visual bullish"
            0 -> "3 candle visual bearish"
            else -> "Pola visual campuran"
        }) + " • " + percent(lastThree.map { it.confidence }.average())

        val topEdge = recent.minOf { it.topY }.toDouble()
        val bottomEdge = recent.maxOf { it.bottomY }.toDouble()
        val lastCenter = (ordered.last().topY + ordered.last().bottomY) / 2.0
        val position = if (bottomEdge > topEdge) ((lastCenter - topEdge) / (bottomEdge - topEdge)).coerceIn(0.0, 1.0) else 0.5
        val sr = when {
            position >= 0.82 -> "Dekat area support visual"
            position <= 0.18 -> "Dekat area resistance visual"
            else -> "Di tengah rentang visual"
        }

        val structure = ordered.takeLast(8)
        var higher = 0
        var lower = 0
        for (i in 1 until structure.size) {
            if (structure[i].topY < structure[i - 1].topY) higher++
            if (structure[i].bottomY < structure[i - 1].bottomY) higher++
            if (structure[i].topY > structure[i - 1].topY) lower++
            if (structure[i].bottomY > structure[i - 1].bottomY) lower++
        }
        val priceAction = when {
            higher >= 8 -> "Struktur visual higher high/low"
            lower >= 8 -> "Struktur visual lower high/low"
            else -> "Struktur visual belum tegas"
        }

        val heights = recent.map { (it.bottomY - it.topY).coerceAtLeast(1).toDouble() }
        val baseline = heights.dropLast(5).takeLast(10).average().takeIf { it.isFinite() && it > 0.0 } ?: heights.average()
        val latestRange = heights.takeLast(5).average()
        val bbWindow = closes.takeLast(20)
        val bbMiddle = bbWindow.average()
        val bbDeviation = kotlin.math.sqrt(bbWindow.map { (it - bbMiddle) * (it - bbMiddle) }.average())
        val bbUpper = bbMiddle + 2.0 * bbDeviation
        val bbLower = bbMiddle - 2.0 * bbDeviation
        val bbPercentB = if (bbUpper > bbLower) {
            (bbWindow.last() - bbLower) / (bbUpper - bbLower)
        } else 0.5
        val bollinger = "Bollinger Bands • %B " + format(bbPercentB) + " • " + when {
            bbPercentB > 1.0 -> "di atas upper band"
            bbPercentB < 0.0 -> "di bawah lower band"
            bbPercentB > 0.55 -> "di atas middle band"
            bbPercentB < 0.45 -> "di bawah middle band"
            else -> "dekat middle band"
        }
        return listOf(trend, momentum, rsiText, macdText, candle, sr, priceAction, bollinger)
    }

    private fun calculateRsi(values: List<Double>, period: Int): Double? {
        if (values.size <= period) return null
        var gains = 0.0
        var losses = 0.0
        for (i in 1..period) {
            val change = values[i] - values[i - 1]
            if (change > 0.0) gains += change else losses -= change
        }
        var averageGain = gains / period
        var averageLoss = losses / period
        for (i in period + 1 until values.size) {
            val change = values[i] - values[i - 1]
            averageGain = (averageGain * (period - 1) + change.coerceAtLeast(0.0)) / period
            averageLoss = (averageLoss * (period - 1) + (-change).coerceAtLeast(0.0)) / period
        }
        if (averageLoss == 0.0) return if (averageGain == 0.0) 50.0 else 100.0
        val rs = averageGain / averageLoss
        return (100.0 - 100.0 / (1.0 + rs)).takeIf { it.isFinite() }
    }

    private fun calculateMacdHistogram(values: List<Double>): Double? {
        if (values.size < MIN_INDICATOR_BARS) return null
        val fast = emaSeries(values, 12)
        val slow = emaSeries(values, 26)
        val macdLine = fast.indices.map { fast[it] - slow[it] }
        val signal = emaSeries(macdLine, 9)
        return (macdLine.last() - signal.last()).takeIf { it.isFinite() }
    }

    private fun emaSeries(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        var current = values.first()
        return values.mapIndexed { index, value ->
            if (index == 0) current = value else current += alpha * (value - current)
            current
        }
    }

    private fun format(value: Double): String =
        String.format(java.util.Locale.US, "%.1f", value)

    private fun percent(value: Double): String =
        (value.coerceIn(0.0, 1.0) * 100.0).toInt().toString() + "%"
}
