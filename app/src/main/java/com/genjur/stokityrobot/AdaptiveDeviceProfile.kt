package com.genjur.stokityrobot

/**
 * Device-independent sizing policy for screen capture.
 * Keeps the original aspect ratio while limiting memory use on compact devices.
 */
internal object AdaptiveDeviceProfile {
    data class CaptureSize(val width: Int, val height: Int)

    fun captureSize(width: Int, height: Int, maxDimension: Int): CaptureSize {
        val safeWidth = width.coerceAtLeast(1)
        val safeHeight = height.coerceAtLeast(1)
        val limit = maxDimension.coerceAtLeast(1)
        val longest = maxOf(safeWidth, safeHeight)
        if (longest <= limit) return CaptureSize(safeWidth, safeHeight)

        val scale = limit.toDouble() / longest.toDouble()
        return CaptureSize(
            (safeWidth * scale).toInt().coerceAtLeast(1),
            (safeHeight * scale).toInt().coerceAtLeast(1)
        )
    }

    fun maxCaptureDimension(isLowRamDevice: Boolean, memoryClassMb: Int): Int =
        if (isLowRamDevice || memoryClassMb < 256) 1440 else 1920
}
