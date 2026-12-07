package edu.bu.seatscout

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.json.JSONObject

internal const val STUDY_PLAN_PATH = "/study-plans"
internal const val CLASS_PLAN = "class"
internal const val TRANSIT_PLAN = "transit"
internal val bostonZone: TimeZone get() = TimeZone.getTimeZone("America/New_York")

internal fun bostonTime(millis: Long): String = SimpleDateFormat("h:mm a", Locale.US).apply {
    timeZone = bostonZone
}.format(Date(millis))

internal data class StudyPlan(
    val id: String, val title: String, val place: String, val leaveAt: Long, val endsAt: Long,
    val reminder: Boolean = false, val updatedAt: Long = 0, val areaId: String = ""
) {
    fun encode(): String = JSONObject().put("id", id).put("title", title).put("place", place)
        .put("leaveAt", leaveAt).put("endsAt", endsAt).put("reminder", reminder)
        .put("updatedAt", updatedAt).put("areaId", areaId).toString()

    companion object {
        fun decode(raw: String?): StudyPlan? = raw?.let {
            runCatching {
                val data = JSONObject(it)
                StudyPlan(data.getString("id"), data.getString("title"), data.getString("place"),
                    data.getLong("leaveAt"), data.getLong("endsAt"), data.optBoolean("reminder"),
                    data.optLong("updatedAt"), data.optString("areaId"))
            }.getOrNull()
        }
    }
}

internal fun studyMinutes(availableMillis: Long): Long = (availableMillis / 60_000).coerceAtLeast(0)

internal data class ClassJourney(val area: StudyArea?, val leaveAt: Long, val studyTime: Long)

internal fun journeyToClass(
    startsAt: Long, now: Long, studyArea: StudyArea?, toStudyMinutes: Int, fromStudyMinutes: Int, directMinutes: Int?
): ClassJourney? {
    val arriveBy = startsAt - 3 * 60_000L
    val leaveStudyAt = arriveBy - fromStudyMinutes * 60_000L
    val available = studyMinutes(leaveStudyAt - now - toStudyMinutes * 60_000L)
    if (studyArea != null && available > 0) return ClassJourney(studyArea, leaveStudyAt, available)
    return directMinutes?.let { ClassJourney(null, arriveBy - it * 60_000L, 0) }
}
