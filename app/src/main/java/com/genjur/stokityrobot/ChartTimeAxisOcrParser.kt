package com.genjur.stokityrobot

/** Reads Stockity clock labels from the bottom edge of the visible chart plot. */
object ChartTimeAxisOcrParser {
    data class OcrLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)
    data class TimeTick(val centerX: Double, val minuteOfDay: Int)

    fun searchRegionLineCount(lines: List<OcrLine>, screenWidth: Int, screenHeight: Int): Int =
        lines.count { isInsideSearchRegion(it, screenWidth, screenHeight) }

    fun parse(lines: List<OcrLine>, screenWidth: Int, screenHeight: Int,
              @Suppress("UNUSED_PARAMETER") plotBounds: ChartPlotBounds? = null): List<TimeTick> {
        if (screenWidth <= 0 || screenHeight <= 0) return emptyList()
        return lines.mapNotNull { line ->
            if (!isInsideSearchRegion(line, screenWidth, screenHeight)) return@mapNotNull null
            val minute = parseClock(line.text) ?: return@mapNotNull null
            TimeTick((line.left + line.right) / 2.0, minute)
        }.distinctBy { it.centerX to it.minuteOfDay }.sortedBy { it.centerX }
    }

    private fun isInsideSearchRegion(line: OcrLine, width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val right = (width * CHART_RIGHT_FRACTION).toInt()
        val top = (height * AXIS_TOP_FRACTION).toInt()
        val bottom = (height * AXIS_BOTTOM_FRACTION).toInt()
        return line.left >= 0 && line.right <= right && line.top >= top && line.bottom <= bottom &&
            line.right > line.left && line.bottom > line.top
    }

    internal fun parseClock(raw: String): Int? {
        val compact = raw.trim().uppercase()
            .replace('Ｏ', '0').replace('О', '0').replace('O', '0').replace('Q', '0')
            .replace(Regex("\\s+"), "")
        val match = Regex("(?<!\\d)([01]?\\d|2[0-3])\\s*[:.,]\\s*([0-5]\\d)(?!\\d)")
            .find(compact) ?: return null
        return (match.groupValues[1].toIntOrNull() ?: return null) * 60 +
            (match.groupValues[2].toIntOrNull() ?: return null)
    }

    // The screenshot places tick labels just below the plot, around 62–65% of
    // the full display height. The previous 66% top edge clipped them.
    private const val CHART_RIGHT_FRACTION = 0.98
    private const val AXIS_TOP_FRACTION = 0.60
    private const val AXIS_BOTTOM_FRACTION = 0.74
}
