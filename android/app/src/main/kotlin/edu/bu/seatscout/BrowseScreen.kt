package edu.bu.seatscout

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import java.util.Locale

private enum class Section(val label: String) { DISCOVER("Discover"), MAP("Map"), SAVED("Saved") }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Browse(
    state: ScoutState,
    favorites: Set<String>,
    areas: List<StudyArea>,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    nearby: NearbyLocation,
    roomMotion: @Composable (String) -> Modifier,
    onLocate: () -> Unit,
    openMapRequest: Int = 0,
    requestedMapArea: StudyArea? = null,
    requestedWalk: MapWalk? = null,
    onRewards: (() -> Unit)? = null,
    openArea: (StudyArea, Boolean) -> Unit
) {
    var tab by rememberSaveable { mutableStateOf(Section.DISCOVER) }
    var query by rememberSaveable { mutableStateOf("") }
    var quiet by rememberSaveable { mutableStateOf(false) }
    var power by rememberSaveable { mutableStateOf(false) }
    var selectedCampus by rememberSaveable { mutableStateOf<String?>(null) }
    var focusedAreaId by rememberSaveable { mutableStateOf<String?>(null) }
    var namedRoom by rememberSaveable { mutableStateOf(false) }
    var mapFocusRequest by rememberSaveable { mutableIntStateOf(0) }
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    val keyboardOpen = WindowInsets.ime.getBottom(density) > 0
    val search = query.trim()
    val filtered = search.isNotEmpty() || quiet || power
    val campuses = remember(areas) { areas.map { it.campus }.filter { it.isNotBlank() }.distinct() }
    val distances = remember(nearby.position) {
        nearby.position?.let { origin -> campusCoordinates.mapValues { origin.distanceMetersTo(it.value) } }.orEmpty()
    }
    val tabState = rememberSaveableStateHolder()
    val glass = rememberGlassScene().takeUnless { keyboardOpen }
    var appliedMapRequest by rememberSaveable { mutableIntStateOf(0) }
    var walk by remember { mutableStateOf<MapWalk?>(null) }
    LaunchedEffect(openMapRequest) {
        if (openMapRequest != appliedMapRequest) {
            appliedMapRequest = openMapRequest
            focusedAreaId = requestedMapArea?.id
            selectedCampus = requestedMapArea?.campus
            namedRoom = requestedMapArea != null
            walk = requestedWalk
            mapFocusRequest++
            tab = Section.MAP
        }
    }
    var askedForMapLocation by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(tab) {
        if (tab == Section.MAP && !askedForMapLocation && nearby.position == null && !nearby.locating) {
            askedForMapLocation = true
            onLocate()
        }
    }
    var dockHeight by remember { mutableStateOf(92.dp) }

    fun openMap(campus: String? = null, areaId: String? = null, roomNamed: Boolean = false) {
        focus.clearFocus()
        selectedCampus = campus
        focusedAreaId = areaId
        namedRoom = roomNamed
        walk = null
        if (areaId != null) mapFocusRequest++
        tab = Section.MAP
    }

    fun resetFilters() {
        query = ""
        quiet = false
        power = false
        selectedCampus = null
        focusedAreaId = null
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = tab,
                modifier = Modifier.fillMaxSize().recordGlassBackdrop(glass).background(MaterialTheme.colorScheme.background),
                transitionSpec = {
                    val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    (pageEnter(direction) togetherWith pageExit(-direction)).using(null)
                },
                label = "Browse tabs"
            ) { section ->
                tabState.SaveableStateProvider(section.name) {
                    val reports = state.reports.takeIf { quiet }
                    val now = if (quiet) state.now else 0L
                    val places = remember(section, areas, favorites, selectedCampus, search, quiet, power, reports, now, distances) {
                        val matching = when (section) {
                            Section.SAVED -> areas.filter { it.id in favorites }
                            Section.MAP -> areas.filter { selectedCampus == null || selectedCampus == it.campus }
                            Section.DISCOVER -> areas.filter { area ->
                                (!quiet || reports?.get(area.id)?.let {
                                    it.atmosphere == Atmosphere.QUIET && it.freshAgeMinutes(now) != null
                                } == true) && (!power || area.power == "Available") &&
                                    (search.isEmpty() || listOf(area.name, area.building, area.campus, area.address)
                                        .any { it.contains(search, ignoreCase = true) })
                            }
                        }
                        if (section == Section.MAP) matching else rankStudyAreas(matching, favorites, distances)
                    }
                    BoxWithConstraints(
                        Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        val columns = if (maxWidth >= 620.dp) 2 else 1
                        val rows = remember(places, columns) { places.groupBy { it.building }.entries.chunked(columns) }
                        val listState = rememberLazyListState()
                        LaunchedEffect(section, mapFocusRequest) {
                            if (section == Section.MAP && mapFocusRequest > 0) listState.scrollToItem(0)
                        }
                        LazyColumn(
                            modifier = Modifier.widthIn(max = 920.dp).fillMaxSize(),
                            state = listState,
                            contentPadding = PaddingValues(
                                start = 20.dp, end = 20.dp, top = 14.dp,
                                bottom = if (keyboardOpen) 14.dp else dockHeight + 16.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            item("controls") {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    when (section) {
                                        Section.DISCOVER -> {
                                            CampusHero { openMap() }
                                            SpaceSearch(query, onQueryChange = { query = it })
                                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                ScoutFilterChip("Quiet now", quiet) { quiet = !quiet }
                                                ScoutFilterChip("Power outlets", power) { power = !power }
                                                NearbyButton(nearby, onLocate)
                                            }
                                            NearbyStatus(nearby, savedFirst = favorites.isNotEmpty())
                                            if (!filtered && !keyboardOpen && areas.isNotEmpty()) {
                                                PhotoLocationFinder(areas) { match ->
                                                    openMap(match.area.campus, match.area.id, match.roomNamed)
                                                }
                                            }
                                            if (BuildConfig.ENABLE_CONTRIBUTOR_REWARDS &&
                                                !filtered && !keyboardOpen && onRewards != null) {
                                                TextButton(onClick = onRewards) { Text("Contributor rewards") }
                                            }
                                            if (areas.isNotEmpty()) {
                                                ResultsHeading(if (filtered) "Search results" else "Around campus", places.size)
                                            }
                                        }
                                        Section.MAP -> {
                                            PageTitle("Campus map")
                                            if (areas.isNotEmpty()) {
                                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    ScoutFilterChip("All campuses", selectedCampus == null) { openMap() }
                                                    campuses.forEach { campus ->
                                                        ScoutFilterChip(campus, selectedCampus == campus) { openMap(campus) }
                                                    }
                                                }
                                                key(mapFocusRequest) {
                                                    CampusSpaceMap(places, places.find { it.id == focusedAreaId }, namedRoom, areas,
                                                        nearby, onLocate, walk) { openArea(it, false) }
                                                }
                                                ResultsHeading("Study spaces", places.size)
                                            }
                                        }
                                        Section.SAVED -> {
                                            PageTitle("Saved spaces")
                                            if (places.isNotEmpty()) {
                                                NearbyButton(nearby, onLocate)
                                                NearbyStatus(nearby, savedFirst = false)
                                            }
                                        }
                                    }
                                }
                            }
                            if (state.refreshFailed) {
                                item("reportRefreshStatus") {
                                    Muted("Couldn’t refresh reports. Showing saved conditions; retrying shortly.")
                                }
                            }
                            if (places.isEmpty()) {
                                item("empty") {
                                    when {
                                        areas.isEmpty() && (loading || error != null) ->
                                            CatalogStatus(loading, error, onRetry)
                                        section == Section.SAVED -> DetailPanel {
                                            Heading("Keep a space handy")
                                            Muted("Save a space from its details to find it here.")
                                            TextButton(onClick = { tab = Section.DISCOVER },
                                                modifier = Modifier.heightIn(min = 48.dp)) { Text("Explore study spaces") }
                                        }
                                        else -> DetailPanel {
                                            Muted(when {
                                                quiet && section == Section.DISCOVER ->
                                                    "Quiet now uses reports from this device from the past 30 minutes."
                                                filtered && section == Section.DISCOVER -> "No spaces match your search and filters."
                                                else -> "No study spaces are available here."
                                            })
                                            if ((section == Section.DISCOVER && filtered) ||
                                                (section == Section.MAP && selectedCampus != null)) {
                                                TextButton(onClick = ::resetFilters,
                                                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Reset filters") }
                                            }
                                        }
                                    }
                                }
                            }
                            items(rows, key = { "building:" + it.first().key }) { row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    row.forEach { (building, rooms) ->
                                        BuildingCard(building, rooms, state,
                                            rooms.mapNotNull { distances[it.address] }.minOrNull(), Modifier.weight(1f),
                                            roomMotion = { if (section == tab) roomMotion(it) else Modifier }, openArea = openArea)
                                    }
                                    if (row.size < columns) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
            if (!keyboardOpen) {
                ScoutDock(
                    selected = tab,
                    onSelect = { focus.clearFocus(); tab = it },
                    scene = glass,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                        .widthIn(max = 460.dp).fillMaxWidth()
                        .onSizeChanged { dockHeight = with(density) { it.height.toDp() } }
                )
            }
        }
    }
}

@Composable
private fun NearbyButton(nearby: NearbyLocation, onLocate: () -> Unit) {
    GlassButton(onClick = onLocate, enabled = !nearby.locating) {
        Text(when {
            nearby.locating -> "Finding location…"
            nearby.position != null -> "Refresh location"
            else -> "Near me"
        })
    }
}

@Composable
private fun NearbyStatus(nearby: NearbyLocation, savedFirst: Boolean) {
    val message = nearby.error ?: when {
        nearby.position != null && savedFirst && nearby.approximate -> "Saved first, then approximate distance."
        nearby.position != null && savedFirst -> "Saved first, then nearest."
        nearby.position != null && nearby.approximate -> "Sorted by approximate distance."
        nearby.position != null -> "Nearest first."
        savedFirst -> "Saved places first."
        else -> null
    }
    if (message != null) Text(
        message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun SpaceSearch(query: String, onQueryChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = query, onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("Search spaces") },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        shape = CardShape,
        leadingIcon = { SearchIcon() },
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
        ),
        trailingIcon = if (query.isNotEmpty()) {
            { IconButton(onClick = { onQueryChange("") }) { LineIcon(StrokeIcon.CLOSE, "Clear search") } }
        } else null
    )
}

@Composable
private fun CampusHero(onExplore: () -> Unit) {
    val scene = rememberGlassScene()
    val press = remember { MutableInteractionSource() }
    val scrim = remember {
        Brush.verticalGradient(listOf(Color(0x40261928), Color(0xB02A1328), Color(0xF3211422)))
    }
    Box(
        Modifier.fillMaxWidth().heightIn(min = 204.dp).clip(PhotoShape)
            .background(Color(0xFF271C2A))
            .clickable(interactionSource = press, indication = LocalIndication.current,
                role = Role.Button, onClickLabel = "Open campus map", onClick = onExplore),
        contentAlignment = Alignment.BottomStart
    ) {
        BuildingPhoto(CampusPhoto, Modifier.matchParentSize().recordGlassBackdrop(scene), description = null)
        Box(Modifier.matchParentSize().background(scrim))
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(
                Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Seat Scout", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                PageTitle("Find a study space")
                Row(
                    modifier = Modifier.heightIn(min = 48.dp).glassPress(press)
                        .glassSurface(CircleShape, PhotoGlassTint, scene, dark = true)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Explore campus", style = MaterialTheme.typography.titleSmall)
                    Icon(painterResource(R.drawable.ic_hero_next), contentDescription = null,
                        modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun BuildingCard(
    building: String,
    rooms: List<StudyArea>,
    state: ScoutState,
    distance: Double?,
    modifier: Modifier,
    roomMotion: @Composable (String) -> Modifier,
    openArea: (StudyArea, Boolean) -> Unit
) {
    Surface(
        modifier, shape = CardShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column {
            val photo = libraryPhoto(rooms.first())
            BuildingPhoto(photo, Modifier.fillMaxWidth().height(122.dp), description = null)
            photo.campusCaption?.let {
                Text(it, Modifier.padding(start = 16.dp, top = 6.dp),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(building, Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp)
                .semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (distance != null) {
                val miles = distance / 1609.344
                val label = if (miles < .05) "<0.1 mi" else String.format(Locale.getDefault(), "%.1f mi", miles)
                Text("$label straight line", Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            rooms.firstOrNull { it.address in campusCoordinates }?.let { area ->
                GlassButton(
                    onClick = { openArea(area, true) },
                    modifier = Modifier.padding(start = 16.dp, bottom = 8.dp)
                ) { Text("Live T and bus") }
            }
            rooms.forEach { area ->
                key(area.id) {
                    val press = remember { MutableInteractionSource() }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).then(roomMotion(area.id))
                            .glassPress(press).clip(CardShape)
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable(interactionSource = press, indication = LocalIndication.current, role = Role.Button) {
                                openArea(area, false)
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(area.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Conditions(state, area, compact = true)
                        }
                        LineIcon(StrokeIcon.NEXT)
                    }
                }
            }
        }
    }
}

@Composable
private fun ScoutDock(
    selected: Section,
    onSelect: (Section) -> Unit,
    scene: GlassScene?,
    modifier: Modifier
) {
    val shape = RoundedCornerShape(28.dp)
    val colors = MaterialTheme.colorScheme
    NavigationBar(
        modifier = modifier.shadow(8.dp, shape).glassSurface(shape, colors.surface, scene),
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        windowInsets = WindowInsets(0, 0, 0, 0)
    ) {
        Section.entries.forEach { section ->
            NavigationBarItem(
                selected = section == selected,
                onClick = { onSelect(section) },
                icon = { SectionIcon(section) },
                label = { Text(if (section == Section.DISCOVER && LocalDensity.current.fontScale > 1.3f)
                    "Find" else section.label, fontWeight = FontWeight.SemiBold) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = colors.onPrimaryContainer,
                    selectedTextColor = colors.onSurface,
                    indicatorColor = colors.primaryContainer,
                    unselectedIconColor = colors.onSurfaceVariant,
                    unselectedTextColor = colors.onSurfaceVariant
                )
            )
        }
    }
}

@Composable
private fun SectionIcon(section: Section) {
    val icon = when (section) {
        Section.DISCOVER -> R.drawable.ic_dock_discover
        Section.MAP -> R.drawable.ic_dock_map
        Section.SAVED -> R.drawable.ic_dock_saved
    }
    Icon(painterResource(icon), contentDescription = null)
}

@Composable
private fun SearchIcon() {
    val color = LocalContentColor.current
    Canvas(Modifier.size(20.dp)) {
        val line = 1.7.dp.toPx()
        val center = Offset(size.width * .42f, size.height * .42f)
        drawCircle(color, size.width * .27f, center,
            style = Stroke(line))
        drawLine(color, Offset(size.width * .62f, size.height * .62f),
            Offset(size.width * .85f, size.height * .85f), line,
            cap = StrokeCap.Round)
    }
}

@Composable
private fun ScoutFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(label) },
        modifier = Modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(12.dp),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true, selected = selected,
            borderColor = MaterialTheme.colorScheme.outlineVariant
        )
    )
}
