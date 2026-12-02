package com.genjur.stokityrobot

/** Pixel bounds derived from the candle shapes already detected in the unchanged chart ROI. */
data class ChartPlotBounds(
    val minCenterX: Int,
    val maxCenterX: Int,
    val topY: Int,
    val bottomY: Int
) {
    init {
        require(minCenterX <= maxCenterX)
        require(topY <= bottomY)
    }

    companion object {
        fun from(bars: List<ChartCandleDetector.VisualBar>): ChartPlotBounds? {
            if (bars.isEmpty()) return null
            return ChartPlotBounds(
                minCenterX = bars.minOf { it.centerX },
                maxCenterX = bars.maxOf { it.centerX },
                topY = bars.minOf { it.topY },
                bottomY = bars.maxOf { it.bottomY }
            )
        }
    }
}
