package com.genjur.stokityrobot

import org.junit.Assert.assertEquals
import org.junit.Test

class VisualBarCountStabilizerTest {
    @Test fun requiresFourOfFiveConsistentFramesBeforePublishing() {
        val stabilizer = VisualBarCountStabilizer()
        assertEquals(0, stabilizer.add(44))
        assertEquals(0, stabilizer.add(40))
        assertEquals(0, stabilizer.add(44))
        assertEquals(0, stabilizer.add(44))
        assertEquals(44, stabilizer.add(44))
        assertEquals(44, stabilizer.add(44))
    }

    @Test fun nearbyCountsCanAgreeWithinOneCandle() {
        val stabilizer = VisualBarCountStabilizer()
        assertEquals(0, stabilizer.add(41))
        assertEquals(0, stabilizer.add(42))
        assertEquals(0, stabilizer.add(41))
        assertEquals(42, stabilizer.add(42))
    }

    @Test fun oldCountExpiresWhenItLosesTheFourOfFiveQuorum() {
        val stabilizer = VisualBarCountStabilizer()
        repeat(3) { assertEquals(0, stabilizer.add(20)) }
        assertEquals(20, stabilizer.add(20))
        // One outlier is tolerated; once two new frames arrive, the old
        // count no longer has four-of-five agreement and must be cleared.
        assertEquals(20, stabilizer.add(35))
        assertEquals(0, stabilizer.add(36))
        assertEquals(0, stabilizer.add(35))
    }

    @Test fun resetClearsPreviousMarketCount() {
        val stabilizer = VisualBarCountStabilizer()
        repeat(3) { assertEquals(0, stabilizer.add(20)) }
        assertEquals(20, stabilizer.add(20))
        stabilizer.reset()
        assertEquals(0, stabilizer.add(35))
        assertEquals(0, stabilizer.add(35))
        assertEquals(0, stabilizer.add(35))
    }
}
