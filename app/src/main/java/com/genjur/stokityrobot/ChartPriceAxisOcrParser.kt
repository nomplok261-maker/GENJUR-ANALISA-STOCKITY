package com.genjur.stokityrobot

import kotlin.math.abs

/** Extracts numeric price ticks from the right-hand price scale. */
object ChartPriceAxisOcrParser {
    data class OcrLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)

    fun searchRegionLineCount(lines: List<OcrLine>, screenWidth: Int, screenHeight: Int): Int =
        lines.count { isInsideSearchRegion(it, screenWidth, screenHeight) }

    fun parse(
        lines: List<OcrLine>,
        screenWidth: Int,
        screenHeight: Int,
        @Suppress("UNUSED_PARAMETER") plotBounds: ChartPlotBounds? = null
    ): List<ChartPriceScaleCalibrator.PriceTick> {
        if (screenWidth <= 0 || screenHeight <= 0) return emptyList()
        val candidates = lines.mapNotNull { line ->
            if (!isInsideSearchRegion(line, screenWidth, screenHeight)) return@mapNotNull null
            val price = normalizePrice(line.text) ?: return@mapNotNull null
            Triple(ChartPriceScaleCalibrator.PriceTick((line.top + line.bottom) / 2.0, price), line.right - line.left, line.text)
        }.sortedBy { it.first.centerY }
        if (candidates.isEmpty()) return emptyList()
        // The live-price tag is usually a wider box than the static axis ticks.
        // Exclude nearby labels so its overlay cannot distort the scale fit.
        val widths = candidates.map { it.second }.sorted()
        val medianWidth = widths[widths.size / 2].toDouble()
        val liveTag = candidates.filter { it.second >= screenWidth * 0.12 && it.second >= medianWidth * 1.25 }
            .maxByOrNull { it.second }
        return candidates.asSequence()
            .filter { candidate -> liveTag == null || abs(candidate.first.centerY - liveTag.first.centerY) >= 15.0 }
            .map { it.first }
            .distinctBy { it.centerY to it.price }
            .sortedBy { it.centerY }
            .toList()
    }

    private fun isInsideSearchRegion(line: OcrLine, width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val left = (width * AXIS_LEFT_FRACTION).toInt()
        val top = (height * CHART_TOP_FRACTION).toInt()
        val bottom = (height * CHART_BOTTOM_FRACTION).toInt()
        // Stockity draws price labels flush against the right screen edge. Do not
        // discard valid OCR boxes merely because they extend beyond 99.5% width.
        return line.left >= left && line.right <= width &&
            line.top >= top && line.bottom <= bottom &&
            line.right > line.left && line.bottom > line.top
    }

    internal fun normalizePrice(raw: String): Double? {
        if (raw.isBlank() || raw.contains('%') || raw.contains(':')) return null
        val value = raw.trim()
            .replace(Regex("(?i)USD|EUR|IDR"), "")
            .replace(Regex("[$€£¥₹₿]"), "")
            .replace(Regex("\\s+"), "")
            .replace('O', '0').replace('o', '0')
            .replace('I', '1').replace('l', '1').replace('|', '1')
        if (!Regex("^\\d{3}[,.]\\d{6,10}$").matches(value)) return null
        val separatorIndex = maxOf(value.lastIndexOf('.'), value.lastIndexOf(','))
        if (separatorIndex <= 0 || separatorIndex == value.lastIndex) return null
        val fraction = value.substring(separatorIndex + 1)
        if (fraction.length !in 1..12 || !fraction.all { it.isDigit() }) return null
        val integer = value.substring(0, separatorIndex).filter { it.isDigit() }
        if (integer.isEmpty()) return null
        return "$integer.$fraction".toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
    }

    private const val AXIS_LEFT_FRACTION = 0.52
    private const val CHART_TOP_FRACTION = 0.10
    private const val CHART_BOTTOM_FRACTION = 0.78
}
