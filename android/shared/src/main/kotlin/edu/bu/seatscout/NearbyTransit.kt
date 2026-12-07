package edu.bu.seatscout

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import kotlin.math.ceil

internal data class NearbyTransit(
    val rail: TransitStop?,
    val bus: TransitStop?,
    val updatedAtMillis: Long
)

internal data class TransitStop(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val walkMinutes: Int,
    val departures: List<TransitDeparture> = emptyList()
)

internal data class TransitDeparture(
    val line: String,
    val destination: String,
    val arrivalAtMillis: Long,
    val departsAtMillis: Long,
    val leaveByMillis: Long,
    val isRealTime: Boolean,
    val id: String = ""
)

internal const val TRANSIT_BOARDING_BUFFER_MINUTES = 2

internal suspend fun loadNearbyTransit(
    latitude: Double,
    longitude: Double,
    apiKey: String = ""
): NearbyTransit = try {
    withContext(Dispatchers.IO) {
        val railRequest = async { nearestStop(latitude, longitude, "0,1", apiKey) }
        val busRequest = async { nearestStop(latitude, longitude, "3", apiKey) }
        val rail = railRequest.await()
        val bus = busRequest.await()
        val stopIds = listOfNotNull(rail?.first, bus?.first).distinct()
        val document = if (stopIds.isEmpty()) null else mbtaRequest(
            "predictions?filter%5Bstop%5D=${URLEncoder.encode(stopIds.joinToString(","), "UTF-8")}" +
                "&filter%5Broute_type%5D=0,1,3&include=route,trip" +
                "&fields%5Broute%5D=type,short_name,long_name,direction_names&fields%5Btrip%5D=headsign",
            apiKey
        )
        val updatedAt = System.currentTimeMillis()
        val included = document?.optJSONArray("included").objects().associateBy { it.getString("id") }
        val predictions = document?.getJSONArray("data").objects()
        val railDepartures = rail?.let { (_, stop) ->
            stop.copy(departures = predictions.departures(included, stop.walkMinutes, false, updatedAt))
        }
        val busDepartures = bus?.let { (id, stop) ->
            stop.copy(departures = predictions.departures(included, stop.walkMinutes, true, updatedAt, id))
        }
        NearbyTransit(railDepartures, busDepartures, updatedAt)
    }
} catch (error: JSONException) {
    throw IOException("Invalid MBTA response", error)
}

private fun nearestStop(latitude: Double, longitude: Double, routeTypes: String, apiKey: String): Pair<String, TransitStop>? {
    val isBus = routeTypes == "3"
    val locationTypes = if (isBus) "0" else "0,1"
    val parentStation = if (isBus) "" else "&include=parent_station"
    val document = mbtaRequest(
        "stops?filter%5Blatitude%5D=$latitude&filter%5Blongitude%5D=$longitude&filter%5Bradius%5D=0.02" +
            "&filter%5Broute_type%5D=$routeTypes&filter%5Blocation_type%5D=$locationTypes" +
            "&fields%5Bstop%5D=name,latitude,longitude,parent_station$parentStation",
        apiKey
    )
    val included = document.optJSONArray("included").objects().associateBy { it.getString("id") }
    val candidates = document.getJSONArray("data").objects().mapNotNull { row ->
        val parentId = if (isBus) null else row.relationshipId("parent_station")
        val attrs = (parentId?.let(included::get) ?: row).getJSONObject("attributes")
        val stopLatitude = attrs.optDouble("latitude")
        val stopLongitude = attrs.optDouble("longitude")
        if (!stopLatitude.isFinite() || !stopLongitude.isFinite()) return@mapNotNull null
        val distance = CampusCoordinate(latitude, longitude).distanceMetersTo(CampusCoordinate(stopLatitude, stopLongitude))
        val stop = TransitStop(attrs.getString("name"), stopLatitude, stopLongitude, estimatedWalkMinutes(distance))
        Triple(parentId ?: row.getString("id"), stop, distance)
    }
    return candidates.minByOrNull { it.third }?.let { it.first to it.second }
}

