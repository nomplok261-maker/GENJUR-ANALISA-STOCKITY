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
        // Candlestick evaluates closed-candle patterns only. The rightmost
        // detected bar is treated as still forming and excluded.
        val closedCandleBars = bars.dropLast(1)
        val candleWindow = closedCandleBars.takeLast(8)
        val patternBars = candleWindow.takeLast(3)
        val contextBars = candleWindow.dropLast(3)
        val visibleAverageBody = closedCandleBars.map {
            abs(it.bodyBottomY - it.bodyTopY).toDouble()
        }.average().coerceAtLeast(1.0)

        fun bodySize(bar: ChartCandleDetector.VisualBar) =
            abs(bar.bodyBottomY - bar.bodyTopY).toDouble()
        fun upperWick(bar: ChartCandleDetector.VisualBar) =
            (bar.bodyTopY - bar.topY).coerceAtLeast(0).toDouble()
        fun lowerWick(bar: ChartCandleDetector.VisualBar) =
            (bar.bottomY - bar.bodyBottomY).coerceAtLeast(0).toDouble()
        fun relativeBody(bar: ChartCandleDetector.VisualBar) =
            (bodySize(bar) / visibleAverageBody).coerceIn(0.0, 1.5) / 1.5

        data class CandlePattern(val label: String, val direction: Double, val quality: Double)
        val candlePatterns = mutableListOf<CandlePattern>()
        val first = patternBars[0]
        val middle = patternBars[1]
        val lastClosed = patternBars[2]
        val lastRange = (lastClosed.bottomY - lastClosed.topY).coerceAtLeast(1).toDouble()
        val lastBody = bodySize(lastClosed)
        val lastUpperWick = upperWick(lastClosed)
        val lastLowerWick = lowerWick(lastClosed)
        val lastBodyRatio = (lastBody / lastRange).coerceIn(0.0, 1.0)

        // Doji is explicitly neutral and takes precedence when it is the latest pattern.
        val isDoji = lastBodyRatio <= 0.12 && lastBody <= visibleAverageBody * 0.35
        if (!isDoji) {
            // Engulfing: current real body must cover the previous real body.
            val previousBody = bodySize(middle).coerceAtLeast(1.0)
            val currentBody = bodySize(lastClosed)
            val bodyExpansion = currentBody / previousBody
            val bodyCoverage = lastClosed.bodyTopY <= middle.bodyTopY &&
                lastClosed.bodyBottomY >= middle.bodyBottomY
            if (bodyCoverage && bodyExpansion >= 1.05 &&
                currentBody >= visibleAverageBody * 0.45 &&
                lastClosed.bullish != middle.bullish) {
                val quality = (relativeBody(lastClosed) *
                    (bodyExpansion / 1.5).coerceIn(0.0, 1.0)).coerceIn(0.0, 1.0)
                candlePatterns.add(
                    CandlePattern(
                        if (lastClosed.bullish) "Bullish engulfing" else "Bearish engulfing",
                        if (lastClosed.bullish) 1.0 else -1.0,
                        quality
                    )
                )
            }

            // Hammer and shooting star: small body, dominant single wick.
            if (lastBodyRatio <= 0.35 && lastLowerWick >= lastBody * 2.0 &&
                lastUpperWick <= lastBody.coerceAtLeast(1.0) * 0.8) {
                val quality = ((lastLowerWick / lastRange) *
                    (1.0 - lastBodyRatio / 0.35) * relativeBody(lastClosed))
                    .coerceIn(0.0, 1.0)
                candlePatterns.add(CandlePattern("Hammer", 1.0, quality))
            }
            if (lastBodyRatio <= 0.35 && lastUpperWick >= lastBody * 2.0 &&
                lastLowerWick <= lastBody.coerceAtLeast(1.0) * 0.8) {
                val quality = ((lastUpperWick / lastRange) *
                    (1.0 - lastBodyRatio / 0.35) * relativeBody(lastClosed))
                    .coerceIn(0.0, 1.0)
                candlePatterns.add(CandlePattern("Shooting star", -1.0, quality))
            }

            // Three white soldiers / three black crows require three consecutive
            // bodies in one direction with progressively advancing closes.
            val threeBullish = listOf(first, middle, lastClosed).all { it.bullish } &&
                first.closeY > middle.closeY && middle.closeY > lastClosed.closeY &&
                listOf(first, middle, lastClosed).all {
                    bodySize(it) >= visibleAverageBody * 0.55
                }
            val threeBearish = listOf(first, middle, lastClosed).all { !it.bullish } &&
                first.closeY < middle.closeY && middle.closeY < lastClosed.closeY &&
                listOf(first, middle, lastClosed).all {
                    bodySize(it) >= visibleAverageBody * 0.55
                }
            if (threeBullish || threeBearish) {
                val quality = listOf(first, middle, lastClosed)
                    .map { relativeBody(it) }.average().coerceIn(0.0, 1.0)
                candlePatterns.add(
                    CandlePattern(
                        if (threeBullish) "Three white soldiers" else "Three black crows",
                        if (threeBullish) 1.0 else -1.0,
                        quality
                    )
                )
            }
        }

        // Context bars are used only to classify reversal vs continuation,
        // never as directional votes.
        fun precedingRunDirection(): Pair<Double, Int> {
            if (contextBars.isEmpty()) return 0.0 to 0
            val direction = if (contextBars.last().bullish) 1.0 else -1.0
            var run = 0
            for (bar in contextBars.asReversed()) {
                if ((if (bar.bullish) 1.0 else -1.0) == direction && run < 5) run++
                else break
            }
            return direction to run
        }
        val (priorDirection, priorRun) = precedingRunDirection()
        val selectedPattern = candlePatterns.maxByOrNull { it.quality }
        val conflictingPatterns = candlePatterns.any { it.direction > 0.0 } &&
            candlePatterns.any { it.direction < 0.0 }
        val similarlyStrongConflict = if (conflictingPatterns) {
            val bullishQuality = candlePatterns.filter { it.direction > 0.0 }.maxOf { it.quality }
            val bearishQuality = candlePatterns.filter { it.direction < 0.0 }.maxOf { it.quality }
            abs(bullishQuality - bearishQuality) < 0.15
        } else false

        val patternLabel: String
        val candleBias: Double
        when {
            isDoji -> {
                patternLabel = "Doji • netral"
                candleBias = 0.0
            }
            selectedPattern == null -> {
                patternLabel = "Tidak ada pola jelas"
                candleBias = 0.0
            }
            similarlyStrongConflict -> {
                patternLabel = "Pola bertentangan"
                candleBias = 0.0
            }
            else -> {
                val reversal = priorRun >= 4 && priorDirection == -selectedPattern.direction
                val continuation = priorRun >= 4 && priorDirection == selectedPattern.direction
                val contextMultiplier = when {
                    reversal -> 1.25
                    continuation -> 0.65
                    else -> 1.0
                }
                candleBias = (selectedPattern.direction *
                    selectedPattern.quality * contextMultiplier).coerceIn(-1.0, 1.0)
                patternLabel = selectedPattern.label +
                    when {
                        reversal -> " • reversal setelah tren"
                        continuation -> " • searah tren"
                        else -> ""
                    }
            }
        }
        val candleFactorBuy = (50.0 + candleBias * 50.0)
            .roundToInt().coerceIn(0, 100)
        recordCandlestickResult(candleFactorBuy)
        // Confirmed swing zones: count repeated pivot touches, then evaluate
        // approach, rejection, and breakout separately. Screen Y is inverted.
        val srBars = bars.takeLast(40)
        val averageRange = srBars.map { (it.bottomY - it.topY).coerceAtLeast(1).toDouble() }
            .average().coerceAtLeast(1.0)
        val levelTolerance = (averageRange * 0.55).coerceAtLeast(3.0)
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
        fun strongestLevel(levels: List<Double>, currentY: Double): Pair<Double, Int>? {
            if (levels.isEmpty()) return null
            return levels.map { level ->
                val touches = levels.count { abs(it - level) <= levelTolerance }
                Triple(level, touches, abs(level - currentY))
            }.maxWithOrNull(compareBy<Triple<Double, Int, Double>> { it.second }.thenBy { -it.third })
                ?.let { it.first to it.second }
        }
        val lastBar = bars.last()
        val previousBar = bars[bars.lastIndex - 1]
        val supportZone = strongestLevel(supportPivots, lastBar.closeY.toDouble())
        val resistanceZone = strongestLevel(resistancePivots, lastBar.closeY.toDouble())
        val supportDistance = supportZone?.let { it.first - lastBar.closeY }
        val resistanceDistance = resistanceZone?.let { lastBar.closeY - it.first }
        val nearSupport = supportZone != null && supportZone.second >= 2 &&
            supportDistance != null && supportDistance >= -levelTolerance &&
            supportDistance <= averageRange * 1.8
        val nearResistance = resistanceZone != null && resistanceZone.second >= 2 &&
            resistanceDistance != null && resistanceDistance >= -levelTolerance &&
            resistanceDistance <= averageRange * 1.8

        val bodySize = (lastBar.bodyBottomY - lastBar.bodyTopY).coerceAtLeast(1).toDouble()
        val candleRange = (lastBar.bottomY - lastBar.topY).coerceAtLeast(1).toDouble()
        val lowerWick = (lastBar.bottomY - lastBar.bodyBottomY).coerceAtLeast(0).toDouble()
        val upperWick = (lastBar.bodyTopY - lastBar.topY).coerceAtLeast(0).toDouble()
        val bullishRejection = lastBar.bullish &&
            lowerWick >= bodySize * 0.35 &&
            (lastBar.closeY - lastBar.topY).toDouble() <= candleRange * 0.40 &&
            lastBar.closeY < previousBar.closeY
        val bearishRejection = !lastBar.bullish &&
            upperWick >= bodySize * 0.35 &&
            (lastBar.bottomY - lastBar.closeY).toDouble() <= candleRange * 0.40 &&
            lastBar.closeY > previousBar.closeY

        // A close beyond a zone is a breakout, not a rejection. Require the
        // previous completed candle to have been on/inside the old side.
        val supportBreakdown = supportZone != null &&
            lastBar.closeY > supportZone.first + levelTolerance &&
            previousBar.closeY <= supportZone.first + levelTolerance
        val resistanceBreakout = resistanceZone != null &&
            lastBar.closeY < resistanceZone.first - levelTolerance &&
            previousBar.closeY >= resistanceZone.first - levelTolerance

        val srBias: Double
        val srDescription: String
        when {
            nearSupport && bullishRejection && !nearResistance -> {
                srBias = 0.90
                srDescription = "Support teruji • rejection bullish"
            }
            nearResistance && bearishRejection && !nearSupport -> {
                srBias = -0.90
                srDescription = "Resistance teruji • rejection bearish"
            }
            resistanceBreakout -> {
                srBias = 0.80
                srDescription = "Resistance ditembus • breakout bullish"
            }
            supportBreakdown -> {
                srBias = -0.80
                srDescription = "Support ditembus • breakout bearish"
            }
            nearSupport && !nearResistance -> {
                srBias = 0.25
                srDescription = "Harga mendekati support • tunggu konfirmasi"
            }
            nearResistance && !nearSupport -> {
                srBias = -0.25
                srDescription = "Harga mendekati resistance • tunggu konfirmasi"
            }
            nearSupport && nearResistance -> {
                srBias = 0.0
                srDescription = "Zona S/R bertumpuk • sinyal ambigu"
            }
            supportZone == null && resistanceZone == null -> {
                srBias = 0.0
                srDescription = "Swing S/R belum terbentuk • netral"
            }
            else -> {
                srBias = 0.0
                srDescription = "Harga belum dekat zona S/R • netral"
            }
        }
        // Price Action uses confirmed swing structure, not candle-to-candle
        // comparisons. Two bars on the right confirm each pivot and reduce noise.
        val (priceActionBias, priceActionDescription) = detectPriceActionStructure(bars)
        // Bollinger Bands (20, 2): use visual closes only. The factor is a
        // non-directional market-condition filter and never adds BUY/SELL bias.
        val bbPeriod = 20
        val bbWindows = closes.takeLast(35).windowed(bbPeriod)
        fun bbWidth(window: List<Double>): Double {
            val middle = window.average()
            val variance = window.map { (it - middle) * (it - middle) }.average()
            val deviation = kotlin.math.sqrt(variance)
            return 4.0 * deviation // upper-to-lower distance for 2 standard deviations
        }
        val bbWidths = bbWindows.map { bbWidth(it) }
        val bbBaselineWidth = bbWidths.dropLast(5).takeLast(10).average().coerceAtLeast(1.0)
        val bbCurrentWidth = bbWidths.last()
        val bbExpansionRatio = bbCurrentWidth / bbBaselineWidth
        val bbLastWindow = bbWindows.last()
        val bbMiddle = bbLastWindow.average()
        val bbDeviation = kotlin.math.sqrt(bbLastWindow.map { (it - bbMiddle) * (it - bbMiddle) }.average())
        val bbUpper = bbMiddle + 2.0 * bbDeviation
        val bbLower = bbMiddle - 2.0 * bbDeviation
        val bbPositionValue = if (bbUpper > bbLower) {
            ((closes.last() - bbLower) / (bbUpper - bbLower)).coerceIn(-0.5, 1.5)
        } else 0.5
        val bbPosition = when {
            bbPositionValue > 1.0 -> "di atas upper band"
            bbPositionValue < 0.0 -> "di bawah lower band"
            bbPositionValue > 0.55 -> "di atas middle band"
            bbPositionValue < 0.45 -> "di bawah middle band"
            else -> "dekat middle band"
        }
        val bbSqueezed = bbExpansionRatio < 0.45
        val bbExtreme = bbExpansionRatio > 2.8
        // %B is an independent directional factor: 0 at lower band,
        // 0.5 at middle band, and 1 at upper band. Clamp to [-1, +1].
        val bollingerPercentB = if (bbUpper > bbLower) {
            (closes.last() - bbLower) / (bbUpper - bbLower)
        } else 0.5
        val bollingerBias = ((bollingerPercentB - 0.5) * 2.0).coerceIn(-1.0, 1.0)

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
        val candleDescription = patternLabel +
            " • kekuatan pola " + (abs(candleBias) * 100.0).roundToInt() + "%"
        val bollingerDescription = "BB %B " +
            String.format(java.util.Locale.US, "%.2f", bollingerPercentB) +
            " • " + when {
                bollingerBias > 0.15 -> "BUY bias"
                bollingerBias < -0.15 -> "SELL bias"
                else -> "netral"
            } + " • $bbPosition • " + when {
                bbSqueezed -> "Squeeze"
                bbExtreme -> "Expansion ekstrem"
                bbExpansionRatio < 0.75 -> "band menyempit"
                bbExpansionRatio > 1.8 -> "band melebar"
                else -> "lebar band normal"
            }
        val descriptions = listOf(trendDescription, momentumDescription, rsiDescription, macdDescription, candleDescription, srDescription, priceActionDescription, bollingerDescription)
        val weightedFactors = listOf(
            WeightedFactor("Trend", trend, 20),
            WeightedFactor("Momentum", momentum, 13),
            WeightedFactor("RSI", rsiBias, 9),
            WeightedFactor("MACD", macdBias, 9),
            WeightedFactor("Candlestick", candleBias, 14),
            WeightedFactor("Support / Resistance", srBias, 15),
            WeightedFactor("Price Action", priceActionBias, 15),
            WeightedFactor("Bollinger Bands", bollingerBias, 5)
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
    private var candlestickSamples = 0L
    private var candlestickNeutralSamples = 0L
    private var candlestickBuySamples = 0L
    private var candlestickSellSamples = 0L

    @Synchronized
    private fun recordCandlestickResult(factorBuy: Int) {
        candlestickSamples++
        when {
            factorBuy == 50 -> candlestickNeutralSamples++
            factorBuy > 50 -> candlestickBuySamples++
            else -> candlestickSellSamples++
        }
        if (candlestickSamples % 25L == 0L) {
            val total = candlestickSamples.toDouble()
            val message = String.format(
                java.util.Locale.US,
                "Netral=%.1f%%, BUY=%.1f%%, SELL=%.1f%%",
                candlestickNeutralSamples * 100.0 / total,
                candlestickBuySamples * 100.0 / total,
                candlestickSellSamples * 100.0 / total
            )
            android.util.Log.i("GENJUR_CANDLE_STATS", message)
        }
    }

    data class PriceActionWeights(
        val swing: Double = 0.35,
        val breakout: Double = 0.25,
        val closePosition: Double = 0.20,
        val bodyWick: Double = 0.20
    )

    internal fun detectPriceActionStructure(
        input: List<ChartCandleDetector.VisualBar>,
        weights: PriceActionWeights = PriceActionWeights(),
        toleranceRatio: Double = 0.10
    ): Pair<Double, String> {
        // The rightmost candle is still forming: never use it for Price Action.
        val closed = input.sortedBy { it.centerX }.dropLast(1)
        if (closed.size < 15) {
            recordPriceActionResult(neutral = true)
            return 0.0 to "Data candle kurang • netral (${closed.size}/15)"
        }

        val recent = closed.takeLast(10)
        val averageRange = recent.map {
            (it.bottomY - it.topY).coerceAtLeast(1).toDouble()
        }.average().coerceAtLeast(1.0)
        // All tolerances scale with the average visible candle range, not fixed pixels.
        val tolerance = averageRange * toleranceRatio.coerceIn(0.01, 0.50)

        // Y is inverted: a smaller Y value means a higher market price.
        // Two of the latest three pivot comparisons in the same direction
        // are enough to count as a partial swing signal.
        fun swingDirection(pivots: List<Double>): Double {
            if (pivots.size < 2) return 0.0
            val changes = pivots.takeLast(4).zipWithNext().map { (old, latest) ->
                when {
                    old - latest > tolerance -> 1.0
                    latest - old > tolerance -> -1.0
                    else -> 0.0
                }
            }
            val up = changes.count { it > 0.0 }
            val down = changes.count { it < 0.0 }
            return when {
                up >= 2 -> 1.0
                down >= 2 -> -1.0
                up == 1 && down == 0 -> 0.5
                down == 1 && up == 0 -> -0.5
                else -> changes.average().coerceIn(-1.0, 1.0)
            }
        }

        val pivotHighs = mutableListOf<Double>()
        val pivotLows = mutableListOf<Double>()
        for (i in 2 until recent.size - 2) {
            val pivot = recent[i]
            val isPivotHigh =
                (i - 2 until i).all { recent[it].topY >= pivot.topY } &&
                (i + 1..i + 2).all { recent[it].topY >= pivot.topY }
            val isPivotLow =
                (i - 2 until i).all { recent[it].bottomY <= pivot.bottomY } &&
                (i + 1..i + 2).all { recent[it].bottomY <= pivot.bottomY }
            if (isPivotHigh) pivotHighs.add(pivot.topY.toDouble())
            if (isPivotLow) pivotLows.add(pivot.bottomY.toDouble())
        }
        val highSwing = swingDirection(pivotHighs)
        val lowSwing = swingDirection(pivotLows)
        val swingParts = listOf(highSwing, lowSwing).filter { it != 0.0 }
        val swingScore = if (swingParts.isEmpty()) 0.0
            else swingParts.average().coerceIn(-1.0, 1.0)

        // Breakout of the previous five completed candles.
        val last = closed.last()
        val previous = closed.dropLast(1).takeLast(5)
        val previousHighY = previous.minOf { it.topY }
        val previousLowY = previous.maxOf { it.bottomY }
        val breakoutScore = when {
            last.closeY < previousHighY - tolerance -> 1.0
            last.closeY > previousLowY + tolerance -> -1.0
            last.closeY < previousHighY ->
                ((previousHighY - last.closeY) / tolerance).coerceIn(0.0, 1.0)
            last.closeY > previousLowY ->
                -((last.closeY - previousLowY) / tolerance).coerceIn(0.0, 1.0)
            else -> 0.0
        }

        // Close position within the candle range.
        val candleRange = (last.bottomY - last.topY).coerceAtLeast(1).toDouble()
        val closePosition = ((last.bottomY - last.closeY) / candleRange).coerceIn(0.0, 1.0)
        val closeScore = ((closePosition - 0.5) * 2.0).coerceIn(-1.0, 1.0)

        // Body momentum follows candle color; lower wick rejection is bullish,
        // while upper wick rejection is bearish.
        val bodySize = (last.bodyBottomY - last.bodyTopY).coerceAtLeast(0).toDouble()
        val upperWick = (last.bodyTopY - last.topY).coerceAtLeast(0).toDouble()
        val lowerWick = (last.bottomY - last.bodyBottomY).coerceAtLeast(0).toDouble()
        val bodyRatio = (bodySize / candleRange).coerceIn(0.0, 1.0)
        val upperWickRatio = (upperWick / candleRange).coerceIn(0.0, 1.0)
        val lowerWickRatio = (lowerWick / candleRange).coerceIn(0.0, 1.0)
        val bodyDirection = if (last.bullish) 1.0 else -1.0
        val bodyWickScore = (
            bodyDirection * bodyRatio * 1.5 * 0.65 +
                (lowerWickRatio - upperWickRatio) * 0.35
            ).coerceIn(-1.0, 1.0)

        // Weights are configurable through PriceActionWeights and normalized.
        val totalWeight = (weights.swing + weights.breakout +
            weights.closePosition + weights.bodyWick).coerceAtLeast(0.0001)
        val rawScore = (
            swingScore * weights.swing +
                breakoutScore * weights.breakout +
                closeScore * weights.closePosition +
                bodyWickScore * weights.bodyWick
            ) / totalWeight

        // Keep Price Action factor score gradual, from 30/70 through 70/30.
        val bias = (rawScore * 0.40).coerceIn(-0.40, 0.40)
        recordPriceActionResult(neutral = (50.0 + bias * 50.0).roundToInt() == 50)

        val swingLabel = when {
            swingScore >= 0.50 -> "Higher-high / higher-low"
            swingScore > 0.05 -> "Swing bullish parsial"
            swingScore <= -0.50 -> "Lower-high / lower-low"
            swingScore < -0.05 -> "Swing bearish parsial"
            else -> "Swing campuran"
        }
        val breakoutLabel = when {
            breakoutScore > 0.05 -> "breakout bullish"
            breakoutScore < -0.05 -> "breakout bearish"
            else -> "tanpa breakout"
        }
        val directionLabel = when {
            bias > 0.05 -> "bullish"
            bias < -0.05 -> "bearish"
            else -> "netral"
        }
        return bias to "$swingLabel • $breakoutLabel • $directionLabel"
    }

    private var priceActionSamples = 0L
    private var priceActionNeutralSamples = 0L

    @Synchronized
    private fun recordPriceActionResult(neutral: Boolean) {
        priceActionSamples++
        if (neutral) priceActionNeutralSamples++
        if (priceActionSamples % 25L == 0L) {
            val percent = priceActionNeutralSamples * 100.0 / priceActionSamples
            android.util.Log.i(
                "GENJUR_PA_STATS",
                "Netral Price Action: ${"%.2f".format(java.util.Locale.US, percent)}% " +
                    "($priceActionNeutralSamples/$priceActionSamples sampel)"
            )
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
