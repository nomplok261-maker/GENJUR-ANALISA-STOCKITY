package com.genjur.stokityrobot

/** Reads the explicit timeframe selector in Stockity's bottom chart-tool row. */
object ChartTimeframeOcrParser {
    data class OcrLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)
    data class Timeframe(val label: String, val intervalMinutes: Int)

    fun searchRegionLineCount(lines: List<OcrLine>, screenWidth: Int, screenHeight: Int): Int =
        lines.count { isInsideSearchRegion(it, screenWidth, screenHeight) }

    fun parse(lines: List<OcrLine>, screenWidth: Int, screenHeight: Int,
              @Suppress("UNUSED_PARAMETER") plotBounds: ChartPlotBounds? = null): Timeframe? {
        if (screenWidth <= 0 || screenHeight <= 0) return null
        val candidates = lines.flatMap { line ->
            if (!isInsideSearchRegion(line, screenWidth, screenHeight)) return@flatMap emptyList()
            parseTokens(line.text)
        }.distinctBy { it.intervalMinutes }
        return candidates.singleOrNull()
    }

    private fun isInsideSearchRegion(line: OcrLine, width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val left = (width * TOOLBAR_LEFT_FRACTION).toInt()
        val right = (width * TOOLBAR_RIGHT_FRACTION).toInt()
        val top = (height * TOOLBAR_TOP_FRACTION).toInt()
        val bottom = (height * TOOLBAR_BOTTOM_FRACTION).toInt()
        return line.left >= left && line.right <= right && line.top >= top && line.bottom <= bottom &&
            line.right > line.left && line.bottom > line.top
    }

    internal fun parseTokens(raw: String): List<Timeframe> {
        val normalized = raw.uppercase().replace(Regex("\\bMIN(?:UTE)?S?\\b"), "M").trim()
        val tokenPattern = Regex("(?<![A-Z0-9])(?:M\\s*(?:1|2|3|5|10|15|30)|(?:1|2|3|5|10|15|30)\\s*M|H\\s*[12]|[12]\\s*H)(?![A-Z0-9])")
        return tokenPattern.findAll(normalized).mapNotNull { match ->
            val token = match.value.replace(Regex("\\s+"), "")
            val minutes = when (token) {
                "1M", "M1" -> 1; "2M", "M2" -> 2; "3M", "M3" -> 3
                "5M", "M5" -> 5; "10M", "M10" -> 10; "15M", "M15" -> 15
                "30M", "M30" -> 30; "1H", "H1" -> 60; "2H", "H2" -> 120
                else -> return@mapNotNull null
            }
            Timeframe(if (minutes < 60) "${minutes}m" else "${minutes / 60}h", minutes)
        }.toList()
    }

    // In the supplied portrait capture, the 1m selector is left of center
    // (roughly 33–45% width), not at 72–94% as the previous parser assumed.
    private const val TOOLBAR_LEFT_FRACTION = 0.25
    private const val TOOLBAR_RIGHT_FRACTION = 0.62
    private const val TOOLBAR_TOP_FRACTION = 0.62
    private const val TOOLBAR_BOTTOM_FRACTION = 0.74
}
