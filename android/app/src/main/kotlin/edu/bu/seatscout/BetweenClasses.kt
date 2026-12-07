package edu.bu.seatscout

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import org.json.JSONObject

internal data class Lecture(val building: String, val point: CampusCoordinate, val starts: Long)

internal fun Context.loadLecture(): Lecture? = runCatching {
    val data = JSONObject(studyPreferences().getString("lecture", null) ?: return null)
    Lecture(data.getString("building"), CampusCoordinate(data.getDouble("lat"), data.getDouble("lng")),
        data.getLong("starts"))
}.getOrNull()

internal fun Context.saveLecture(lecture: Lecture?) {
    studyPreferences().edit().putString("lecture", lecture?.let {
        JSONObject().put("building", it.building).put("lat", it.point.latitude)
            .put("lng", it.point.longitude).put("starts", it.starts).toString()
    }).apply()
}

@Composable
internal fun BetweenClasses(
    lecture: Lecture?, journey: ClassJourney?, origin: CampusCoordinate?, now: Long, routing: Boolean,
    onEdit: () -> Unit, onClear: () -> Unit, onLocate: () -> Unit, onOpen: (StudyArea) -> Unit,
    onShowWalk: () -> Unit
) {
    val context = LocalContext.current
    val reminder by rememberStudyPlan(CLASS_PLAN)
    DetailPanel {
        Heading("Between Classes")
        if (lecture != null) Text("${lecture.building} · ${lectureTime(lecture.starts)}")
        when {
            lecture == null -> Muted("Add your next lecture to find time to study on the way.")
            lecture.starts <= now -> Muted("This lecture has started.")
            origin == null -> TextButton(onClick = onLocate) { Text("Use my location") }
            routing -> Muted("Finding a walking route…")
            journey == null -> Muted("No mapped walking route to this lecture.")
            else -> {
                val area = journey.area
                Text(when {
                    area != null -> "${journey.studyTime} min to study at ${area.building}"
                    journey.leaveAt > now -> "Head straight to class"
                    else -> "Head straight to class now"
                })
                if (area != null) Muted("${area.name} · Leave by ${bostonTime(journey.leaveAt)}")
                Muted("Estimated walks · Includes 3 minutes to arrive before class")
                val plan = StudyPlan(lecture.starts.toString(), lecture.building, area?.building.orEmpty(),
                    journey.leaveAt, lecture.starts, reminder?.reminder == true)
                StudyReminderControl(plan) {
                    context.setStudyPlan(CLASS_PLAN, it)
                }
                if (area != null) TextButton(onClick = { onOpen(area) }) { Text("Open recommended space") }
                TextButton(onClick = onShowWalk) { Text("Show class walk on map") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onEdit) { Text(if (lecture == null) "Add next lecture" else "Edit lecture") }
            if (lecture != null) TextButton(onClick = onClear) { Text("Clear lecture") }
        }
    }
}

@Composable
internal fun LectureEditor(
    saved: Lecture?, areas: List<StudyArea>, pin: CampusCoordinate?, draftStarts: Long?,
    onPin: (Long) -> Unit, onDismiss: () -> Unit, onSave: (Lecture) -> Unit
) {
    val context = LocalContext.current
    var starts by remember { mutableLongStateOf(draftStarts ?: saved?.starts ?: System.currentTimeMillis() + 3_600_000) }
    var search by remember { mutableStateOf("") }
    var title by remember { mutableStateOf(if (pin == null) saved?.building.orEmpty() else "Class pin") }
    var point by remember { mutableStateOf(pin ?: saved?.point) }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Next lecture") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = {
                    val calendar = Calendar.getInstance(bostonZone).apply { timeInMillis = starts }
                    DatePickerDialog(context, { _, year, month, day ->
                        calendar.set(year, month, day)
                        TimePickerDialog(context, { _, hour, minute ->
                            calendar.set(Calendar.HOUR_OF_DAY, hour)
                            calendar.set(Calendar.MINUTE, minute)
                            calendar.set(Calendar.SECOND, 0)
                            calendar.set(Calendar.MILLISECOND, 0)
                            starts = calendar.timeInMillis
                            error = false
                        }, calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), false).show()
                    }, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH),
                        calendar.get(Calendar.DAY_OF_MONTH)).show()
                }) { Text(lectureTime(starts)) }
                if (pin != null) OutlinedTextField(title, { title = it }, label = { Text("Lecture location") }, singleLine = true)
                else {
                    if (point != null) Text(title)
                    OutlinedTextField(search, { search = it }, label = { Text("Find a campus building") }, singleLine = true)
                    val suggestions = areas.distinctBy { it.building }.filter {
                        it.address in campusCoordinates && (it.building.contains(search, true) || it.address.contains(search, true))
                    }.sortedBy { it.building }
                    LazyColumn(Modifier.heightIn(max = 160.dp)) {
                        items(suggestions, key = { it.building }) { area ->
                            TextButton(onClick = { title = area.building; point = campusCoordinates[area.address] }) {
                                Text(area.building)
                            }
                        }
                    }
                    TextButton(onClick = { onPin(starts) }) { Text("Choose on map") }
                }
                if (error) Muted("Choose a future time and a lecture location.")
            }
        },
        confirmButton = { TextButton(onClick = {
            val location = point
            if (location == null || starts <= System.currentTimeMillis() || title.isBlank()) error = true
            else onSave(Lecture(title.trim(), location, starts))
        }) { Text("Save lecture") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
internal fun rememberStudyClock(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) {
        value = System.currentTimeMillis()
        delay(5_000)
    }
}

private fun lectureTime(millis: Long) = SimpleDateFormat("EEE, MMM d · h:mm a", Locale.US).apply {
    timeZone = bostonZone
}.format(Date(millis))
