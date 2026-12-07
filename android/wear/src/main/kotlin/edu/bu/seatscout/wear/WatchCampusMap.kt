package edu.bu.seatscout.wear

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import edu.bu.seatscout.CampusCoordinate
import edu.bu.seatscout.campusCoordinates
import org.json.JSONArray
import kotlin.math.min

internal class WatchCampusMap(context: Context, private val selected: CampusCoordinate) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val roads = Path()
    private var scale = 1.0
    private val streets = resources.openRawResource(R.raw.campus_streets).bufferedReader().use { JSONArray(it.readText()) }
    private val density = resources.displayMetrics.density

    init {
        contentDescription = "Campus map with the selected building highlighted"
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        scale = min(w / 0.018, h / 0.016)
        roads.reset()
        for (index in 0 until streets.length()) {
            val coordinates = streets.getJSONObject(index).getJSONArray("path")
            for (point in 0 until coordinates.length()) {
                val position = coordinates.getJSONArray(point)
                val x = x(position.getDouble(0))
                val y = y(position.getDouble(1))
                if (point == 0) roads.moveTo(x, y) else roads.lineTo(x, y)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.rgb(40, 52, 48))
        paint.color = Color.rgb(119, 137, 127)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = density
        canvas.drawPath(roads, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        campusCoordinates.values.forEach {
            canvas.drawCircle(x(it.longitude), y(it.latitude), 2 * density, paint)
        }
        canvas.drawCircle(x(selected.longitude), y(selected.latitude), 5 * density, paint)
        paint.color = Color.rgb(238, 136, 173)
        canvas.drawCircle(x(selected.longitude), y(selected.latitude), 3.5f * density, paint)
    }

    private fun x(longitude: Double) = (width / 2.0 + (longitude - selected.longitude) * scale * 0.74).toFloat()
    private fun y(latitude: Double) = (height / 2.0 - (latitude - selected.latitude) * scale).toFloat()
}
