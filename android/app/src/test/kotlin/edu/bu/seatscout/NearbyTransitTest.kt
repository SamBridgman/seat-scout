package edu.bu.seatscout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NearbyTransitTest {
    @Test
    fun mbtaTimesHandleEasternOffsetsAndMilliseconds() {
        val utc = parseMbtaTime("2026-12-03T14:01:30Z")
        assertEquals(1_796_306_490_000L, utc)
        assertEquals(utc, parseMbtaTime("2026-12-03T09:01:30-05:00"))
        assertEquals(utc!! + 125L, parseMbtaTime("2026-12-03T10:01:30.125-04:00"))
        assertNull(parseMbtaTime("2026-02-30T10:01:30-05:00"))
        assertNull(parseMbtaTime(null))
    }

    @Test
    fun leaveBySubtractsWalkAndBoardingBuffer() {
        assertEquals(1, estimatedWalkMinutes(0.0))
        assertEquals(4, estimatedWalkMinutes(200.0))
        assertEquals(540_000L, leaveByMillis(900_000L, walkMinutes = 4))
    }
}
