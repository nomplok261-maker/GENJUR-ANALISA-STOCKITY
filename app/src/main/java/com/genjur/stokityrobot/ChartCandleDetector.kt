package com.genjur.stokityrobot

/**
 * Finds visible candle-like colored shapes in a screen capture.
 * Coordinates are pixels only; this detector does not infer prices or timestamps.
 */
object ChartCandleDetector {
    data class VisualBar(
        val centerX: Int, val topY: Int, val bottomY: Int, val bullish: Boolean,
        val bodyTopY: Int, val bodyBottomY: Int, val openY: Int, val closeY: Int,
        val confidence: Double
    )
    data class Detection(val bars: List<VisualBar>, val sampledColumns: Int)

    fun isBullishPixel(color: Int): Boolean {
        val r = (color shr 16) and 0xff
        val g = (color shr 8) and 0xff
        val b = color and 0xff
        return g >= 105 && g > r * 1.22 && g > b * 1.05
    }

    fun isBearishPixel(color: Int): Boolean {
        val r = (color shr 16) and 0xff
        val g = (color shr 8) and 0xff
        val b = color and 0xff
        return r >= 115 && r > g * 1.22 && r > b * 1.12
    }

    fun detect(pixels: IntArray, width: Int, height: Int): Detection {
        if (width <= 0 || height <= 0 || width.toLong() * height.toLong() > pixels.size.toLong()) {
            return Detection(emptyList(), 0)
        }
        val left = 0
        val right = (width * 0.78).toInt()
        val top = (height * 0.16).toInt()
        val bottom = (height * 0.66).toInt()
        if (right <= left || bottom <= top) return Detection(emptyList(), 0)

        val columns = mutableListOf<Column>()
        for (x in left until right) {
            var bullish = 0
            var bearish = 0
            var minY = height
            var maxY = -1
            for (y in top until bottom) {
                val color = pixels[y * width + x]
                when {
                    isBullishPixel(color) -> {
                        bullish++
                        minY = minOf(minY, y)
                        maxY = maxOf(maxY, y)
                    }
                    isBearishPixel(color) -> {
                        bearish++
                        minY = minOf(minY, y)
                        maxY = maxOf(maxY, y)
                    }
                }
            }
            val total = bullish + bearish
            // Lower threshold than the previous 3-pixel rule so narrow candle bodies
            // survive screen scaling and anti-aliasing. A later shape check rejects noise.
            if (total >= 2 && maxY - minY >= 5 &&
                maxOf(bullish, bearish) >= total * 0.68) {
                columns.add(Column(x, bullish > bearish, minY, maxY, total))
            }
        }

        val groups = mutableListOf<MutableList<Column>>()
        for (column in columns) {
            val current = groups.lastOrNull()
            val previous = current?.lastOrNull()
            if (previous == null || column.x - previous.x > 1 || !belongsToSameCandle(previous, column)) {
                groups.add(mutableListOf(column))
            } else {
                current.add(column)
            }
        }
        // A run can contain two same-color candles when their price ranges overlap.
        // Split unusually wide runs at the narrowest x-column (typically the gap
        // between candle bodies) before validating each individual shape.
        val separatedGroups = groups.flatMap { splitWideGroup(it) }
        val bars = separatedGroups.mapNotNull { buildBar(it, pixels, width, top, bottom) }
        return Detection(bars, columns.size)
    }

