package ru.bor.offlineroute

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.Color
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.preference.PreferenceManager
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import java.io.File

class MainActivity : Activity() {
    companion object {
        private const val PERMISSION_REQUEST = 41
        // Approximate center for the small-school branch at Makhálova 8 (the origin shown in the user's route screenshot).
        private const val SCHOOL_LAT = 56.3358
        private const val SCHOOL_LON = 44.1128
    }

    private lateinit var mapView: MapView
    private lateinit var status: TextView
    private lateinit var locationManager: LocationManager
    private val gpsOverlay = HeadingOverlay()
    private var gpsListener: LocationListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager

        val osmDirectory = File(filesDir, "osmdroid")
        val tileDirectory = File(osmDirectory, "tiles")
        osmDirectory.mkdirs()
        tileDirectory.mkdirs()
        Configuration.getInstance().load(this, PreferenceManager.getDefaultSharedPreferences(this))
        Configuration.getInstance().osmdroidBasePath = osmDirectory
        Configuration.getInstance().osmdroidTileCache = tileDirectory
        Configuration.getInstance().userAgentValue = packageName

        mapView = MapView(this).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setUseDataConnection(false) // Strictly offline: never request tiles from the network.
            setMultiTouchControls(true)
        }
        mapView.controller.setZoom(17.5)
        mapView.controller.setCenter(GeoPoint(SCHOOL_LAT, SCHOOL_LON))
        mapView.overlays.add(gpsOverlay)

        status = TextView(this).apply {
            text = "Локальные тайлы карты не включены · маршрут открывается отдельно"
            textSize = 14f
            setTextColor(Color.rgb(35, 48, 47))
            setBackgroundColor(Color.argb(220, 255, 255, 255))
            setPadding(18, 12, 18, 12)
        }
        val root = FrameLayout(this)
        root.addView(mapView, FrameLayout.LayoutParams(-1, -1))
        root.addView(status, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        val directions = Button(this).apply {
            text = "Пеший маршрут до Burger King"
            setOnClickListener { openWalkingRoute() }
        }
        val buttonParams = FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        buttonParams.setMargins(20, 16, 20, 24)
        root.addView(directions, buttonParams)
        setContentView(root)

        if (hasLocationPermission()) startGps()
        else requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), PERMISSION_REQUEST)
    }

    private fun hasLocationPermission() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @Suppress("MissingPermission")
    private fun startGps() {
        if (!hasLocationPermission()) return
        val listener = LocationListener { location ->
            gpsOverlay.update(location)
            mapView.invalidate()
            val distance = FloatArray(1)
            Location.distanceBetween(location.latitude, location.longitude, SCHOOL_LAT, SCHOOL_LON, distance)
            status.text = "GPS активен · от школы №10 ${distance[0].toInt()} м"
        }
        gpsListener = listener
        try {
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 1f, listener, Looper.getMainLooper())
                locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let(listener::onLocationChanged)
            } else status.text = "Включите GPS · карта работает офлайн"
        } catch (_: SecurityException) {
            status.text = "Разрешите доступ к геопозиции"
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST && grantResults.any { it == PackageManager.PERMISSION_GRANTED }) startGps()
        else status.text = "Разрешение GPS не выдано · карта доступна офлайн"
    }

    private fun openWalkingRoute() {
        val destination = "Burger King, Интернациональная улица, 12, Бор, Нижегородская область"
        val navigationUri = Uri.parse("google.navigation:q=${Uri.encode(destination)}&mode=w")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, navigationUri))
        } catch (_: Exception) {
            val webUri = Uri.parse("https://www.google.com/maps/dir/?api=1&origin=My+Location&destination=${Uri.encode(destination)}&travelmode=walking")
            try {
                startActivity(Intent(Intent.ACTION_VIEW, webUri))
            } catch (_: Exception) {
                status.text = "Установите Google Maps или включите интернет для маршрута"
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::mapView.isInitialized) mapView.onResume()
    }

    override fun onPause() {
        if (::mapView.isInitialized) mapView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        gpsListener?.let { locationManager.removeUpdates(it) }
        if (::mapView.isInitialized) mapView.onDetach()
        super.onDestroy()
    }
}

private class HeadingOverlay : Overlay() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(36, 112, 229); style = Paint.Style.FILL }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 4f
    }
    private var point: GeoPoint? = null
    private var bearing = 0f

    fun update(location: Location) {
        point = GeoPoint(location.latitude, location.longitude)
        bearing = if (location.hasBearing()) location.bearing else 0f
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        super.draw(canvas, mapView, shadow)
        if (shadow) return
        val current = point ?: return
        val screen = Point()
        mapView.projection.toPixels(current, screen)
        canvas.save()
        canvas.rotate(bearing, screen.x.toFloat(), screen.y.toFloat())
        val arrow = Path().apply {
            moveTo(screen.x.toFloat(), screen.y - 25f)
            lineTo(screen.x - 16f, screen.y + 17f)
            lineTo(screen.x.toFloat(), screen.y + 10f)
            lineTo(screen.x + 16f, screen.y + 17f)
            close()
        }
        canvas.drawPath(arrow, paint)
        canvas.drawPath(arrow, outline)
        canvas.restore()
    }
}
