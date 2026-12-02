package com.genjur.stokityrobot

/**
 * Temporal consensus for noisy screen-based candle detections.
 * Publish a count only when at least four of the last five frames agree
 * within the configured tolerance. If the current window has no quorum,
 * return zero instead of displaying an obsolete count from an earlier frame.
 */
internal class VisualBarCountStabilizer(
    private val windowSize: Int = 5,
    private val requiredAgreement: Int = 4,
    private val tolerance: Int = 1
) {
    private val recent = ArrayDeque<Int>()

    fun add(count: Int): Int {
        if (count < 0) return 0
        recent.addLast(count)
        while (recent.size > windowSize) recent.removeFirst()

        var bestCluster: List<Int> = emptyList()
        for (candidate in recent) {
            val cluster = recent.filter { kotlin.math.abs(it - candidate) <= tolerance }.sorted()
            if (cluster.size > bestCluster.size) bestCluster = cluster
        }
        return if (bestCluster.size >= requiredAgreement) {
            bestCluster[bestCluster.size / 2]
        } else {
            0
        }
    }

    fun reset() {
        recent.clear()
    }
}
