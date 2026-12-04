package edu.bu.seatscout

import android.net.Uri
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun TransitPanel(origin: CampusCoordinate, initiallyExpanded: Boolean, openLink: (Uri) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var active by rememberSaveable(origin, initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    var attempt by remember(origin) { mutableIntStateOf(0) }
    var result by remember(origin) { mutableStateOf<NearbyTransit?>(null) }
    var failed by remember(origin) { mutableStateOf(false) }
    var now by remember(origin) { mutableLongStateOf(System.currentTimeMillis()) }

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
                    result = loadNearbyTransit(origin.latitude, origin.longitude, BuildConfig.MBTA_API_KEY)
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
                        TransitStopRows("Nearest T station", transit.rail, origin, now, openLink)
                        TransitStopRows("Nearest bus stop", transit.bus, origin, now, openLink)
                    }
                }
            }
        }
    }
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
    openLink: (Uri) -> Unit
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
            Text("${departure.line} toward ${departure.destination} · $timing",
                style = MaterialTheme.typography.bodyMedium)
            Muted(if (departure.isRealTime) advice else "$advice · Scheduled estimate")
        }
    }
    TextButton(onClick = {
        openLink(Uri.parse("https://www.google.com/maps/dir/").buildUpon()
            .appendQueryParameter("api", "1")
            .appendQueryParameter("origin", "${origin.latitude},${origin.longitude}")
            .appendQueryParameter("destination", "${stop.latitude},${stop.longitude}")
            .appendQueryParameter("travelmode", "walking").build())
    }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Walking directions") }
}

private fun bostonTime(millis: Long): String = SimpleDateFormat("h:mm a", Locale.US).apply {
    timeZone = TimeZone.getTimeZone("America/New_York")
}.format(Date(millis))
