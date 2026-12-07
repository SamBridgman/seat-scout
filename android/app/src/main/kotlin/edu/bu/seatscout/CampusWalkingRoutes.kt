package edu.bu.seatscout

import android.content.Context
import java.util.PriorityQueue
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import org.json.JSONObject

internal data class WalkingStep(val instruction: String, val meters: Int)

internal data class WalkingRoute(val points: List<CampusCoordinate>, val meters: Double, val steps: List<WalkingStep>) {
    val minutes: Int get() = ceil(meters / 75).toInt()
}

internal data class WalkingEdge(val from: Int, val to: Int, val name: String, val direction: Int = 0)

internal data class ClassWalkingRoute(val area: StudyArea, val toStudy: WalkingRoute, val toClass: WalkingRoute)

internal class CampusWalkingGraph(private val points: List<CampusCoordinate>, private val edges: List<WalkingEdge>) {
    private data class Arc(val node: Int, val edge: Int, val meters: Double)
    private data class Snap(val edge: Int, val point: CampusCoordinate, val fraction: Double, val gap: Double)
    private data class Visit(val node: Int, val distance: Double)
    private data class Leg(val from: CampusCoordinate, val to: CampusCoordinate, val name: String)
    private val lengths = edges.map { points[it.from].distanceMetersTo(points[it.to]) }
    private val neighbors = List(points.size) { mutableListOf<Arc>() }

    init {
        edges.forEachIndexed { index, edge ->
            if (edge.direction >= 0) neighbors[edge.from].add(Arc(edge.to, index, lengths[index]))
            if (edge.direction <= 0) neighbors[edge.to].add(Arc(edge.from, index, lengths[index]))
        }
    }

    fun route(origins: List<CampusCoordinate>): WalkingRoute? {
        val legs = mutableListOf<Leg>()
        for ((from, to) in origins.zipWithNext()) {
            if (from != to) legs += legsBetween(from, to) ?: return null
        }
        val geometry = if (legs.isEmpty()) origins.take(1) else listOf(legs.first().from) + legs.map { it.to }
        var meters = 0.0
        val steps = mutableListOf<WalkingStep>()
        var previous: Leg? = null
        var instruction = ""
        var stepDistance = 0.0
        for (leg in legs) {
            val length = leg.from.distanceMetersTo(leg.to)
            if (length < 0.1) continue
            val last = previous
            if (last == null || leg.name != last.name) {
                if (last != null) steps.add(WalkingStep(instruction, ceil(stepDistance).toInt()))
                instruction = instructionFor(last, leg)
                stepDistance = 0.0
            }
            previous = leg
            meters += length
            stepDistance += length
        }
        if (previous != null) steps.add(WalkingStep(instruction, ceil(stepDistance).toInt()))
        return WalkingRoute(geometry, meters, steps)
    }

    fun bestStudyWalk(
        origin: CampusCoordinate, classroom: CampusCoordinate, areas: List<StudyArea>
    ): ClassWalkingRoute? = areas.distinctBy { it.address }.mapNotNull { area ->
        val point = campusCoordinates[area.address] ?: return@mapNotNull null
        val toStudy = route(listOf(origin, point)) ?: return@mapNotNull null
        val toClass = route(listOf(point, classroom)) ?: return@mapNotNull null
        ClassWalkingRoute(area, toStudy, toClass)
    }.minWithOrNull(compareBy({ it.toStudy.minutes + it.toClass.minutes }, { it.toClass.minutes }))

