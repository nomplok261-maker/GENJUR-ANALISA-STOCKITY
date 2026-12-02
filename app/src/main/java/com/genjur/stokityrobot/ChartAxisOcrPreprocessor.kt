package com.genjur.stokityrobot

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min

/**
 * Builds a high-contrast, enlarged crop of Stockity's right-side price scale.
 * Coordinates returned by ML Kit can be mapped back using left/top/scale.
 */
object ChartAxisOcrPreprocessor {
    data class PreparedRegion(
        val bitmap: Bitmap,
        val left: Int,
        val top: Int,
        val scale: Float
    )

    fun preparePriceAxis(source: Bitmap): PreparedRegion {
        val left = (source.width * 0.76f).toInt().coerceIn(0, source.width - 1)
        // The floating GENJUR panel covers the upper chart in this layout.
        // Start below it while retaining the visible price ticks beneath it.
        val top = (source.height * 0.28f).toInt().coerceIn(0, source.height - 1)
        val bottom = (source.height * 0.70f).toInt().coerceIn(top + 1, source.height)
        val crop = Bitmap.createBitmap(source, left, top, source.width - left, bottom - top)
        val scale = 3f
        val enlarged = Bitmap.createScaledBitmap(
            crop,
            max(1, (crop.width * scale).toInt()),
            max(1, (crop.height * scale).toInt()),
            true
        )
        crop.recycle()
        return PreparedRegion(highContrastInverted(enlarged), left, top, scale)
            .also { enlarged.recycle() }
    }

    private fun highContrastInverted(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val histogram = IntArray(256)
        val gray = IntArray(pixels.size)
        for (i in pixels.indices) {
            val color = pixels[i]
            val value = ((
                299 * ((color shr 16) and 0xff) +
                587 * ((color shr 8) and 0xff) +
                114 * (color and 0xff)
            ) / 1000).coerceIn(0, 255)
            gray[i] = value
            histogram[value]++
        }

        // Otsu threshold; inverted output becomes dark text on a light background.
        val total = gray.size.toDouble()
        var sum = 0.0
        for (i in histogram.indices) sum += i * histogram[i]
        var backgroundWeight = 0.0
        var backgroundSum = 0.0
        var bestVariance = -1.0
        var threshold = 150
        for (i in histogram.indices) {
            backgroundWeight += histogram[i]
            if (backgroundWeight == 0.0) continue
            val foregroundWeight = total - backgroundWeight
            if (foregroundWeight == 0.0) break
            backgroundSum += i * histogram[i]
            val meanBackground = backgroundSum / backgroundWeight
            val meanForeground = (sum - backgroundSum) / foregroundWeight
            val variance = backgroundWeight * foregroundWeight *
                (meanBackground - meanForeground) * (meanBackground - meanForeground)
            if (variance > bestVariance) {
                bestVariance = variance
                threshold = i
            }
        }

        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (i in gray.indices) {
            val value = if (gray[i] >= threshold) 0xff000000.toInt() else 0xffffffff.toInt()
            pixels[i] = value
        }
        output.setPixels(pixels, 0, width, 0, 0, width, height)
        return output
    }
}
