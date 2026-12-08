package edu.bu.seatscout

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun Details(area: StudyArea, state: ScoutState, favorite: Boolean, saved: Boolean, showTransit: Boolean, heroMotion: Modifier,
    onBack: () -> Unit, onFavorite: () -> Unit, onOpenMap: (MapWalk?) -> Unit, onReport: () -> Unit, comments: @Composable () -> Unit) {
    val context = LocalContext.current
    var actionError by rememberSaveable { mutableStateOf<String?>(null) }
    fun openLink(uri: Uri, error: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            actionError = null
        } catch (_: android.content.ActivityNotFoundException) {
            actionError = error
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Page(Modifier.safeDrawingPadding().imePadding()) {
            val photo = libraryPhoto(area)
            SpaceHero(area, photo, favorite, heroMotion, onBack, onFavorite)
            campusCoordinates[area.address]?.let { origin ->
                TransitPanel(origin, area, showTransit) { onOpenMap(it) }
            }
            DetailPanel {
                Heading("Observed conditions")
                if (state.refreshFailed) {
                    Muted("Couldn’t refresh reports. Showing saved conditions; retrying shortly.")
                }
                Conditions(state, area)
                if (saved) Text("Report submitted successfully.", color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                GlassButton(onReport, Modifier.fillMaxWidth(), prominent = true) { Text("Update conditions") }
            }
            comments()
            Heading("About this space")
            if (area.description.isNotBlank()) {
                Text(area.description, style = MaterialTheme.typography.bodyLarge)
            }
            DetailPanel {
                CatalogFact("Study zone", area.zone)
                CatalogFact("Power outlets", area.power)
                if (area.access.isNotBlank()) CatalogFact("Access", area.access)
                if (area.campus.isNotBlank()) CatalogFact("Campus", area.campus)
            }
            if (area.address in campusCoordinates) {
                OutlinedButton(onClick = { onOpenMap(null) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Show on campus map")
                }
            }
            if (area.sourceUrl.isNotBlank()) {
                TextButton(onClick = {
                    openLink(Uri.parse(area.sourceUrl), "No browser is available on this device.")
                }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("View BU source") }
                if (area.verifiedOn.isNotBlank()) Muted("Source checked ${area.verifiedOn}")
            }
            TextButton(
                onClick = { openLink(Uri.parse(photo.source), "No browser is available on this device.") },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Photo · ${photo.credit}", style = MaterialTheme.typography.labelMedium) }
            actionError?.let { error ->
                Text(error, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
    }
}

@Composable
private fun SpaceHero(
    area: StudyArea, photo: LibraryPhoto, favorite: Boolean, motion: Modifier,
    onBack: () -> Unit, onFavorite: () -> Unit
) {
    val scene = rememberGlassScene()
    val backPress = remember { MutableInteractionSource() }
    val savePress = remember { MutableInteractionSource() }
    val scrim = remember {
        Brush.verticalGradient(
            0f to PhotoGlassTint.copy(alpha = .28f),
            .40f to PhotoGlassTint.copy(alpha = .18f),
            1f to PhotoGlassTint.copy(alpha = .98f)
        )
    }
    Box(
        Modifier.fillMaxWidth().heightIn(min = 238.dp).then(motion).clip(PhotoShape).background(PhotoGlassTint),
        contentAlignment = Alignment.BottomStart
    ) {
        BuildingPhoto(photo, Modifier.matchParentSize().recordGlassBackdrop(scene))
        Box(Modifier.matchParentSize().background(scrim))
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    IconButton(
                        onClick = onBack, interactionSource = backPress,
                        modifier = Modifier.size(48.dp).glassPress(backPress)
                            .glassSurface(CircleShape, PhotoGlassTint, scene, dark = true)
                    ) { LineIcon(StrokeIcon.BACK, "Back") }
                    IconToggleButton(
                        checked = favorite, onCheckedChange = { onFavorite() }, interactionSource = savePress,
                        modifier = Modifier.size(48.dp).glassPress(savePress)
                            .glassSurface(CircleShape, PhotoGlassTint, scene, dark = true),
                        colors = IconButtonDefaults.iconToggleButtonColors(
                            contentColor = Color.White, checkedContentColor = Color.White
                        )
                    ) {
                        LineIcon(StrokeIcon.SAVE,
                            if (favorite) "Remove from saved spaces" else "Save this space", filled = favorite)
                    }
                }
                Spacer(Modifier.height(24.dp))
                Text(area.building, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                PageTitle(area.name)
                if (area.address.isNotBlank()) Text(area.address, style = MaterialTheme.typography.bodyMedium)
                photo.campusCaption?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
            }
        }
    }
}