    private fun legsBetween(from: CampusCoordinate, to: CampusCoordinate): List<Leg>? {
        val start = snap(from) ?: return null
        val finish = snap(to) ?: return null
        val first = edges[start.edge]
        val last = edges[finish.edge]
        val access = Leg(from, start.point, "Mapped walking route")
        val exit = Leg(finish.point, to, "Destination")
        if (start.edge == finish.edge && (first.direction == 0 ||
                first.direction > 0 && finish.fraction >= start.fraction ||
                first.direction < 0 && finish.fraction <= start.fraction)) {
            return listOf(access, Leg(start.point, finish.point, first.name), exit)
        }

        val distances = DoubleArray(points.size) { Double.POSITIVE_INFINITY }
        val previous = IntArray(points.size) { -1 }
        val incoming = IntArray(points.size) { -1 }
        val queue = PriorityQueue(11, compareBy<Visit> { it.distance })
        fun visit(node: Int, distance: Double) {
            distances[node] = distance
            queue.add(Visit(node, distance))
        }
        if (first.direction <= 0 || start.fraction <= .000001) visit(first.from, start.fraction * lengths[start.edge])
        if (first.direction >= 0 || start.fraction >= .999999) visit(first.to, (1 - start.fraction) * lengths[start.edge])
        val fromLast = if (last.direction >= 0 || finish.fraction <= .000001) finish.fraction * lengths[finish.edge]
            else Double.POSITIVE_INFINITY
        val toLast = if (last.direction <= 0 || finish.fraction >= .999999) (1 - finish.fraction) * lengths[finish.edge]
            else Double.POSITIVE_INFINITY
        var best = Double.POSITIVE_INFINITY
        var end = -1
        while (queue.isNotEmpty()) {
            val (node, distance) = queue.remove()
            if (distance > best) break
            if (distance != distances[node]) continue
            val remaining = when (node) {
                last.from -> fromLast
                last.to -> toLast
                else -> Double.POSITIVE_INFINITY
            }
            if (distance + remaining < best) {
                best = distance + remaining
                end = node
            }
            for (arc in neighbors[node]) {
                if (distance + arc.meters < distances[arc.node]) {
                    previous[arc.node] = node
                    incoming[arc.node] = arc.edge
                    visit(arc.node, distance + arc.meters)
                }
            }
        }
        if (end < 0) return null
        val path = mutableListOf(exit, Leg(points[end], finish.point, last.name))
        while (previous[end] >= 0) {
            val prior = previous[end]
            path.add(Leg(points[prior], points[end], edges[incoming[end]].name))
            end = prior
        }
        path.add(Leg(start.point, points[end], first.name))
        path.add(access)
        return path.asReversed()
    }

    private fun snap(point: CampusCoordinate): Snap? {
        val longitudeScale = cos(Math.toRadians(point.latitude))
        var nearest: Snap? = null
        edges.forEachIndexed { index, edge ->
            val a = points[edge.from]
            val b = points[edge.to]
            val dx = (b.longitude - a.longitude) * longitudeScale
            val dy = b.latitude - a.latitude
            val lengthSquared = dx * dx + dy * dy
            if (lengthSquared == 0.0) return@forEachIndexed
            val fraction = (((point.longitude - a.longitude) * longitudeScale * dx + (point.latitude - a.latitude) * dy) /
                lengthSquared).coerceIn(0.0, 1.0)
            val projected = CampusCoordinate(a.latitude + fraction * dy, a.longitude + fraction * (b.longitude - a.longitude))
            val gap = point.distanceMetersTo(projected)
            if (gap <= 100 && gap < (nearest?.gap ?: Double.POSITIVE_INFINITY)) nearest = Snap(index, projected, fraction, gap)
        }
        return nearest
    }

    companion object {
        fun load(context: Context): CampusWalkingGraph {
            val document = context.resources.openRawResource(R.raw.campus_walkways).bufferedReader()
                .use { JSONObject(it.readText()) }
            val nodes = document.getJSONArray("nodes")
            val ways = document.getJSONArray("edges")
            val names = document.getJSONArray("names")
            return CampusWalkingGraph(List(nodes.length()) { index ->
                val node = nodes.getJSONArray(index)
                CampusCoordinate(node.getDouble(0), node.getDouble(1))
            }, List(ways.length()) { index ->
                val edge = ways.getJSONArray(index)
                WalkingEdge(edge.getInt(0), edge.getInt(1), names.getString(edge.getInt(2)), edge.optInt(3))
            })
        }

        private fun instructionFor(last: Leg?, current: Leg): String {
            if (current.name == "Mapped walking route") return "Head toward the mapped walking route"
            if (current.name == "Destination") return "Head toward the destination"
            if (last == null || last.name == "Mapped walking route") return "Start on ${current.name}"
            fun bearing(leg: Leg) = atan2((leg.to.longitude - leg.from.longitude) *
                cos(Math.toRadians(leg.from.latitude)), leg.to.latitude - leg.from.latitude)
            val angle = (Math.toDegrees(bearing(current) - bearing(last)) + 540) % 360 - 180
            return when {
                angle >= 30 -> "Turn right onto ${current.name}"
                angle <= -30 -> "Turn left onto ${current.name}"
                else -> "Continue onto ${current.name}"
            }
        }
    }
}
