package edu.bu.seatscout

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.PolylineOptions

@Composable
internal fun GoogleCampusMap(
    addresses: List<String>, selected: String, focusAddress: String?, fitRequest: Int,
    modifier: Modifier, origin: CampusCoordinate?, route: List<CampusCoordinate>, destinationLabel: String,
    walkingLines: List<List<CampusCoordinate>>,
    onPick: ((CampusCoordinate) -> Unit)?, onSelect: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = remember(context) { MapView(context).apply { onCreate(null) } }
    var map by remember(view) { mutableStateOf<GoogleMap?>(null) }
    var size by remember(view) { mutableStateOf(IntSize.Zero) }
    val markers = remember(view) { mutableMapOf<String, Marker>() }
    var previousSelection by remember(view, addresses) { mutableStateOf(selected) }
    val currentSelect by rememberUpdatedState(onSelect)
    val currentPick by rememberUpdatedState(onPick)
    val density = LocalDensity.current
    val inset = with(density) { 44.dp.roundToPx() }
    val markerSize = with(density) { 28.dp.roundToPx() }
    val selectedColor = MaterialTheme.colorScheme.primary.toArgb()
    val pins = remember(map, markerSize, selectedColor) {
        map?.let {
            campusPin(markerSize, 0xFF31576C.toInt(), 0.25f) to campusPin(markerSize, selectedColor, 0.39f)
        }
    }
    DisposableEffect(view, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        var alive = true
        view.getMapAsync { if (alive) map = it }
        onDispose {
            alive = false
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            view.onDestroy()
        }
    }
    AndroidView(factory = { view }, modifier = modifier.onSizeChanged { size = it })
    LaunchedEffect(map, addresses) {
        val active = map ?: return@LaunchedEffect
        markers.values.forEach { it.remove() }
        markers.clear()
        active.uiSettings.isMapToolbarEnabled = false
        active.uiSettings.isZoomControlsEnabled = true
        addresses.forEach { address ->
            val p = campusCoordinates.getValue(address)
            active.addMarker(MarkerOptions().position(LatLng(p.latitude, p.longitude))
                .anchor(0.5f, 0.5f).title(address))?.let {
                it.tag = address
                markers[address] = it
            }
        }
        active.setOnMarkerClickListener { marker ->
            val address = marker.tag as? String
            if (address != null) currentSelect(address)
            address != null
        }
        active.setOnMapLongClickListener { currentPick?.invoke(CampusCoordinate(it.latitude, it.longitude)) }
    }
    DisposableEffect(map, origin, route, walkingLines, destinationLabel, selectedColor, markerSize) {
        val active = map
        val dot = origin?.let { point ->
            active?.addMarker(MarkerOptions().position(point.latLng()).title("Your location")
                .anchor(.5f, .5f).zIndex(3f).icon(campusPin(markerSize, 0xFF1769C4.toInt(), .22f)))
        }
        val lines = walkingLines.mapNotNull { points ->
            if (points.size < 2) null else active?.addPolyline(PolylineOptions()
                .addAll(points.map(CampusCoordinate::latLng)).color(selectedColor).width(10f))
        }
        val target = route.lastOrNull()?.let {
            active?.addMarker(MarkerOptions().position(it.latLng()).title(destinationLabel).zIndex(2f))
        }
        val study = route.getOrNull(1)?.takeIf { route.size == 3 }?.let {
            active?.addMarker(MarkerOptions().position(it.latLng()).title("Recommended study spot")
                .anchor(.5f, .5f).zIndex(2f).icon(campusPin(markerSize, selectedColor, .36f)))
        }
        onDispose { dot?.remove(); lines.forEach { it.remove() }; target?.remove(); study?.remove() }
    }
    LaunchedEffect(map, addresses, size, fitRequest, focusAddress, route.lastOrNull(), origin != null, walkingLines.isNotEmpty()) {
        val active = map ?: return@LaunchedEffect
        if (size.width == 0 || size.height == 0) return@LaunchedEffect
        val focus = focusAddress?.takeIf { fitRequest == 0 && it in addresses }
        val points = if (route.isNotEmpty()) route + walkingLines.flatten() else addresses.map(campusCoordinates::getValue) + listOfNotNull(
            origin?.takeIf { p -> addresses.any { p.distanceMetersTo(campusCoordinates.getValue(it)) < 8_000 } })
        val point = if (route.isEmpty()) (focus?.let(markers::get)?.position ?: points.distinct().singleOrNull()?.latLng())
            else points.distinct().singleOrNull()?.latLng()
        val camera = if (point != null) {
            CameraUpdateFactory.newLatLngZoom(point, 16.5f)
        } else {
            val bounds = LatLngBounds.builder()
            points.forEach { bounds.include(it.latLng()) }
            val padding = minOf(inset, size.width / 4, size.height / 4)
            CameraUpdateFactory.newLatLngBounds(bounds.build(), size.width, size.height, padding)
        }
        if (fitRequest == 0) active.moveCamera(camera) else active.animateCamera(camera)
    }
    LaunchedEffect(map, addresses, size, selected, pins) {
        val active = map ?: return@LaunchedEffect
        val (pin, selectedPin) = pins ?: return@LaunchedEffect
        markers.forEach { (address, marker) ->
            val isSelected = address == selected
            marker.setIcon(if (isSelected) selectedPin else pin)
            marker.zIndex = if (isSelected) 1f else 0f
        }
        if (previousSelection != selected && size != IntSize.Zero) {
            previousSelection = selected
            val position = markers[selected]?.position ?: return@LaunchedEffect
            if (!active.projection.visibleRegion.latLngBounds.contains(position)) {
                active.animateCamera(CameraUpdateFactory.newLatLng(position))
            }
        }
    }
}

private fun CampusCoordinate.latLng() = LatLng(latitude, longitude)

private fun campusPin(size: Int, fill: Int, radiusFraction: Float): BitmapDescriptor {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val center = size / 2f
    val radius = size * radiusFraction
    paint.color = android.graphics.Color.WHITE
    canvas.drawCircle(center, center, radius + size * 0.065f, paint)
    paint.color = fill
    canvas.drawCircle(center, center, radius, paint)
    return BitmapDescriptorFactory.fromBitmap(bitmap)
}
