package edu.bu.seatscout

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun TransitPanel(origin: CampusCoordinate, area: StudyArea, initiallyExpanded: Boolean, onOpenMap: (MapWalk) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current
    var active by rememberSaveable(origin, initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    var attempt by remember(origin) { mutableIntStateOf(0) }
    var result by remember(origin) { mutableStateOf<NearbyTransit?>(null) }
    var failed by remember(origin) { mutableStateOf(false) }
    var now by remember(origin) { mutableLongStateOf(System.currentTimeMillis()) }
    var plan by remember(area.id) {
        mutableStateOf(context.studyPlan(TRANSIT_PLAN)?.takeIf { it.areaId == area.id && it.endsAt > now })
    }
    val graph by produceState<CampusWalkingGraph?>(null, active, context) {
        if (active) value = withContext(Dispatchers.IO) { CampusWalkingGraph.load(context) }
    }
    fun save(next: StudyPlan) {
        context.setStudyPlan(TRANSIT_PLAN, next)
        plan = next
    }
    LaunchedEffect(result, plan?.id) {
        val selected = plan ?: return@LaunchedEffect
        val transit = result ?: return@LaunchedEffect
        val prediction = listOfNotNull(transit.rail, transit.bus).flatMap { it.departures }
            .firstOrNull { it.id == selected.id } ?: return@LaunchedEffect
        save(selected.copy(leaveAt = prediction.leaveByMillis, endsAt = prediction.departsAtMillis,
            updatedAt = transit.updatedAtMillis))
    }

    LaunchedEffect(origin, lifecycle, active, attempt) {
        if (!active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            launch {
                while (true) {
                    now = System.currentTimeMillis()
                    delay(5_000)
                }
            }
            while (true) {
                try {
                    val transit = loadNearbyTransit(origin.latitude, origin.longitude, BuildConfig.MBTA_API_KEY)
                    result = withContext(Dispatchers.Default) {
                        val network = graph ?: return@withContext transit
                        transit.copy(rail = transit.rail?.withWalkingTime(network, origin),
                            bus = transit.bus?.withWalkingTime(network, origin))
                    }
                    failed = false
                } catch (_: IOException) {
                    failed = true
                }
                delay(45_000)
            }
        }
    }

    DetailPanel {
        Heading("Nearby T and bus")
        GlassButton(onClick = {
            active = !active
            if (active) {
                failed = false
                result = null
            }
        }) {
            Text(if (active) "Hide live departures" else "Show live departures")
        }
        AnimatedVisibility(
            visible = active,
            enter = expandVertically(tween(230, easing = GlassEaseOut), Alignment.Top) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180, easing = GlassEaseOut), Alignment.Top) + fadeOut(tween(130))
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val transit = result
                when {
                    failed || (transit != null && now - transit.updatedAtMillis > 120_000) -> {
                        TransitStatus("Live MBTA estimates are unavailable.")
                        GlassButton(onClick = {
                            failed = false
                            result = null
                            attempt++
                        }) { Text("Retry") }
                    }
                    transit == null -> TransitStatus("Loading live MBTA departures…")
                    else -> {
                        Muted("Updated ${bostonTime(transit.updatedAtMillis)} · Leave-by times include a ${TRANSIT_BOARDING_BUFFER_MINUTES}-minute boarding buffer.")
                        val select: (TransitDeparture) -> Unit = { departure ->
                            save(StudyPlan(departure.id, "${departure.line} toward ${departure.destination}",
                                area.building, departure.leaveByMillis, departure.departsAtMillis,
                                reminder = plan?.let { it.id == departure.id && it.reminder } == true,
                                updatedAt = transit.updatedAtMillis, areaId = area.id))
                        }
                        TransitStopRows("Nearest T station", transit.rail, origin, now, onOpenMap, select)
                        TransitStopRows("Nearest bus stop", transit.bus, origin, now, onOpenMap, select)
                    }
                }
                plan?.let { selected ->
                    HorizontalDivider()
                    Heading("Study Until")
                    Text(selected.title)
                    val remaining = studyMinutes(selected.leaveAt - now)
                    Text(when {
                        selected.endsAt <= now -> "This departure has passed."
                        selected.leaveAt < now -> "Too soon to catch from here. Choose a later departure."
                        remaining == 0L -> "Leave now."
                        else -> "$remaining min to study · Leave by ${bostonTime(selected.leaveAt)}"
                    })
                    Muted("Prediction checked at ${bostonTime(selected.updatedAt)}")
                    if (selected.endsAt > now) StudyReminderControl(selected, ::save)
                }
            }
        }
    }
}

private fun TransitStop.withWalkingTime(network: CampusWalkingGraph, origin: CampusCoordinate): TransitStop {
    val walk = network.route(listOf(origin, CampusCoordinate(latitude, longitude))) ?: return this
    return copy(walkMinutes = walk.minutes, departures = departures.map {
        it.copy(leaveByMillis = leaveByMillis(minOf(it.arrivalAtMillis, it.departsAtMillis), walk.minutes))
    })
}
@Composable
private fun TransitStatus(message: String) {
    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun TransitStopRows(
    label: String,
    stop: TransitStop?,
    origin: CampusCoordinate,
    now: Long,
    onOpenMap: (MapWalk) -> Unit,
    onSelect: (TransitDeparture) -> Unit
) {
    HorizontalDivider()
    Text(label, style = MaterialTheme.typography.titleSmall)
    if (stop == null) {
        Muted("No nearby stop found.")
        return
    }
    Text("${stop.name} · ~${stop.walkMinutes} min walk")
    val upcoming = stop.departures.filter { it.departsAtMillis > now }
    if (upcoming.isEmpty()) Muted("No upcoming live predictions at this stop.")
    val firstCatchable = upcoming.firstOrNull { it.leaveByMillis >= now }
    val visible = upcoming.take(3)
    (visible + listOfNotNull(firstCatchable).filterNot(visible::contains)).forEach { departure ->
        val timing = when {
            departure.arrivalAtMillis <= now -> "at stop"
            else -> "arrives in ${(departure.arrivalAtMillis - now + 59_999) / 60_000} min"
        }
        val untilLeave = departure.leaveByMillis - now
        val advice = when {
            untilLeave < 0 -> "Too soon to catch from here"
            untilLeave < 60_000 -> "Leave now"
            else -> "Leave by ${bostonTime(departure.leaveByMillis)} · in ${untilLeave / 60_000} min"
        }
        Column {
            TextButton(onClick = { onSelect(departure) },
                contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text("${departure.line} toward ${departure.destination} · $timing")
            }
            Muted(if (departure.isRealTime) advice else "$advice · Scheduled estimate")
        }
    }
    TextButton(onClick = {
        onOpenMap(MapWalk(CampusCoordinate(stop.latitude, stop.longitude), stop.name, origin))
    }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Show stop on campus map") }
}
