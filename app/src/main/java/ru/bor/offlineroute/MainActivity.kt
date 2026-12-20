package ru.bor.offlineroute

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Looper
import android.widget.Toast
import android.app.Activity

class MainActivity : Activity() {
    private lateinit var map: RouteView
    private lateinit var status: TextView
    private lateinit var manager: LocationManager
    private var gpsListener: LocationListener? = null
    private val permissionCode = 41

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(246, 248, 244))
        }
        val title = TextView(this).apply {
            text = "Бор · маршрут до Burger King"
            textSize = 21f; setTextColor(Color.rgb(27, 45, 43)); typeface = Typeface.DEFAULT_BOLD
            setPadding(20, 22, 16, 4)
        }
        status = TextView(this).apply {
            text = "Ожидание GPS…"
            textSize = 14f; setTextColor(Color.DKGRAY); setPadding(20, 4, 16, 12)
        }
        map = RouteView(this)
        root.addView(title)
        root.addView(status)
        root.addView(map, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        if (hasLocationPermission()) startGps() else requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), permissionCode)
    }

    private fun hasLocationPermission() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun startGps() {
        if (!hasLocationPermission()) return
        val listener = LocationListener { location ->
            val destination = Location("destination").apply {
                latitude = RouteView.DEST_LAT
                longitude = RouteView.DEST_LON
            }
            val bearingToDestination = location.bearingTo(destination)
            map.setUserLocation(location.latitude, location.longitude, bearingToDestination)
            val distance = FloatArray(1)
            Location.distanceBetween(location.latitude, location.longitude, RouteView.DEST_LAT, RouteView.DEST_LON, distance)
            val direction = when (((bearingToDestination + 22.5f + 360f) % 360f / 45f).toInt()) {
                0 -> "север"; 1 -> "северо-восток"; 2 -> "восток"; 3 -> "юго-восток"
                4 -> "юг"; 5 -> "юго-запад"; 6 -> "запад"; else -> "северо-запад"
            }
            status.text = "GPS активен · ${distance[0].toInt()} м · держите направление на $direction"
        }
        gpsListener = listener
        try {
            if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1500L, 2f, listener, Looper.getMainLooper())
                manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { listener.onLocationChanged(it) }
            } else status.text = "Включите GPS для отображения вашего положения"
        } catch (_: SecurityException) { status.text = "Разрешите доступ к геопозиции" }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == permissionCode && grantResults.any { it == PackageManager.PERMISSION_GRANTED }) startGps()
        else status.text = "Без разрешения GPS треугольник не будет показан"
    }

    override fun onDestroy() { super.onDestroy(); gpsListener?.let { manager.removeUpdates(it) } }
}

private class RouteView(context: Context) : View(context) {
    companion object {
        // Approximate point coordinates for the two Bor addresses; update if verified GPS coordinates become available.
        const val SCHOOL_LAT = 56.3576
        const val SCHOOL_LON = 44.0640
        const val DEST_LAT = 56.3591
        const val DEST_LON = 44.0632
    }
    private val linePaint = Paint(3).apply { color = Color.rgb(45, 130, 122); strokeWidth = 8f; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val markerPaint = Paint(3)
    private val textPaint = Paint(3).apply { color = Color.rgb(35, 48, 47); textSize = 35f; typeface = Typeface.DEFAULT_BOLD }
    private val detailPaint = Paint(3).apply { color = Color.rgb(96, 107, 103); textSize = 26f }
    private var userLat: Double? = null
    private var userLon: Double? = null
    private var bearing = 0f

    fun setUserLocation(lat: Double, lon: Double, heading: Float) { userLat = lat; userLon = lon; bearing = heading; postInvalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(246, 248, 244))
        val w = width.toFloat(); val h = height.toFloat()
        // Minimal offline diagram. A fresh GPS fix moves the origin and redraws the route to the destination.
        val lat = userLat
        val lon = userLon
        val points = mutableListOf(Pair(SCHOOL_LAT, SCHOOL_LON), Pair(DEST_LAT, DEST_LON))
        if (lat != null && lon != null) points.add(Pair(lat, lon))
        val minLat = points.minOf { it.first }; val maxLat = points.maxOf { it.first }
        val minLon = points.minOf { it.second }; val maxLon = points.maxOf { it.second }
        val latSpan = (maxLat - minLat).coerceAtLeast(0.0005)
        val lonSpan = (maxLon - minLon).coerceAtLeast(0.0005)
        val scale = minOf((w - 150f) / lonSpan.toFloat(), (h - 200f) / latSpan.toFloat())
        fun xy(pointLat: Double, pointLon: Double): Pair<Float, Float> = Pair(
            w / 2f + ((pointLon - (minLon + maxLon) / 2) * scale).toFloat(),
            h / 2f - ((pointLat - (minLat + maxLat) / 2) * scale).toFloat()
        )
        val (sx, sy) = xy(SCHOOL_LAT, SCHOOL_LON)
        val (ex, ey) = xy(DEST_LAT, DEST_LON)
        val origin = if (lat != null && lon != null) xy(lat, lon) else Pair(sx, sy)
        canvas.drawLine(origin.first, origin.second, ex, ey, linePaint)
        drawPin(canvas, sx, sy, Color.rgb(239, 151, 47), "Школа №10", "Коммунистическая, 12", true)
        drawPin(canvas, ex, ey, Color.rgb(41, 143, 101), "Burger King", "Интернациональная, 12", false)
        if (lat != null && lon != null) {
            val x = origin.first; val y = origin.second
            canvas.save(); canvas.rotate(bearing, x, y)
            val tri = Path().apply { moveTo(x, y-25); lineTo(x-17,y+16); lineTo(x+17,y+16); close() }
            markerPaint.color = Color.rgb(35, 111, 229); canvas.drawPath(tri, markerPaint); canvas.restore()
            detailPaint.color = Color.rgb(35,111,229); detailPaint.textAlign = Paint.Align.LEFT
            canvas.drawText("Вы", x+18, y+7, detailPaint)
        }
    }

    private fun drawPin(c: Canvas, x: Float, y: Float, color: Int, name: String, address: String, left: Boolean) {
        markerPaint.color = color; c.drawCircle(x,y,13f,markerPaint)
        val tx = if (left) x-4 else x+23
        textPaint.textAlign = if (left) Paint.Align.RIGHT else Paint.Align.LEFT
        detailPaint.textAlign = textPaint.textAlign
        c.drawText(name, tx, y-13, textPaint)
        c.drawText(address, tx, y+22, detailPaint)
        textPaint.textAlign = Paint.Align.LEFT; detailPaint.textAlign = Paint.Align.LEFT
    }
}
