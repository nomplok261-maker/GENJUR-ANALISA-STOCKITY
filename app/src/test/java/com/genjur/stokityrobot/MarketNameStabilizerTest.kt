package com.genjur.stokityrobot

import org.junit.Assert.assertEquals
import org.junit.Test

class MarketNameStabilizerTest {
    @Test fun displaysInitialMarketImmediatelyAndCanonicalizesOtcSuffix() {
        val stabilizer = MarketNameStabilizer()
        assertEquals("GBP/USD", stabilizer.add("GBP/USD"))
        assertEquals("GBP/USD OTC", stabilizer.add("GBP/USD (OTC)"))
    }

    @Test fun switchesToNewMarketOnFirstRecognizedFrame() {
        val stabilizer = MarketNameStabilizer()
        assertEquals("GBP/USD", stabilizer.add("GBP/USD"))
        assertEquals("EUR/USD", stabilizer.add("EUR/USD"))
        assertEquals("BITCOIN OTC", stabilizer.add("Bitcoin (OTC)"))
    }

    @Test fun updatesOtcSuffixImmediatelyForSameSymbol() {
        val stabilizer = MarketNameStabilizer()
        assertEquals("GBP/USD OTC", stabilizer.add("GBP/USD OTC"))
        assertEquals("GBP/USD", stabilizer.add("GBP/USD"))
    }

    @Test fun expiresStaleMarketAfterRepeatedOcrMisses() {
        val stabilizer = MarketNameStabilizer()
        assertEquals("GBP/USD OTC", stabilizer.add("GBP/USD OTC"))
        repeat(4) { assertEquals("GBP/USD OTC", stabilizer.add(null)) }
        assertEquals(null, stabilizer.add(null))
        assertEquals("EUR/USD", stabilizer.add("EUR/USD"))
    }

    @Test fun keepsConfirmedMarketDuringBriefOcrMissesWhenOverlayMoves() {
        val stabilizer = MarketNameStabilizer()
        assertEquals("GBP/USD", stabilizer.add("GBP/USD"))
        repeat(4) { assertEquals("GBP/USD", stabilizer.add(null)) }
    }
}
