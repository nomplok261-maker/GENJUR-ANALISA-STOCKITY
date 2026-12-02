package com.genjur.stokityrobot

/**
 * Classifies the visible expiry candle from its body direction.
 * Screen coordinates grow downward: closeY < openY means bullish.
 * Equal open/close is a doji and is recorded as DRAW.
 */
object TradeOutcomeEvaluator {
    fun evaluate(direction: String, openY: Int, closeY: Int): String {
        if (direction != "BUY" && direction != "SELL") return "TIDAK VALID"
        if (openY == closeY) return "DRAW"
        val bullish = closeY < openY
        return when {
            direction == "BUY" && bullish -> "WIN"
            direction == "BUY" && !bullish -> "LOSS"
            direction == "SELL" && !bullish -> "WIN"
            else -> "LOSS"
        }
    }
}
