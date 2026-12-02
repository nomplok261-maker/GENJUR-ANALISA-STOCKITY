package com.genjur.stokityrobot

/** Compact, bounded raw ML Kit OCR samples for diagnosing parser/coordinate mismatches. */
object ChartOcrRawDiagnostics {
    data class Line(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)

    fun format(lines: List<Line>, width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return "ukuran layar tidak valid"
        fun sample(region: String, matches: List<Line>): String {
            val values = matches.take(3).map { line ->
                val x = line.left * 100 / width
                val y = line.top * 100 / height
                val w = (line.right - line.left) * 100 / width
                val h = (line.bottom - line.top) * 100 / height
                val text = line.text.replace(Regex("\\s+"), " ").take(22).replace("|", "/").replace("•", "/")
                text + "@" + x + "," + y + "+" + w + "," + h + "%"
            }
            return region + "[" + matches.size + "]:" + if (values.isEmpty()) "-" else values.joinToString(";")
        }
        // Price scale labels may touch the physical right edge of Stockity's chart.
        val price = lines.filter { it.left >= width * 0.52 && it.right <= width && it.top >= height * 0.10 && it.bottom <= height * 0.78 }
        val time = lines.filter { it.left >= 0 && it.right <= width && it.top >= height * 0.60 && it.bottom <= height * 0.74 }
        val toolbar = lines.filter { it.left >= width * 0.25 && it.right <= width * 0.62 && it.top >= height * 0.62 && it.bottom <= height * 0.74 }
        return listOf(sample("P", price), sample("T", time), sample("TF", toolbar)).joinToString(" ")
    }
}
