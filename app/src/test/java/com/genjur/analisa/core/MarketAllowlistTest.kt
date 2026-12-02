package com.genjur.analisa.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketAllowlistTest {
    private val allowlist = MarketAllowlist()

    @Test fun acceptsOnlyConfiguredMarkets() {
        assertEquals(SupportedMarket.CRYPTO_IDX, allowlist.resolve("Crypto IDX"))
        assertEquals(SupportedMarket.EUR_USD, allowlist.resolve("EUR/USD"))
        assertNull(allowlist.resolve("Bitcoin OTC"))
        assertNull(allowlist.resolve("Ethereum OTC"))
        assertNull(allowlist.resolve("EUR/USD OTC"))
    }

    @Test fun trimsWhitespaceButDoesNotGuessPartialNames() {
        assertEquals(SupportedMarket.EUR_USD, allowlist.resolve("  EUR/USD  "))
        assertNull(allowlist.resolve("EUR"))
        assertNull(allowlist.resolve("Crypto"))
    }
}
