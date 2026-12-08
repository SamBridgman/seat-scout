package edu.bu.seatscout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReportTest {
    @Test
    fun reportExpiresAtThirtyMinutes() {
        val savedAt = 100 * MINUTE_MS
        val report = Report("mugar4", Seats.FEW, Atmosphere.QUIET, savedAt)
        assertEquals(0L, report.freshAgeMinutes(savedAt))
        assertEquals(29L, report.freshAgeMinutes(savedAt + 30 * MINUTE_MS - 1))
        assertNull(report.freshAgeMinutes(savedAt + 30 * MINUTE_MS))
        assertEquals(0L, report.freshAgeMinutes(savedAt - 1))
    }

    @Test
    fun serverReportIsVisibleWhenDeviceClockIsBehind() {
        val deviceNow = 100 * MINUTE_MS
        val report = Report("42", Seats.MANY, Atmosphere.MODERATE, deviceNow + 43_000)
        assertEquals(0L, report.freshAgeMinutes(deviceNow))
        assertEquals(0L, report.freshAgeMinutes(deviceNow + 43_000))
        assertEquals(1L, report.freshAgeMinutes(deviceNow + 43_000 + MINUTE_MS))
    }

    @Test
    fun clockSkewToleranceIsBounded() {
        val deviceNow = 100 * MINUTE_MS
        val report = Report("42", Seats.FEW, Atmosphere.QUIET, deviceNow + REPORT_CLOCK_SKEW_MS)
        assertEquals(0L, report.freshAgeMinutes(deviceNow))
        assertNull(report.copy(savedAt = report.savedAt + 1).freshAgeMinutes(deviceNow))
    }
}
