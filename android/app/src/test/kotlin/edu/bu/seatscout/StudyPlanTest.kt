package edu.bu.seatscout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StudyPlanTest {
    private val studySpot = sampleAreas.first { it.address == "771 Commonwealth Avenue" }

    @Test fun recommendsAStudySpotWithTimeForBothWalkingLegs() {
        val journey = requireNotNull(journeyToClass(35 * 60_000L, 0, studySpot, 8, 4, 10))
        assertEquals(studySpot, journey.area)
        assertEquals(28 * 60_000L, journey.leaveAt)
        assertEquals(20L, journey.studyTime)
    }

    @Test fun recommendsHeadingStraightToClassWhenThereIsNoStudyTime() {
        val journey = requireNotNull(journeyToClass(60_000, 0, studySpot, 8, 4, 10))
        assertNull(journey.area)
        assertEquals(0L, journey.studyTime)
        assertEquals(0L, studyMinutes(-60_000))
        assertEquals(1L, studyMinutes(119_999))
    }

    @Test fun reportsNoJourneyWhenNeitherWalkIsMapped() {
        assertNull(journeyToClass(60_000, 0, null, 0, 0, null))
    }
}
