package com.genjur.stokityrobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketTextParserTest {
    @Test fun readsVisibleCurrencyPairAndOtcLabel() {
        assertEquals("EUR/USD OTC", MarketTextParser.findMarket("EUR/USD (OTC)"))
    }

    @Test fun readsEurUsdWithoutOtcBadge() {
        assertEquals("EUR/USD", MarketTextParser.findMarket("EUR/USD"))
    }

    @Test fun readsAnyIsoCurrencyPairNotOnlyPreviouslyListedPairs() {
        assertEquals(listOf("USD/TRY", "EUR/CHF", "GBP/NZD OTC"),
            MarketTextParser.findMarkets("USD/TRY 85%\nEUR / CHF\nGBP-NZD (OTC)"))
    }

    @Test fun normalizesCompactSixLetterForexSymbol() {
        assertEquals("EUR/USD", MarketTextParser.findMarket("EURUSD"))
    }

    @Test fun readsForexPairWhenMergedWithGenjurOverlayText() {
        assertEquals(listOf("EUR/USD"),
            MarketTextParser.findMarkets("EUR/USD 85% MARKET: -- PAYOUT: 85% BUY"))
    }

    @Test fun ignoresStaleMarketValueWhenOverlayMarketFieldIsOnSameOcrLine() {
        assertEquals(listOf("CRYPTO IDX"),
            MarketTextParser.findMarkets("MARKET: EUR/USD CRYPTO IDX 83%"))
    }

    @Test fun ignoresStaleMarketFieldButKeepsStockityPairBeforeIt() {
        assertEquals(listOf("GBP/USD"),
            MarketTextParser.findMarkets("GBP/USD 85% MARKET: EUR/USD PAYOUT: 85%"))
    }

    @Test fun keepsOtcWhenBadgeIsOnSeparateOcrLine() {
        assertEquals("BITCOIN OTC", MarketTextParser.findMarket("Bitcoin\n(OTC)"))
    }

    @Test fun keepsOtcWhenSeparateBadgeAlsoContainsPayout() {
        assertEquals("BITCOIN OTC", MarketTextParser.findMarket("Bitcoin\nOTC 91%"))
    }

    @Test fun separateOtcBadgeDoesNotContaminateFollowingMarket() {
        assertEquals(listOf("BITCOIN OTC", "GOLD"),
            MarketTextParser.findMarkets("Bitcoin\n(OTC)\nGold"))
    }

    @Test fun readsVisibleCryptoMarketName() {
        assertEquals("ETHEREUM", MarketTextParser.findMarket("Ethereum"))
    }

    @Test fun readsVisibleMarketWithPayout() {
        assertEquals("CRYPTO IDX", MarketTextParser.findMarket("Crypto IDX 83%"))
    }

    @Test fun removesOcrLeadingZeroFromCryptoIdxPayoutLabel() {
        assertEquals("CRYPTO IDX", MarketTextParser.findMarket("08 Crypto IDX 83%"))
    }

    @Test fun removesOcrLeadingDigitFromCryptoIdxPayoutLabel() {
        assertEquals("CRYPTO IDX", MarketTextParser.findMarket("8 Crypto IDX 83%"))
    }

    @Test fun canonicalizesCryptoIdxWithoutPayoutWhenOcrAddsPrefix() {
        assertEquals("CRYPTO IDX", MarketTextParser.findMarket("08 Crypto IDX"))
    }

    @Test fun extractsPayoutForCryptoIdx() {
        assertEquals("85%", MarketTextParser.findPayout("Crypto IDX 85%", "CRYPTO IDX"))
    }

    @Test fun extractsPayoutForOtcCurrencyPair() {
        assertEquals("82%", MarketTextParser.findPayout("AUD/USD (OTC) 82%", "AUD/USD OTC"))
    }

    @Test fun extractsPayoutWhenPercentageIsOnSeparateOcrLine() {
        assertEquals("85%", MarketTextParser.findPayout("Crypto IDX\n85%", "CRYPTO IDX"))
    }

    @Test fun extractsPayoutWhenOtcBadgeIsOnSeparateLine() {
        assertEquals("91%", MarketTextParser.findPayout("Bitcoin\nOTC 91%", "BITCOIN OTC"))
    }

    @Test fun doesNotAssignAnotherMarketsPayout() {
        assertEquals(null, MarketTextParser.findPayout("Crypto IDX 85%\nGold 90%", "GOLD OTC"))
    }

    @Test fun readsVisibleOtcMarketWithoutPayout() {
        assertEquals("US TECH 100 OTC", MarketTextParser.findMarket("US Tech 100 OTC"))
    }

    @Test fun readsVisibleIndexWithoutPayout() {
        assertEquals("US 100", MarketTextParser.findMarket("US 100"))
    }

    @Test fun readsVisibleCommodityOtcWithoutPayout() {
        assertEquals("SILVER OTC", MarketTextParser.findMarket("Silver OTC"))
    }

    @Test fun extractsOnlyLabelsPresentInCurrentFrame() {
        assertEquals(listOf("CRYPTO IDX", "GOLD OTC", "EUR/USD"),
            MarketTextParser.findMarkets("Crypto IDX 83%\nGold OTC 91%\nEUR/USD"))
    }

    @Test fun doesNotInventMarketWhenNoMarketLabelIsVisible() {
        assertTrue(MarketTextParser.findMarkets("Chart loading • Deposit • Balance").isEmpty())
    }

    @Test fun doesNotTreatPanelScoreLabelAsMarket() {
        assertTrue(MarketTextParser.findMarkets("SCORE/100\nBUY\nSELL\nWAIT").isEmpty())
    }

    @Test fun stillReadsCryptoIdxWhenPayoutIsNotOnSameLine() {
        assertEquals("CRYPTO IDX", MarketTextParser.findMarket("Crypto IDX"))
    }

    @Test fun doesNotTreatGenjurVisualDirectionAsMarketWhenOcrMergesPayout() {
        assertTrue(MarketTextParser.findMarkets("VISUAL CENDERUNG TURUN 85%").isEmpty())
    }

    @Test fun ignoresGenjurPanelTextButStillReadsTheFollowingStockityMarket() {
        val markets = MarketTextParser.findMarkets("VISUAL CENDERUNG TURUN 85%\nGBP/USD (OTC)")
        assertTrue(markets.any { it == "GBP/USD" || it == "GBP/USD OTC" })
    }

    @Test fun doesNotTreatAnalysisFactorLabelsAsMarkets() {
        assertTrue(MarketTextParser.findMarkets(
            "ANALISIS SINYAL\nFAKTOR PENILAIAN\nMOMENTUM\nSUPPORT / RESISTANCE\nPRICE ACTION"
        ).isEmpty())
    }

    @Test fun ignoresSplitGenjurMarketAndPayoutLabelsBeforeReadingStockityMarket() {
        val text = "MARKET:\nCRYPTO IDX\nPAYOUT:\n70%\nGBP/USD 70%"
        assertEquals(listOf("GBP/USD"), MarketTextParser.findMarkets(text))
        assertEquals("70%", MarketTextParser.findPayout(text, "GBP/USD"))
        assertEquals(null, MarketTextParser.findPayout(text, "CRYPTO IDX"))
    }

    @Test fun doesNotTreatPayoutLabelAsMarketWhenPanelIsDraggedOverMarketName() {
        assertTrue(MarketTextParser.findMarkets("PAYOUT 82%").isEmpty())
        assertTrue(MarketTextParser.findMarkets("PAYOUT: 85%").isEmpty())
    }

    @Test fun doesNotTreatPayoutLabelAsMarketWhenOcrMergesNearbyText() {
        assertTrue(MarketTextParser.findMarkets("PAYOUT 82%\n82%").isEmpty())
        assertTrue(MarketTextParser.findMarkets("PAYOUT 82%\nGBP/USD (OTC)").contains("GBP/USD OTC"))
    }

    @Test fun readsCurrencyPairWhenGenjurOverlayTextIsMergedIntoSameOcrLine() {
        assertEquals(listOf("AUD/HUF"), MarketTextParser.findMarkets("AUD/HUF 80% MARKET: -- PAYOUT: 80% BUY"))
    }

    @Test fun doesNotTreatStandaloneDigitsAsMarket() {
        assertTrue(MarketTextParser.findMarkets("0\n100\n83%").isEmpty())
    }
}
