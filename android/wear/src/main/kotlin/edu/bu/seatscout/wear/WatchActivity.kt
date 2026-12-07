package edu.bu.seatscout.wear

import android.app.Activity
import android.Manifest
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import edu.bu.seatscout.StudyArea
import edu.bu.seatscout.sampleAreas
import edu.bu.seatscout.CLASS_PLAN
import edu.bu.seatscout.TRANSIT_PLAN
import edu.bu.seatscout.STUDY_PLAN_PATH
import edu.bu.seatscout.StudyPlan
import edu.bu.seatscout.bostonTime
import edu.bu.seatscout.campusCoordinates
import edu.bu.seatscout.findNearbyLocation
import edu.bu.seatscout.hasLocationPermission
import edu.bu.seatscout.loadNearbyTransit
import edu.bu.seatscout.TransitStop
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.math.roundToInt

class WatchActivity : Activity() {
    private lateinit var scroll: ScrollView
    private lateinit var column: LinearLayout
    private val bookmarks by lazy { getSharedPreferences("watch", MODE_PRIVATE) }
    private val data by lazy { Wearable.getDataClient(this) }
    private var transitRefresh: Job? = null
    private var planText: TextView? = null
    private var transitText: TextView? = null
    private val onPlanChange = DataClient.OnDataChangedListener { readPlans() }
    private fun saved() = bookmarks.getStringSet("bookmarks", emptySet()).orEmpty()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scroll = ScrollView(this).apply {
            id = android.R.id.list
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(Color.rgb(22, 17, 21))
            isFocusableInTouchMode = true
            setOnGenericMotionListener { _, event ->
                if (event.action == MotionEvent.ACTION_SCROLL &&
                    event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
                    val units = ViewConfiguration.get(this@WatchActivity).scaledVerticalScrollFactor
                    scrollBy(0, (-event.getAxisValue(MotionEvent.AXIS_SCROLL) * units).roundToInt())
                    true
                } else false
            }
        }
        val config = resources.configuration
        val side = dp(if (config.isScreenRound) (config.screenWidthDp * .13f).roundToInt() else 12)
        val end = dp(if (config.isScreenRound) (config.screenHeightDp * .22f).roundToInt() else 16)
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(side, end, side, end)
        }
        scroll.addView(column)
        setContentView(scroll)
        scroll.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        planText = null
        transitText = null
        column.removeAllViews()
        val area = sampleAreas.find { it.id == intent.getStringExtra("area") }
        val mappedArea = sampleAreas.find { it.id == intent.getStringExtra("map") }
        val campus = intent.getStringExtra("campus")
        val building = intent.getStringExtra("building")
        when {
            mappedArea != null -> showCampusMap(mappedArea)
            area != null -> details(area)
            intent.getBooleanExtra("saved", false) -> {
                title("Saved spaces")
                val spaces = sampleAreas.filter { it.id in saved() }
                if (spaces.isEmpty()) body("Save a space on this watch to find it here.")
                spaces.forEach { space -> action("${space.building}\n${space.name}") { open("area", space.id) } }
            }
            campus != null && building != null -> {
                title(building)
                sampleAreas.filter { it.campus == campus && it.building == building }
                    .forEach { space -> action(space.name) { open("area", space.id) } }
            }
            campus != null -> {
                title(campus)
                sampleAreas.filter { it.campus == campus }.groupBy { it.building }.toSortedMap()
                    .forEach { (name, spaces) ->
                        action(name) {
                            if (spaces.size == 1) open("area", spaces.first().id)
                            else startActivity(Intent(this, WatchActivity::class.java)
                                .putExtra("campus", campus).putExtra("building", name))
                        }
                    }
            }
            else -> {
                title("Seat-Scout")
                caption("Study plan")
                planText = caption("Looking for a plan from your phone…")
                data.addListener(onPlanChange)
                readPlans()
                caption("Nearby T and bus")
                transitText = caption(if (hasLocationPermission()) "Finding nearby stops…" else "Allow location to see departures.")
                if (hasLocationPermission()) refreshTransit()
                else action("Use my location") {
                    requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION), 1)
                }
                action("Saved spaces", accented = true) {
                    startActivity(Intent(this, WatchActivity::class.java).putExtra("saved", true))
                }
                sampleAreas.map { it.campus }.distinct().sorted().forEach { action(it) { open("campus", it) } }
            }
        }
        if (!isTaskRoot) action("Back") { finish() }
    }

    override fun onPause() {
        data.removeListener(onPlanChange)
        transitRefresh?.cancel()
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && hasLocationPermission() && transitText != null) refreshTransit()
    }

    private fun caption(value: String): TextView = TextView(this).apply {
        text = value
        textSize = 13f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setPadding(0, dp(5), 0, dp(7))
        column.addView(this)
    }

    private fun readPlans() {
        data.dataItems.addOnSuccessListener(this) { items ->
            val now = System.currentTimeMillis()
            val plans = try {
                items.asSequence().filter { it.uri.path == STUDY_PLAN_PATH }.flatMap { item ->
                    val values = DataMapItem.fromDataItem(item).dataMap
                    sequenceOf(CLASS_PLAN, TRANSIT_PLAN).mapNotNull { StudyPlan.decode(values.getString(it)) }
                }.filter { it.endsAt > now }.distinctBy { it.id }.sortedBy { it.leaveAt }.toList()
            } finally { items.release() }
            planText?.text = plans.joinToString("\n\n") { plan ->
                val detail = if (plan.place.isBlank()) plan.title else "${plan.place} → ${plan.title}"
                val leave = if (plan.leaveAt <= now) "Leave now" else "Leave by ${bostonTime(plan.leaveAt)}"
                "$detail\n$leave${if (plan.reminder) " · Reminder set" else ""}"
            }.ifEmpty { "No active plan. Make one on your phone." }
        }.addOnFailureListener(this) { planText?.text = "Phone plan unavailable." }
    }

    private fun refreshTransit() {
        transitRefresh?.cancel()
        transitRefresh = CoroutineScope(Dispatchers.Main).launch {
            while (true) {
                val fix = findNearbyLocation(this@WatchActivity)
                val point = fix.position
                transitText?.text = if (point == null) fix.error ?: "Location unavailable." else try {
                    val result = loadNearbyTransit(point.latitude, point.longitude, BuildConfig.MBTA_API_KEY)
                    listOf(stopText("T", result.rail), stopText("Bus", result.bus)).joinToString("\n\n")
                } catch (_: IOException) {
                    "Live departures unavailable."
                }
                readPlans()
                delay(45_000)
            }
        }
    }

    private fun stopText(label: String, stop: TransitStop?): String {
        if (stop == null) return "$label · No nearby stop"
        val departures = stop.departures.take(2).joinToString("\n") {
            "${it.line} → ${it.destination} · ${bostonTime(it.departsAtMillis)}" +
                if (it.isRealTime) "" else " (estimate)"
        }
        return "$label · ${stop.name}\n${departures.ifEmpty { "No live departures" }}"
    }

    private fun details(area: StudyArea) {
        title(area.name)
        body(area.building)
        body(area.address)
        body("Study zone: ${area.zone}\nAccess: ${area.access}")
        val bookmark = action(saveLabel(area), accented = true) {}
        bookmark.setOnClickListener {
            val current = saved()
            val updated = if (area.id in current) current - area.id else current + area.id
            bookmarks.edit().putStringSet("bookmarks", updated).apply()
            bookmark.text = saveLabel(area)
        }
        if (area.address in campusCoordinates) action("Show on campus map") { open("map", area.id) }
    }

    private fun showCampusMap(area: StudyArea) {
        title(area.building)
        body(area.address)
        val point = campusCoordinates[area.address] ?: return
        column.addView(WatchCampusMap(this, point), LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(118)
        ))
        caption("Boston SAM · Census TIGERweb")
    }

    private fun saveLabel(area: StudyArea) = if (area.id in saved()) "Remove from saved" else "Save space"

    private fun open(key: String, value: String) =
        startActivity(Intent(this, WatchActivity::class.java).putExtra(key, value))

    private fun title(message: String) = column.addView(TextView(this).apply {
        text = message
        gravity = Gravity.CENTER
        setTextColor(Color.rgb(255, 245, 246))
        typeface = Typeface.SERIF
        textSize = 23f
        isAccessibilityHeading = true
        setPadding(0, 0, 0, dp(10))
    })

    private fun body(message: String) = column.addView(TextView(this).apply {
        text = message
        gravity = Gravity.CENTER
        setTextColor(Color.rgb(231, 218, 223))
        textSize = 15f
        setPadding(0, 0, 0, dp(8))
    })

    private fun action(label: String, accented: Boolean = false, click: () -> Unit): Button {
        val button = Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 15f
            minimumHeight = dp(48)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setTextColor(Color.WHITE)
            backgroundTintList = null
            background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(if (accented) Color.rgb(112, 40, 66) else Color.rgb(48, 39, 46))
                setStroke(dp(1), Color.rgb(103, 82, 95))
            }, null)
            setOnClickListener { click() }
        }
        column.addView(button, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        return button
    }

    private fun dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()
}
