package edu.bu.seatscout

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class MapWalk(
    val destination: CampusCoordinate, val label: String, val from: CampusCoordinate? = null
)

private data class ClassWalks(val toClass: WalkingRoute?, val study: ClassWalkingRoute?)

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun CampusSpaceMap(
    areas: List<StudyArea>, focus: StudyArea?, namedRoom: Boolean,
    catalog: List<StudyArea>,
    nearby: NearbyLocation, onLocate: () -> Unit, requestedWalk: MapWalk?, onOpen: (StudyArea) -> Unit
) {
    val buildings = remember(areas) { areas.filter { it.address in campusCoordinates }.groupBy { it.address } }
    if (buildings.isEmpty()) {
        Text("No mapped buildings match this selection.")
        return
    }
    val addresses = buildings.keys.toList()
    var selectedAddress by rememberSaveable(addresses, focus?.id) {
        mutableStateOf(focus?.address?.takeIf { it in buildings } ?: addresses.first())
    }
    var showRooms by rememberSaveable(addresses) { mutableStateOf(false) }
    var streetMap by rememberSaveable { mutableStateOf(BuildConfig.HAS_MAPS_KEY) }
    var fitRequest by remember { mutableIntStateOf(0) }
    var findNearest by rememberSaveable { mutableStateOf(false) }
    var walk by remember(requestedWalk) { mutableStateOf(requestedWalk) }
    var showClassWalk by remember { mutableStateOf(focus == null) }
    val mapViewport = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    fun revealMap() {
        fitRequest++
        scope.launch { mapViewport.bringIntoView() }
    }
    val context = LocalContext.current
    var lecture by remember { mutableStateOf(context.loadLecture()) }
    var editing by remember { mutableStateOf(false) }
    var choosePin by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf<CampusCoordinate?>(null) }
    var draftStarts by remember { mutableStateOf<Long?>(null) }
    val now by rememberStudyClock()
    val origin = nearby.position
    val upcoming = lecture?.takeIf { it.starts > now }
    val graph by produceState<CampusWalkingGraph?>(null, context) {
        value = withContext(Dispatchers.IO) { CampusWalkingGraph.load(context) }
    }
    val classWalks by key(graph, origin, upcoming, catalog) {
        produceState<ClassWalks?>(null) {
            val network = graph ?: return@produceState
            val start = origin ?: return@produceState
            val classroom = upcoming?.point ?: return@produceState
            value = withContext(Dispatchers.Default) {
                ClassWalks(network.route(listOf(start, classroom)), network.bestStudyWalk(start, classroom, catalog))
            }
        }
    }
    val studyWalk = classWalks?.study
    val journey = upcoming?.let {
        journeyToClass(it.starts, now, studyWalk?.area, studyWalk?.toStudy?.minutes ?: 0,
            studyWalk?.toClass?.minutes ?: 0, classWalks?.toClass?.minutes)
    }
    val studyPoint = journey?.area?.let { campusCoordinates[it.address] }
    val activeWalk = walk
    val walkingStart = activeWalk?.from ?: origin
    val walkingDestination = activeWalk?.destination
    val singleWalk by key(graph, walkingStart, walkingDestination) {
        produceState<List<WalkingRoute>?>(null) {
            val network = graph ?: return@produceState
            val start = walkingStart ?: return@produceState
            val destination = walkingDestination ?: return@produceState
            value = withContext(Dispatchers.Default) { listOfNotNull(network.route(listOf(start, destination))) }
        }
    }
    val walks = if (activeWalk != null) singleWalk else if (!showClassWalk) null
        else if (studyPoint != null) listOfNotNull(studyWalk?.toStudy, studyWalk?.toClass)
        else classWalks?.let { listOfNotNull(it.toClass) }
    val walkingLines = remember(walks) { walks.orEmpty().map { it.points } }
    val route = walk?.let { listOfNotNull(it.from ?: origin, it.destination) }
        ?: if (showClassWalk && upcoming != null) listOfNotNull(origin, studyPoint, upcoming.point) else emptyList()
    val destinationLabel = walk?.label ?: "Next lecture"
    val onPick: ((CampusCoordinate) -> Unit)? = if (!choosePin) null else { location ->
        pin = location
        choosePin = false
        editing = true
    }
    LaunchedEffect(upcoming, journey?.area?.id, journey?.leaveAt) {
        if (upcoming != null && journey != null) {
            val saved = context.studyPlan(CLASS_PLAN)
            context.setStudyPlan(CLASS_PLAN, StudyPlan(upcoming.starts.toString(), upcoming.building,
                journey.area?.building.orEmpty(), journey.leaveAt, upcoming.starts,
                reminder = saved?.id == upcoming.starts.toString() && saved.reminder &&
                    saved.leaveAt > System.currentTimeMillis()))
        }
    }
    val selected = selectedAddress.takeIf { it in buildings } ?: addresses.first()
    val rooms = buildings.getValue(selected)
    val nearest = remember(addresses, nearby.position) {
        nearby.position?.let { position ->
            addresses.minByOrNull { position.distanceMetersTo(campusCoordinates.getValue(it)) }
        }
    }
    LaunchedEffect(findNearest, nearest, nearby.error) {
        if (findNearest && nearest != null) {
            selectedAddress = nearest
            findNearest = false
        } else if (nearby.error != null) findNearest = false
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val viewport = Modifier.fillMaxWidth().height(280.dp).bringIntoViewRequester(mapViewport)
            .clip(RoundedCornerShape(20.dp))
        if (streetMap && BuildConfig.HAS_MAPS_KEY) {
            GoogleCampusMap(addresses, selected, focus?.address, fitRequest, viewport, origin, route, destinationLabel,
                walkingLines, onPick) { selectedAddress = it }
        } else {
            OfflineCampusMap(addresses, selected, fitRequest, viewport, origin, route, walkingLines, onPick) { selectedAddress = it }
        }
        if (choosePin) {
            Text("Press and hold the map at your lecture location.")
            TextButton(onClick = { choosePin = false; editing = true }) { Text("Return to lecture editor") }
        } else {
            if (route.isNotEmpty()) {
                if (activeWalk != null) {
                    Text(activeWalk.label)
                    if (walkingStart == null) TextButton(onClick = onLocate) { Text("Use my location for walking directions") }
                } else {
                    Muted(if (studyPoint == null) "You → class" else "You → study spot → class")
                }
                val hasStart = if (activeWalk != null) walkingStart != null else origin != null
                if (hasStart) WalkingDirections(walks)
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright"))) }
                }) { Text("© OpenStreetMap contributors") }
            }
            BetweenClasses(lecture, journey, origin, now, routing = classWalks == null, onEdit = {
                pin = null
                draftStarts = null
                editing = true
            }, onClear = {
                lecture = null
                context.saveLecture(null)
                context.setStudyPlan(CLASS_PLAN, null)
            }, onLocate = onLocate, onOpen = onOpen, onShowWalk = {
                walk = null
                showClassWalk = true
                revealMap()
            })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { fitRequest++ }) { Text(if (route.isEmpty()) "Fit pins" else "Fit walk") }
            TextButton(enabled = !nearby.locating, onClick = {
                if (nearest != null) selectedAddress = nearest
                else { findNearest = true; onLocate() }
            }) { Text(if (nearby.locating) "Finding location…" else "Nearest pin") }
            if (BuildConfig.HAS_MAPS_KEY) TextButton(onClick = { streetMap = !streetMap }) {
                Text(if (streetMap) "Use offline map" else "Use street map")
            }
        }
        nearby.error?.let { Muted(it) }
        DetailPanel {
            Text(rooms.map { it.building }.distinct().joinToString(" / "), style = MaterialTheme.typography.titleLarge)
            Muted(selected)
            if (selected == nearest) Muted(if (nearby.approximate) "Nearest pin · approximate location" else "Nearest pin")
            if (namedRoom && focus != null && focus.address == selected && rooms.size > 1) {
                TextButton(onClick = { onOpen(focus) }) { Text("Open ${focus.name}") }
            }
            FlowControls(addresses, selected, onSelect = { selectedAddress = it }, onOpen = {
                if (rooms.size == 1) onOpen(rooms.first()) else showRooms = true
            }, count = rooms.size)
            TextButton(onClick = {
                val pin = campusCoordinates.getValue(selected)
                walk = MapWalk(pin, rooms.first().building)
                revealMap()
            }) { Text("Show walk on map") }
        }
    }
    if (editing) LectureEditor(lecture, catalog, pin, draftStarts, onPin = {
        draftStarts = it
        editing = false
        choosePin = true
    },
        onDismiss = { editing = false }, onSave = {
            context.setStudyPlan(CLASS_PLAN, null)
            context.saveLecture(it)
            lecture = it
            editing = false
        })
    if (showRooms) AlertDialog(
        onDismissRequest = { showRooms = false },
        title = { Text(selected) },
        text = {
            LazyColumn {
                items(rooms, key = { it.id }) { room ->
                    TextButton(onClick = { showRooms = false; onOpen(room) }) { Text(room.name) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { showRooms = false }) { Text("Close") } }
    )
}

@Composable
private fun WalkingDirections(walks: List<WalkingRoute>?) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    when {
        walks == null -> Muted("Finding a walking route…")
        walks.isEmpty() -> Muted("No mapped walking route between these locations.")
        walks.all { it.steps.isEmpty() } -> Muted("You’re at the destination.")
        else -> {
            val minutes = walks.sumOf { it.minutes }
            val meters = walks.sumOf { it.meters }.toInt()
            Text("~$minutes min walk · $meters m")
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide walking directions" else "Walking directions") }
            if (expanded) walks.forEachIndexed { index, walk ->
                if (walks.size > 1) Heading(if (index == 0) "To the study spot" else "From the study spot to class")
                walk.steps.forEach { step -> Text("${step.instruction} · ${step.meters} m") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowControls(addresses: List<String>, selected: String, onSelect: (String) -> Unit, onOpen: () -> Unit, count: Int) {
    val index = addresses.indexOf(selected)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (addresses.size > 1) {
            TextButton(onClick = { onSelect(addresses[(index + addresses.size - 1) % addresses.size]) }) { Text("Previous pin") }
            TextButton(onClick = { onSelect(addresses[(index + 1) % addresses.size]) }) { Text("Next pin") }
        }
        GlassButton(onClick = onOpen) { Text(if (count == 1) "Open space" else "View $count spaces") }
    }
}