    /**
     * Split a same-color run when it is wider than a normal candle and contains
     * a clear narrow column between two denser sections. This recovers adjacent
     * same-color candles whose vertical price ranges overlap.
     */
    private fun splitWideGroup(group: List<Column>): List<List<Column>> {
        // A single candle is normally much narrower than a merged run. Search
        // the inner portion for a low-density column that separates adjacent bars.
        if (group.size <= 8) return listOf(group)
        val peak = group.maxOf { it.pixelCount }.coerceAtLeast(1)
        val first = 2
        val last = group.lastIndex - 2
        if (last < first) return listOf(group)

        val valleyIndex = (first..last).minByOrNull { group[it].pixelCount }
            ?: return listOf(group)
        val valley = group[valleyIndex].pixelCount
        val leftWidth = valleyIndex
        val rightWidth = group.size - valleyIndex - 1

        // Exclude the thin valley column from both candle silhouettes. Recurse
        // so a frame containing several touching bars can be separated repeatedly.
        if (valley <= maxOf(2, (peak * 0.88).toInt()) &&
            leftWidth >= 3 && rightWidth >= 3) {
            return splitWideGroup(group.subList(0, valleyIndex)) +
                splitWideGroup(group.subList(valleyIndex + 1, group.size))
        }
        return listOf(group)
    }

    /**
     * Adjacent columns belong together only when their vertical silhouettes are
     * compatible. This prevents touching same-color candles at different price
     * levels from becoming one giant bar.
     */
    private fun belongsToSameCandle(a: Column, b: Column): Boolean {
        if (a.bullish != b.bullish) return false
        val overlap = (minOf(a.maxY, b.maxY) - maxOf(a.minY, b.minY) + 1).coerceAtLeast(0)
        val shorter = minOf(a.maxY - a.minY + 1, b.maxY - b.minY + 1).coerceAtLeast(1)
        val overlapRatio = overlap.toDouble() / shorter
        val centerDistance = kotlin.math.abs((a.minY + a.maxY) - (b.minY + b.maxY)) / 2.0
        return overlapRatio >= 0.20 || centerDistance <= 3.0
    }

    private fun buildBar(
        group: List<Column>, pixels: IntArray, width: Int, chartTop: Int, chartBottom: Int
    ): VisualBar? {
        val bullish = group.first().bullish
        val minY = group.minOf { it.minY }
        val maxY = group.maxOf { it.maxY }
        val groupWidth = group.size
        if (maxY - minY < 7 || groupWidth > 24) return null

        val rowCounts = IntArray(chartBottom - chartTop)
        var matchingPixels = 0
        var oppositePixels = 0
        for (column in group) for (y in column.minY..column.maxY) {
            val color = pixels[y * width + column.x]
            if (if (bullish) isBullishPixel(color) else isBearishPixel(color)) {
                rowCounts[y - chartTop]++
                matchingPixels++
            } else if (if (bullish) isBearishPixel(color) else isBullishPixel(color)) {
                oppositePixels++
            }
        }
        if (matchingPixels < 8) return null
        val peak = rowCounts.maxOrNull() ?: 0
        if (peak < 2) return null

        val threshold = maxOf(1, kotlin.math.ceil(peak * 0.55).toInt())
        val bodyRows = (minY..maxY).filter { rowCounts[it - chartTop] >= threshold }
        if (bodyRows.isEmpty()) return null
        val bodyTop = bodyRows.first()
        val bodyBottom = bodyRows.last()
        if (bodyBottom - bodyTop < 1) return null

        val total = matchingPixels + oppositePixels
        val colorPurity = if (total == 0) 0.0 else matchingPixels.toDouble() / total
        val bodyDensity = (peak.toDouble() / groupWidth.coerceAtLeast(1)).coerceIn(0.0, 1.0)
        val confidence = (colorPurity * 0.72 + bodyDensity * 0.28).coerceIn(0.0, 1.0)
        if (confidence < 0.68) return null

        return VisualBar(
            centerX = (group.first().x + group.last().x) / 2,
            topY = minY,
            bottomY = maxY,
            bullish = bullish,
            bodyTopY = bodyTop,
            bodyBottomY = bodyBottom,
            openY = if (bullish) bodyBottom else bodyTop,
            closeY = if (bullish) bodyTop else bodyBottom,
            confidence = confidence
        )
    }

    private data class Column(
        val x: Int, val bullish: Boolean, val minY: Int, val maxY: Int, val pixelCount: Int
    )
}
