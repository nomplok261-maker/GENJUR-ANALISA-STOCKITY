package com.genjur.analisa.analysis

enum class FactorCategory {
    TREND, MOMENTUM, RSI, MACD, CANDLESTICK,
    SUPPORT_RESISTANCE, PRICE_ACTION, VOLATILITY
}

data class FactorResult(
    val category: FactorCategory,
    val buyScore: Double?,
    val sellScore: Double?,
    val explanation: String,
    val isReliable: Boolean
) {
    init {
        require(buyScore == null || buyScore in 0.0..100.0)
        require(sellScore == null || sellScore in 0.0..100.0)
    }
}

data class SignalScore(val buy: Double?, val sell: Double?, val decision: Decision, val reliableFactorCount: Int)
enum class Decision { BUY, SELL, WAIT }
