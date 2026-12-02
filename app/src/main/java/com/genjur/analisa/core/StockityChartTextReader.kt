package com.genjur.analisa.core

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * OCR entry point for Stockity screenshots.
 * It deliberately reports unknown/ambiguous market text instead of guessing.
 */
class StockityChartTextReader(
    private val onResult: (ChartTextReadResult) -> Unit,
    private val onError: (Exception) -> Unit
) {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val allowlist = MarketAllowlist()

    fun read(bitmap: Bitmap) {
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { text -> onResult(parse(text)) }
            .addOnFailureListener { error -> onError(error) }
    }

    fun close() = recognizer.close()

    private fun parse(text: Text): ChartTextReadResult {
        val lines = text.textBlocks.flatMap { block ->
            block.lines.map { line -> line.text.trim() }.filter { it.isNotEmpty() }
        }
        val market = lines.asSequence()
            .mapNotNull { allowlist.resolve(it) }
            .distinct()
            .toList()
            .singleOrNull()

        return ChartTextReadResult(
            rawText = text.text,
            recognizedLines = lines,
            market = market,
            marketValidated = market != null
        )
    }
}

data class ChartTextReadResult(
    val rawText: String,
    val recognizedLines: List<String>,
    val market: SupportedMarket?,
    val marketValidated: Boolean
)