private fun List<JSONObject>.departures(
    included: Map<String, JSONObject>,
    walkMinutes: Int,
    isBus: Boolean,
    now: Long,
    stopId: String? = null
): List<TransitDeparture> {
    val upcoming = mapNotNull { row ->
        if (stopId != null && row.relationshipId("stop") != stopId) return@mapNotNull null
        val attrs = row.getJSONObject("attributes")
        val relationship = attrs.stringOrNull("schedule_relationship")
        if (relationship == "CANCELLED" || relationship == "SKIPPED" || relationship == "NO_DATA") return@mapNotNull null
        val revenue = attrs.stringOrNull("revenue_status") ?: attrs.stringOrNull("revenue")
        if (revenue == "NON_REVENUE") return@mapNotNull null
        val routeId = row.relationshipId("route") ?: return@mapNotNull null
        val route = included[routeId]?.getJSONObject("attributes") ?: return@mapNotNull null
        val routeType = route.optInt("type", -1)
        if (if (isBus) routeType != 3 else routeType != 0 && routeType != 1) return@mapNotNull null
        val departure = parseMbtaTime(attrs.stringOrNull("departure_time")) ?: return@mapNotNull null
        if (departure <= now) return@mapNotNull null
        val predictedArrival = parseMbtaTime(attrs.stringOrNull("arrival_time"))
        val arrival = predictedArrival ?: departure
        val uncertaintyField = if (predictedArrival == null) "departure_uncertainty" else "arrival_uncertainty"
        val uncertainty = attrs.optInt(uncertaintyField, 0)
        if (isBus && uncertainty > 301) return@mapNotNull null
        val direction = attrs.optInt("direction_id", -1)
        val trip = row.relationshipId("trip")?.let(included::get)?.getJSONObject("attributes")
        val destination = attrs.stringOrNull("trip_headsign") ?: trip?.stringOrNull("headsign")
            ?: route.optJSONArray("direction_names")?.optString(direction)?.takeIf { it.isNotBlank() }
            ?: "Direction unavailable"
        val line = route.stringOrNull("short_name") ?: route.stringOrNull("long_name") ?: routeId
        TransitDeparture(
            line, destination, arrival, departure,
            leaveByMillis(minOf(arrival, departure), walkMinutes), !isBus || uncertainty != 300,
            "${row.relationshipId("trip") ?: row.getString("id")}:${row.relationshipId("stop").orEmpty()}"
        )
    }.sortedBy { it.arrivalAtMillis }
    val firstCatchable = upcoming.firstOrNull { it.leaveByMillis >= now }
    val soonest = upcoming.take(8)
    return if (firstCatchable == null || firstCatchable in soonest) soonest else soonest.dropLast(1) + firstCatchable
}

internal fun leaveByMillis(arrival: Long, walkMinutes: Int): Long =
    arrival - (walkMinutes + TRANSIT_BOARDING_BUFFER_MINUTES) * 60_000L

internal fun estimatedWalkMinutes(distanceMeters: Double): Int =
    ceil(distanceMeters * 1.25 / 75).toInt().coerceAtLeast(1)

private val mbtaTimePattern = Regex("(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2})(?:\\.(\\d+))?(Z|[+-]\\d{2}:\\d{2})")

internal fun parseMbtaTime(value: String?): Long? {
    val (timestamp, fraction, offset) = mbtaTimePattern.matchEntire(value ?: return null)?.destructured ?: return null
    val zone = if (offset == "Z") "+0000" else offset.replace(":", "")
    val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).apply { isLenient = false }
    return format.parse(timestamp + zone, ParsePosition(0))?.time?.plus(fraction.take(3).padEnd(3, '0').toLong())
}

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else List(length()) { getJSONObject(it) }

private fun JSONObject.stringOrNull(key: String): String? =
    if (isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }

private fun JSONObject.relationshipId(key: String): String? =
    optJSONObject("relationships")?.optJSONObject(key)?.optJSONObject("data")?.stringOrNull("id")

private fun mbtaRequest(path: String, apiKey: String): JSONObject {
    val connection = URL("https://api-v3.mbta.com/$path").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/vnd.api+json")
        if (apiKey.isNotBlank()) connection.setRequestProperty("x-api-key", apiKey)
        val status = connection.responseCode
        if (status !in 200..299) throw IOException("MBTA returned HTTP $status")
        return connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
    } finally {
        connection.disconnect()
    }
}
