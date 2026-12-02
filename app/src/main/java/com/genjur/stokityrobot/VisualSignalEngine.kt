package com.genjur.stokityrobot

import kotlin.math.abs
import kotlin.math.roundToInt

/** Pixel-only heuristic scoring; not broker OHLC and not a profitability guarantee. */
object VisualSignalEngine {
    data class Decision(val buy:Int,val sell:Int,val difference:Int,val direction:String,val reason:String,val factors:List<String>,val descriptions:List<String>)
    const val MIN_BARS=35
    const val MIN_DIFFERENCE=15
    const val MACD_NEUTRAL_RATIO=0.025

    fun analyze(input:List<ChartCandleDetector.VisualBar>,threshold:Int=MIN_DIFFERENCE):Decision? {
        val bars=input.sortedBy{it.centerX}.takeLast(60)
        if(bars.size<MIN_BARS)return null
        val closes=bars.map { -it.closeY.toDouble() } // Android Y grows downward: smaller closeY means higher price.
        val recent=closes.takeLast(35)
        val span=(recent.maxOrNull()!!-recent.minOrNull()!!).coerceAtLeast(1.0)
        // Determine chart direction from robust early/late close medians.
        // A few noisy candles at the right edge must not flip a clear trend.
        // If median movement and regression disagree, treat trend as uncertain.
        val earlyMedian = median(recent.take(7))
        val lateMedian = median(recent.takeLast(7))
        val medianMove = lateMedian - earlyMedian
        val regressionMove = linearSlope(recent) * 34.0
        val directionConflict = medianMove * regressionMove < 0.0
        val trend = if (directionConflict || abs(medianMove) / span < 0.04) {
            0.0
        } else {
            ((medianMove * 0.80 + regressionMove * 0.20) / span).coerceIn(-1.0, 1.0)
        }
        val momentum=((closes.takeLast(5).average()-closes.dropLast(5).takeLast(5).average())/span*4.0).coerceIn(-1.0,1.0)
        val rsiValue=rsi(closes,14)
        // RSI direction follows the 50 midpoint. Overbought/oversold
        // conditions do not automatically reverse a strong underlying trend.
        val rsiBias=((rsiValue-50.0)/20.0).coerceIn(-1.0,1.0)
        val macdValue=macdHistogram(closes)
        val macdBias=(macdValue/span*18.0).coerceIn(-1.0,1.0)
        val last3=bars.takeLast(3)
        val candleBias=last3.map{if(it.bullish)1.0 else -1.0}.average()*last3.map{it.confidence}.average()
        // Detect confirmed swing levels from completed visual candles.
        // Android Y grows downward: support pivots are local bottomY maxima;
        // resistance pivots are local topY minima.
        val srBars = bars.takeLast(40)
        val averageRange = srBars.map { (it.bottomY - it.topY).coerceAtLeast(1).toDouble() }
            .average().coerceAtLeast(1.0)
        val levelTolerance = (averageRange * 0.45).coerceAtLeast(3.0)
        val supportPivots = mutableListOf<Double>()
        val resistancePivots = mutableListOf<Double>()
        for (i in 2 until srBars.size - 2) {
            val pivot = srBars[i]
            if ((i - 2 until i).all { srBars[it].bottomY <= pivot.bottomY } &&
                (i + 1..i + 2).all { srBars[it].bottomY <= pivot.bottomY }) {
                supportPivots.add(pivot.bottomY.toDouble())
            }
            if ((i - 2 until i).all { srBars[it].topY >= pivot.topY } &&
                (i + 1..i + 2).all { srBars[it].topY >= pivot.topY }) {
                resistancePivots.add(pivot.topY.toDouble())
            }
        }
        fun strongestLevel(levels: List<Double>): Pair<Double, Int>? {
            if (levels.isEmpty()) return null
            val clusters = levels.map { level ->
                level to levels.count { abs(it - level) <= levelTolerance }
            }
            return clusters.maxByOrNull { it.second }
        }
        val supportCluster = strongestLevel(supportPivots)
        val resistanceCluster = strongestLevel(resistancePivots)
        val lastBar = bars.last()
        val previousBar = bars[bars.lastIndex - 1]
        val bodySize = (lastBar.bodyBottomY - lastBar.bodyTopY).coerceAtLeast(1).toDouble()
        val lowerWick = (lastBar.bottomY - lastBar.bodyBottomY).coerceAtLeast(0).toDouble()
        val upperWick = (lastBar.bodyTopY - lastBar.topY).coerceAtLeast(0).toDouble()
        // A close near/beyond a level is allowed within tolerance; repeated
        // swing touches establish the level, while wick rejection confirms it.
        val supportDistance = supportCluster?.let { it.first - lastBar.closeY }
        val resistanceDistance = resistanceCluster?.let { lastBar.closeY - it.first }
        val nearSupport = supportCluster != null && supportCluster.second >= 2 &&
            supportDistance != null && supportDistance >= -levelTolerance &&
            supportDistance <= averageRange * 1.2
        val nearResistance = resistanceCluster != null && resistanceCluster.second >= 2 &&
            resistanceDistance != null && resistanceDistance >= -levelTolerance &&
            resistanceDistance <= averageRange * 1.2
        val bullishRejection = lastBar.bullish && lowerWick >= bodySize * 0.6 &&
            lastBar.closeY < lastBar.openY && lastBar.closeY < previousBar.closeY
        val bearishRejection = !lastBar.bullish && upperWick >= bodySize * 0.6 &&
            lastBar.closeY > lastBar.openY && lastBar.closeY > previousBar.closeY
        val srBias = when {
            nearSupport && bullishRejection -> 0.8
            nearResistance && bearishRejection -> -0.8
            else -> 0.0
        }
        // Price Action uses confirmed swing structure, not candle-to-candle
        // comparisons. Two bars on the right confirm each pivot and reduce noise.
        val (priceActionBias, priceActionDescription) = detectPriceActionStructure(bars, averageRange)
        // Eight factor weights total 100%; every displayed score comes from
        // the same visual candle measurements used by the signal decision.
        val candleRanges = bars.takeLast(20).map { (it.bottomY - it.topY).coerceAtLeast(1).toDouble() }
        val baselineRange = candleRanges.dropLast(5).takeLast(10).average().coerceAtLeast(1.0)
        val recentRange = candleRanges.takeLast(5).average()
        val volatilityRatio = recentRange / baselineRange
        val volatilityQuality = when {
            volatilityRatio < 0.45 || volatilityRatio > 2.8 -> 0.0
            volatilityRatio in 0.75..1.8 -> 1.0
            else -> 0.5
        }
        // Volatility measures whether movement is orderly; direction comes
        // from net five-candle displacement, not the average candle body.
        val recentFive = bars.takeLast(5)
        val netUpwardPixels = recentFive.first().closeY - recentFive.last().closeY
        val totalRangePixels = recentFive.sumOf { (it.bottomY - it.topY).coerceAtLeast(1) }.toDouble()
        val directionalEfficiency = (netUpwardPixels / totalRangePixels).coerceIn(-1.0, 1.0)
        val volatilityBias = (directionalEfficiency * volatilityQuality).coerceIn(-1.0, 1.0)

        data class WeightedFactor(val name: String, val strength: Double, val weight: Int)
        // Human-readable visual readings are separate from weighted BUY/SELL scores.
        val trendDescription = when {
            trend > 0.12 -> "UPTREND • arah naik"
            trend < -0.12 -> "DOWNTREND • arah turun"
            else -> "SIDEWAYS • tren belum kuat"
        }
        val momentumDescription = when {
            momentum > 0.12 -> "Bullish • momentum menguat"
            momentum < -0.12 -> "Bearish • momentum melemah"
            else -> "Netral • momentum datar"
        }
        val rsiDescription = "RSI " + String.format(java.util.Locale.US, "%.1f", rsiValue) + " • " + when {
            rsiValue >= 70.0 -> "Overbought"
            rsiValue <= 30.0 -> "Oversold"
            rsiValue > 50.0 -> "Bullish"
            rsiValue < 50.0 -> "Bearish"
            else -> "Netral"
        }
        val macdDescription = when {
            macdValue > span * MACD_NEUTRAL_RATIO -> "Histogram positif • bullish"
            macdValue < -span * MACD_NEUTRAL_RATIO -> "Histogram negatif • bearish"
            else -> "Histogram dekat nol • netral"
        }
        val candleDescription = when {
            last3.all { it.bullish } -> "3 candle terakhir bullish"
            last3.none { it.bullish } -> "3 candle terakhir bearish"
            else -> "Pola campuran • candle belum searah"
        } + " • keyakinan " + (last3.map { it.confidence }.average() * 100).toInt() + "%"
        val srDescription = when {
            nearSupport && bullishRejection -> "Support teruji • bullish rejection"
            nearResistance && bearishRejection -> "Resistance teruji • bearish rejection"
            nearSupport -> "Dekat support teruji • tunggu pantulan"
            nearResistance -> "Dekat resistance teruji • tunggu penolakan"
            supportCluster == null && resistanceCluster == null -> "Level swing belum cukup • netral"
            else -> "Belum dekat level teruji • netral"
        }
        val volatilityDescription = when {
            volatilityRatio < 0.75 -> "Volatilitas rendah • candle mengecil"
            volatilityRatio > 1.8 -> "Volatilitas tinggi • candle melebar"
            else -> "Volatilitas sedang • rentang relatif stabil"
        }
        val descriptions = listOf(trendDescription, momentumDescription, rsiDescription, macdDescription, candleDescription, srDescription, priceActionDescription, volatilityDescription)
        val weightedFactors = listOf(
            WeightedFactor("Trend", trend, 20),
            WeightedFactor("Momentum", momentum, 15),
            WeightedFactor("RSI", rsiBias, 10),
            WeightedFactor("MACD", macdBias, 10),
            WeightedFactor("Candlestick", candleBias, 15),
            WeightedFactor("Support / Resistance", srBias, 10),
            WeightedFactor("Price Action", priceActionBias, 15),
            WeightedFactor("Volatility", volatilityBias, 5)
        )
        val strength = weightedFactors.sumOf { it.strength * it.weight } / 100.0
        val buy = (50.0 + strength * 50.0).roundToInt().coerceIn(0, 100)
        // Derive the opposite side from 100 so rounding can never produce 99 or 101.
        val sell = 100 - buy
        val difference = abs(buy - sell)
        val neutral = rsiValue in 40.0..60.0 && abs(macdValue) / span < MACD_NEUTRAL_RATIO
        val direction = if (!neutral && difference >= threshold) if (buy > sell) "BUY" else "SELL" else "WAIT"
        val reason = when {
            neutral -> "Filter netral: RSI " + rsiValue.toInt() + " di 40–60 dan MACD mendekati nol"
            direction != "WAIT" -> "Skor " + direction + " unggul " + difference + " poin (ambang " + threshold + ")"
            else -> "Selisih BUY-SELL " + difference + " poin, perlu minimal " + threshold
        }
        val factors = weightedFactors.map { factor ->
            val factorBuy = (50.0 + factor.strength * 50.0).roundToInt().coerceIn(0, 100)
            val factorSell = 100 - factorBuy
            // Each factor moves the final BUY/SELL score by strength × weight ÷ 2.
            // The eight signed contributions sum to the score movement from 50.
            val impact = factor.strength * factor.weight / 2.0
            val buyImpact = String.format(java.util.Locale.US, "%+.1f", impact)
            val sellImpact = String.format(java.util.Locale.US, "%+.1f", -impact)
            "BUY " + factorBuy + " | SELL " + factorSell +
                "\nDampak: BUY " + buyImpact + " | SELL " + sellImpact + " poin" +
                "\nBobot " + factor.weight + "%"
        }
        return Decision(buy,sell,difference,direction,reason,factors,descriptions)
    }
    internal fun detectPriceActionStructure(
        input: List<ChartCandleDetector.VisualBar>,
        averageRange: Double
    ): Pair<Double, String> {
        // Only bars present in the supplied screen capture are considered.
        // Two bars to the right confirm a pivot; no off-screen/history data is fetched.
        val bars = input.sortedBy { it.centerX }.takeLast(40)
        if (bars.size < 12) return 0.0 to "Candle terlihat belum cukup • netral"

        data class Pivot(val index: Int, val y: Double)
        val highs = mutableListOf<Pivot>()
        val lows = mutableListOf<Pivot>()
        for (i in 2 until bars.size - 2) {
            val current = bars[i]
            // Strict comparisons avoid treating every candle in a flat plateau
            // as a separate pivot. Screen Y grows downward: highs are local minima,
            // while lows are local maxima.
            val swingHigh = (i - 2 until i).all { bars[it].topY > current.topY } &&
                (i + 1..i + 2).all { bars[it].topY > current.topY }
            val swingLow = (i - 2 until i).all { bars[it].bottomY < current.bottomY } &&
                (i + 1..i + 2).all { bars[it].bottomY < current.bottomY }
            if (swingHigh) highs.add(Pivot(i, current.topY.toDouble()))
            if (swingLow) lows.add(Pivot(i, current.bottomY.toDouble()))
        }
        if (highs.size < 2 || lows.size < 2) {
            return 0.0 to "Swing terkonfirmasi belum cukup • netral"
        }

        // Y is inverted on Android screenshots: lower Y means a higher price.
        val tolerance = (averageRange.coerceAtLeast(1.0) * 0.18).coerceAtLeast(2.0)
        val oldHigh = highs[highs.lastIndex - 1]
        val newHigh = highs.last()
        val oldLow = lows[lows.lastIndex - 1]
        val newLow = lows.last()
        val hh = newHigh.y < oldHigh.y - tolerance
        val lh = newHigh.y > oldHigh.y + tolerance
        val hl = newLow.y < oldLow.y - tolerance
        val ll = newLow.y > oldLow.y + tolerance

        val last = bars.last()
        val previous = bars[bars.lastIndex - 1]
        val body = (last.bodyBottomY - last.bodyTopY).coerceAtLeast(1).toDouble()
        val lowerWick = (last.bottomY - last.bodyBottomY).coerceAtLeast(0).toDouble()
        val upperWick = (last.bodyTopY - last.topY).coerceAtLeast(0).toDouble()
        val lastHigh = newHigh.y
        val lastLow = newLow.y

        // A breakout requires the previous visible close to be on the old side
        // and the latest visible close to finish beyond the confirmed swing level.
        val bullishBreakout = previous.closeY >= lastHigh - tolerance &&
            last.closeY < lastHigh - tolerance
        val bearishBreakout = previous.closeY <= lastLow + tolerance &&
            last.closeY > lastLow + tolerance

        // Rejection is only credited when the visible wick tests a confirmed
        // swing level and the candle body closes back away from that level.
        val bullishRejection = last.bullish && lowerWick >= body * 0.6 &&
            last.bottomY >= lastLow - tolerance &&
            last.closeY < lastLow - tolerance * 0.2
        val bearishRejection = !last.bullish && upperWick >= body * 0.6 &&
            last.topY <= lastHigh + tolerance &&
            last.closeY > lastHigh + tolerance * 0.2

        return when {
            bullishBreakout -> 1.0 to "Breakout resistance swing • bullish"
            bearishBreakout -> -1.0 to "Breakout support swing • bearish"
            hh && hl -> 0.8 to "HH + HL terkonfirmasi • bullish"
            lh && ll -> -0.8 to "LH + LL terkonfirmasi • bearish"
            bullishRejection -> 0.65 to "Bullish rejection di area support swing"
            bearishRejection -> -0.65 to "Bearish rejection di area resistance swing"
            hh && ll -> 0.0 to "HH + LL • struktur melebar / campuran"
            lh && hl -> 0.0 to "LH + HL • konsolidasi / campuran"
            !hh && !lh && !hl && !ll ->
                0.0 to "Swing relatif sejajar • konsolidasi / netral"
            else -> 0.0 to "Struktur swing belum searah • netral"
        }
    }

