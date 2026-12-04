package edu.bu.seatscout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyRankingTest {
    @Test
    fun savedPlacesComeFirstAndEachGroupSortsByDistance() {
        fun space(id: String, address: String) = StudyArea(id, id, id, "", "", address)
        val near = space("near", "871 Commonwealth Avenue")
        val savedFar = space("saved far", "72 East Concord Street")
        val savedCloser = space("saved closer", "771 Commonwealth Avenue")
        val unknown = space("unknown", "")
        val origin = campusCoordinates.getValue(near.address)
        val distances = campusCoordinates.mapValues { origin.distanceMetersTo(it.value) }
        val catalog = listOf(unknown, savedFar, savedCloser, near)

        assertEquals(listOf(savedCloser, savedFar, near, unknown),
            rankStudyAreas(catalog, setOf(savedFar.id, savedCloser.id), distances))
        assertEquals(listOf(near, savedCloser, savedFar, unknown), rankStudyAreas(catalog, emptySet(), distances))
        assertEquals(catalog, rankStudyAreas(catalog, emptySet(), emptyMap()))
    }

    @Test
    fun everyBundledBuildingHasACreditedPhoto() {
        sampleAreas.distinctBy { it.building }.forEach { area ->
            val photo = libraryPhoto(area)
            assertTrue(area.building, photo.resource != 0 && photo.credit.isNotBlank() && photo.source.startsWith("https://"))
        }
    }
}
