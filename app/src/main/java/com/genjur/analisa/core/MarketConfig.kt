package com.genjur.analisa.core

enum class SupportedMarket(val displayName: String) {
    CRYPTO_IDX("Crypto IDX"), EUR_USD("EUR/USD")
}
object AnalysisSchedule {
    const val ANALYSIS_TIMEFRAME_SECONDS = 60
    const val SIGNAL_WINDOW_SECONDS = 60
    const val SIGNAL_CYCLE_SECONDS = 300
    const val INTENDED_EXPIRY_SECONDS = 60
}
