package com.genjur.analisa.core

class MarketAllowlist {
    private val supported = SupportedMarket.values().associateBy { it.displayName.lowercase() }
    fun resolve(visibleMarketName: String): SupportedMarket? = supported[visibleMarketName.trim().lowercase()]
}
