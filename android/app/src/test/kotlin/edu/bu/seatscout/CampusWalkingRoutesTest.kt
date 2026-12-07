package edu.bu.seatscout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusWalkingRoutesTest {
    private val start = CampusCoordinate(42.35, -71.10)
    private val corner = CampusCoordinate(42.351, -71.10)
    private val finish = CampusCoordinate(42.351, -71.099)
    private val graph = CampusWalkingGraph(listOf(start, corner, finish),
        listOf(WalkingEdge(0, 1, "First Street"), WalkingEdge(1, 2, "Second Street")))

    @Test fun followsTheNetworkAndGivesTheTurn() {
        val route = requireNotNull(graph.route(listOf(start, finish)))
        assertTrue(corner in route.points)
        assertTrue(route.meters > start.distanceMetersTo(finish))
        assertEquals("Turn right onto Second Street", route.steps.last().instruction)
    }

    @Test fun snapsBothEndsToTheSameSegment() {
        val middle = CampusCoordinate(42.3505, -71.10)
        val route = requireNotNull(graph.route(listOf(start, middle)))
        assertEquals(listOf("Start on First Street"), route.steps.map { it.instruction })
        assertTrue(route.meters < start.distanceMetersTo(corner))
    }

    @Test fun returnsNoRouteOutsideTheMappedNetwork() {
        assertNull(graph.route(listOf(start, CampusCoordinate(42.39, -71.10))))
    }
}