    internal data class IndicatorSnapshot(val trend: Double, val rsi: Double, val macdHistogram: Double)
    internal fun indicatorsForTest(closes: List<Double>): IndicatorSnapshot {
        require(closes.size >= MIN_BARS)
        val span=(closes.takeLast(35).maxOrNull()!!-closes.takeLast(35).minOrNull()!!).coerceAtLeast(1.0)
        val recent=closes.takeLast(35)
        val trend=(linearSlope(recent)*34.0/span*0.75+((closes.last()-closes.takeLast(20).average())/span*4.0).coerceIn(-1.0,1.0)*0.25).coerceIn(-1.0,1.0)
        return IndicatorSnapshot(trend,rsi(closes,14),macdHistogram(closes))
    }
    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) / 2.0
        } else {
            sorted[middle]
        }
    }
    private fun linearSlope(v:List<Double>):Double {
        val mx=(v.size-1)/2.0; val my=v.average()
        val den=v.indices.sumOf{(it-mx)*(it-mx)}
        return if(den==0.0)0.0 else v.indices.sumOf{(it-mx)*(v[it]-my)}/den
    }
    private fun rsi(v:List<Double>,p:Int):Double {
        var gains=0.0; var losses=0.0
        for(i in v.size-p until v.size){val d=v[i]-v[i-1];if(d>0)gains+=d else losses-=d}
        if(losses==0.0)return if(gains==0.0)50.0 else 100.0
        val rs=gains/losses
        return 100.0-100.0/(1.0+rs)
    }
    private fun ema(v:List<Double>,p:Int):List<Double>{
        val a=2.0/(p+1.0);var current=v.first()
        return v.mapIndexed{i,x->if(i==0)current=x else current+=a*(x-current);current}
    }
    private fun macdHistogram(v:List<Double>):Double{
        val f=ema(v,12);val s=ema(v,26);val line=f.indices.map{f[it]-s[it]};val signal=ema(line,9)
        return line.last()-signal.last()
    }
}
